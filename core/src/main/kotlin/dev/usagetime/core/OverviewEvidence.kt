package dev.usagetime.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class ObservedSpan(val startOffset: Long, val endOffset: Long, val activeApps: Int)
data class EvidencePoint(
    val window: Window, val flags: Int, val value: Long?, val hourly: Boolean,
    val hasRecord: Boolean, val hasGap: Boolean, val spans: List<ObservedSpan> = emptyList()
)

object OverviewEvidence {
    const val CONFIRMED = 1
    const val INFERRED = 2
    const val UNKNOWN = 4
    const val OPEN = 8

    fun flags(cell: MetricDayCell): Int {
        if (cell.app == DailyMetrics.SUMMARY) return if (cell.provisional > 0) OPEN or UNKNOWN else 0
        if (cell.millis <= 0) return 0
        val grade = when (cell.evidence) {
            Evidence.CONFIRMED -> CONFIRMED
            Evidence.INFERRED -> INFERRED or UNKNOWN
            Evidence.UNKNOWN -> UNKNOWN
            Evidence.LEGACY -> 0
        }
        return if (cell.provisional > 0) grade or OPEN or UNKNOWN else grade
    }

    fun hourSlots(window: Window, zone: ZoneId): List<Window> {
        val slots = mutableListOf<Window>()
        val rules = zone.rules
        var cursor = window.start
        var transition = rules.nextTransition(Instant.ofEpochMilli(cursor))?.instant?.toEpochMilli()
        while (cursor < window.end) {
            val local = Instant.ofEpochMilli(cursor).atZone(zone)
            val nextHour = local.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
            val next = minOf(window.end, nextHour.toInstant(local.offset).toEpochMilli(), transition ?: Long.MAX_VALUE)
            slots += Window(cursor, next)
            cursor = next
            if (cursor == transition && cursor < window.end) {
                transition = rules.nextTransition(Instant.ofEpochMilli(cursor))?.instant?.toEpochMilli()
            }
        }
        return slots
    }

    fun hours(window: Window, zone: ZoneId, metric: UsageMetric, slices: List<UsageSlice>, includeConfirmed: Boolean,
              reliableCoverage: List<Coverage> = emptyList()): List<EvidencePoint> {
        val slots = hourSlots(window, zone)
        val pieces = Array(slots.size) { ArrayList<UsageSlice>() }
        val coverage = reliableCoverage.filter { it.reliable && it.start < window.end && it.end > window.start }
        for (slice in slices) {
            if (slice.metric != metric || slice.end <= window.start || slice.start >= window.end) continue
            var index = slots.binarySearch { slot ->
                when { slot.end <= slice.start -> -1; slot.start > slice.start -> 1; else -> 0 }
            }
            if (index < 0) index = -index - 1
            while (index < slots.size && slots[index].start < slice.end) pieces[index++].add(slice)
        }
        return slots.mapIndexed { index, slot -> hourPoint(slot, pieces[index], coverage, includeConfirmed) }
    }

    private enum class Source { SETTLED, UNCERTAIN, COVERAGE }
    private data class Edge(val offset: Long, val delta: Int, val source: Source, val appGrade: Pair<String,Evidence>?)

    private fun hourPoint(slot: Window, slices: List<UsageSlice>, coverage: List<Coverage>, includeConfirmed: Boolean): EvidencePoint {
        val edges = ArrayList<Edge>(2 * (slices.size + coverage.size))
        fun add(start:Long,end:Long,source:Source,appGrade:Pair<String,Evidence>?) {
            val from = maxOf(slot.start,start)
            val until = minOf(slot.end,end)
            if(until<=from)return
            edges.add(Edge(from-slot.start,1,source,appGrade))
            edges.add(Edge(until-slot.start,-1,source,appGrade))
        }
        var mask = 0
        for(slice in slices){
            val settled = !slice.provisional && (slice.evidence==Evidence.CONFIRMED || slice.evidence==Evidence.INFERRED && slice.app!=null)
            val counted = settled && (slice.evidence==Evidence.INFERRED || includeConfirmed)
            val key = if(counted && slice.app!=null)slice.app to slice.evidence else null
            add(slice.start,slice.end,if(settled)Source.SETTLED else Source.UNCERTAIN,key)
            mask = mask or when(slice.evidence){
                Evidence.CONFIRMED -> CONFIRMED
                Evidence.INFERRED -> INFERRED or UNKNOWN
                Evidence.UNKNOWN -> UNKNOWN
                Evidence.LEGACY -> 0
            }
            if(slice.provisional)mask = mask or OPEN or UNKNOWN
        }
        for(record in coverage)add(record.start,record.end,Source.COVERAGE,null)
        edges.sortBy { it.offset }
        val active = HashMap<Pair<String,Evidence>,Int>()
        val counts = IntArray(Source.entries.size)
        val spans = ArrayList<ObservedSpan>()
        var last = 0L
        var recorded = 0L
        var comparable = 0L
        var total = 0L
        for(edge in edges){
            val length=edge.offset-last
            if(length>0){
                if(counts.any{it>0})recorded+=length
                if(counts[Source.SETTLED.ordinal]>0 || counts[Source.COVERAGE.ordinal]>0 && counts[Source.UNCERTAIN.ordinal]==0){
                    comparable+=length
                    total+=length*active.size
                    val preceding=spans.lastOrNull()
                    if(preceding!=null && preceding.endOffset==last && preceding.activeApps==active.size){
                        spans[spans.lastIndex]=preceding.copy(endOffset=edge.offset)
                    }else spans.add(ObservedSpan(last,edge.offset,active.size))
                }
            }
            counts[edge.source.ordinal]+=edge.delta
            edge.appGrade?.let{key->
                val next=(active[key]?:0)+edge.delta
                if(next==0)active.remove(key) else active[key]=next
            }
            last=edge.offset
        }
        return EvidencePoint(slot,mask,if(total>0 || comparable==slot.duration)total else null,
            hourly=true,hasRecord=recorded>0,hasGap=recorded<slot.duration,spans=spans)
    }

