package app.publictv.tv;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import app.tv.maintenance.MaintenanceApp;
import app.tv.maintenance.MaintenanceChannel;
import app.tv.maintenance.UpdateInstaller;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** TV settings use one layout, a real back stack and the existing verified update/report clients. */
public final class SettingsActivity extends Activity {
    private CatalogStore store;
    private LinearLayout content, navigation;
    private TextView heading, subtitle, status;
    private ScrollView contentScroll;
    private final ArrayList<String> pages=new ArrayList<String>();
    private final HashMap<String,View> firstViews=new HashMap<String,View>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private String page="software", message="", draft="", reportBody="", reportId="", reportCrash="";
    private int reportVersion;
    private boolean busy, destroyed;
    private File pendingInstall;
    private JSONObject pendingUpdate;
    private MaintenanceChannel updateClient;
    private String reportSource=MaintenanceChannel.SERVER;
    private static final int IMPORT_AUTH=41;
    private final String[] sections={"software","catalog","playback","feedback","help","about"};
    private final String[] sectionNames={"软件更新与反馈","频道数据库","播放偏好","问题反馈","观看帮助","关于应用"};

    public static void open(Activity activity) {
        activity.startActivity(new Intent(activity,SettingsActivity.class));
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); getWindow().setFlags(1024,1024);
        store=new CatalogStore(this);
        if(!MaintenanceApp.preferences(this).getBoolean("github_opt_in",false))
            MaintenanceApp.preferences(this).edit().remove("token").apply();
        if(state!=null) {
            page=state.getString("page","software"); draft=state.getString("draft","");
            ArrayList<String> saved=state.getStringArrayList("pages"); if(saved!=null)pages.addAll(saved);
            // Network tasks belong to the previous Activity; never restore a stale busy state.
            if ("download".equals(page) || "preview".equals(page)) {page="software";pages.clear();}
        }
        build(); render(); navigation.getChildAt(sectionIndex()).requestFocus();
    }
    private int dp(int n){return TvUi.dp(this,n);}
    private String version() {
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception e){return "";}
    }
    private int code() throws Exception {return getPackageManager().getPackageInfo(getPackageName(),0).versionCode;}
    private void build() {
        LinearLayout root=TvUi.vertical(this); root.setBackgroundColor(TvUi.BACKGROUND);
        root.setPadding(dp(28),dp(22),dp(28),dp(14)); setContentView(root);
        LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand=TvUi.text(this,"看电视  /  设置",26,TvUi.TEXT); brand.setTypeface(null,1);
        top.addView(brand,new LinearLayout.LayoutParams(0,dp(48),1));
        Button back=TvUi.button(this,"返回"); back.setOnClickListener(v -> onBackPressed());
        top.addView(back,new LinearLayout.LayoutParams(dp(90),dp(44))); root.addView(top);
        TextView version=TvUi.text(this,"版本 "+version()+"   ·   Android 4.4+",13,TvUi.MUTED);
        root.addView(version,new LinearLayout.LayoutParams(-1,dp(30)));
        LinearLayout body=new LinearLayout(this);
        LinearLayout.LayoutParams bodyParams=new LinearLayout.LayoutParams(-1,0,1);bodyParams.topMargin=dp(12);
        root.addView(body,bodyParams);
        ScrollView navScroll=new ScrollView(this); navScroll.setVerticalScrollBarEnabled(false);
        navigation=TvUi.vertical(this);navScroll.addView(navigation);
        body.addView(navScroll,new LinearLayout.LayoutParams(dp(166),-1));
        for(int i=0;i<sections.length;i++) {
            final String id=sections[i]; Button b=TvUi.button(this,sectionNames[i]);
            b.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(50));p.bottomMargin=dp(8);
            navigation.addView(b,p);
            b.setOnClickListener(v -> {pages.clear();page=id;render();focusContent();});
            b.setOnKeyListener((v,key,event) -> {
                if(key==KeyEvent.KEYCODE_DPAD_RIGHT && event.getAction()==KeyEvent.ACTION_DOWN) {
                    pages.clear();page=id;render();focusContent();return true;
                }return false;
            });
        }
        LinearLayout pane=TvUi.vertical(this);
        LinearLayout.LayoutParams paneParams=new LinearLayout.LayoutParams(0,-1,1);paneParams.leftMargin=dp(28);
        body.addView(pane,paneParams);
        heading=TvUi.text(this,"",26,TvUi.TEXT);heading.setTypeface(null,1);pane.addView(heading);
        subtitle=TvUi.text(this,"",14,TvUi.MUTED);subtitle.setPadding(0,dp(6),0,dp(14));pane.addView(subtitle);
        contentScroll=new ScrollView(this);contentScroll.setFillViewport(false);
        contentScroll.setVerticalScrollBarEnabled(false);content=TvUi.vertical(this);contentScroll.addView(content);
        pane.addView(contentScroll,new LinearLayout.LayoutParams(-1,0,1));
        status=TvUi.text(this,"",14,TvUi.ACCENT);status.setPadding(0,dp(10),0,dp(6));status.setMaxLines(3);
        pane.addView(status,new LinearLayout.LayoutParams(-1,-2));
        root.addView(TvUi.text(this,"上下选择   确定进入   左键返回分类   返回键回上一级",12,TvUi.MUTED),
                new LinearLayout.LayoutParams(-1,dp(28)));
    }
    private int sectionIndex() {
        String root=pages.isEmpty()?page:pages.get(0);
        for(int i=0;i<sections.length;i++)if(sections[i].equals(root))return i;
        return 0;
    }
    private void title(String a,String b){heading.setText(a);subtitle.setText(b);}
    private void note(String text) {
        TextView t=TvUi.text(this,text,16,TvUi.MUTED);t.setPadding(dp(4),dp(8),dp(4),dp(18));
        t.setLineSpacing(dp(5),1);content.addView(t);
    }
    private View row(String title,String detail,String value,Runnable action,boolean enabled) {
        View v=TvUi.row(this,title,detail,value,action);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);
        content.addView(v,p);v.setEnabled(enabled);v.setAlpha(enabled?1f:.45f);
        v.setOnKeyListener((view,key,event)->{
            if(key==KeyEvent.KEYCODE_DPAD_LEFT && event.getAction()==KeyEvent.ACTION_DOWN) {
                navigation.getChildAt(sectionIndex()).requestFocus();return true;
            }return false;
        });
        if(enabled&&!firstViews.containsKey(page))firstViews.put(page,v);
        return v;
    }
    private void action(String title,String detail,Runnable action){row(title,detail,"›",action,!busy);}
    private void focusContent(){View v=firstViews.get(page);if(v!=null)v.requestFocus();else contentScroll.requestFocus();}
    private void reading(String text) {
        ScrollView scroll=new ScrollView(this);scroll.setFocusable(true);
        TextView t=TvUi.text(this,text,16,TvUi.MUTED);t.setPadding(dp(8),dp(8),dp(8),dp(8));t.setLineSpacing(dp(5),1);
        scroll.addView(t);scroll.setBackground(TvUi.shape(TvUi.PANEL,0));
        scroll.setOnFocusChangeListener((v,focused)->scroll.setBackground(TvUi.shape(TvUi.PANEL,focused?TvUi.ACCENT:0)));
        scroll.setOnKeyListener((v,key,event)->{
            if(key==KeyEvent.KEYCODE_DPAD_LEFT&&event.getAction()==KeyEvent.ACTION_DOWN){
                navigation.getChildAt(sectionIndex()).requestFocus();return true;
            }return false;
        });
        content.addView(scroll,new LinearLayout.LayoutParams(-1,dp(190)));
        firstViews.put(page,scroll);
    }
    private void go(String next){pages.add(page);page=next;render();focusContent();}
    @Override public void onBackPressed() {
        if(!pages.isEmpty()){page=pages.remove(pages.size()-1);render();focusContent();}
        else finish();
    }
    private void render() {
        content.removeAllViews();firstViews.remove(page);contentScroll.scrollTo(0,0);
        for(int i=0;i<sections.length;i++)navigation.getChildAt(i).setActivated(i==sectionIndex());
        status.setText(message);
        if("software".equals(page)) {
            title("软件更新与反馈","升级播放器与界面，保留收藏和频道设置");
            action("打开软件更新","当前版本 "+version()+" · 更新来源："+MaintenanceChannel.label(softwareSource()),
                ()->app.tv.maintenance.MaintenanceActivity.open(this));
            action("问题反馈","填写问题、核对目的地并预览报告",
                ()->app.tv.maintenance.MaintenanceActivity.openSection(this,"feedback"));
            action("连接授权",authorized()?"GitHub 已在本机配置":"服务器无需授权",
                ()->app.tv.maintenance.MaintenanceActivity.openSection(this,"auth"));
        } else if("software-source".equals(page)) {
            title("软件更新 / 来源","两个入口提供同一正式版本");
            choice("服务器","无需登录，在电视内完成检查与下载",UpdateSources.SERVER,softwareSource(),()->softwareSource(UpdateSources.SERVER));
            choice("GitHub","私有仓库；本机授权后直接检查与下载",UpdateSources.GITHUB,softwareSource(),()->softwareSource(UpdateSources.GITHUB));
        } else if("github".equals(page)) {
            title("软件更新 / GitHub","通过浏览器访问私有发布列表");
            note("GitHub 仓库为私有。请在浏览器登录有权限的 GitHub 账号，选择看电视的新版本 APK 下载。\n\n电视浏览器不兼容时，可在电脑下载后用 U 盘覆盖安装，或返回选择「服务器」。");
            action("打开 GitHub 发布页","筛选看电视的发布版本",()->openWeb(UpdateSources.RELEASES));
            action("复制发布页地址","便于转到其他浏览器",()->copy("看电视发布页",UpdateSources.RELEASES));
            action("改用服务器更新","无需 GitHub 登录",()->{softwareSource(UpdateSources.SERVER);pages.clear();page="software";render();focusContent();});
        } else if("catalog".equals(page)) {
            title("频道数据库","只更新频道与线路，不需要重新安装软件");
            String detail="内置或上次成功更新的频道库";
            try{Catalog c=store.load();detail="版本 "+c.revision+" · "+c.channels.size()+" 台 · "+c.updatedAt.substring(0,10);}catch(Exception ignored){}
            note(detail);
            note(store.lastCheckSummary());
            action("数据库来源",store.sourceName(),()->go("catalog-source"));
            row("立即更新频道","从"+store.sourceName()+"下载并校验，失败时保留本地库","›",()->updateCatalog(),!busy&&!CatalogStore.isUpdating());
            action("自动检查频道库",store.prefs().getBoolean("auto_update",true)?"已开启 · 成功后间隔 12 小时，失败后至少等 15 分钟":"已关闭 · 仅手动更新",()->{
                store.prefs().edit().putBoolean("auto_update",!store.prefs().getBoolean("auto_update",true)).apply();render();focusContent();
            });
            action("自定义数据库地址","保留高级 HTTPS 地址设置",()->go("custom"));
        } else if("catalog-source".equals(page)) {
            title("频道数据库 / 来源","选择保存后，可返回立即更新");
            choice("服务器","与公开 GitHub 频道库保持一致",UpdateSources.SERVER,store.source(),()->catalogSource(UpdateSources.SERVER,""));
            choice("GitHub","公开频道库；连接失败时尝试 CDN 镜像",UpdateSources.GITHUB,store.source(),()->catalogSource(UpdateSources.GITHUB,""));
            action("自定义 HTTPS 地址",UpdateSources.CUSTOM.equals(store.source())?"当前使用自定义来源":"高级设置",()->go("custom"));
        } else if("custom".equals(page)) {
            title("频道数据库 / 自定义地址","仅接受 HTTPS；内容需符合频道库格式");
            EditText input=new EditText(this);input.setSingleLine();input.setInputType(17);
            input.setHint("https://…/channels.json");input.setText(store.customUrl());TvUi.edit(input);
            content.addView(input,new LinearLayout.LayoutParams(-1,-2));firstViews.put(page,input);
            note("恢复 GitHub 或服务器来源后，填写的自定义地址仍会保留。");
            action("保存来源","保存后返回频道数据库，可立即更新",()->catalogSource(UpdateSources.CUSTOM,input.getText().toString().trim()));
        } else if("playback".equals(page)) {
            title("播放偏好","选择适合电视和网络的画质");
            action("检测 CCTV-1 线路","在电视本机测速，也可试播北京移动 IPv6 候选",()->ProbeActivity.open(this,"cctv1"));
            action("检测 CCTV-5 线路","下载完整分片，检查线路能否跟上直播",()->ProbeActivity.open(this,"cctv5"));
            String[] labels={"优先不超过 720p","优先不超过 480p","优先不超过 1080p"};
            for(int i=0;i<labels.length;i++){final int q=i;
                row(labels[i],"对提供多个清晰度的线路生效",store.prefs().getInt("quality",0)==i?"✓ 已选":"选择",()->{
                    store.prefs().edit().putInt("quality",q).apply();render();focusContent();
                },true);
            }
            note("单画质源无法通过此设置降低码率。正在播放的频道会在下次进入时应用设置；也可在播放菜单中切换。");
        } else if("feedback".equals(page)) {
            title("问题反馈","报告只在您预览并确认后发送");
            action("打开问题反馈","发送到："+MaintenanceChannel.label(MaintenanceChannel.selected(this,MaintenanceChannel.REPORT_SOURCE)),
                ()->app.tv.maintenance.MaintenanceActivity.openSection(this,"feedback"));
            note("可填写问题、预览原待发送报告和选择目的地。待发送报告保留原目的地与编号。");
        } else if("report-source".equals(page)) {
            title("问题反馈 / 目的地","新报告使用此选择，待发送报告保留原目的地");
            String selected=MaintenanceChannel.selected(this,MaintenanceChannel.REPORT_SOURCE);
            choice("服务器","无需授权；由维护服务保存",MaintenanceChannel.SERVER,selected,()->reportDestination(MaintenanceChannel.SERVER));
            choice("GitHub","保存到私有仓库 Issues，需要本机授权",MaintenanceChannel.GITHUB,selected,()->reportDestination(MaintenanceChannel.GITHUB));
        } else if("pending".equals(page)) {
            title("问题反馈 / 待发送报告","原报告尚未确认发送成功");
            action("预览原报告","保留原目的地和编号",()->retryReport());
            action("放弃原报告并新建","将删除本机暂存的这一份报告",()->{
                if(MaintenanceApp.preferences(this).edit().remove("pending_report").commit())go("report");
                else status.setText("无法清除待发送报告，请重试。");
            });
        } else if("authorization".equals(page)) {
            title("GitHub 授权","只保存在本应用私有目录，不上传到服务器");
            note("仅授权 BenEcon/tv-apps-private。\n软件更新需要 Contents 读取权限；GitHub 反馈还需要 Issues 读写权限。");
            action(authorized()?"替换本机授权":"填写本机授权","粘贴 GitHub 个人访问 token",()->go("auth-edit"));
            action("导入授权文件","选择含 repository、token 的本机 JSON 文件",()->importAuthorization());
            if(authorized())action("移除本机授权","移除后改用服务器；GitHub 待发送报告保留",()->go("auth-remove"));
            action("浏览器下载备用入口","也可登录 GitHub 网页下载",()->go("github"));
        } else if("auth-edit".equals(page)) {
            title("GitHub 授权 / 填写","不会显示已保存的授权");
            EditText input=new EditText(this);input.setSingleLine();
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4096)});
            input.setSaveEnabled(false);input.setHint("github_pat_… 或 ghp_…");TvUi.edit(input);
            content.addView(input,new LinearLayout.LayoutParams(-1,-2));firstViews.put(page,input);
            note("仅保存在此应用。请勿将授权文件放入公开频道库。");
            action("保存授权","权限将在实际请求时验证",()->saveAuthorization(input.getText().toString()));
        } else if("auth-remove".equals(page)) {
            title("GitHub 授权 / 移除","软件更新和新反馈将改用服务器");
            note("待发送到 GitHub 的报告保留原目的地，重新授权后才能重试。");
            action("确认移除授权","删除本机保存的 token",()->{
                boolean ok=MaintenanceApp.preferences(this).edit().remove("token").remove("github_opt_in")
                    .putString(MaintenanceChannel.UPDATE_SOURCE,MaintenanceChannel.SERVER)
                    .putString(MaintenanceChannel.REPORT_SOURCE,MaintenanceChannel.SERVER).commit();
                message=ok?"已移除授权":"移除失败，请重试。";onBackPressed();
            });
        } else if("report".equals(page)) {
            title("问题反馈 / 描述","下一步可核对实际发送的内容");
            EditText input=new EditText(this);input.setMinLines(3);input.setGravity(Gravity.TOP);
            input.setHint("发生了什么？如何重复出现？");input.setText(draft);TvUi.edit(input);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4000)});
            input.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int c,int f){}
                public void onTextChanged(CharSequence s,int a,int b,int c){draft=s.toString();}
                public void afterTextChanged(android.text.Editable e){}
            });
            content.addView(input,new LinearLayout.LayoutParams(-1,dp(160)));firstViews.put(page,input);
            action("预览报告","此时不会发送",()->previewReport());
        } else if("preview".equals(page)) {
            title("问题反馈 / 发送预览","发送目标："+MaintenanceChannel.label(reportSource));
            reading(reportBody);
            action("确认发送报告","仅发送本页显示的内容",()->sendReport());
            action("返回修改","保留已填写的问题描述",()->onBackPressed());
        } else if("download".equals(page) && pendingUpdate!=null) {
            title("软件更新 / 发现新版本","更新到 "+pendingUpdate.optString("versionName")+" · 来源："+MaintenanceChannel.label(updateClient.source));
            reading(pendingUpdate.optString("notes","修复问题并改进体验"));
            action("下载并验证更新","完成后由系统确认覆盖安装",()->download());
        } else if("help".equals(page)) {
            title("观看帮助","选择遇到的问题");
            action("央视卡顿与观看方案","换线、官网、投屏与机顶盒",()->go("help-cctv"));
            action("遥控器操作","选台、收藏、切线与返回",()->go("help-remote"));
            action("更新失败怎么办","软件更新与频道库更新的区别",()->go("help-update"));
        } else if("help-cctv".equals(page)) {
            title("观看帮助 / 央视卡顿","线路速度和电视解码能力都会影响播放");
            reading(PlaybackHelp.TEXT);
            action("打开央视官网","使用系统浏览器",()->openWeb("https://tv.cctv.com/live/"));
        } else if("help-remote".equals(page)) {
            title("观看帮助 / 遥控器","按返回键可逐级返回");
            String playbackMenu = HuaweiS65.isCurrentDevice() ? "长按确定或按菜单键" : "菜单键";
            reading("首页：方向键选台，确定播放，长按确定收藏。\n\n播放时：上下换台、左右换线；确定打开频道列表，"
                    + playbackMenu + "查看线路、画质与来源。\n\n遇到错台或广告平台，在播放菜单中选「内容不符 · 屏蔽此线路」。可在「选择线路」中恢复。\n\n设置中：左侧选择分类，确定或右键进入内容；上下选择项目，左键返回分类。输入框中的左右键用于移动光标。");
        } else if("help-update".equals(page)) {
            title("观看帮助 / 更新","软件与频道库可独立选择来源");
            reading("软件更新：安装新版 APK，修复播放器和界面。服务器无需授权；私有 GitHub 需要在本机填写或导入授权。\n\n频道数据库：更新频道与线路，GitHub 和服务器都不需要授权。两处内容可能有短暂同步延迟；旧版本、损坏文件或网络失败不会覆盖本地库。\n\n请优先检查电视联网状态，稍后重试，或在对应设置中切换来源。");
        } else {
            title("关于看电视","版本 "+version()+" · 支持 Android 4.4 及以上");
            if (HuaweiS65.isCurrentDevice()) note("已启用华为智慧屏 S65（HD65KANA）适配");
            note("公开频道库：BenEcon/tv-channels\n软件归档：BenEcon/tv-apps-private\n\n应用提供频道目录与播放入口。节目、地区、网络和电视解码能力可能影响播放。每个频道的来源可在播放菜单中查看。");
            action("打开公开频道库","浏览器查看维护记录",()->openWeb("https://github.com/BenEcon/tv-channels"));
        }
    }
    private void choice(String title,String detail,String id,String selected,Runnable action) {
        row(title,detail,id.equals(selected)?"✓ 已选":"选择",action,!busy&&!CatalogStore.isUpdating());
    }
    private String softwareSource(){return MaintenanceChannel.selected(this,MaintenanceChannel.UPDATE_SOURCE);}
    private void softwareSource(String value) {
        MaintenanceApp.preferences(this).edit().putString(MaintenanceChannel.UPDATE_SOURCE,value).apply();
        message="软件更新来源已设为"+UpdateSources.name(value);render();focusContent();
    }
    private void reportDestination(String value) {
        MaintenanceApp.preferences(this).edit().putString(MaintenanceChannel.REPORT_SOURCE,value).apply();
        message="新报告将发送到"+MaintenanceChannel.label(value);render();focusContent();
    }
    private boolean authorized(){return MaintenanceApp.preferences(this).getBoolean("github_opt_in",false)&&!MaintenanceApp.preferences(this).getString("token","").isEmpty();}
    private void saveAuthorization(String input) {
        try{
            String token=input.trim();
            if(token.startsWith("{")){
                JSONObject config=new JSONObject(token);
                if(!"BenEcon/tv-apps-private".equals(config.getString("repository")))throw new IOException();
                token=config.getString("token").trim();
            }
            if(!token.matches("(github_pat_[A-Za-z0-9_]{20,}|ghp_[A-Za-z0-9]{20,})")||token.length()>4096)throw new IOException();
            if(!MaintenanceApp.preferences(this).edit().putString("token",token).putBoolean("github_opt_in",true).commit())throw new IOException();
            message="授权已保存在本机；权限将在请求时验证";
            if("auth-edit".equals(page))onBackPressed();else{render();focusContent();}
        }catch(Exception e){status.setText("授权保存失败，请检查文件、仓库和 token 格式。");}
    }
    private void importAuthorization(){
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),IMPORT_AUTH);}
        catch(Exception e){status.setText("设备不支持文件选择，请填写授权。");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request == UpdateInstaller.REQUEST_INSTALL) {
            UpdateInstaller.close(this);
            return;
        }
        if(request!=IMPORT_AUTH||result!=RESULT_OK||data==null||data.getData()==null)return;
        final Uri uri=data.getData();busy("正在读取本机授权文件…");
        worker.execute(()->{try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException();
                byte[] buffer=new byte[1024];int n;
                while((n=in.read(buffer))!=-1){if(bytes.size()+n>16384)throw new IOException();bytes.write(buffer,0,n);}
            }
            final String text=bytes.toString("UTF-8");
            runOnUiThread(()->{if(!destroyed){busy=false;message="";render();saveAuthorization(text);}});
        }catch(Exception e){failure(new IOException("授权文件读取失败，请使用本机 JSON 文件。"));}});
    }
    private void catalogSource(String value,String custom) {
        try{store.selectSource(value,custom);message="频道数据库来源已设为"+store.sourceName();onBackPressed();}
        catch(Exception e){message=e.getMessage();status.setText(message);}
    }
    private void busy(String text){busy=true;message=text;render();}
    private void complete(String text){busy=false;message=text;render();focusContent();}
    private void failure(Exception error){runOnUiThread(()->{if(!destroyed)complete("操作未完成 · "+MaintenanceApp.redact(error.getMessage()));});}
    private void updateCatalog() {
        if(busy)return;busy("正在从"+store.sourceName()+"更新频道库…");
        worker.execute(()->{try{
            boolean changed=store.update();Catalog c=store.load();
            runOnUiThread(()->{if(!destroyed)complete((changed?"频道库已更新":"已是当前可用频道库")+" · 版本 "+c.revision+" · "+c.channels.size()+" 台");});
        }catch(Exception e){failure(e);}});
    }
    private void checkUpdate() {
        if(busy)return;
        final MaintenanceChannel client;
        try{client=new MaintenanceChannel(this,softwareSource());}
        catch(Exception e){status.setText(MaintenanceApp.redact(e.getMessage()));return;}
        busy("正在从"+MaintenanceChannel.label(client.source)+"检查软件更新…");
        worker.execute(()->{try{
            JSONObject update=client.check();boolean newer=update.getInt("versionCode")>code();
            runOnUiThread(()->{if(!destroyed){busy=false;
                if(newer){pendingUpdate=update;updateClient=client;message="已找到经过校验的更新清单";go("download");}
                else complete("当前已是最新版本 "+version());
            }});
        }catch(Exception e){failure(e);}});
    }
    private void download() {
        if(busy||pendingUpdate==null||updateClient==null)return;
        final JSONObject update=pendingUpdate;final MaintenanceChannel client=updateClient;busy("正在从"+MaintenanceChannel.label(client.source)+"下载并验证安装包…");
        worker.execute(()->{try{
            File apk=client.download(update);
            runOnUiThread(()->{if(!destroyed){pendingInstall=apk;pages.clear();page="software";complete("下载和原签名验证通过");install();}});
        }catch(Exception e){failure(e);}});
    }
    private void install() {
        try {
            message = UpdateInstaller.open(this, pendingInstall);
        } catch (ActivityNotFoundException error) {
            message = "电视未提供可用的安装界面，请用 U 盘覆盖安装。";
        } catch (Exception error) {
            message = "无法打开系统安装器，请检查电视的安装权限，或用 U 盘覆盖安装。";
        }
        status.setText(message);
    }
    private String pendingReport(){return MaintenanceApp.preferences(this).getString("pending_report","");}
    private void previewReport() {
        try{
            if(draft.trim().isEmpty()){status.setText("请先填写问题描述。");return;}
            reportCrash=MaintenanceApp.preferences(this).getString("crash","");
            reportSource=MaintenanceChannel.selected(this,MaintenanceChannel.REPORT_SOURCE);
            reportVersion=code();reportId=UUID.randomUUID().toString();
            reportBody=MaintenanceApp.redact("应用：看电视\n包名："+getPackageName()+"\n版本："+version()+" ("+reportVersion+")"
                +"\nAndroid："+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT+"\n设备："+Build.MANUFACTURER+" "+Build.MODEL
                +"\n\n问题描述：\n"+draft+(reportCrash.isEmpty()?"":"\n\n最近崩溃（类型与调用栈）：\n"+reportCrash));
            go("preview");
        }catch(Exception e){status.setText("无法生成报告，请重试。");}
    }
    private void retryReport() {
        try{JSONObject saved=new JSONObject(pendingReport());reportId=saved.getString("requestId");
            reportBody=MaintenanceApp.redact(saved.getString("body"));reportCrash=saved.optString("crash");
            reportVersion=saved.getInt("versionCode");
            reportSource=MaintenanceChannel.valid(saved.optString("source",MaintenanceChannel.SERVER));go("preview");
        }catch(Exception e){status.setText("没有可重试的报告，请重新填写。");}
    }
    private void sendReport() {
        if(busy)return;
        final String id=reportId,body=reportBody,crash=reportCrash,source=reportSource;final int version=reportVersion;
        try{
            String existing=pendingReport();
            if(!existing.isEmpty()&&!id.equals(new JSONObject(existing).optString("requestId"))) {
                status.setText("另有待发送报告，请返回预览原报告。");return;
            }
            String saved=new JSONObject().put("source",source).put("requestId",id).put("body",body).put("crash",crash).put("versionCode",version).toString();
            if(!MaintenanceApp.preferences(this).edit().putString("pending_report",saved).commit())throw new IOException("报告暂存失败");
        }catch(Exception e){status.setText("报告暂存失败，请检查存储空间。");return;}
        final MaintenanceChannel client;
        try{client=new MaintenanceChannel(this,source);}catch(Exception e){status.setText(MaintenanceApp.redact(e.getMessage()));return;}
        busy("正在向"+MaintenanceChannel.label(source)+"发送您确认的报告…");
        worker.execute(()->{try{
            String number=client.report(id,crash.isEmpty()?"使用问题报告":"崩溃报告",body,version);
            if(!pendingReport().isEmpty()&&id.equals(new JSONObject(pendingReport()).optString("requestId")))
                MaintenanceApp.preferences(this).edit().remove("pending_report").commit();
            if(!crash.isEmpty()&&crash.equals(MaintenanceApp.preferences(this).getString("crash","")))
                MaintenanceApp.preferences(this).edit().remove("crash").remove("crash_time").commit();
            runOnUiThread(()->{if(!destroyed){draft="";pages.clear();page="feedback";complete("报告已保存到"+MaintenanceChannel.label(source)+"，编号："+number);}});
        }catch(Exception e){failure(e);}});
    }
    private void openWeb(String url) {
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(ActivityNotFoundException e){message="未找到浏览器，可复制地址后在电脑访问。";status.setText(message);}
    }
    private void copy(String name,String url) {
        ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(name,url));
        message="地址已复制";status.setText(message);
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putString("page",page);state.putString("draft",draft);state.putStringArrayList("pages",pages);
    }
    @Override protected void onDestroy(){destroyed=true;worker.shutdownNow();super.onDestroy();}
}
