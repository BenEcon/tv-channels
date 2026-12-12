package app.publictv.tv;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** A bounded, cancellable download test. Media stays in memory and is never uploaded. */
final class StreamProbe {
    private static final class Failure extends IOException {
        Failure(String message){super(message);}
    }
    static final class Result {
        final boolean sufficient;
        final String message;
        Result(boolean sufficient, String message) { this.sufficient=sufficient;this.message=message; }
    }
    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private final long requestMs, totalMs;
    private long deadline;
    private Map<String,String> headers;
    StreamProbe() { this(12000,40000); }
    StreamProbe(long requestMs,long totalMs) {this.requestMs=requestMs;this.totalMs=totalMs;}
    void cancel() { cancelled=true;HttpURLConnection c=active;if(c!=null)c.disconnect(); }
    private long now() {return System.nanoTime()/1000000;}
    private void check(long until) throws IOException {
        if(cancelled||Thread.currentThread().isInterrupted())throw new Failure("检测已取消");
        if(now()>=until)throw new Failure("下载超时，当前连接未达到直播要求");
    }
    private static final class Download {
        String url,text;long bytes,millis;byte[] digest;
    }
    private Download fetch(String address,boolean playlist) throws Exception {
        long started=now(),until=Math.min(deadline,started+requestMs);
        String current=address;
        for(int redirect=0;redirect<5;redirect++) {
            check(until);
            URI uri=new URI(current);
            if(uri.getHost()==null||uri.getUserInfo()!=null||
                    !("http".equals(uri.getScheme())||"https".equals(uri.getScheme())))
                throw new Failure("线路地址格式不支持");
            HttpURLConnection c=(HttpURLConnection)new URL(current).openConnection();
            active=c;
            try {
                int timeout=(int)Math.max(1,Math.min(5000,until-now()));
                c.setConnectTimeout(timeout);c.setReadTimeout(timeout);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent","Mozilla/5.0 (compatible; PublicTV/1.6)");
                c.setRequestProperty("Accept-Encoding","identity");
                for(Map.Entry<String,String> h:headers.entrySet())c.setRequestProperty(h.getKey(),h.getValue());
                int code=c.getResponseCode();check(until);
                if(code==301||code==302||code==303||code==307||code==308) {
                    String location=c.getHeaderField("Location");
                    if(location==null)throw new Failure("线路跳转缺少地址");
                    current=uri.resolve(location).toString();continue;
                }
                if(code==401||code==403)throw new Failure("HTTP "+code+"：此网络未获入口访问许可");
                if(code!=200)throw new Failure("HTTP "+code+"：线路暂不可用");
                long limit=playlist?262144:16*1024*1024;
                long expected=c.getContentLength(),count=0;
                if(expected>limit)throw new Failure("数据超过本机检测上限");
                ByteArrayOutputStream body=playlist?new ByteArrayOutputStream():null;
                ByteArrayOutputStream prefix=playlist?null:new ByteArrayOutputStream();
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                byte[] buffer=new byte[16384];
                InputStream input=c.getInputStream();
                try {
                    int n;
                    while((n=input.read(buffer))!=-1) {
                        check(until);count+=n;
                        if(count>limit)throw new Failure("数据超过本机检测上限");
                        if(body!=null)body.write(buffer,0,n);
                        if(prefix!=null&&prefix.size()<1024)prefix.write(buffer,0,Math.min(n,1024-prefix.size()));
                        digest.update(buffer,0,n);
                    }
                } finally {input.close();}
                check(until);
                if(count==0||(expected>=0&&count!=expected))throw new Failure("分片下载不完整");
                if(prefix!=null&&!transportStream(prefix.toByteArray()))
                    throw new Failure("分片未返回可识别的 TS 媒体，需直接试播确认");
                Download d=new Download();d.url=current;d.bytes=count;d.millis=Math.max(1,now()-started);
                d.digest=digest.digest();
                if(body!=null)d.text=body.toString("UTF-8");
                return d;
            } finally {c.disconnect();if(active==c)active=null;}
        }
        throw new Failure("线路跳转过多");
    }
    private static boolean transportStream(byte[] head) {
        for(int n=0;n+376<head.length;n++)
            if(head[n]==0x47&&head[n+188]==0x47&&head[n+376]==0x47)return true;
        return false;
    }
    private static final class Segment {
        final String url;final double seconds;
        Segment(String url,double seconds){this.url=url;this.seconds=seconds;}
    }
    private static final class Playlist {
        String url; final ArrayList<Segment> segments=new ArrayList<Segment>();
    }
    private Playlist playlist(String address) throws Exception {
        String current=address;
        for(int depth=0;depth<4;depth++) {
            Download d=fetch(current,true);
            if(!d.text.trim().startsWith("#EXTM3U"))throw new Failure("入口未返回直播清单");
            String[] lines=d.text.split("\\r?\\n");
            String best=null;long bestRate=Long.MAX_VALUE,pendingRate=-1;double duration=-1;
            Playlist p=new Playlist();p.url=d.url;
            for(String raw:lines) {
                String l=raw.trim();
                if(l.startsWith("#EXT-X-ENDLIST"))throw new Failure("该入口是已结束的节目");
                if(l.startsWith("#EXT-X-KEY:")&&!l.matches(".*METHOD=NONE(?:,.*)?"))
                    throw new Failure("加密线路请使用官方播放器");
                if(l.startsWith("#EXT-X-BYTERANGE")||l.startsWith("#EXT-X-MAP"))
                    throw new Failure("此分片格式请直接试播确认");
                if(l.startsWith("#EXT-X-STREAM-INF:")) {
                    Matcher m=Pattern.compile("(?:[:,])BANDWIDTH=(\\d+)").matcher(l);
                    pendingRate=m.find()?Long.parseLong(m.group(1)):Long.MAX_VALUE-1;
                } else if(l.startsWith("#EXTINF:")) {
                    duration=Double.parseDouble(l.substring(8).split(",")[0]);
                } else if(!l.isEmpty()&&!l.startsWith("#")) {
                    String resolved=new URI(d.url).resolve(l).toString();
                    if(pendingRate>=0) {
                        if(pendingRate<bestRate){best=resolved;bestRate=pendingRate;}
                        pendingRate=-1;
                    } else if(duration>0&&!Double.isInfinite(duration)) {
                        p.segments.add(new Segment(resolved,duration));duration=-1;
                    }
                }
            }
            if(best!=null){current=best;continue;}
            if(p.segments.size()<2)throw new Failure("直播分片不足，稍后再测");
            return p;
        }
        throw new Failure("直播清单嵌套过多");
    }
    Result run(String url,Map<String,String> headers) {
        this.headers=headers;deadline=now()+totalMs;
        try {
            Playlist p=playlist(url);
            Segment a=p.segments.get(p.segments.size()-2),b=p.segments.get(p.segments.size()-1);
            if(a.url.equals(b.url))throw new Failure("直播分片重复");
            long started=now();
            Download first=fetch(a.url,false),second=fetch(b.url,false);
            if(Arrays.equals(first.digest,second.digest))throw new Failure("两个分片内容重复，不能确认正在直播");
            double seconds=a.seconds+b.seconds;
            double ratio=seconds*1000/(first.millis+second.millis);
            if(ratio<1.5)return new Result(false,String.format(Locale.ROOT,
                    "下载不足：%.1f 秒节目用时 %.1f 秒（%.2f 倍实时速度），容易卡顿",
                    seconds,(first.millis+second.millis)/1000.0,ratio));
            // Observe a newly published segment; a fast but frozen playlist is not live.
            long waitUntil=started+(long)((Math.max(a.seconds,b.seconds)+2)*1000);
            while(now()<waitUntil){check(deadline);Thread.sleep(Math.min(100,waitUntil-now()));}
            Playlist fresh=playlist(p.url);
            HashSet<String> previous=new HashSet<String>();
            for(Segment s:p.segments)previous.add(s.url);
            boolean advanced=false;
            for(Segment s:fresh.segments)if(!previous.contains(s.url))advanced=true;
            if(!advanced)throw new Failure("直播清单未推进，不能确认正在直播");
            return new Result(true,String.format(Locale.ROOT,
                    "下载通过：%.2f 倍实时速度，直播清单有推进；仍需试播确认台标和音画",ratio));
        } catch(Exception e) {
            if(cancelled)return new Result(false,"检测已取消");
            if(e instanceof SocketTimeoutException)return new Result(false,"连接或下载超时，当前网络无法及时取得分片");
            if(e instanceof NoRouteToHostException)return new Result(false,"没有到此线路的网络路由；IPv6 入口需要电视和路由器支持");
            if(e instanceof ConnectException)return new Result(false,"无法连接此线路，入口或当前网络不可达");
            if(e instanceof UnknownHostException)return new Result(false,"无法解析线路域名");
            // Do not expose signed URLs or server response bodies in errors.
            if(e instanceof Failure)return new Result(false,e.getMessage());
            return new Result(false,"检测未通过 · "+e.getClass().getSimpleName());
        }
    }
}
