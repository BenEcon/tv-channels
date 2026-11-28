package app.publictv.tv;

import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.android.exoplayer2.*;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.mediacodec.*;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.trackselection.*;
import com.google.android.exoplayer2.upstream.*;
import com.google.android.exoplayer2.video.VideoSize;
import java.util.*;
import java.util.concurrent.*;

/** One Surface and player per foreground session; live zapping never seeks into old content. */
public final class PlayerActivity extends Activity {
    private final Handler main = new Handler();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private CatalogStore store;
    private Catalog catalog;
    private Catalog.Channel channel;
    private ExoPlayer player;
    private DefaultTrackSelector selector;
    private FrameLayout root;
    private SurfaceView surface;
    private LinearLayout overlay;
    private TextView title, status, hint;
    private int index, line, generation;
    private boolean foreground, tlsReady, failed, switching, destroyed;
    private long bufferingSince;
    private final Set<Integer> tried = new HashSet<Integer>();
    private String digits = "";
    private float aspect = 16f/9f;
    private AlertDialog dialog;
    private final Runnable hide = () -> { if (player!=null && player.isPlaying() && !failed) overlay.setVisibility(View.GONE); };
    private final Runnable start = () -> { if (foreground && tlsReady) startLine(); };
    private final Runnable numberCommit = () -> {
        String requested=digits; digits="";
        if(requested.isEmpty())return;
        int number=Integer.parseInt(requested);
        for (int i=0;i<catalog.channels.size();i++) if (catalog.channels.get(i).number==number) { select(i); return; }
        show("没有编号 "+requested+" 的频道"); main.postDelayed(hide,3000);
    };
    private final Runnable tick = new Runnable() {
        public void run() {
            if (!foreground) return;
            if (player!=null && !switching && !failed && player.getPlayWhenReady() && player.getPlaybackState()==Player.STATE_BUFFERING) {
                if (bufferingSince==0) bufferingSince=SystemClock.elapsedRealtime();
                if (SystemClock.elapsedRealtime()-bufferingSince>22000) fail("缓冲超时");
            } else bufferingSince=0;
            main.postDelayed(this,1000);
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(1024,1024); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        store=new CatalogStore(this);
        root=new FrameLayout(this); root.setBackgroundColor(0xFF000000); root.setFocusableInTouchMode(true);
        surface=new SurfaceView(this); root.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        overlay=TvUi.vertical(this); overlay.setBackgroundColor(0xE6102033); overlay.setPadding(dp(28),dp(18),dp(28),dp(18));
        title=TvUi.text(this,"正在打开频道…",26,TvUi.TEXT); title.setTypeface(null,1); overlay.addView(title);
        status=TvUi.text(this,"",16,TvUi.ACCENT); status.setMinHeight(dp(36)); status.setMaxLines(3);
        overlay.addView(status,new LinearLayout.LayoutParams(-1,-2));
        hint=TvUi.text(this,"↑↓ 换台    确定 频道列表    ←→ 切换线路    菜单 收藏/画质    返回 频道首页",12,TvUi.MUTED);
        overlay.addView(hint); root.addView(overlay,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> resize());
        root.setOnClickListener(v -> showChannels());
        setContentView(root); root.requestFocus();
        try {
            catalog=store.load();
            String id=state==null?getIntent().getStringExtra("channel"):state.getString("channel");
            channel=catalog.find(id==null?"":id); index=catalog.channels.indexOf(channel); updateTitle();
        } catch(Exception e) { failed=true; show("无法读取频道库："+e.getMessage()); return; }
        worker.execute(() -> {
            try {
                NetCompat.install(this);
                main.post(() -> { if(destroyed)return; tlsReady=true; if(foreground) scheduleStart(); });
            } catch(Exception e) { main.post(() -> { if(destroyed)return; failed=true; show("安全网络初始化失败："+e.getClass().getSimpleName()); }); }
        });
    }
    private int dp(int n) { return TvUi.dp(this,n); }
    @Override protected void onResume() {
        super.onResume(); foreground=true; main.post(tick);
        tried.clear();
        if (channel!=null && tlsReady) scheduleStart();
    }
    @Override protected void onPause() {
        foreground=false; generation++; switching=true;
        main.removeCallbacks(start); main.removeCallbacks(tick); main.removeCallbacks(hide);
        main.removeCallbacks(numberCommit); digits="";
        if (dialog!=null) { dialog.dismiss(); dialog=null; }
        release(); super.onPause();
    }
    @Override protected void onDestroy() { destroyed=true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); release(); super.onDestroy(); }
    private void release() { if(player!=null){player.clearVideoSurfaceView(surface); player.release(); player=null;} }
    private void select(int next) {
        if (catalog==null) return;
        index=(next+catalog.channels.size())%catalog.channels.size(); channel=catalog.channels.get(index);
        line=0; tried.clear(); failed=false; digits=""; main.removeCallbacks(numberCommit);
        store.prefs().edit().putString("last_channel",channel.id).apply();
        updateTitle(); scheduleStart();
    }
    private void updateTitle() {
        title.setText(String.format(Locale.ROOT,"%03d   %s%s",channel.number,channel.name,store.favorite(channel.id)?"   ★":""));
    }
    private void scheduleStart() {
        generation++; switching=true; bufferingSince=0; failed=false;
        main.removeCallbacks(start); main.removeCallbacks(hide);
        if(player!=null) player.stop();
        show("正在连接 · "+channel.streams.get(line).name);
        main.postDelayed(start,250);
    }
    private void createPlayer() {
        selector=new DefaultTrackSelector(this,new AdaptiveTrackSelection.Factory(15000,10000,15000,.65f));
        quality();
        DefaultRenderersFactory renderers=new DefaultRenderersFactory(this).setEnableDecoderFallback(true)
                .setMediaCodecSelector((mime,secure,tunnel) -> {
                    List<MediaCodecInfo> good=new ArrayList<MediaCodecInfo>();
                    for (MediaCodecInfo info:MediaCodecSelector.DEFAULT.getDecoderInfos(mime,secure,tunnel))
                        if (!(Build.VERSION.SDK_INT==19 && info.name.startsWith("OMX.ffmpeg."))) good.add(info);
                    return good;
                });
        DefaultLoadControl buffer=new DefaultLoadControl.Builder().setBufferDurationsMs(15000,45000,2000,5000)
                .setTargetBufferBytes((int)Math.max(4*1024*1024,Math.min(16*1024*1024,Runtime.getRuntime().maxMemory()/8)))
                .setPrioritizeTimeOverSizeThresholds(false).build();
        player=new ExoPlayer.Builder(this,renderers).setTrackSelector(selector).setLoadControl(buffer).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            public void onPlaybackStateChanged(int state) {
                if (switching || !foreground || failed) return;
                if (state==Player.STATE_READY) {
                    bufferingSince=0; show(channel.streams.get(line).name+" · 直播中");
                    store.prefs().edit().putString("last_channel",channel.id).apply();
                    main.postDelayed(hide,4000);
                } else if (state==Player.STATE_BUFFERING) {
                    show(channel.streams.get(line).name+" · 正在缓冲…");
                } else if (state==Player.STATE_ENDED) fail("直播已结束");
            }
            public void onPlayerError(PlaybackException error) {
                if (!switching && foreground) {
                    String reason=error.errorCode>=4000 && error.errorCode<5000
                            ? "电视解码器无法播放此格式，请换频道或线路"
                            : "播放失败 · "+error.getErrorCodeName();
                    fail(reason);
                }
            }
            public void onVideoSizeChanged(VideoSize size) {
                if (size.height>0 && size.width>0) { aspect=size.width*size.pixelWidthHeightRatio/size.height; resize(); }
            }
        });
    }
    private void quality() {
        int mode=store.prefs().getInt("quality",0);
        selector.setParameters(selector.buildUponParameters().setMaxVideoSize(mode==1?854:mode==2?1920:1280,mode==1?480:mode==2?1080:720)
                .setPreferredVideoMimeTypes("video/avc").setExceedVideoConstraintsIfNecessary(true));
    }
    private void startLine() {
        if (!foreground || channel==null) return;
        switching=true; tried.add(line); failed=false; bufferingSince=0;
        try {
            if(player==null) createPlayer();
            Catalog.Stream stream=channel.streams.get(line);
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(10000).setReadTimeoutMs(12000)
                    .setAllowCrossProtocolRedirects(true).setUserAgent("Mozilla/5.0 (compatible; PublicTV/1.1)")
                    .setDefaultRequestProperties(stream.headers);
            HlsMediaSource source=new HlsMediaSource.Factory(http).createMediaSource(new MediaItem.Builder()
                    .setUri(stream.url).setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(10000).build()).build());
            player.setMediaSource(source); player.prepare(); player.setPlayWhenReady(true);
            switching=false; show(stream.name+" · 正在缓冲…");
        } catch(Exception e) { switching=false; fail("无法播放 · "+e.getClass().getSimpleName()); }
    }
    private void fail(String reason) {
        if (failed || switching || !foreground) return;
        switching=true; bufferingSince=0;
        if(player!=null) player.stop();
        for(int offset=1;offset<channel.streams.size();offset++) {
            int next=(line+offset)%channel.streams.size();
            if(!tried.contains(next)) { line=next; show(reason+"，尝试备用线路…"); main.removeCallbacks(start); main.postDelayed(start,700); return; }
        }
        failed=true; switching=false; main.removeCallbacks(hide);
        show(reason+"\n本台线路暂不可用；上下换台，菜单键可重试或查看来源。");
    }
    private void resize() {
        int w=root.getWidth(), h=root.getHeight(); if(w<=0||h<=0)return;
        int sw=w,sh=Math.round(w/aspect); if(sh>h){sh=h;sw=Math.round(h*aspect);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}
    }
    private void show(String message) { overlay.setVisibility(View.VISIBLE); status.setText(message); main.removeCallbacks(hide); }
    private void showChannels() {
        if (catalog==null) return;
        String[] names=new String[catalog.channels.size()];
        for(int i=0;i<names.length;i++){Catalog.Channel c=catalog.channels.get(i);names[i]=String.format(Locale.ROOT,"%03d   %s",c.number,c.name);}
        dialog=new AlertDialog.Builder(this).setTitle("选择频道").setSingleChoiceItems(names,index,(d,which) -> {d.dismiss();select(which);})
                .setNegativeButton("关闭",null).create(); dialog.show();
    }
    private void menu() {
        if(channel==null)return;
        String[] items={"重新连接直播","选择线路",store.favorite(channel.id)?"取消收藏":"收藏频道","画质偏好","频道信息"};
        dialog=new AlertDialog.Builder(this).setTitle(channel.name).setItems(items,(d,which) -> {
            if(which==0){tried.clear();scheduleStart();}
            if(which==1) {
                String[] lines=new String[channel.streams.size()];for(int i=0;i<lines.length;i++)lines[i]=channel.streams.get(i).name;
                dialog=new AlertDialog.Builder(this).setTitle("选择线路").setSingleChoiceItems(lines,line,(dd,n) -> {dd.dismiss();line=n;tried.clear();scheduleStart();}).setNegativeButton("取消",null).show();
            }
            if(which==2){store.toggleFavorite(channel.id);updateTitle();show(store.favorite(channel.id)?"已收藏":"已取消收藏");main.postDelayed(hide,3000);}
            if(which==3) {
                dialog=new AlertDialog.Builder(this).setTitle("优先画质（取决于频道提供的版本）")
                        .setSingleChoiceItems(new String[]{"流畅优先 · 720p","省流优先 · 480p","高清优先 · 1080p"},store.prefs().getInt("quality",0),(dd,n) -> {
                            store.prefs().edit().putInt("quality",n).apply();if(selector!=null)quality();dd.dismiss();
                        }).setNegativeButton("取消",null).show();
            }
            if(which==4)dialog=new AlertDialog.Builder(this).setTitle("频道来源").setMessage(channel.name+"\n"+channel.source+"\n\n"+channel.note)
                    .setPositiveButton("关闭",null).show();
        }).show();
    }
    @Override public boolean onKeyDown(int key,KeyEvent event) {
        if (catalog==null)return super.onKeyDown(key,event);
        if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_CHANNEL_UP){select(index-1);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_CHANNEL_DOWN){select(index+1);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
            if(event.getRepeatCount()==0){line=(line+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:channel.streams.size()-1))%channel.streams.size();tried.clear();scheduleStart();}return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){if(event.getRepeatCount()==0)showChannels();return true;}
        if(key==KeyEvent.KEYCODE_MENU){if(event.getRepeatCount()==0)menu();return true;}
        if(key>=KeyEvent.KEYCODE_0&&key<=KeyEvent.KEYCODE_9){
            if(digits.length()==4)digits="";digits+=String.valueOf(key-KeyEvent.KEYCODE_0);show("选台："+digits);
            main.removeCallbacks(numberCommit);main.postDelayed(numberCommit,1300);return true;
        }
        if(key==KeyEvent.KEYCODE_MEDIA_PLAY||key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){
            tried.clear();scheduleStart();return true;
        }
        return super.onKeyDown(key,event);
    }
    @Override protected void onSaveInstanceState(Bundle state) { super.onSaveInstanceState(state);if(channel!=null)state.putString("channel",channel.id); }
}
