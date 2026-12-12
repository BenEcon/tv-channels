package app.publictv.tv;

/** Publicly listed candidates. Never treated as verified default catalog entries. */
final class RegionalSource {
    static final String NAME = "北京移动 IPv6 · 待本机验证";
    static String url(String id) {
        String number;
        if ("cctv1".equals(id)) number = "3221226895";
        else if ("cctv5".equals(id)) number = "3221226469";
        else return null;
        return "http://[2409:8087:8:21::18]:6610/otttv.bj.chinamobile.com/PLTV/88888888/224/"
                + number + "/1.m3u8?";
    }
}
