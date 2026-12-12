package app.publictv.tv;

import android.os.Build;

final class HuaweiS65 {
    private HuaweiS65() {}

    static boolean isCurrentDevice() {
        return matches(Build.MODEL, Build.DEVICE, Build.PRODUCT);
    }

    static boolean matches(String... identifiers) {
        for (String identifier : identifiers) {
            if ("HD65KANA".equalsIgnoreCase(identifier)) return true;
        }
        return false;
    }
}
