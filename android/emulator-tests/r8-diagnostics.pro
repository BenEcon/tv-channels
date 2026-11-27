# Retain read-only renderer counters for the separate instrumentation APK.
-keepclassmembers class com.google.android.exoplayer2.ExoPlayerImpl {
    public *** getCurrentPosition(...);
    public *** getVideoDecoderCounters(...);
    public *** getVideoFormat(...);
    public *** getPlaybackState(...);
    public *** isPlaying(...);
}
-keep class com.google.android.exoplayer2.decoder.DecoderCounters { *; }
