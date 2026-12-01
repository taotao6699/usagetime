package dev.usagetime.app

import android.animation.ValueAnimator
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Bottom content padding includes the measured dock, the system inset, and a final reading margin. */
internal val LocalPageBottomPadding = staticCompositionLocalOf { 26.dp }

internal class DockBackdrop(val layer: GraphicsLayer, private val scope: CoroutineScope) : NestedScrollConnection {
    var origin by mutableStateOf(Offset.Zero)
    var interacting by mutableStateOf(false)
        private set
    private var pressed = false
    private var pageTransitions = 0
    private var idleDeadline = 0L
    private var idleJob: Job? = null

    fun pointerPressed(value: Boolean) {
        if (pressed == value) return
        pressed = value
        if (value) interacting = true else settleAfterActivity()
    }

    suspend fun duringPageMotion(animate: suspend () -> Unit) {
        pageTransitions++
        interacting = true
        try {
            animate()
        } finally {
            pageTransitions--
            settleAfterActivity()
        }
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed != Offset.Zero || available != Offset.Zero) settleAfterActivity()
        return Offset.Zero
    }

    private fun settleAfterActivity() {
        if (pressed || pageTransitions > 0) return
        if (!interacting) interacting = true
        idleDeadline = SystemClock.uptimeMillis() + 300L
        if (idleJob?.isActive == true) return
        idleJob = scope.launch {
            while (!pressed && pageTransitions == 0) {
                val remaining = idleDeadline - SystemClock.uptimeMillis()
                if (remaining <= 0L) {
                    interacting = false
                    break
                }
                delay(remaining)
            }
        }
    }
}

private const val DockSampleFactor = 4

@Composable
internal fun rememberDockBackdrop(): DockBackdrop? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val view = LocalView.current
    if (!view.isHardwareAccelerated) return null
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val motionEnabled = scale?.let { it.scaleFactor > 0f } ?: ValueAnimator.areAnimatorsEnabled()
    if (!motionEnabled) return null
    val context = view.context
    val manager = remember(context) { context.getSystemService(WindowManager::class.java) } ?: return null
    // Follow the system compositor's blur budget, including changes during battery saver.
    var blurEnabled by remember(manager) { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { blurEnabled = it }
        manager.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    if (!blurEnabled) return null
    // This scope and its single pending settle timer leave composition with the enabled backdrop.
    val interactionScope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    return remember(layer, interactionScope) { DockBackdrop(layer, interactionScope) }
}

internal fun Modifier.observeDockInteraction(backdrop: DockBackdrop?): Modifier {
    if (backdrop == null) return this
    return nestedScroll(backdrop).pointerInput(backdrop) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    backdrop.pointerPressed(event.changes.any { it.pressed })
                }
            }
        } finally {
            backdrop.pointerPressed(false)
        }
    }
}

internal fun Modifier.recordDockBackdrop(backdrop: DockBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        if (backdrop.interacting) {
            drawContent()
        } else {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }
    }
}

@Composable
internal fun DockGlass(modifier: Modifier, backdrop: DockBackdrop?, tint: Color) {
    if (backdrop != null && !backdrop.interacting) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        val radius = with(LocalDensity.current) { 12.dp.toPx() / DockSampleFactor }
        val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
        Spacer(
            modifier
                .onGloballyPositioned { origin = it.positionInRoot() }
                .clipToBounds()
                .layout { measurable, constraints ->
                    // The parent supplies the exact dock bounds via matchParentSize.
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val sampledWidth = (width + DockSampleFactor - 1) / DockSampleFactor
                    val sampledHeight = (height + DockSampleFactor - 1) / DockSampleFactor
                    val sampled = measurable.measure(Constraints.fixed(sampledWidth, sampledHeight))
                    layout(width, height) {
                        sampled.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = DockSampleFactor.toFloat()
                            scaleY = DockSampleFactor.toFloat()
                        }
                    }
                }
                .graphicsLayer {
                    renderEffect = blur
                    clip = true
                }
                .drawBehind {
                    val delta = backdrop.origin - origin
                    scale(1f / DockSampleFactor, pivot = Offset.Zero) {
                        translate(delta.x, delta.y) { drawLayer(backdrop.layer) }
                    }
                }
        )
    }
    Spacer(modifier.background(tint))
}
