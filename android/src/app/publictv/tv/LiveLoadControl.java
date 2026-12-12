package app.publictv.tv;

import com.google.android.exoplayer2.*;
import com.google.android.exoplayer2.source.MediaPeriodId;
import com.google.android.exoplayer2.upstream.DefaultAllocator;

/** Buffer time first, with a separate memory budget for old televisions. */
public final class LiveLoadControl extends DefaultLoadControl {
    private final int byteLimit;

    public LiveLoadControl(long heapBytes) {
        super(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
                12000, 30000, 5000, 10000, budget(heapBytes), true, 0, false);
        byteLimit = budget(heapBytes);
    }

    private static int budget(long heapBytes) {
        return (int)Math.max(8 * 1024 * 1024, Math.min(32 * 1024 * 1024, heapBytes / 5));
    }

    @Override public boolean shouldContinueLoading(long positionUs, long bufferedUs, float speed) {
        // The byte target in DefaultLoadControl is not a cap when time takes priority.
        if (getAllocator().getTotalBytesAllocated() >= byteLimit) return false;
        return super.shouldContinueLoading(positionUs, bufferedUs, speed);
    }

    @Override public boolean shouldStartPlayback(Timeline timeline, MediaPeriodId period,
            long bufferedUs, float speed, boolean rebuffering, long liveOffsetUs) {
        if (super.shouldStartPlayback(timeline, period, bufferedUs, speed, rebuffering, liveOffsetUs))
            return true;
        // A full budget must drain even when a single high-bitrate segment exceeds it.
        return bufferedUs > 0 && getAllocator().getTotalBytesAllocated() >= byteLimit;
    }
}
