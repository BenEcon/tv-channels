package app.publictv.tv;

/** Pure selection policy; device capability queries stay in the activity. */
final class LineSelection {
    static int preferred(String[] urls, boolean[] supported, String saved,
                         long savedRevision, long revision) {
        if (savedRevision == revision) {
            for (int i = 0; i < urls.length; i++)
                if (supported[i] && urls[i].equals(saved)) return i;
        }
        for (int i = 0; i < urls.length; i++) if (supported[i]) return i;
        // Keep a real entry so the UI can explain why it cannot play.
        return 0;
    }
}
