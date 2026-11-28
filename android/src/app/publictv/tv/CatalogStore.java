package app.publictv.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.util.*;

public final class CatalogStore {
    public static final String DEFAULT_URL = "https://raw.githubusercontent.com/BenEcon/tv-channels/main/channels.json";
    public static final String MIRROR_URL = "https://cdn.jsdelivr.net/gh/BenEcon/tv-channels@main/channels.json";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Object LOCK = new Object();
    private final Context context;
    private final AtomicFile cache;
    public CatalogStore(Context c) {
        context = c.getApplicationContext();
        cache = new AtomicFile(new File(context.getFilesDir(), "channels.json"));
    }
    public SharedPreferences prefs() { return context.getSharedPreferences("tv", Context.MODE_PRIVATE); }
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
        NetCompat.install(context);
        String primary = prefs().getString("catalog_url", DEFAULT_URL);
        List<String> urls = new ArrayList<String>(); urls.add(primary);
        if (DEFAULT_URL.equals(primary)) urls.add(MIRROR_URL);
        StringBuilder errors = new StringBuilder();
        for (String url : urls) {
            try {
                boolean changed = install(download(url));
                prefs().edit().putLong("checked_at", System.currentTimeMillis()).apply();
                return changed;
            } catch (Exception e) {
                if (errors.length()>0) errors.append("；");
                errors.append(new URL(url).getHost()).append(": ").append(e.getMessage());
            }
        }
        throw new IOException(errors.toString());
    }
    public static String download(String address) throws Exception {
        String url = Catalog.url(address, true);
        for (int i = 0; i < 4; i++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000); connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent", "PublicTV/1.1 Android4.4");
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
