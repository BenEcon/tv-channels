package app.publictv.tv;

public final class CatalogUpdatePolicyTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        long start = 1700000000000L;
        check(CatalogUpdatePolicy.due(start, 0, true), "Fresh install/source should check");
        // Repeatedly returning from a channel after a failed update must not hit the network.
        for (int minute = 0; minute < 15; minute++) {
            check(!CatalogUpdatePolicy.due(start + minute * 60000L, start, false),
                    "Failed check repeated too soon at minute " + minute);
        }
        check(CatalogUpdatePolicy.due(start + 15 * 60000L, start, false),
                "Failure retry should be available at 15 minutes");
        check(!CatalogUpdatePolicy.due(start + 11 * 3600000L, start, true),
                "Successful checks still keep the 12-hour interval");
        check(CatalogUpdatePolicy.due(start + 12 * 3600000L, start, true),
                "Successful check is due after 12 hours");
        long retry = start + 15 * 60000L;
        check(!CatalogUpdatePolicy.due(retry + 60000L, retry, false),
                "Another failure should establish a fresh retry interval");
        check(!CatalogUpdatePolicy.due(retry + 3600000L, retry, true),
                "A successful retry should restore normal scheduling");
        check(CatalogUpdatePolicy.due(start - 1, start, false),
                "Clock rollback must not block failed checks indefinitely");
        check(CatalogUpdatePolicy.due(start - 1, start, true),
                "Clock rollback must not block successful checks indefinitely");
        check(CatalogUpdatePolicy.due(retry, 0, false),
                "Switching source clears the previous source's backoff");
        System.out.println("Catalog update scheduling regression checks passed");
    }
}
