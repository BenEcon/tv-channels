package app.publictv.tv;

import java.net.URI;
import java.util.*;
import org.json.*;

/** Immutable, strictly validated catalog. An invalid update never replaces a good catalog. */
public final class Catalog {
    public static final int APP_VERSION = 1;
    public final long revision;
    public final String updatedAt;
    public final List<Channel> channels;
    public final List<WebChannel> webChannels;
    public static final class WebChannel {
        public final String id, name, url, aliases;
        WebChannel(JSONObject value) throws Exception {
            id = text(value, "id", 64);
            if (!id.matches("web-[a-z0-9-]+")) throw new IllegalArgumentException("官网标识不合法");
            name = text(value, "name", 80);
            url = url(value.getString("url"), true);
            URI uri = new URI(url);
            if (!"tv.cctv.com".equals(uri.getHost()) || uri.getPort() != -1
                    || uri.getQuery() != null || !uri.getPath().matches("/live/[a-z0-9]+/"))
                throw new IllegalArgumentException("需要央视官方直播页面");
            aliases = optionalAliases(value);
        }
    }
    private static String optionalAliases(JSONObject value) throws Exception {
        Object raw = value.opt("aliases");
        if (raw == null) return "";
        if (!(raw instanceof String) || ((String) raw).length() > 160)
            throw new IllegalArgumentException("搜索别名必须是文字且不超过160字");
        return (String) raw;
    }
    public static final class Stream {
        public final String name, url, requiredAudioMime;
        public final Map<String,String> headers;
        Stream(JSONObject value) throws Exception {
            name = text(value, "name", 80);
            url = url(value.getString("url"), false);
            requiredAudioMime = value.has("required_audio_mime")
                    ? text(value, "required_audio_mime", 40) : "";
            if (!requiredAudioMime.isEmpty() && !"audio/ac3".equals(requiredAudioMime))
                throw new IllegalArgumentException("不支持的线路音频要求");
            Map<String,String> h = new HashMap<String,String>();
            JSONObject raw = value.optJSONObject("headers");
            if (value.has("headers") && raw == null) throw new IllegalArgumentException("请求头必须是对象");
            if (raw != null) for (Iterator<String> i = raw.keys(); i.hasNext();) {
                String key = i.next(), v = raw.getString(key);
                if (!Arrays.asList("User-Agent", "Referer", "Origin").contains(key)
                        || v.length() > 1024 || v.contains("\r") || v.contains("\n")) {
                    throw new IllegalArgumentException("非法请求头");
                }
                h.put(key, v);
            }
            headers = Collections.unmodifiableMap(h);
        }
    }
    public static final class Channel {
        public final String id, name, group, region, source, note, aliases;
        public final int number;
        public final List<Stream> streams;
        Channel(JSONObject value) throws Exception {
            id = text(value, "id", 64);
            if (!id.matches("[a-z0-9][a-z0-9-]*")) throw new IllegalArgumentException("频道标识不合法");
            name = text(value, "name", 80);
            group = text(value, "group", 32);
            region = text(value, "region", 48);
            source = url(value.getString("source"), false);
            note = value.optString("note", "");
            aliases = optionalAliases(value);
            if (note.length() > 400) throw new IllegalArgumentException("频道说明过长");
            long rawNumber = integer(value,"number");
            if (rawNumber < 1 || rawNumber > 9999) throw new IllegalArgumentException("频道编号越界");
            number = (int) rawNumber;
            JSONArray a = value.getJSONArray("streams");
            if (a.length() < 1 || a.length() > 8) throw new IllegalArgumentException("线路数量不合法");
            ArrayList<Stream> list = new ArrayList<Stream>();
            Set<String> urls = new HashSet<String>();
            for (int i = 0; i < a.length(); i++) {
                Stream s = new Stream(a.getJSONObject(i));
                if (!urls.add(s.url)) throw new IllegalArgumentException("重复线路");
                list.add(s);
            }
            streams = Collections.unmodifiableList(list);
        }
    }
    private Catalog(long revision, String updatedAt, List<Channel> channels, List<WebChannel> webChannels) {
        this.revision = revision; this.updatedAt = updatedAt;
        this.channels = Collections.unmodifiableList(channels);
        this.webChannels = Collections.unmodifiableList(webChannels);
    }
    public static Catalog parse(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (integer(root,"schema_version") != 1) throw new IllegalArgumentException("不支持的频道库格式");
        long minimum = integer(root,"min_app_version");
        if (minimum < 1 || minimum > APP_VERSION) throw new IllegalArgumentException("请先升级应用");
        long revision = integer(root,"revision");
        if (revision < 1 || revision > 9007199254740991L) throw new IllegalArgumentException("版本号不合法");
        String date = text(root, "updated_at", 40);
        JSONArray a = root.getJSONArray("channels");
        if (a.length() < 1 || a.length() > 1000) throw new IllegalArgumentException("频道库为空或过大");
        Set<String> ids = new HashSet<String>();
        Set<Integer> numbers = new HashSet<Integer>();
        List<Channel> channels = new ArrayList<Channel>();
        for (int i = 0; i < a.length(); i++) {
            Channel c = new Channel(a.getJSONObject(i));
            if (!ids.add(c.id) || !numbers.add(c.number)) throw new IllegalArgumentException("频道标识或编号重复");
            channels.add(c);
        }
        List<WebChannel> webChannels = new ArrayList<WebChannel>();
        if (root.has("web_channels")) {
            JSONArray web = root.getJSONArray("web_channels");
            if (web.length() > 100) throw new IllegalArgumentException("官网入口过多");
            for (int i=0; i<web.length(); i++) {
                WebChannel c = new WebChannel(web.getJSONObject(i));
                if (!ids.add(c.id)) throw new IllegalArgumentException("频道标识重复");
                webChannels.add(c);
            }
        }
        return new Catalog(revision, date, channels, webChannels);
    }
    public Channel find(String id) {
        for (Channel c : channels) if (c.id.equals(id)) return c;
        return null;
    }
    static String text(JSONObject o, String key, int max) throws Exception {
        Object raw = o.get(key);
        if (!(raw instanceof String)) throw new IllegalArgumentException(key + "必须是文字");
        String s = ((String) raw).trim();
        if (s.isEmpty() || s.length() > max) throw new IllegalArgumentException(key + "为空或过长");
        return s;
    }
    static long integer(JSONObject o, String key) throws Exception {
        Object value = o.get(key);
        if (!(value instanceof Integer) && !(value instanceof Long)) throw new IllegalArgumentException(key+"必须是整数");
        return ((Number)value).longValue();
    }
    public static String url(String value, boolean httpsOnly) throws Exception {
        URI u = new URI(value);
        if (value.length() > 2048 || u.getHost() == null || u.getUserInfo() != null || u.getFragment() != null
                || !("https".equals(u.getScheme()) || (!httpsOnly && "http".equals(u.getScheme())))) {
            throw new IllegalArgumentException("需要有效的" + (httpsOnly ? "HTTPS" : "HTTP(S)") + "地址");
        }
        return value;
    }
}
