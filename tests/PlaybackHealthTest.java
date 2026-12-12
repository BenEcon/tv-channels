import app.publictv.tv.PlaybackHealth;

/** Deterministic clock: repeatable network-stall decisions without public streams. */
public final class PlaybackHealthTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        PlaybackHealth h = new PlaybackHealth();
        h.observe(0,true,false); h.observe(90000,true,false);
        check(!h.unstable(90000),"Startup must not count as a rebuffer");
        h.observe(91000,false,true);
        check(!h.stable(120999),"Do not save a line too early");
        check(h.stable(121000),"Save after 30 uninterrupted seconds");

        h.reset(); h.observe(0,false,true);
        for (int n=1;n<=5;n++) {
            h.observe(n*1000,true,false); h.observe(n*1000+500,false,true);
        }
        check(!h.unstable(5500),"Brief state transitions must not switch a line");
        for (int n=1;n<=3;n++) {
            h.observe(10000*n,true,false); h.observe(10000*n+2000,false,true);
            check(h.unstable(10000*n+2000)==(n==3),"Three stalls trigger fallback");
        }
        h.observe(93000,false,true);
        check(!h.unstable(93000),"Old stalls must expire");

        h.reset(); h.observe(0,false,true);
        h.observe(1000,true,false); h.observe(7000,false,true);
        h.observe(9000,true,false); h.observe(13000,true,false);
        check(h.unstable(13000),"Two long stalls trigger without waiting for recovery");
        check(!h.stable(13000),"A stalled line must not be remembered");
        h.reset(); h.observe(14000,true,false);
        check(!h.unstable(14000),"Changing line resets the old line's health");
        System.out.println("PlaybackHealth: startup, transients, repeated/long stalls, expiry and reset PASS");
    }
}
