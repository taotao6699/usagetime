# Application release R8 rules.
# Room, WorkManager, OkHttp, and Compose runtime rules arrive via library consumer rules.
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Preserve the operation iterator and dispatch boundaries during lazy subcomposition.
# A minified build crashed here when quickly navigating between report pages.
-keep,allowobfuscation class androidx.compose.runtime.changelist.** { *; }
