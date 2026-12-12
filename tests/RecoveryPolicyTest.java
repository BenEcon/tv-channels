package app.publictv.tv;

public final class RecoveryPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(!RecoveryPolicy.timedOut(9999, false, true), "Give a new line time to connect");
        check(RecoveryPolicy.timedOut(10000, false, true), "Switch a stalled start with a backup");
        check(!RecoveryPolicy.timedOut(10000, true, true), "Allow a partial buffer to fill");
        check(!RecoveryPolicy.timedOut(10000, false, false), "Allow the only line to recover");
        check(RecoveryPolicy.timedOut(22000, true, false), "Bound the final wait");
        RecoveryPolicy policy = new RecoveryPolicy();
        check(!policy.request(0, false), "Permanent errors must go straight to fallback");
        check(policy.request(0, true), "A first network error gets a reconnect");
        check(!policy.request(0, true), "A persistent outage must not loop on the first line");
        check(policy.request(1, true), "A different fallback line has its own retry budget");
        check(!policy.request(1, false), "A decoder or HTTP error cannot trigger reconnect");
        check(!policy.request(0, true), "Switching back automatically must not renew a used budget");
        policy.reset();
        check(policy.request(0, true), "An explicit retry or new foreground session renews the budget");
        check(policy.request(1, true), "All old lines reset for the next attempt");
        check(!policy.request(1, true), "Reset must not disable the retry bound");
        System.out.println("RecoveryPolicy: bounded retries, permanent errors, per-line budget and reset PASS");
    }
}
