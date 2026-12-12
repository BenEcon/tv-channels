package app.publictv.tv.tests;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.Callable;
import org.json.*;

public final class LiveTvTest extends InstrumentationTestCase {
    private Context context;
    private Object store;
    private String bundled;
    private Activity activity;
    private boolean detached;
    protected void setUp() throws Exception {
        super.setUp(); assertEquals(19,Build.VERSION.SDK_INT);
        context=getInstrumentation().getTargetContext();
        context.getSharedPreferences("tv",0).edit().clear().putBoolean("auto_update",false).commit();
        context.getSharedPreferences("github-maintenance",0).edit().clear().commit();
        new File(context.getFilesDir(),"channels.json").delete();
        new File(context.getFilesDir(),"channels.json.bak").delete();
        store=Class.forName("app.publictv.tv.CatalogStore").getConstructor(Context.class).newInstance(context);
        InputStream input=context.getAssets().open("channels.json");ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192];int n;while((n=input.read(b))!=-1)out.write(b,0,n);input.close();bundled=out.toString("UTF-8");
    }
    protected void tearDown() throws Exception {
        if(activity!=null)main(() -> {if(detached)getInstrumentation().callActivityOnDestroy(activity);else activity.finish();return null;});
        new File(context.getFilesDir(),"channels.json").delete();
        new File(context.getFilesDir(),"channels.json.bak").delete();
        context.getSharedPreferences("tv",0).edit().clear().commit();
        context.getSharedPreferences("github-maintenance",0).edit().clear().commit();
        super.tearDown();
    }
    static Object field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    static void set(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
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
            if ((Boolean)call(timeline,"isEmpty")) return result;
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

    public void testWrongChannelAndRecovery() throws Exception {
        install(fixture(revision()+100).toString());
        activity = launch("PlayerActivity", "fixture");
        main(() -> {
            Object catalog = field(activity, "catalog");
            assertNull(catalog.getClass().getMethod("find", String.class).invoke(catalog, "removed"));
            Handler handler = (Handler)field(activity, "main");
            handler.removeCallbacksAndMessages(null);
            set(activity, "line", 0);
            String wrong = "http://10.0.2.2:18769/missing.m3u8";
            android.content.SharedPreferences prefs = context.getSharedPreferences("tv", 0);
            prefs.edit().putString("stable_line_fixture", wrong).commit();
            invokePlayer("blockLine", int.class, 0);
            AlertDialog prompt = (AlertDialog)field(activity, "dialog");
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return null;
        });
        getInstrumentation().waitForIdleSync();
        main(() -> {
            android.content.SharedPreferences prefs = context.getSharedPreferences("tv", 0);
            assertFalse(prefs.contains("stable_line_fixture"));
            assertEquals(1, field(activity, "line"));
            Method preferred = activity.getClass().getDeclaredMethod("preferredLine");
            preferred.setAccessible(true);
            assertEquals(1, preferred.invoke(activity));
            set(activity, "failed", false);
            set(activity, "switching", false);
            invokePlayer("fail", String.class, "fixture outage");
            assertEquals(true, field(activity, "failed"));
            assertEquals(1, field(activity, "line"));
            invokePlayer("blockLine", int.class, 1);
            ((AlertDialog)field(activity,"dialog")).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return null;
        });
        getInstrumentation().waitForIdleSync();
        main(() -> {
            assertEquals(true, field(activity, "failed"));
            assertEquals(View.INVISIBLE, ((View)field(activity, "surface")).getVisibility());
            activity.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
            AlertDialog lines = (AlertDialog)field(activity,"dialog");
            android.widget.ListView list = lines.getListView();
            assertTrue(list.getAdapter().getItem(1).toString().startsWith("恢复并播放"));
            list.performItemClick(null, 1, 1);
            assertEquals(false, field(activity, "failed"));
            assertEquals(View.VISIBLE, ((View)field(activity, "surface")).getVisibility());
            assertEquals(1, context.getSharedPreferences("tv",0).getStringSet("blocked_lines_fixture", null).size());
            return null;
        });
    }

    public void testHuaweiS65PlaybackControls() throws Exception {
        Method matches = Class.forName("app.publictv.tv.HuaweiS65").getDeclaredMethod("matches", String[].class);
        matches.setAccessible(true);
        assertEquals(true, matches.invoke(null, (Object)new String[]{"HD65KANA", null, "x86"}));
        assertEquals(true, matches.invoke(null, (Object)new String[]{"Android TV", "hd65kana"}));
        assertEquals(false, matches.invoke(null, (Object)new String[]{"HD65KANA2", "x86", null}));

        install(fixture(revision()+100).toString());
        activity = launch("PlayerActivity", "fixture");
        main(() -> {
            assertEquals(false, field(activity, "huaweiS65"));
            set(activity, "huaweiS65", true);
            activity.onWindowFocusChanged(true);
            int flags = activity.getWindow().getDecorView().getSystemUiVisibility();
            assertTrue((flags & View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) != 0);

            long down = SystemClock.uptimeMillis();
            int center = KeyEvent.KEYCODE_DPAD_CENTER;
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, center, 0)));
            assertNull(field(activity, "dialog"));
            assertTrue(activity.dispatchKeyEvent(new KeyEvent(down, down + 1, KeyEvent.ACTION_UP, center, 0)));
            AlertDialog channels = (AlertDialog)field(activity, "dialog");
            assertTrue(channels.isShowing());
            assertEquals("001   测试 HLS", channels.getListView().getAdapter().getItem(0));
            channels.dismiss();

            long heldUntil = down + ViewConfiguration.getLongPressTimeout();
            int enter = KeyEvent.KEYCODE_ENTER;
            activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, enter, 0));
            activity.dispatchKeyEvent(new KeyEvent(down, heldUntil, KeyEvent.ACTION_DOWN, enter, 1));
            assertSame(channels, field(activity, "dialog"));
            activity.dispatchKeyEvent(new KeyEvent(down, heldUntil, KeyEvent.ACTION_UP, enter, 0));
            AlertDialog menu = (AlertDialog)field(activity, "dialog");
            assertTrue(menu.isShowing());
            assertEquals("重新连接直播", menu.getListView().getAdapter().getItem(0));
            menu.dismiss();

            activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, center, 0));
            activity.dispatchKeyEvent(new KeyEvent(down, heldUntil, KeyEvent.ACTION_UP, center,
                    0, 0, 0, 0, KeyEvent.FLAG_CANCELED));
            assertSame(menu, field(activity, "dialog"));

            set(activity, "failed", true);
            activity.dispatchKeyEvent(new KeyEvent(down, down, KeyEvent.ACTION_DOWN, center, 0));
            activity.dispatchKeyEvent(new KeyEvent(down, down + 1, KeyEvent.ACTION_UP, center, 0));
            assertEquals(false, field(activity, "failed"));
            return null;
        });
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
    private Object invokePlayer(String name, Class<?> type, Object value)throws Exception {
        Method method=activity.getClass().getDeclaredMethod(name,type);method.setAccessible(true);
        return method.invoke(activity,value);
    }
    public void testBoundedRecoveryAndRetryRemote()throws Exception {
        install(fixture(revision()+100).toString());
        activity=launch("PlayerActivity","fixture");
        awaitVideo(90000);
        main(()->{
            context.getSharedPreferences("tv",0).edit().putString("stable_line_fixture","http://10.0.2.2:18769/live.m3u8").commit();
            assertEquals(false,invokePlayer("recover",int.class,2004));
            assertEquals(false,invokePlayer("recover",int.class,4003));
            assertEquals(true,invokePlayer("recover",int.class,2001));
            assertEquals("http://10.0.2.2:18769/live.m3u8",context.getSharedPreferences("tv",0).getString("stable_line_fixture",""));
            return null;
        });
        awaitVideo(60000);
        main(()->{
            assertEquals(false,invokePlayer("recover",int.class,1002));
            invokePlayer("fail",String.class,"test exhausted recovery");
            assertEquals(true,field(activity,"failed"));
            activity.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER));
            assertEquals(false,field(activity,"failed"));return null;
        });
        awaitVideo(60000);
        main(()->{
            assertEquals(true,invokePlayer("recover",int.class,1002));
            getInstrumentation().callActivityOnPause(activity);return null;
        });
        SystemClock.sleep(1600);
        assertNull(main(()->field(activity,"player")));
        main(()->{getInstrumentation().callActivityOnResume(activity);return null;});
        awaitVideo(60000);
        main(()->{assertEquals(true,invokePlayer("recover",int.class,2002));return null;});
    }
    public void testDetachedRecoveryBudgetAndRemote()throws Exception {
        install(fixture(revision()+100).toString());
        main(()->{
            Class<?> type=Class.forName("app.publictv.tv.PlayerActivity");
            android.content.pm.ActivityInfo info=context.getPackageManager().getActivityInfo(new android.content.ComponentName(context,type),0);
            activity=getInstrumentation().newActivity(type,context,new Binder(),(android.app.Application)context.getApplicationContext(),
                    new Intent(context,type).putExtra("channel","fixture"),info,"Playback",null,"recovery-test",null);
            detached=true;activity.setTheme(android.R.style.Theme_Holo_NoActionBar);
            getInstrumentation().callActivityOnCreate(activity,null);
            set(activity,"foreground",true);set(activity,"tlsReady",true);set(activity,"switching",false);
            String saved="http://10.0.2.2:18769/missing.m3u8";
            context.getSharedPreferences("tv",0).edit().putString("stable_line_fixture",saved).commit();
            assertEquals(false,invokePlayer("recover",int.class,2004));
            assertEquals(true,invokePlayer("recover",int.class,2001));
            assertEquals(saved,context.getSharedPreferences("tv",0).getString("stable_line_fixture",""));
            set(activity,"switching",false);
            assertEquals(false,invokePlayer("recover",int.class,1002));
            set(activity,"failed",true);
            activity.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER));
            assertEquals(false,field(activity,"failed"));assertEquals(true,field(activity,"switching"));
            set(activity,"switching",false);
            assertEquals(true,invokePlayer("recover",int.class,1002));
            set(activity, "waitingForNetwork", true);
            set(activity, "failed", true);
            ((Runnable)field(activity, "tick")).run();
            assertEquals(false, field(activity, "waitingForNetwork"));
            assertEquals(false, field(activity, "failed"));
            assertEquals(true, field(activity, "switching"));
            getInstrumentation().callActivityOnPause(activity);
            assertEquals(false,invokePlayer("recover",int.class,2002));return null;
        });
        SystemClock.sleep(1600);
        assertNull(main(()->field(activity,"player")));
        main(()->{
            getInstrumentation().callActivityOnResume(activity);set(activity,"switching",false);
            assertEquals(true,invokePlayer("recover",int.class,2002));
            getInstrumentation().callActivityOnPause(activity);return null;
        });
    }
    public void testCatalogAutomaticBackoffPreferences()throws Exception {
        android.content.SharedPreferences prefs=context.getSharedPreferences("tv",0);
        long now=System.currentTimeMillis();prefs.edit().putBoolean("auto_update",true)
                .putLong("catalog_attempt_at",now).putString("catalog_check_result","failed").commit();
        assertEquals(false,call(store,"automaticUpdateDue"));
        assertTrue(((String)call(store,"lastCheckSummary")).contains("保留本地库"));
        prefs.edit().putLong("catalog_attempt_at",now-16*60*1000L).commit();
        assertEquals(true,call(store,"automaticUpdateDue"));
        prefs.edit().putString("catalog_check_result","current").commit();
        assertEquals(false,call(store,"automaticUpdateDue"));
        store.getClass().getMethod("selectSource",String.class,String.class).invoke(store,"github","");
        assertEquals(true,call(store,"automaticUpdateDue"));
        assertFalse(prefs.contains("catalog_attempt_at"));
    }
    public void testLiveBufferThresholdsAndMemoryBudget()throws Exception{
        Class<?> type=Class.forName("app.publictv.tv.LiveLoadControl");
        Object control=type.getConstructor(long.class).newInstance(40L*1024*1024);
        Class<?> timeline=Class.forName("com.google.android.exoplayer2.Timeline");
        Class<?> period=Class.forName("com.google.android.exoplayer2.source.MediaPeriodId");
        Method start=type.getMethod("shouldStartPlayback",timeline,period,long.class,float.class,boolean.class,long.class);
        Method load=type.getMethod("shouldContinueLoading",long.class,long.class,float.class);
        assertEquals(false,start.invoke(control,null,null,2000000L,1f,false,18000000L));
        assertEquals(true,start.invoke(control,null,null,5000000L,1f,false,18000000L));
        assertEquals(false,start.invoke(control,null,null,5000000L,1f,true,18000000L));
        assertEquals(true,start.invoke(control,null,null,9000000L,1f,true,18000000L));
        assertEquals(true,load.invoke(control,0L,2000000L,1f));
        Object allocator=call(control,"getAllocator");
        java.util.ArrayList<Object> allocations=new java.util.ArrayList<Object>();
        int budget=(Integer)field(control,"byteLimit");
        while(((Number)call(allocator,"getTotalBytesAllocated")).intValue()<budget)
            allocations.add(call(allocator,"allocate"));
        assertEquals(false,load.invoke(control,0L,2000000L,1f));
        assertEquals("Full memory must be allowed to drain",true,start.invoke(control,null,null,2000000L,1f,true,18000000L));
        assertEquals("An empty buffer cannot play",false,start.invoke(control,null,null,0L,1f,true,18000000L));
        Class<?> allocation=Class.forName("com.google.android.exoplayer2.upstream.Allocation");
        Method release=allocator.getClass().getMethod("release",allocation);release.setAccessible(true);
        for(Object a:allocations)release.invoke(allocator,a);
        assertEquals(true,load.invoke(control,0L,2000000L,1f));
        android.util.Log.i("PublicTvTests","PASS live startup/rebuffer thresholds and bounded memory");
    }
    public void testRecoveryRoutingWithoutDecoder()throws Exception{
        main(() -> {
            Object a=Class.forName("app.publictv.tv.PlayerActivity").newInstance();
            Handler handler=(Handler)field(a,"main");
            try {
                Object catalog=Class.forName("app.publictv.tv.Catalog").getMethod("parse",String.class)
                        .invoke(null,fixture(revision()+100).toString());
                Object channel=catalog.getClass().getMethod("find",String.class).invoke(catalog,"fixture");
                set(a,"catalog",catalog);set(a,"channel",channel);set(a,"store",store);set(a,"foreground",true);
                set(a,"overlay",new android.widget.LinearLayout(context));
                set(a,"status",new android.widget.TextView(context));
                set(a,"hint",new android.widget.TextView(context));
                Method check = a.getClass().getDeclaredMethod("checkStability", long.class);
                check.setAccessible(true);
                ((java.util.Set<Integer>)field(a,"tried")).add(0);
                Object health=field(a,"health");
                Method observe=health.getClass().getMethod("observe",long.class,boolean.class,boolean.class);
                long now=SystemClock.elapsedRealtime();
                observe.invoke(health,now-16000,false,true);
                for(int n=0;n<3;n++){
                    observe.invoke(health,now-15000+n*5000,true,false);
                    observe.invoke(health,now-13000+n*5000,false,true);
                }
                check.invoke(a,now);
                assertEquals(1,field(a,"line"));
                assertEquals(false,field(a,"failed"));
                handler.removeCallbacksAndMessages(null);
                set(a,"switching",false);
                health.getClass().getMethod("reset").invoke(health);
                observe.invoke(health,now-31000,false,true);
                check.invoke(a,now);
                assertEquals("http://10.0.2.2:18769/live.m3u8",
                        context.getSharedPreferences("tv",0).getString("stable_line_fixture",""));
                Method preferred=a.getClass().getDeclaredMethod("preferredLine");preferred.setAccessible(true);
                assertEquals(1,preferred.invoke(a));
                // After 30 stable seconds the earlier line gets another chance.
                assertEquals(java.util.Collections.singleton(1),field(a,"tried"));
                Method fail=a.getClass().getDeclaredMethod("fail",String.class);fail.setAccessible(true);
                fail.invoke(a,"测试失败");
                assertEquals(0,field(a,"line"));
                assertEquals(false,field(a,"failed"));
                assertEquals("",context.getSharedPreferences("tv",0).getString("stable_line_fixture",""));
                handler.removeCallbacksAndMessages(null);
                ((java.util.Set<Integer>)field(a,"tried")).add(0);
                set(a,"switching",false);
                fail.invoke(a,"所有线路不可用");
                assertEquals(true,field(a,"failed"));
            } finally {
                handler.removeCallbacksAndMessages(null);
                ((java.util.concurrent.ExecutorService)field(a,"worker")).shutdownNow();
            }
            return null;
        });
        android.util.Log.i("PublicTvTests","PASS recovery routing, stable preference, renewed fallback and exhaustion");
    }
    public void testRepeatedStallsSwitchAndRememberLine()throws Exception{
        JSONObject data=fixture(revision()+100);
        data.getJSONArray("channels").getJSONObject(0).put("streams",new JSONArray()
                .put(new JSONObject().put("name","测试线路一").put("url","http://10.0.2.2:18769/live.m3u8?line=1"))
                .put(new JSONObject().put("name","测试线路二").put("url","http://10.0.2.2:18769/live.m3u8?line=2")));
        install(data.toString());activity=launch("PlayerActivity","fixture");
        assertEquals(0,awaitVideo(90000).getInt("line"));
        main(() -> {
            Object health=field(activity,"health");
            health.getClass().getMethod("reset").invoke(health);
            Method observe=health.getClass().getMethod("observe",long.class,boolean.class,boolean.class);
            long now=SystemClock.elapsedRealtime();
            observe.invoke(health,now-16000,false,true);
            for(int n=0;n<3;n++){
                observe.invoke(health,now-15000+n*5000,true,false);
                observe.invoke(health,now-13000+n*5000,false,true);
            }
            ((Runnable)field(activity,"tick")).run();
            assertEquals(1,field(activity,"line"));return null;
        });
        assertEquals(1,awaitVideo(90000).getInt("line"));
        main(() -> {
            Object health=field(activity,"health");
            health.getClass().getMethod("reset").invoke(health);
            health.getClass().getMethod("observe",long.class,boolean.class,boolean.class)
                    .invoke(health,SystemClock.elapsedRealtime()-31000,false,true);
            ((Runnable)field(activity,"tick")).run();
            assertEquals("http://10.0.2.2:18769/live.m3u8?line=2",
                    context.getSharedPreferences("tv",0).getString("stable_line_fixture",""));
            Method select=activity.getClass().getDeclaredMethod("select",int.class);select.setAccessible(true);
            select.invoke(activity,0);assertEquals(1,field(activity,"line"));return null;
        });
        android.util.Log.i("PublicTvTests","PASS injected repeat-stall fallback and stable-line preference");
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
    public void testLiveCctv1Probe() throws Exception {
        Object catalog = call(store, "load");
        Object channel = catalog.getClass().getMethod("find", String.class).invoke(catalog, "cctv1");
        assertEquals("CCTV-1 综合", field(channel, "name"));
        Object first = ((java.util.List<?>)field(channel, "streams")).get(0);
        String url = (String)field(first, "url");
        assertTrue(url.startsWith("https://"));
        Class.forName("app.publictv.tv.NetCompat").getMethod("install", Context.class).invoke(null, context);
        Class<?> type = Class.forName("app.publictv.tv.StreamProbe");
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Method probe = type.getDeclaredMethod("run", String.class, java.util.Map.class);
        probe.setAccessible(true);
        Object result = probe.invoke(constructor.newInstance(), url, field(first, "headers"));
        String message = (String)field(result, "message");
        android.util.Log.i("PublicTvTests", "CCTV-1 " + message);
        assertTrue(message, (Boolean)field(result, "sufficient"));
    }
    public void testMirrorTlsUpdate()throws Exception{
        context.getSharedPreferences("tv",0).edit().putString("catalog_url",
                "https://cdn.jsdelivr.net/gh/BenEcon/tv-channels@main/channels.json").commit();
        call(store,"update");
        assertTrue(context.getSharedPreferences("tv",0).getLong("checked_at",0)>0);
    }
    public void testGithubTlsUpdate()throws Exception{
        context.getSharedPreferences("tv",0).edit().putString("catalog_source","github").commit();
        call(store,"update");assertTrue(context.getSharedPreferences("tv",0).getLong("checked_at",0)>0);
        assertTrue(revision()>=new JSONObject(bundled).getLong("revision"));
        android.util.Log.i("PublicTvTests","PASS GitHub update bundled="+new JSONObject(bundled).getLong("revision")+" active="+revision());
        if(revision()>new JSONObject(bundled).getLong("revision"))assertTrue(new File(context.getFilesDir(),"channels.json").exists());
    }
    public void testServerCatalogTlsUpdate()throws Exception{
        context.getSharedPreferences("tv",0).edit().putString("catalog_source","server").commit();
        call(store,"update");
        assertTrue(context.getSharedPreferences("tv",0).getLong("checked_at",0)>0);
        assertEquals(new JSONObject(bundled).getLong("revision"),revision());
    }
    public void testSourceMigrationAndPersistence()throws Exception{
        android.content.SharedPreferences prefs=context.getSharedPreferences("tv",0);
        prefs.edit().putString("catalog_url","https://example.org/catalog.json").commit();
        assertEquals("custom",call(store,"source"));
        Method choose=store.getClass().getMethod("selectSource",String.class,String.class);
        choose.invoke(store,"server","");
        assertEquals("https://example.org/catalog.json",call(store,"customUrl"));
        assertEquals("server",call(store.getClass().getConstructor(Context.class).newInstance(context),"source"));
        choose.invoke(store,"github","");
        context.getSharedPreferences("github-maintenance",0).edit().putString("update_source","server").commit();
        assertEquals("github",call(store,"source"));
        assertEquals("https://example.org/catalog.json",call(store,"customUrl"));
        try{choose.invoke(store,"custom","http://example.org/catalog.json");fail("HTTP source accepted");}
        catch(InvocationTargetException expected){}
        assertEquals("github",call(store,"source"));
    }
    private void settingsPage(String page)throws Exception{
        main(()->{set(activity,"page",page);
            Method render=activity.getClass().getDeclaredMethod("render");render.setAccessible(true);render.invoke(activity);
            return null;
        });
    }
    private void captureSettings(String name)throws Exception{
        getInstrumentation().waitForIdleSync();
        main(()->{
            android.view.View root=activity.getWindow().getDecorView();
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(1280,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(720,android.view.View.MeasureSpec.EXACTLY));
            root.layout(0,0,1280,720);
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(1280,720,android.graphics.Bitmap.Config.ARGB_8888);
            root.draw(new android.graphics.Canvas(bitmap));
            try(FileOutputStream out=new FileOutputStream(new File(context.getFilesDir(),name+".png"))){
                assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
            }bitmap.recycle();return null;
        });
    }
    public void testSettingsDetachedLayoutAndSourceActions()throws Exception{
        main(()->{
            Class<?> type=Class.forName("app.publictv.tv.SettingsActivity");
            android.content.pm.ActivityInfo info=context.getPackageManager().getActivityInfo(
                new android.content.ComponentName(context,type),0);
            activity=getInstrumentation().newActivity(type,context,new Binder(),
                (android.app.Application)context.getApplicationContext(),
                new Intent(context,type),info,"Settings",null,"settings-test",null);
            detached=true;
            activity.setTheme(android.R.style.Theme_Holo_NoActionBar);
            getInstrumentation().callActivityOnCreate(activity,null);
            return null;
        });
        captureSettings("settings-software");
        main(()->{
            android.widget.LinearLayout nav=(android.widget.LinearLayout)field(activity,"navigation");
            nav.getChildAt(0).performClick();
            ((android.widget.LinearLayout)field(activity,"content")).getChildAt(0).performClick();
            assertEquals("software-source",field(activity,"page"));
            ((android.widget.LinearLayout)field(activity,"content")).getChildAt(1).performClick();
            assertEquals("github",context.getSharedPreferences("github-maintenance",0).getString("update_source",""));
            activity.onBackPressed();assertEquals("software",field(activity,"page"));
            nav.getChildAt(1).performClick();return null;
        });
        captureSettings("settings-catalog");
        settingsPage("catalog-source");captureSettings("settings-catalog-source");
        main(()->{
            android.widget.LinearLayout content=(android.widget.LinearLayout)field(activity,"content");
            assertTrue("Source actions must fit the visible pane",content.getChildAt(1).getBottom()<=
                ((android.widget.ScrollView)field(activity,"contentScroll")).getHeight());
            return null;
        });
        settingsPage("help-cctv");captureSettings("settings-help");
        settingsPage("report");
        main(()->{
            android.widget.LinearLayout content=(android.widget.LinearLayout)field(activity,"content");
            ((android.widget.EditText)content.getChildAt(0)).setText("预览测试，不发送。 https://example.org/secret");
            content.getChildAt(1).performClick();
            assertEquals("preview",field(activity,"page"));
            assertFalse(((String)field(activity,"reportBody")).contains("example.org"));
            assertEquals("",context.getSharedPreferences("github-maintenance",0).getString("pending_report",""));
            return null;
        });
        captureSettings("settings-report-preview");
    }
    public void testSettingsRemoteSourcesAndPreview()throws Exception{
        activity=launch("SettingsActivity","");
        main(()->{((android.view.View)field(activity,"navigation")).findFocus().requestFocus();return null;});
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        getInstrumentation().waitForIdleSync();
        assertEquals(Boolean.TRUE,main(()->((android.view.View)field(activity,"content")).hasFocus()));
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        getInstrumentation().waitForIdleSync();
        assertEquals("software-source",main(()->field(activity,"page")));
        main(()->{((android.widget.LinearLayout)field(activity,"content")).getChildAt(1).performClick();return null;});
        assertEquals("github",context.getSharedPreferences("github-maintenance",0).getString("update_source",""));
        captureSettings("settings-software-source");
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);getInstrumentation().waitForIdleSync();
        assertEquals("software",main(()->field(activity,"page")));
        main(()->{((android.widget.LinearLayout)field(activity,"content")).getChildAt(1).performClick();return null;});
        assertTrue(((String)main(()->((android.widget.TextView)field(activity,"status")).getText().toString())).contains("配置 GitHub 授权"));
        settingsPage("catalog-source");
        main(()->{((android.widget.LinearLayout)field(activity,"content")).getChildAt(1).requestFocus();return null;});
        captureSettings("settings-catalog-source");
        // Both source selections are independent, and opening a report preview cannot upload it.
        context.getSharedPreferences("tv",0).edit().putString("catalog_source","server").commit();
        settingsPage("catalog");captureSettings("settings-catalog");
        settingsPage("report");
        main(()->{
            ((android.widget.EditText)((android.widget.LinearLayout)field(activity,"content")).getChildAt(0))
                .setText("测试预览；不发送。 https://example.org/private Cookie=example");
            ((android.widget.LinearLayout)field(activity,"content")).getChildAt(1).performClick();return null;
        });
        assertEquals("preview",main(()->field(activity,"page")));
        String body=(String)main(()->field(activity,"reportBody"));
        assertFalse(body.contains("example.org"));assertFalse(body.contains("Cookie=example"));
        assertEquals("",context.getSharedPreferences("github-maintenance",0).getString("pending_report",""));
        captureSettings("settings-report-preview");
        settingsPage("help-cctv");captureSettings("settings-help");
        android.util.Log.i("PublicTvTests","PASS settings navigation, source independence and redacted preview without upload");
    }
    public void testSettingsPreservesExplicitAuthAndPendingDestination()throws Exception{
        android.content.SharedPreferences prefs=context.getSharedPreferences("github-maintenance",0);
        String fake="github_pat_"+new String(new char[30]).replace('\0','a');
        prefs.edit().putString("token",fake).putBoolean("github_opt_in",true)
            .putString("report_source","server").putString("pending_report",
                new JSONObject().put("source","github").put("requestId","test-id")
                    .put("body","仅测试，不发送").put("crash","").put("versionCode",6).toString()).commit();
        activity=launch("SettingsActivity","");
        assertEquals(fake,prefs.getString("token",""));
        main(()->{
            Method retry=activity.getClass().getDeclaredMethod("retryReport");retry.setAccessible(true);retry.invoke(activity);return null;
        });
        assertEquals("github",main(()->field(activity,"reportSource")));
        assertEquals("test-id",main(()->field(activity,"reportId")));
        assertEquals("server",prefs.getString("report_source",""));
        // Backward compatibility: old saved server reports did not include a destination.
        JSONObject saved=new JSONObject(prefs.getString("pending_report",""));saved.remove("source");
        prefs.edit().putString("pending_report",saved.toString()).putString("report_source","github").commit();
        main(()->{Method retry=activity.getClass().getDeclaredMethod("retryReport");retry.setAccessible(true);retry.invoke(activity);return null;});
        assertEquals("server",main(()->field(activity,"reportSource")));
    }
    public void testLastChannelOpensOnlyOnFreshLaunch() throws Exception {
        String last = new JSONObject(bundled).getJSONArray("channels").getJSONObject(1).getString("id");
        android.content.SharedPreferences prefs = context.getSharedPreferences("tv", 0);
        android.app.Instrumentation instrumentation = getInstrumentation();
        main(() -> {
            Class<?> type = Class.forName(context.getPackageName() + ".MainActivity");
            android.content.pm.ActivityInfo info = context.getPackageManager()
                    .getActivityInfo(new android.content.ComponentName(context, type), 0);
            for (String previous : new String[]{"", "retired-channel", last}) {
                prefs.edit().putString("last_channel", previous).apply();
                assertLaunchChannel(instrumentation, type, info, null, last.equals(previous) ? last : null);
            }
            assertLaunchChannel(instrumentation, type, info, new Bundle(), null);
            return null;
        });
    }

    private void assertLaunchChannel(android.app.Instrumentation instrumentation, Class<?> type,
            android.content.pm.ActivityInfo info, Bundle state, String expected) throws Exception {
        final java.util.List<Intent> launches = new java.util.ArrayList<Intent>();
        Activity parent = new Activity() {
            @Override public void startActivityFromChild(Activity child, Intent intent, int requestCode, Bundle options) {
                launches.add(intent);
            }
        };
        Activity home = instrumentation.newActivity(type, context, new Binder(),
                (android.app.Application) context.getApplicationContext(), new Intent(Intent.ACTION_MAIN).setClass(context, type),
                info, "Home", parent, "test", null);
        home.setTheme(android.R.style.Theme_Holo_NoActionBar);
        instrumentation.callActivityOnCreate(home, state);
        try {
            instrumentation.callActivityOnResume(home);
            int expectedLaunches = expected == null ? 0 : 1;
            assertEquals(expectedLaunches, launches.size());
            if (expected != null) {
                assertEquals(context.getPackageName() + ".PlayerActivity", launches.get(0).getComponent().getClassName());
                assertEquals(expected, launches.get(0).getStringExtra("channel"));
            }
            instrumentation.callActivityOnPause(home);
            instrumentation.callActivityOnResume(home);
            assertEquals("Returning to home must not reopen the player", expectedLaunches, launches.size());
            instrumentation.callActivityOnPause(home);
        } finally {
            instrumentation.callActivityOnDestroy(home);
        }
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
