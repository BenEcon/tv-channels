package app.publictv.tv.tests;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.Callable;
import org.json.*;

public final class LiveTvTest extends InstrumentationTestCase {
    private Context context;
    private Object store;
    private String bundled;
    private Activity activity;
    protected void setUp() throws Exception {
        super.setUp(); assertEquals(19,Build.VERSION.SDK_INT);
        context=getInstrumentation().getTargetContext();
        context.getSharedPreferences("tv",0).edit().clear().putBoolean("auto_update",false).commit();
        new File(context.getFilesDir(),"channels.json").delete();
        new File(context.getFilesDir(),"channels.json.bak").delete();
        store=Class.forName("app.publictv.tv.CatalogStore").getConstructor(Context.class).newInstance(context);
        InputStream input=context.getAssets().open("channels.json");ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192];int n;while((n=input.read(b))!=-1)out.write(b,0,n);input.close();bundled=out.toString("UTF-8");
    }
    protected void tearDown() throws Exception {
        if(activity!=null)main(() -> {activity.finish();return null;});
        new File(context.getFilesDir(),"channels.json").delete();
        new File(context.getFilesDir(),"channels.json.bak").delete();
        context.getSharedPreferences("tv",0).edit().clear().commit();
        super.tearDown();
    }
    static Object field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static Object call(Object o,String name)throws Exception{Method m=o.getClass().getMethod(name);m.setAccessible(true);return m.invoke(o);}
    private Object main(final Callable<Object> action)throws Exception{
        final Object[] result=new Object[1];final Exception[] error=new Exception[1];
        getInstrumentation().runOnMainSync(() -> {try{result[0]=action.call();}catch(Exception e){error[0]=e;}});
        if(error[0]!=null)throw error[0];return result[0];
    }
    private boolean install(String data)throws Exception{return (Boolean)store.getClass().getMethod("install",String.class).invoke(store,data);}
    private long revision()throws Exception{return (Long)field(call(store,"load"),"revision");}
    private JSONObject fixture(long revision)throws Exception{
        JSONObject c=new JSONObject(new JSONObject(bundled).getJSONArray("channels").getJSONObject(0).toString());
        c.put("id","fixture").put("number",1).put("name","测试 HLS");
        c.put("streams",new JSONArray()
                .put(new JSONObject().put("name","失效线路").put("url","http://10.0.2.2:18769/missing.m3u8"))
                .put(new JSONObject().put("name","测试直播").put("url","http://10.0.2.2:18769/live.m3u8")));
        return new JSONObject(bundled).put("revision",revision).put("channels",new JSONArray().put(c));
    }
    private Activity launch(String name,String channel){
        Intent i=new Intent().setClassName(context.getPackageName(),context.getPackageName()+"."+name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("channel",channel);
        return getInstrumentation().startActivitySync(i);
    }
    private JSONObject playback()throws Exception{
        return (JSONObject)main(() -> {
            JSONObject result=new JSONObject().put("failed",field(activity,"failed")).put("line",field(activity,"line"))
                    .put("status",((android.widget.TextView)field(activity,"status")).getText());
            Object player=field(activity,"player");if(player==null)return result;
            result.put("state",call(player,"getPlaybackState")).put("position",call(player,"getCurrentPosition"));
            Object timeline=call(player,"getCurrentTimeline");
            Class<?> windowClass=Class.forName("com.google.android.exoplayer2.Timeline$Window");
            Object window=windowClass.newInstance();
            Method getWindow=timeline.getClass().getMethod("getWindow",int.class,windowClass);getWindow.setAccessible(true);
            getWindow.invoke(timeline,((Number)call(player,"getCurrentMediaItemIndex")).intValue(),window);
            long windowStart=((Number)windowClass.getField("windowStartTimeMs").get(window)).longValue();
            result.put("absolutePosition",windowStart+result.getLong("position"));
            Object counters=call(player,"getVideoDecoderCounters");
            if(counters!=null)call(counters,"ensureUpdated");
            result.put("frames",counters==null?0:field(counters,"renderedOutputBufferCount"));return result;
        });
    }
    private JSONObject awaitVideo(long timeout)throws Exception{
        long end=SystemClock.elapsedRealtime()+timeout;JSONObject last=null;
        while(SystemClock.elapsedRealtime()<end){
            last=playback();if(last.optInt("state")==3 && last.optInt("frames")>8 && last.optLong("position")>500)return last;
            if(last.optBoolean("failed"))fail(last.toString());
            SystemClock.sleep(500);
        }fail("No decoded video: "+last);return null;
    }
    public void testCatalogAtomicUpdateAndRecovery()throws Exception{
        long original=revision();JSONObject valid=fixture(original+1);
        assertTrue(install(valid.toString()));assertEquals(original+1,revision());assertFalse(install(valid.toString()));
        String[] bad={"{broken",new JSONObject(bundled).put("revision",original+2).put("channels",new JSONArray()).toString(),
                new JSONObject(valid.toString()).put("schema_version",2).put("revision",original+2).toString(),
                new JSONObject(valid.toString()).put("min_app_version",999).put("revision",original+2).toString(),
                new JSONObject(valid.toString()).put("revision",original).toString()};
        for(String json:bad){try{install(json);fail("Invalid catalog accepted");}catch(InvocationTargetException expected){}assertEquals(original+1,revision());}
        try(FileOutputStream out=new FileOutputStream(new File(context.getFilesDir(),"channels.json"))){out.write("{broken".getBytes("UTF-8"));}
        assertEquals("corrupt cache falls back to APK",original,revision());
    }
    public void testHlsFallbackLifecycleAndRemote()throws Exception{
        install(fixture(revision()+100).toString());
        activity=launch("PlayerActivity","fixture");
        JSONObject first=awaitVideo(90000);assertEquals(1,first.getInt("line"));
        long end=SystemClock.elapsedRealtime()+30000;
        JSONObject continued=first;
        while(SystemClock.elapsedRealtime()<end) {
            SystemClock.sleep(1000);continued=playback();
            if(continued.optInt("frames")>=first.getInt("frames")+5 && continued.optLong("absolutePosition")>first.getLong("absolutePosition")+1000)break;
        }
        assertTrue("decoded frames must continue: "+first+" -> "+continued,continued.optInt("frames")>=first.getInt("frames")+5);
        assertTrue("absolute live clock must advance: "+continued,continued.optLong("absolutePosition")>first.getLong("absolutePosition")+1000);
        android.util.Log.i("PublicTvTests","Continuous frames "+first+" -> "+continued);
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_MENU);getInstrumentation().waitForIdleSync();
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        main(() -> {getInstrumentation().callActivityOnPause(activity);return null;});
        assertNull(main(() -> field(activity,"player")));
        main(() -> {getInstrumentation().callActivityOnResume(activity);return null;});
        JSONObject second=awaitVideo(60000);assertTrue(second.getInt("frames")>8);
        android.util.Log.i("PublicTvTests","PASS fallback and lifecycle "+second);
    }
    public void testLiveCgtnDecodes()throws Exception{
        activity=launch("PlayerActivity","cgtn");
        JSONObject result=awaitVideo(90000);
        android.util.Log.i("PublicTvTests","PASS CGTN public stream "+result);
    }
    public void testLiveLocalChannelDecodes()throws Exception{
        activity=launch("PlayerActivity","dongguan");
        JSONObject result=awaitVideo(90000);
        android.util.Log.i("PublicTvTests","PASS Dongguan public stream "+result);
    }
    public void testLiveCctvDecodes()throws Exception{
        activity=launch("PlayerActivity","cctv4-europe");
        JSONObject result=awaitVideo(90000);
        android.util.Log.i("PublicTvTests","PASS CCTV4 public stream "+result);
    }
    public void testMirrorTlsUpdate()throws Exception{
        context.getSharedPreferences("tv",0).edit().putString("catalog_url",
                "https://cdn.jsdelivr.net/gh/BenEcon/tv-channels@main/channels.json").commit();
        call(store,"update");
        assertTrue(context.getSharedPreferences("tv",0).getLong("checked_at",0)>0);
    }
    public void testGithubTlsUpdate()throws Exception{
        call(store,"update");assertTrue(context.getSharedPreferences("tv",0).getLong("checked_at",0)>0);
        assertTrue(revision()>=new JSONObject(bundled).getLong("revision"));
        android.util.Log.i("PublicTvTests","PASS GitHub update bundled="+new JSONObject(bundled).getLong("revision")+" active="+revision());
        if(revision()>new JSONObject(bundled).getLong("revision"))assertTrue(new File(context.getFilesDir(),"channels.json").exists());
    }
    public void testFavoritePersistsAndNavigation()throws Exception{
        store.getClass().getMethod("toggleFavorite",String.class).invoke(store,"cgtn");
        Object reopened=store.getClass().getConstructor(Context.class).newInstance(context);
        assertEquals(Boolean.TRUE,reopened.getClass().getMethod("favorite",String.class).invoke(reopened,"cgtn"));
        activity=launch("MainActivity","");
        main(() -> {
            android.widget.GridView grid=(android.widget.GridView)field(activity,"grid");
            grid.requestFocus();return null;
        });
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue((Integer)main(() -> ((android.widget.GridView)field(activity,"grid")).getSelectedItemPosition())>0);
    }
    public void testOfficialEntryValidationAndOldCatalog()throws Exception{
        Class<?> type=Class.forName("app.publictv.tv.Catalog");
        Method parse=type.getMethod("parse",String.class);
        JSONObject data=new JSONObject(bundled);
        data.remove("web_channels");
        Object old=parse.invoke(null,data.toString());
        assertEquals(0,((java.util.List<?>)field(old,"webChannels")).size());
        JSONObject entry=new JSONObject().put("id","web-cctv1").put("name","CCTV-1 综合")
                .put("url","https://tv.cctv.com/live/cctv1/").put("aliases","中央一台");
        data.put("web_channels",new JSONArray().put(entry));
        assertEquals(1,((java.util.List<?>)field(parse.invoke(null,data.toString()),"webChannels")).size());
        for(String url:new String[]{"http://tv.cctv.com/live/cctv1/",
                "https://tv.cctv.com.evil.example/live/cctv1/",
                "https://tv.cctv.com/live/cctv1/?redirect=x"}) {
            entry.put("url",url);
            try{parse.invoke(null,data.toString());fail("Invalid official URL accepted");}
            catch(InvocationTargetException expected){}
        }
    }
    public void testSearchAliasesAndReturnToCategory()throws Exception{
        activity=launch("MainActivity","");
        main(() -> {
            Field q=activity.getClass().getDeclaredField("query");q.setAccessible(true);q.set(activity,"中央");
            Method refresh=activity.getClass().getDeclaredMethod("refresh");refresh.setAccessible(true);refresh.invoke(activity);
            java.util.List<?> found=(java.util.List<?>)field(activity,"visible");
            assertTrue("Chinese CCTV aliases should match",found.size()>0);
            android.widget.GridView grid=(android.widget.GridView)field(activity,"grid");
            grid.requestFocus();grid.setSelection(0);return null;
        });
        getInstrumentation().waitForIdleSync();
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT);
        getInstrumentation().waitForIdleSync();
        assertEquals(Boolean.TRUE,main(() -> ((android.view.View)field(activity,"navigation")).hasFocus()));
    }
    public void testHomeLayoutSnapshot()throws Exception{
        activity=launch("MainActivity","");
        main(() -> {
            android.widget.GridView grid=(android.widget.GridView)field(activity,"grid");
            grid.requestFocus();grid.setSelection(0);return null;
        });
        getInstrumentation().waitForIdleSync();
        main(() -> {
            android.view.View root=activity.getWindow().getDecorView();
            assertTrue(root.getWidth()>0 && root.getHeight()>0);
            android.widget.GridView grid=(android.widget.GridView)field(activity,"grid");
            assertTrue("Channel cards must fit in the visible grid",grid.getHeight()>=112);
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(
                    root.getWidth(),root.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
            root.draw(new android.graphics.Canvas(bitmap));
            try(FileOutputStream out=new FileOutputStream(new File(context.getFilesDir(),"home-layout.png"))) {
                assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
            }
            bitmap.recycle();return null;
        });
    }
}
