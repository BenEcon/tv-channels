package app.publictv.tv;

/** Automatic checks only; an explicit update always remains available. */
final class CatalogUpdatePolicy {
    static final long SUCCESS_INTERVAL_MS = 12 * 60 * 60 * 1000L;
    static final long FAILURE_INTERVAL_MS = 15 * 60 * 1000L;

    static boolean due(long now, long lastCheck, boolean succeeded) {
        // A clock correction must not postpone checks indefinitely on old televisions.
        if (lastCheck <= 0 || now < lastCheck) return true;
        return now - lastCheck >= (succeeded ? SUCCESS_INTERVAL_MS : FAILURE_INTERVAL_MS);
    }
}
