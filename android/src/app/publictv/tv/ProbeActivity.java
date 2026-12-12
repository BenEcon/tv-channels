package app.publictv.tv;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Runs on the television's own connection, not the developer's network. */
public final class ProbeActivity extends Activity {
    private final Handler main=new Handler();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<Button> actions=new ArrayList<Button>();
    private StreamProbe running;
    private boolean busy,destroyed;
    private TextView status;
    private LinearLayout content;
    private Catalog.Channel channel;
    public static void open(Activity activity,String id) {
        activity.startActivity(new Intent(activity,ProbeActivity.class).putExtra("channel",id));
    }
    private int dp(int n){return TvUi.dp(this,n);}
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);getWindow().setFlags(1024,1024);
        LinearLayout root=TvUi.vertical(this);root.setPadding(dp(28),dp(18),dp(28),dp(18));
        root.setBackgroundColor(TvUi.BACKGROUND);setContentView(root);
        try {channel=new CatalogStore(this).load().find(getIntent().getStringExtra("channel"));}
        catch(Exception e){finish();return;}
        if (channel == null) {
            Toast.makeText(this,"此频道已移除，请重新选台",Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        root.addView(TvUi.text(this,channel.name+" / 本机线路检测",25,TvUi.TEXT));
        TextView intro=TvUi.text(this,"逐条测试完整分片与直播推进；通过后仍需确认音画。检测结果只在本机显示。",14,TvUi.MUTED);
        intro.setPadding(0,dp(8),0,dp(8));root.addView(intro);
        status=TvUi.text(this,"请选择线路检测。每条最多约 40 秒，返回可取消。",15,TvUi.ACCENT);
        root.addView(status);
        ScrollView scroll=new ScrollView(this);content=TvUi.vertical(this);scroll.addView(content);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        for(Catalog.Stream s:channel.streams)add(s.name,s.url,s.headers,false);
        String regional=RegionalSource.url(channel.id);
        if(regional!=null)add(RegionalSource.NAME,regional,Collections.<String,String>emptyMap(),true);
        Button back=TvUi.button(this,"返回播放");back.setOnClickListener(v->finish());
        root.addView(back,new LinearLayout.LayoutParams(-1,dp(46)));
        if(!actions.isEmpty())actions.get(0).requestFocus();
    }
    private void add(String name,String url,Map<String,String> headers,boolean regional) {
        TextView detail=TvUi.text(this,regional
                ?"公开清单中的候选；需要北京移动 IPv6。开发机收到 403，尚未验证；不会自动加入默认线路。"
                :"检测此线路在您家宽带上的实际下载能力",14,TvUi.MUTED);
        detail.setPadding(0,dp(10),0,dp(6));content.addView(detail);
        Button test=TvUi.button(this,"检测 · "+name);actions.add(test);
        content.addView(test,new LinearLayout.LayoutParams(-1,dp(48)));
        Button play=TvUi.button(this,"试播 · "+name);actions.add(play);
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(48));pp.topMargin=dp(6);pp.bottomMargin=dp(12);
        content.addView(play,pp);
        play.setOnClickListener(v->{
            startActivity(new Intent(this,PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("channel",channel.id).putExtra("trial_url",url));finish();
        });
        test.setOnClickListener(v->{
            if(busy)return;busy=true;
            for(Button b:actions)b.setEnabled(false);
            status.setText("正在检测："+name+"；返回可取消");
            StreamProbe probe=new StreamProbe();running=probe;
            worker.execute(()->{
                StreamProbe.Result result;
                try{NetCompat.install(this);result=probe.run(url,headers);}
                catch(Exception e){result=new StreamProbe.Result(false,"安全网络初始化失败");}
                final StreamProbe.Result done=result;
                main.post(()->{
                    if(destroyed||running!=probe)return;
                    busy=false;running=null;
                    for(Button b:actions)b.setEnabled(true);
                    detail.setText(done.message);status.setText(done.sufficient
                            ?"下载检测通过，可试播并确认音画。":"这条线路未通过检测；可检测其他线路或返回。");
                    (done.sufficient?play:test).requestFocus();
                });
            });
        });
    }
    @Override protected void onPause() {
        if(running!=null){running.cancel();running=null;busy=false;
            for(Button b:actions)b.setEnabled(true);status.setText("检测已停止，可重新选择。");}
        super.onPause();
    }
    @Override protected void onDestroy() {
        destroyed=true;if(running!=null)running.cancel();worker.shutdownNow();
        main.removeCallbacksAndMessages(null);super.onDestroy();
    }
}
