package app.publictv.tv;

import java.util.HashSet;
import java.util.Set;

/** Each line gets one reconnect until playback stabilizes or the user retries. */
final class RecoveryPolicy {
    private final Set<Integer> retried = new HashSet<Integer>();

    boolean request(int line, boolean eligible) {
        return eligible && retried.add(line);
    }

    void reset() {
        retried.clear();
    }

    static boolean timedOut(long elapsedMs, boolean hasBuffer, boolean hasBackup) {
        // Avoid abandoning a slow first segment while the buffer is still filling.
        return elapsedMs >= (hasBackup && !hasBuffer ? 10000 : 22000);
    }
}
