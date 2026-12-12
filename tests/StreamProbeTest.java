package app.publictv.tv;

import com.sun.net.httpserver.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Full bodies, time budgets, stale media and cancellation against a real local HTTP server. */
public final class StreamProbeTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static String list(String first,String second) {
        return "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:0.1,\n"+first+"\n#EXTINF:0.1,\n"+second+"\n";
    }
    static void reply(HttpExchange e,int code,byte[] body) throws IOException {
        e.sendResponseHeaders(code,body.length);
        try(OutputStream out=e.getResponseBody()){out.write(body);}
    }
    static byte[] ts(int n) {
        byte[] b=new byte[188*50];Arrays.fill(b,(byte)n);
        for(int i=0;i<b.length;i+=188)b[i]=0x47;
        return b;
    }
    static StreamProbe.Result run(String base,String path) {
        return new StreamProbe(1500,5000).run(base+path,Collections.<String,String>emptyMap());
    }
    public static void main(String[] args) throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ExecutorService pool=Executors.newCachedThreadPool();server.setExecutor(pool);
        AtomicInteger requests=new AtomicInteger();
        CountDownLatch stalled=new CountDownLatch(1);
        server.createContext("/",e->{
            String path=e.getRequestURI().getPath();
            try {
                if(path.equals("/good")) {
                    int n=requests.getAndIncrement()*2;
                    reply(e,200,list("seg"+n,"seg"+(n+1)).getBytes("UTF-8"));
                } else if(path.startsWith("/seg"))reply(e,200,ts(Integer.parseInt(path.substring(4))+1));
                else if(path.equals("/fixed"))reply(e,200,list("seg1","seg2").getBytes("UTF-8"));
                else if(path.equals("/same"))reply(e,200,list("seg1","duplicate").getBytes("UTF-8"));
                else if(path.equals("/duplicate"))reply(e,200,ts(2));
                else if(path.equals("/ended"))reply(e,200,(list("seg1","seg2")+"#EXT-X-ENDLIST\n").getBytes("UTF-8"));
                else if(path.equals("/protected"))reply(e,200,(list("seg1","seg2")+"#EXT-X-KEY:METHOD=AES-128,URI=\"secret\"\n").getBytes("UTF-8"));
                else if(path.equals("/html"))reply(e,200,"<html>error</html>".getBytes("UTF-8"));
                else if(path.equals("/badmedia"))reply(e,200,list("html","html2").getBytes("UTF-8"));
                else if(path.equals("/forbidden"))reply(e,403,"private server text".getBytes("UTF-8"));
                else if(path.equals("/short")) {
                    e.sendResponseHeaders(200,99999);e.getResponseBody().write(ts(1));e.close();
                } else if(path.equals("/truncated"))reply(e,200,list("short","seg2").getBytes("UTF-8"));
                else if(path.equals("/redirect")){e.getResponseHeaders().add("Location","file:///private");reply(e,302,new byte[]{1});}
                else if(path.equals("/slowlist"))reply(e,200,list("slow","seg2").getBytes("UTF-8"));
                else if(path.equals("/slow")) {
                    Thread.sleep(2500);reply(e,200,ts(1));
                } else if(path.equals("/cancellist"))reply(e,200,list("cancel","seg2").getBytes("UTF-8"));
                else if(path.equals("/cancel")) {
                    stalled.countDown();Thread.sleep(2500);reply(e,200,ts(1));
                } else if(path.equals("/insufficient"))reply(e,200,list("delayed1","delayed2").getBytes("UTF-8"));
                else if(path.startsWith("/delayed")) {
                    Thread.sleep(180);reply(e,200,ts(Integer.parseInt(path.substring(8))+1));
                } else if(path.equals("/master"))reply(e,200,("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=8000000\nforbidden\n"
                        +"#EXT-X-STREAM-INF:BANDWIDTH=1000000\ngood\n").getBytes("UTF-8"));
                else reply(e,404,new byte[]{1});
            } catch(Exception ignored){e.close();}
        });
        server.start();
        String base="http://127.0.0.1:"+server.getAddress().getPort();
        try {
            check(run(base,"/good").sufficient,"Complete fast progressing TS must pass");
            check(run(base,"/master").sufficient,"Choose lowest variant and resolve relative URLs");
            StreamProbe.Result fixed=run(base,"/fixed");
            check(!fixed.sufficient&&fixed.message.contains("未推进"),"Frozen playlist must fail");
            check(run(base,"/same").message.contains("内容重复"),"Repeated payload must fail");
            StreamProbe.Result insufficient=run(base,"/insufficient");
            check(!insufficient.sufficient&&insufficient.message.contains("下载不足"),"Slow complete media must fail");
            for(String path:new String[]{"/ended","/protected","/html","/badmedia","/truncated","/redirect","/slowlist"})
                check(!run(base,path).sufficient,path+" must fail");
            StreamProbe.Result forbidden=run(base,"/forbidden");
            check(!forbidden.sufficient&&forbidden.message.contains("403")&&!forbidden.message.contains("private"),
                    "Denied access must be explicit and response body must not leak");
            StreamProbe probe=new StreamProbe(1500,5000);
            Future<StreamProbe.Result> job=pool.submit(()->probe.run(base+"/cancellist",Collections.<String,String>emptyMap()));
            check(stalled.await(1,TimeUnit.SECONDS),"Cancellation must interrupt an active request");probe.cancel();
            check(!job.get(3,TimeUnit.SECONDS).sufficient,"Cancelled probe cannot succeed");
            check(RegionalSource.url("cctv1")!=null&&RegionalSource.url("cctv5")!=null&&RegionalSource.url("cctv9")==null,
                    "Regional candidates must be limited to listed channels");
            System.out.println("StreamProbe: progressing/low-variant, frozen/repeated/ended, denied/protected, HTML/truncated, redirects/timeout/cancel PASS");
        } finally {server.stop(0);pool.shutdownNow();}
    }
}
