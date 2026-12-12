package app.publictv.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.util.*;

public final class CatalogStore {
    public static final String DEFAULT_URL = UpdateSources.GITHUB_CATALOG;
    public static final String MIRROR_URL = UpdateSources.GITHUB_MIRROR;
    public static final String SERVER_URL = UpdateSources.SERVER_CATALOG;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Object LOCK = new Object();
    private static boolean updating;
    private final Context context;
    private final AtomicFile cache;
    public CatalogStore(Context c) {
        context = c.getApplicationContext();
        cache = new AtomicFile(new File(context.getFilesDir(), "channels.json"));
    }
    public SharedPreferences prefs() { return context.getSharedPreferences("tv", Context.MODE_PRIVATE); }
    public String source() {
        return UpdateSources.catalogSource(prefs().getString("catalog_source", ""),
                prefs().getString("catalog_url", ""));
    }
    public String sourceName() { return UpdateSources.name(source()); }
    public String customUrl() {
        return prefs().getString("custom_catalog_url",
                UpdateSources.CUSTOM.equals(source()) ? prefs().getString("catalog_url", "") : "");
    }
    public void selectSource(String source, String custom) throws Exception {
        synchronized (LOCK) {
            if (updating) throw new IOException("频道库正在更新，请稍后切换来源");
            String url = Catalog.url(UpdateSources.catalogUrls(source, custom)[0], true);
            SharedPreferences.Editor edit = prefs().edit();
            // Preserve an older installation's custom endpoint before selecting a built-in source.
            if (UpdateSources.CUSTOM.equals(source())) edit.putString("custom_catalog_url", customUrl());
            if (UpdateSources.CUSTOM.equals(source)) edit.putString("custom_catalog_url", url);
            edit.putString("catalog_source", source).putString("catalog_url", url).putLong("checked_at", 0)
                    .remove("catalog_attempt_at").remove("catalog_check_result").apply();
        }
    }
    public static boolean isUpdating() { synchronized (LOCK) { return updating; } }
    public boolean automaticUpdateDue() {
        synchronized (LOCK) {
            SharedPreferences saved = prefs();
            if (updating || !saved.getBoolean("auto_update", true)) return false;
            long last = saved.getLong("catalog_attempt_at", saved.getLong("checked_at", 0));
            String result = saved.getString("catalog_check_result", "current");
            return CatalogUpdatePolicy.due(System.currentTimeMillis(), last,
                    "updated".equals(result) || "current".equals(result));
        }
    }
    public String lastCheckSummary() {
        synchronized (LOCK) {
            SharedPreferences saved = prefs();
            if (updating) return "正在检查频道库…";
            long last = saved.getLong("catalog_attempt_at", saved.getLong("checked_at", 0));
            if (last <= 0) return "尚未检查此来源 · 当前使用本地频道库";
            Date date = new Date(last);
            String when = android.text.format.DateFormat.getDateFormat(context).format(date) + " "
                    + android.text.format.DateFormat.getTimeFormat(context).format(date);
            String result = saved.getString("catalog_check_result", "current");
            String message = "updated".equals(result) ? "已更新频道库"
                    : "current".equals(result) ? "检查成功，已是当前版本"
                    : "failed".equals(result) ? "检查失败，已保留本地库" : "上次检查未完成，已保留本地库";
            return "最近检查：" + when + "\n" + message;
        }
    }
    public Catalog load() throws Exception {
        synchronized (LOCK) {
            Catalog bundled;
            try (InputStream in = context.getAssets().open("channels.json")) { bundled = Catalog.parse(read(in)); }
            try (InputStream in = cache.openRead()) {
                Catalog saved = Catalog.parse(read(in));
                return saved.revision >= bundled.revision ? saved : bundled;
            } catch (Exception ignored) { return bundled; }
        }
    }
    public boolean install(String json) throws Exception {
        if (json.getBytes("UTF-8").length > MAX_BYTES) throw new IOException("频道库文件过大");
        Catalog next = Catalog.parse(json);
        synchronized (LOCK) {
            Catalog current = load();
            if (next.revision < current.revision) throw new IOException("远端版本较旧，已保留本地频道库");
            if (next.revision == current.revision) return false;
            FileOutputStream out = null;
            try {
                out = cache.startWrite();
                out.write(json.getBytes("UTF-8"));
                cache.finishWrite(out);
            } catch (Exception e) {
                if (out != null) cache.failWrite(out);
                throw e;
            }
            return true;
        }
    }
    public boolean update() throws Exception {
        final String[] urls;
        synchronized (LOCK) {
            if (updating) throw new IOException("频道库正在更新，请稍候");
            urls = UpdateSources.catalogUrls(source(), customUrl());
            updating = true;
            // Record before I/O, so returning from playback (or process recreation) cannot
            // immediately repeat a failed/interrupted request. Manual update bypasses policy.
            prefs().edit().putLong("catalog_attempt_at", System.currentTimeMillis())
                    .putString("catalog_check_result", "checking").apply();
        }
        try {
            NetCompat.install(context);
            StringBuilder errors = new StringBuilder();
            for (String url : urls) {
                try {
                    boolean changed = install(download(url));
                    long now = System.currentTimeMillis();
                    prefs().edit().putLong("checked_at", now).putLong("catalog_attempt_at", now)
                            .putString("catalog_check_result", changed ? "updated" : "current").apply();
                    return changed;
                } catch (Exception e) {
                    if (errors.length()>0) errors.append("；");
                    errors.append(new URL(url).getHost()).append(": ").append(e.getMessage());
                }
            }
            throw new IOException(errors.toString());
        } catch (Exception e) {
            // Keep only a local status, never persist custom addresses or exception contents.
            prefs().edit().putLong("catalog_attempt_at", System.currentTimeMillis())
                    .putString("catalog_check_result", "failed").apply();
            throw e;
        } finally { synchronized (LOCK) { updating = false; } }
    }
    public static String download(String address) throws Exception {
        String url = Catalog.url(address, true);
        for (int i = 0; i < 4; i++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000); connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent", "PublicTV/1.8 Android4.4");
            try {
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("重定向缺少地址");
                    url = Catalog.url(new URL(new URL(url), location).toString(), true);
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                if (connection.getContentLength() > MAX_BYTES) throw new IOException("频道库文件过大");
                try (InputStream in = connection.getInputStream()) { return read(in); }
            } finally { connection.disconnect(); }
        }
        throw new IOException("重定向次数过多");
    }
    static String read(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] bytes = new byte[8192]; int n;
        while ((n = input.read(bytes)) != -1) {
            if (out.size() + n > MAX_BYTES) throw new IOException("频道库文件过大");
            out.write(bytes, 0, n);
        }
        return out.toString("UTF-8");
    }
    public boolean favorite(String id) { return prefs().getBoolean("fav:" + id, false); }
    public boolean toggleFavorite(String id) {
        boolean enabled = !favorite(id);
        prefs().edit().putBoolean("fav:" + id, enabled).apply();
        return enabled;
    }
}
