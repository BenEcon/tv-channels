package app.publictv.tv;

import java.util.ArrayDeque;

/** Per-line observations; startup and user-initiated switches are not stalls. */
public final class PlaybackHealth {
    private static final long WINDOW_MS = 60000;
    private final ArrayDeque<long[]> stalls = new ArrayDeque<long[]>();
    private long bufferingAt = -1, playingAt = -1;
    private boolean played;

    public void reset() {
        stalls.clear(); bufferingAt = -1; playingAt = -1; played = false;
    }

    public void observe(long now, boolean buffering, boolean playing) {
        if (buffering && played) {
            if (bufferingAt < 0) bufferingAt = now;
        } else if (bufferingAt >= 0) {
            if (now - bufferingAt >= 1500) stalls.add(new long[]{now, now - bufferingAt});
            bufferingAt = -1;
        }
        if (playing) {
            played = true;
            if (playingAt < 0) playingAt = now;
        } else playingAt = -1;
        while (!stalls.isEmpty() && now - stalls.peek()[0] > WINDOW_MS) stalls.remove();
    }

    public boolean unstable(long now) {
        int count = stalls.size();
        long duration = 0;
        for (long[] stall : stalls) duration += stall[1];
        if (bufferingAt >= 0 && now - bufferingAt >= 1500) {
            count++; duration += now - bufferingAt;
        }
        return count >= 3 || (count >= 2 && duration >= 10000);
    }

    public boolean stable(long now) {
        return playingAt >= 0 && now - playingAt >= 30000 && !unstable(now);
    }
}