    fun previous(current: Window, period: Period, zone: ZoneId): Window? {
        if (current.duration == 0L || period == Period.ALL) return null
        val start = Instant.ofEpochMilli(current.start).atZone(zone).toLocalDateTime()
        val end = Instant.ofEpochMilli(current.end).atZone(zone).toLocalDateTime()
        val days = ChronoUnit.DAYS.between(start.toLocalDate(), Dates.date(current.end - 1, zone)) + 1
        if (days > 31) return null
        val previousStart = when (period) {
            Period.MONTH -> start.minusMonths(1)
            Period.WEEK, Period.DAYS7 -> start.minusWeeks(1)
            Period.DAYS30 -> start.minusDays(30)
            else -> start.minusDays(days)
        }
        val offset = ChronoUnit.DAYS.between(start.toLocalDate(), end.toLocalDate())
        val previousEnd = previousStart.toLocalDate().plusDays(offset).atTime(end.toLocalTime()).coerceAtMost(start)
        return Window(previousStart.atZone(zone).toInstant().toEpochMilli(), previousEnd.atZone(zone).toInstant().toEpochMilli())
    }

    data class Comparison(val current: Long, val previous: Long, val matched: Int, val possible: Int, val earlier: Window, val sharedMillis:Long)

    fun compare(current: Window, previous: Window, zone: ZoneId, points: List<EvidencePoint>, earlier: List<EvidencePoint>): Comparison {
        val shift = ChronoUnit.DAYS.between(Dates.date(current.start, zone), Dates.date(previous.start, zone))
        fun local(time: Long): LocalDateTime = Instant.ofEpochMilli(time).atZone(zone).toLocalDateTime()
        val earlierByClock = earlier.filter { it.hourly }.groupBy { local(it.window.start) }
        val currentByClock = points.filter { it.hourly }.groupBy { local(it.window.start) }
        var total = 0L
        var priorTotal = 0L
        var matched = 0
        var sharedMillis = 0L
        for ((clock, repeated) in currentByClock) {
            val previousSlots = earlierByClock[clock.plusDays(shift)] ?: continue
            if (repeated.size != previousSlots.size) continue
            for (index in repeated.indices) {
                val first = repeated[index]
                val second = previousSlots[index]
                if(first.window.duration!=second.window.duration)continue
                var currentIndex=0
                var previousIndex=0
                val before=sharedMillis
                while(currentIndex<first.spans.size && previousIndex<second.spans.size){
                    val currentSpan=first.spans[currentIndex]
                    val previousSpan=second.spans[previousIndex]
                    val length=minOf(currentSpan.endOffset,previousSpan.endOffset)-maxOf(currentSpan.startOffset,previousSpan.startOffset)
                    if(length>0){
                        total+=length*currentSpan.activeApps
                        priorTotal+=length*previousSpan.activeApps
                        sharedMillis+=length
                    }
                    if(currentSpan.endOffset<=previousSpan.endOffset)currentIndex++
                    if(previousSpan.endOffset<=currentSpan.endOffset)previousIndex++
                }
                if(sharedMillis>before)matched++
            }
        }
        return Comparison(total, priorTotal, matched, hourSlots(current, zone).size, previous,sharedMillis)
    }
}
