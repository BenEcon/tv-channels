# Retain read-only renderer counters for the separate instrumentation APK.
-keepclassmembers class com.google.android.exoplayer2.ExoPlayerImpl {
    public *** getCurrentPosition(...);
    public *** getVideoDecoderCounters(...);
    public *** getVideoFormat(...);
    public *** getPlaybackState(...);
    public *** isPlaying(...);
    public *** getCurrentTimeline(...);
    public *** getCurrentMediaItemIndex(...);
}
-keep class com.google.android.exoplayer2.decoder.DecoderCounters { *; }
-keep class com.google.android.exoplayer2.Timeline** { *; }
-keep class com.google.android.exoplayer2.source.SinglePeriodTimeline { *; }
-keep class com.google.android.exoplayer2.PlaylistTimeline { *; }
-keep class com.google.android.exoplayer2.AbstractConcatenatedTimeline { *; }
-keepclassmembers class com.google.android.exoplayer2.DefaultLoadControl {
    public *** getAllocator(...);
}
-keepclassmembers class com.google.android.exoplayer2.upstream.DefaultAllocator {
    public *** allocate(...);
    public *** release(...);
    public *** getTotalBytesAllocated(...);
}
