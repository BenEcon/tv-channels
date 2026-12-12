package app.publictv.tv;

/** Source policy shared by the settings UI and downloads, without Android dependencies. */
public final class UpdateSources {
    public static final String SERVER = "server", GITHUB = "github", CUSTOM = "custom";
    public static final String GITHUB_CATALOG = "https://raw.githubusercontent.com/BenEcon/tv-channels/main/channels.json";
    public static final String GITHUB_MIRROR = "https://cdn.jsdelivr.net/gh/BenEcon/tv-channels@main/channels.json";
    public static final String SERVER_CATALOG = "https://tv-history.bowenv.com/tv-apps/v1/apps/public-tv/channels.json";
    public static final String RELEASES = "https://github.com/BenEcon/tv-apps-private/releases?q=public-tv-v";

    public static String catalogSource(String selected, String legacyUrl) {
        if (SERVER.equals(selected) || GITHUB.equals(selected) || CUSTOM.equals(selected)) return selected;
        if (legacyUrl == null || legacyUrl.isEmpty() || SERVER_CATALOG.equals(legacyUrl)) return SERVER;
        if (GITHUB_CATALOG.equals(legacyUrl) || GITHUB_MIRROR.equals(legacyUrl)) return GITHUB;
        return CUSTOM;
    }
    public static String name(String source) {
        return GITHUB.equals(source) ? "GitHub" : CUSTOM.equals(source) ? "自定义" : "服务器";
    }
    public static String[] catalogUrls(String source, String custom) {
        if (GITHUB.equals(source)) return new String[]{GITHUB_CATALOG, GITHUB_MIRROR};
        if (SERVER.equals(source)) return new String[]{SERVER_CATALOG};
        if (CUSTOM.equals(source) && custom != null && !custom.trim().isEmpty()) return new String[]{custom};
        throw new IllegalArgumentException("请先填写自定义频道库地址");
    }
}
