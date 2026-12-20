package app.publictv.tv;
import app.tv.maintenance.FaultSync;

import android.app.*;
import android.content.*;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.android.exoplayer2.*;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.source.LoadEventInfo;
import com.google.android.exoplayer2.source.MediaLoadData;
import com.google.android.exoplayer2.mediacodec.*;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.trackselection.*;
import com.google.android.exoplayer2.upstream.*;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.video.VideoSize;
import java.util.*;
import java.util.concurrent.*;

/** One Surface and player per foreground session; live zapping never seeks into old content. */
public final class PlayerActivity extends Activity {
    private static final String NORMAL_HINT = "↑↓ 换台    确定 频道列表    ←→ 切换线路    菜单 收藏/画质    返回 频道首页";
    private static final String HUAWEI_HINT = "↑↓ 换台    确定 频道列表    长按确定 播放菜单    ←→ 切换线路    返回 频道首页";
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
    private int index, line;
    private boolean foreground, tlsReady, tlsStarting, failed, switching, destroyed;
    private boolean waitingForNetwork;
    private final boolean huaweiS65 = HuaweiS65.isCurrentDevice();
    private int confirmKey = KeyEvent.KEYCODE_UNKNOWN;
    private long bufferingSince;
    private final PlaybackHealth health = new PlaybackHealth();
    private boolean lineRemembered, warnedUnstable;
    private final Set<Integer> tried = new HashSet<Integer>();
    private final RecoveryPolicy recovery = new RecoveryPolicy();
    private final Map<String,Boolean> audioSupport = new HashMap<String,Boolean>();
    private String digits = "";
    private float aspect = 16f/9f;
    private AlertDialog dialog;
    private TextView diagnosticText;
    private String trialUrl, videoDecoder="", audioDecoder="", lastFailure="";
    private int droppedFrames;
    private long segmentBytes, segmentLoadMs, segmentMediaMs;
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
            if (waitingForNetwork && !offline()) {
                resetAttempts();
                scheduleStart();
            }
            if (player!=null && !switching && !failed) {
                long now=SystemClock.elapsedRealtime();
                health.observe(now,player.getPlaybackState()==Player.STATE_BUFFERING,player.isPlaying());
                checkStability(now);
            }
            if (player!=null && !switching && !failed && player.getPlayWhenReady() && player.getPlaybackState()==Player.STATE_BUFFERING) {
                if (bufferingSince==0) bufferingSince=SystemClock.elapsedRealtime();
                long elapsed = SystemClock.elapsedRealtime() - bufferingSince;
                if (elapsed >= 10000) {
                    boolean backup = nextLine(1, true) >= 0;
                    if (RecoveryPolicy.timedOut(elapsed, player.getTotalBufferedDuration() > 0, backup)
                            && !waitIfOffline()) {
                        if (backup || !recover(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
                            fail("缓冲超时");
                    }
                }
            } else bufferingSince=0;
            if(diagnosticText!=null)diagnosticText.setText(diagnostics());
            main.postDelayed(this,1000);
        }
    };
    private void checkStability(long now) {
        if (health.unstable(now) && !warnedUnstable) {
            warnedUnstable = true;
            if (!waitIfOffline()) fail("线路反复卡顿，无法持续播放");
        } else if (trialUrl == null && !lineRemembered && health.stable(now)) {
            lineRemembered = true;
            resetAttempts();
            tried.add(line);
            store.prefs().edit().putString("stable_line_" + channel.id, channel.streams.get(line).url)
                    .putLong("stable_revision_" + channel.id, catalog.revision).apply();
        }
    }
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
        hint=TvUi.text(this, huaweiS65 ? HUAWEI_HINT : NORMAL_HINT, 12, TvUi.MUTED);
        overlay.addView(hint); root.addView(overlay,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> resize());
        root.setOnClickListener(v -> confirm());
        setContentView(root); root.requestFocus();
        try {
            catalog=store.load();
            String id=state==null?getIntent().getStringExtra("channel"):state.getString("channel");
            channel = catalog.find(id);
            if (channel == null) {
                Toast.makeText(this,"此频道已移除，请重新选台",Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            index=catalog.channels.indexOf(channel); updateTitle();
            line=preferredLine();
            String trial=getIntent().getStringExtra("trial_url");
            if(trial!=null) {
                if(trial.equals(RegionalSource.url(channel.id)))trialUrl=trial;
                else for(int n=0;n<channel.streams.size();n++)
                    if(trial.equals(channel.streams.get(n).url))line=n;
            }
        } catch(Exception e) { failed=true; show("无法读取频道库："+e.getMessage()); return; }
        initializeNetwork();
    }
    private void initializeNetwork() {
        if (tlsStarting) return;
        tlsStarting = true;
        worker.execute(() -> {
            try {
                NetCompat.install(this);
                main.post(() -> {
                    if (destroyed) return;
                    tlsStarting = false;
                    tlsReady = true;
                    if (foreground) scheduleStart();
                });
            } catch(Exception e) {
                main.post(() -> {
                    if (destroyed) return;
                    tlsStarting = false;
                    failed = true;
                    show("安全网络初始化失败，按确定重试");
                });
            }
        });
    }
    private int dp(int n) { return TvUi.dp(this,n); }
    @Override protected void onResume() {
        super.onResume(); foreground=true; main.post(tick);
        resetAttempts();
        if (channel!=null) scheduleStart();
    }
    @Override protected void onPause() {
        foreground=false; switching=true; waitingForNetwork=false;
        confirmKey = KeyEvent.KEYCODE_UNKNOWN;
        main.removeCallbacks(start); main.removeCallbacks(tick); main.removeCallbacks(hide);
        main.removeCallbacks(numberCommit); digits="";
        if (dialog!=null) { dialog.dismiss(); dialog=null; } diagnosticText=null;
        release(); super.onPause();
    }
    @Override protected void onDestroy() { destroyed=true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); release(); super.onDestroy(); }
    private void release() { if(player!=null){player.clearVideoSurfaceView(surface); player.release(); player=null;} }
    private void select(int next) {
        if (catalog==null) return;
        index=(next+catalog.channels.size())%catalog.channels.size(); channel=catalog.channels.get(index);
        trialUrl=null;
        line=preferredLine(); resetAttempts(); failed=false; digits=""; main.removeCallbacks(numberCommit);
        updateTitle(); scheduleStart();
    }
    private void updateTitle() {
        title.setText(String.format(Locale.ROOT,"%03d   %s%s",channel.number,channel.name,store.favorite(channel.id)?"   ★":""));
    }
    private void scheduleStart() {
        waitingForNetwork=false; switching=true; bufferingSince=0; failed=false;
        hint.setText(huaweiS65 ? HUAWEI_HINT : NORMAL_HINT);
        health.reset(); lineRemembered=false; warnedUnstable=false;
        main.removeCallbacks(start); main.removeCallbacks(hide);
        if(player!=null) player.stop();
        if (trialUrl == null && blocked(line)) {
            int next = nextLine(1, false);
            if (next < 0) {
                switching = false;
                failed = true;
                surface.setVisibility(View.INVISIBLE);
                hint.setText("确定 选择或恢复线路    上下 换台    返回 频道首页");
                show("本台没有可用线路，可在选择线路中恢复已屏蔽的线路。");
                return;
            }
            line = next;
        }
        surface.setVisibility(View.VISIBLE);
        show("正在连接 · "+lineName());
        if (!tlsReady) {
            initializeNetwork();
            return;
        }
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
        LiveLoadControl buffer=new LiveLoadControl(Runtime.getRuntime().maxMemory());
        player=new ExoPlayer.Builder(this,renderers).setTrackSelector(selector).setLoadControl(buffer).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        player.setVideoSurfaceView(surface);
        final ExoPlayer owner=player;
        player.addAnalyticsListener(new AnalyticsListener() {
            public void onLoadCompleted(EventTime time,LoadEventInfo info,MediaLoadData data) {
                if(player!=owner||switching||failed||data.dataType!=C.DATA_TYPE_MEDIA||data.mediaStartTimeMs==C.TIME_UNSET
                        ||data.mediaEndTimeMs==C.TIME_UNSET||data.mediaEndTimeMs<=data.mediaStartTimeMs)return;
                segmentBytes=info.bytesLoaded;segmentLoadMs=info.loadDurationMs;
                segmentMediaMs=data.mediaEndTimeMs-data.mediaStartTimeMs;
            }
            public void onVideoDecoderInitialized(EventTime time,String name,long at,long duration){if(player==owner)videoDecoder=name;}
            public void onAudioDecoderInitialized(EventTime time,String name,long at,long duration){if(player==owner)audioDecoder=name;}
            public void onDroppedVideoFrames(EventTime time,int count,long elapsed){if(player==owner)droppedFrames+=count;}
        });
        player.addListener(new Player.Listener() {
            public void onPlaybackStateChanged(int state) {
                if (player!=owner || switching || !foreground || failed) return;
                if (state==Player.STATE_READY) {
                    bufferingSince=0; show(lineName()+" · 直播中");
                    store.prefs().edit().putString("last_channel",channel.id).apply();
                    main.postDelayed(hide,4000);
                } else if (state==Player.STATE_BUFFERING) {
                    show(lineName()+" · 正在积累缓冲…");
                } else if (state==Player.STATE_ENDED) fail("直播已结束");
            }
            public void onIsPlayingChanged(boolean playing) {
                if (player==owner && !switching && foreground && !failed)
                    health.observe(SystemClock.elapsedRealtime(),player.getPlaybackState()==Player.STATE_BUFFERING,playing);
            }
            public void onPlayerError(PlaybackException error) {
                if (player==owner && !switching && foreground) {
                    boolean networkError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                            || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT;
                    if (networkError && waitIfOffline()) return;
                    if (networkError && !lineRemembered && nextLine(1, true) >= 0) {
                        fail("线路连接失败");
                        return;
                    }
                    if (recover(error.errorCode)) return;
                    String reason=error.errorCode>=4000 && error.errorCode<5000
                            ? "电视解码器无法播放此格式，请换频道或线路"
                            : "播放失败 · "+error.getErrorCodeName();
                    fail(reason,error.errorCode);
                }
            }
            public void onVideoSizeChanged(VideoSize size) {
                if (player==owner && size.height>0 && size.width>0) { aspect=size.width*size.pixelWidthHeightRatio/size.height; resize(); }
            }
        });
    }
    private void quality() {
        int mode=store.prefs().getInt("quality",0);
        DefaultTrackSelector.Parameters.Builder parameters = selector.buildUponParameters()
                .setMaxVideoSize(mode==1?854:mode==2?1920:1280,mode==1?480:mode==2?1080:720)
                .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264).setExceedVideoConstraintsIfNecessary(true);
        if (huaweiS65) parameters.setPreferredAudioMimeTypes(MimeTypes.AUDIO_AAC);
        selector.setParameters(parameters);
    }
    private void startLine() {
        if (!foreground || channel==null) return;
        switching=true; tried.add(line); failed=false; bufferingSince=0;
        health.reset(); lineRemembered=false; warnedUnstable=false;
        lastFailure="";segmentBytes=0;segmentLoadMs=0;segmentMediaMs=0;droppedFrames=0;
        videoDecoder="";audioDecoder="";
        try {
            Catalog.Stream stream=channel.streams.get(line);
            if (trialUrl==null && !supportsAudio(stream)) {
                switching=false; fail("此线路需要AC3音频解码器，电视未报告支持");
                return;
            }
            // A line owns its player and analytics events. Late events from an old line
            // cannot be mistaken for measurements of the new one.
            release();createPlayer();
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setConnectTimeoutMs(6000).setReadTimeoutMs(10000)
                    .setAllowCrossProtocolRedirects(true).setUserAgent("Mozilla/5.0 (compatible; PublicTV/1.13)")
                    .setDefaultRequestProperties(trialUrl==null?stream.headers:Collections.<String,String>emptyMap());
            HlsMediaSource source=new HlsMediaSource.Factory(http).createMediaSource(new MediaItem.Builder()
                    .setUri(trialUrl==null?stream.url:trialUrl).setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(18000).setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build()).build());
            player.setMediaSource(source); player.prepare(); player.setPlayWhenReady(true);
            switching=false; show(lineName()+" · 正在缓冲…");
        } catch(Exception e) { switching=false; fail("无法播放 · "+e.getClass().getSimpleName()); }
    }
    private void resetAttempts() {
        tried.clear(); recovery.reset();
    }
    private boolean offline() {
        try {
            ConnectivityManager manager = (ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            NetworkInfo active = manager.getActiveNetworkInfo();
            return active == null || !active.isConnected();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
    private boolean waitIfOffline() {
        if (!offline()) return false;
        waitingForNetwork = true;
        switching = true;
        failed = true;
        main.removeCallbacks(start);
        if (player != null) player.stop();
        hint.setText("确定 立即重试    上下 换台    返回 频道首页");
        show("电视网络已断开，联网后将自动重连");
        return true;
    }
    private boolean recover(int errorCode) {
        boolean eligible = errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                || errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT;
        if (!foreground || failed || switching || !recovery.request(line, eligible)) return false;
        // Keep a previously good line after one transient failure. A fresh HLS source
        // reopens its current live window; persistent failures still reach fail().
        switching=true; bufferingSince=0;
        if (player!=null) player.stop();
        main.removeCallbacks(start); main.removeCallbacks(hide);
        show(errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                ? "直播进度已过期，正在重新连接当前直播…"
                : "网络暂时中断，正在重新连接此线路…");
        main.postDelayed(start,1000);
        return true;
    }
    private void fail(String reason) { fail(reason,0); }
    private void fail(String reason,int errorCode) {
        if (failed || switching || !foreground) return;
        switching=true; bufferingSince=0;
        lastFailure=reason;
        forgetLine(line);
        if(player!=null) player.stop();
        int next = nextLine(1, true);
        if (next >= 0) {
            line=next; show(reason+"，尝试 "+lineName()+"…");
            main.removeCallbacks(start); main.postDelayed(start,350); return;
        }
        FaultSync.record(this,FaultSync.Area.LIVE,errorCode==0?FaultSync.Reason.OTHER:FaultSync.Reason.EXO,errorCode);
        failed=true; switching=false; main.removeCallbacks(hide);
        hint.setText(huaweiS65 ? "确定重试 · 左右换线 · 上下换台 · 长按确定 打开播放菜单"
                : "确定重试 · 左右换线 · 上下换台 · 菜单 本机线路检测");
        show(reason + (officialUrl() == null ? "\n可重试或检测线路。" : "\n可重试，或从播放菜单打开央视官网。"));
    }
    private boolean blocked(int position) {
        return store.prefs().getStringSet("blocked_lines_"+channel.id, Collections.<String>emptySet())
                .contains(channel.streams.get(position).url);
    }
    private int nextLine(int direction, boolean automatic) {
        if (automatic && trialUrl != null) return -1;
        int count = channel.streams.size();
        for (int offset = 1; offset < count; offset++) {
            int next = (line + direction * offset + count) % count;
            if (automatic && tried.contains(next)) continue;
            if (!blocked(next) && supportsAudio(channel.streams.get(next))) return next;
        }
        return -1;
    }
    private boolean supportsAudio(Catalog.Stream stream) {
        String mime=stream.requiredAudioMime;
        if (mime.isEmpty()) return true;
        Boolean cached=audioSupport.get(mime);
        if (cached!=null) return cached;
        boolean supported=false;
        try {
            for (MediaCodecInfo info:MediaCodecSelector.DEFAULT.getDecoderInfos(mime,false,false))
                if (!(Build.VERSION.SDK_INT==19 && info.name.startsWith("OMX.ffmpeg."))) supported=true;
        } catch (Exception ignored) { }
        audioSupport.put(mime,supported);
        return supported;
    }
    private int preferredLine() {
        String saved=store.prefs().getString("stable_line_"+channel.id,"");
        String[] urls=new String[channel.streams.size()];
        boolean[] supported=new boolean[urls.length];
        for (int n=0;n<urls.length;n++) {
            urls[n]=channel.streams.get(n).url;
            supported[n]=!blocked(n) && supportsAudio(channel.streams.get(n));
        }
        return LineSelection.preferred(urls,supported,saved,
                store.prefs().getLong("stable_revision_"+channel.id,0),catalog.revision);
    }
    private void forgetLine(int position) {
        if(trialUrl!=null)return;
        String key="stable_line_"+channel.id;
        if(store.prefs().getString(key,"").equals(channel.streams.get(position).url))
            store.prefs().edit().remove(key).apply();
    }
    private String officialUrl() {
        if (catalog==null || channel==null) return null;
        for (Catalog.WebChannel web:catalog.webChannels) if(web.url.equals(channel.source))return web.url;
        return null;
    }
    private void openOfficial() {
        String url=officialUrl(); if(url==null)return;
        try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }
        catch(ActivityNotFoundException e) { show("未安装可打开官网的浏览器"); }
    }
    private void resize() {
        int w=root.getWidth(), h=root.getHeight(); if(w<=0||h<=0)return;
        int sw=w,sh=Math.round(w/aspect); if(sh>h){sh=h;sw=Math.round(h*aspect);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}
    }
    private void show(String message) { overlay.setVisibility(View.VISIBLE); status.setText(message); main.removeCallbacks(hide); }
    private String lineName(){return trialUrl==null?channel.streams.get(line).name:RegionalSource.NAME;}
    private String diagnostics() {
        StringBuilder text=new StringBuilder(lineName());
        if(!lastFailure.isEmpty())text.append("\n状态：").append(lastFailure);
        text.append("\n缓冲：").append(player==null?0:player.getTotalBufferedDuration()/1000).append(" 秒");
        Format video=player==null?null:player.getVideoFormat(),audio=player==null?null:player.getAudioFormat();
        text.append("\n视频：").append(video==null?"尚未识别":video.width+" × "+video.height+" · "+video.sampleMimeType);
        text.append("\n音频：").append(audio==null?"尚未识别":audio.sampleMimeType);
        text.append("\n视频解码器：").append(videoDecoder.isEmpty()?"尚未启动":videoDecoder);
        text.append("\n音频解码器：").append(audioDecoder.isEmpty()?"尚未启动":audioDecoder);
        text.append("\n本次累计丢帧：").append(droppedFrames);
        if(segmentMediaMs>0)text.append(String.format(Locale.ROOT,
                "\n最近完整分片：%.1f 秒节目 / %.1f 秒加载 / %.2f MB",
                segmentMediaMs/1000.0,segmentLoadMs/1000.0,segmentBytes/1048576.0));
        else text.append("\n尚未加载完一个直播分片");
        text.append("\n\n缓冲耗尽、分片检测下载不足：优先检查线路。\n缓冲充足但持续丢帧：可能是解码或画面输出受限。\n播放加载时间可能包含缓冲节流；请用「本机线路检测」单独测速。");
        return text.toString();
    }
    private void showDiagnostics() {
        diagnosticText=TvUi.text(this,diagnostics(),15,TvUi.TEXT);
        diagnosticText.setPadding(dp(18),dp(8),dp(18),dp(8));
        ScrollView scroll=new ScrollView(this);scroll.setFocusable(true);scroll.addView(diagnosticText);
        dialog=TvUi.show(this,new AlertDialog.Builder(this).setTitle("播放诊断 · 仅本机显示")
                .setView(scroll).setPositiveButton("关闭",null)
                .setNeutralButton("本机线路检测",(d,w)->ProbeActivity.open(this,channel.id)));
        dialog.setOnDismissListener(d->diagnosticText=null);
    }
    private void showChannels() {
        if (catalog==null) return;
        String[] names=new String[catalog.channels.size()];
        for(int i=0;i<names.length;i++){Catalog.Channel c=catalog.channels.get(i);names[i]=String.format(Locale.ROOT,"%03d   %s",c.number,c.name);}
        dialog=new AlertDialog.Builder(this).setTitle("选择频道").setSingleChoiceItems(names,index,(d,which) -> {d.dismiss();select(which);})
                .setNegativeButton("关闭",null).create(); TvUi.show(this,dialog);
    }
    private void setBlocked(int position, boolean block) {
        String key = "blocked_lines_" + channel.id;
        Set<String> urls = new HashSet<String>(store.prefs().getStringSet(key, Collections.<String>emptySet()));
        String url = channel.streams.get(position).url;
        if (block) {
            urls.add(url);
            forgetLine(position);
        } else {
            urls.remove(url);
        }
        store.prefs().edit().putStringSet(key, urls).apply();
    }

    private void chooseLine() {
        String[] lines = new String[channel.streams.size()];
        for (int i = 0; i < lines.length; i++) {
            lines[i] = (blocked(i) ? "恢复并播放 · " : "") + channel.streams.get(i).name;
        }
        dialog = TvUi.show(this, new AlertDialog.Builder(this).setTitle("选择线路")
                .setSingleChoiceItems(lines, trialUrl == null && !blocked(line) ? line : -1, (d, n) -> {
                    d.dismiss();
                    if (blocked(n)) setBlocked(n, false);
                    trialUrl = null;
                    line = n;
                    resetAttempts();
                    scheduleStart();
                }).setNegativeButton("取消", null));
    }

    private void blockLine(int position) {
        String name = channel.streams.get(position).name;
        dialog = TvUi.show(this, new AlertDialog.Builder(this).setTitle("屏蔽错台或广告线路")
                .setMessage(channel.name + " · " + name
                        + "\n\n仅在本机屏蔽该地址。有其他可用线路时自动切换。可在「选择线路」中恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("屏蔽", (d, w) -> {
                    setBlocked(position, true);
                    if (line == position) {
                        resetAttempts();
                        scheduleStart();
                    }
                }));
    }

    private void menu() {
        if(channel==null)return;
        main.removeCallbacks(numberCommit);
        digits = "";
        final int shownLine = line;
        ArrayList<String> options=new ArrayList<String>(Arrays.asList("重新连接直播","选择线路",
                store.favorite(channel.id)?"取消收藏":"收藏频道","画质偏好","频道信息","播放诊断","本机线路检测"));
        if(officialUrl()!=null) {
            options.add("打开央视官网（浏览器）");
            options.add("央视卡顿与观看方案");
        }
        int blockIndex = options.size();
        if (trialUrl == null && !blocked(line)) options.add("内容不符 · 屏蔽此线路");
        String[] items=options.toArray(new String[options.size()]);
        dialog=TvUi.show(this,new AlertDialog.Builder(this).setTitle(channel.name).setItems(items,(d,which) -> {
            if (which == blockIndex) {
                blockLine(shownLine);
                return;
            }
            if(which==0){resetAttempts();scheduleStart();}
            if(which==1)chooseLine();
            if(which==2){store.toggleFavorite(channel.id);updateTitle();show(store.favorite(channel.id)?"已收藏":"已取消收藏");main.postDelayed(hide,3000);}
            if(which==3) {
                dialog=TvUi.show(this,new AlertDialog.Builder(this).setTitle("画质偏好（单画质源无法降清晰度）")
                        .setSingleChoiceItems(new String[]{"优先不超过720p","优先不超过480p","优先不超过1080p"},store.prefs().getInt("quality",0),(dd,n) -> {
                            store.prefs().edit().putInt("quality",n).apply();if(selector!=null)quality();dd.dismiss();
                        }).setNegativeButton("取消",null));
            }
            if(which==4)dialog=TvUi.show(this,new AlertDialog.Builder(this).setTitle("频道来源").setMessage(channel.name+"\n"+channel.source+"\n\n"+channel.note)
                    .setPositiveButton("关闭",null));
            if(which==5)showDiagnostics();
            if(which==6)ProbeActivity.open(this,channel.id);
            if(which==7)openOfficial();
            if(which==8)dialog=PlaybackHelp.show(this);
        }));
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) confirmKey = KeyEvent.KEYCODE_UNKNOWN;
        if (hasFocus && huaweiS65) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (!huaweiS65 || channel == null || (key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER)) {
            return super.dispatchKeyEvent(event);
        }
        // Delay the short action until release so a held key cannot open and then select from the channel dialog.
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) confirmKey = key;
        if (event.getAction() == KeyEvent.ACTION_UP && confirmKey == key) {
            confirmKey = KeyEvent.KEYCODE_UNKNOWN;
            if (!event.isCanceled()) {
                if (event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) menu();
                else confirm();
            }
        }
        return true;
    }

    private void confirm() {
        if (channel == null) return;
        if (failed && trialUrl == null && blocked(line)) {
            chooseLine();
            return;
        }
        if (failed) {
            resetAttempts();
            scheduleStart();
        } else {
            showChannels();
        }
    }

    @Override public boolean onKeyDown(int key,KeyEvent event) {
        if (channel==null)return super.onKeyDown(key,event);
        if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_CHANNEL_UP){select(index-1);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_CHANNEL_DOWN){select(index+1);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){
            if (event.getRepeatCount() == 0) {
                int next = trialUrl == null ? nextLine(key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1, false) : preferredLine();
                if (next < 0) {
                    chooseLine();
                } else {
                    trialUrl = null;
                    line = next;
                    resetAttempts();
                    scheduleStart();
                }
            }
            return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){
            if(event.getRepeatCount()==0)confirm();
            return true;
        }
        if(key==KeyEvent.KEYCODE_MENU){if(event.getRepeatCount()==0)menu();return true;}
        if(key==KeyEvent.KEYCODE_INFO){if(event.getRepeatCount()==0)showDiagnostics();return true;}
        if(key>=KeyEvent.KEYCODE_0&&key<=KeyEvent.KEYCODE_9){
            if(digits.length()==4)digits="";digits+=String.valueOf(key-KeyEvent.KEYCODE_0);show("选台："+digits);
            main.removeCallbacks(numberCommit);main.postDelayed(numberCommit,1300);return true;
        }
        if(key==KeyEvent.KEYCODE_MEDIA_PLAY||key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){
            if(event.getRepeatCount()==0){resetAttempts();scheduleStart();}return true;
        }
        return super.onKeyDown(key,event);
    }
    @Override protected void onSaveInstanceState(Bundle state) { super.onSaveInstanceState(state);if(channel!=null)state.putString("channel",channel.id); }
}
