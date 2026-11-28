package app.publictv.tv;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private CatalogStore store;
    private Catalog catalog;
    private GridView grid;
    private TextView heading, footer, empty, summary, detailTitle, detailMeta;
    private LinearLayout navigation;
    private Button updateButton, resumeButton, clearButton;
    private String selectedId = "";
    private String group = "全部频道", query = "";
    private final ArrayList<Catalog.Channel> visible = new ArrayList<Catalog.Channel>();
    private final Handler main = new Handler();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private boolean updating, destroyed;
    private ChannelAdapter adapter;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(1024, 1024);
        store = new CatalogStore(this);
        if (state != null) { group = state.getString("group", "全部频道"); query = state.getString("query", ""); selectedId=state.getString("selected",""); }
        buildUi();
        try { catalog = store.load(); navigation(); refresh(); }
        catch (Exception e) { footer.setText("频道库无法读取：" + e.getMessage()); }
    }
    @Override protected void onResume() {
        super.onResume();
        if (catalog != null) refresh();
        long elapsed = System.currentTimeMillis() - store.prefs().getLong("checked_at", 0);
        if (store.prefs().getBoolean("auto_update", true) && (elapsed < 0 || elapsed > 12 * 60 * 60 * 1000L)) update();
    }
    private int dp(int n) { return TvUi.dp(this,n); }
    private void buildUi() {
        LinearLayout root = TvUi.vertical(this); root.setBackgroundColor(TvUi.BACKGROUND);
        root.setPadding(dp(28),dp(20),dp(28),dp(12)); setContentView(root);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this); logo.setImageResource(R.mipmap.ic_launcher);
        top.addView(logo,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView brand = TvUi.text(this,"看电视",28,TvUi.TEXT); brand.setTypeface(null,1);
        brand.setPadding(dp(12),0,0,0);
        top.addView(brand,new LinearLayout.LayoutParams(0,dp(52),1));
        addTop(top,"搜索",v -> search());
        updateButton = addTop(top,"更新频道",v -> update());
        addTop(top,"设置",v -> settings());
        root.addView(top);
        summary = TvUi.text(this,"正在读取频道库",13,TvUi.MUTED);
        root.addView(summary,new LinearLayout.LayoutParams(-1,dp(30)));
        View rule = new View(this); rule.setBackgroundColor(TvUi.PANEL);
        root.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
        LinearLayout body = new LinearLayout(this);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1,0,1); bodyParams.topMargin=dp(12);
        root.addView(body,bodyParams);
        ScrollView navScroll = new ScrollView(this); navScroll.setFillViewport(true);
        navScroll.setVerticalScrollBarEnabled(false);
        navigation = TvUi.vertical(this); navScroll.addView(navigation);
        body.addView(navScroll,new LinearLayout.LayoutParams(dp(150),-1));
        LinearLayout content = TvUi.vertical(this);
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(0,-1,1); contentParams.leftMargin=dp(22);
        body.addView(content,contentParams);
        LinearLayout headingRow = new LinearLayout(this); headingRow.setGravity(Gravity.CENTER_VERTICAL);
        heading = TvUi.text(this,"全部频道",22,TvUi.TEXT); heading.setTypeface(null,1);
        heading.setSingleLine(); heading.setEllipsize(TextUtils.TruncateAt.END);
        headingRow.addView(heading,new LinearLayout.LayoutParams(0,dp(44),1));
        clearButton=TvUi.button(this,"清除搜索");
        clearButton.setOnClickListener(v -> {query="";selectedId="";refresh();grid.requestFocus();});
        headingRow.addView(clearButton,new LinearLayout.LayoutParams(-2,dp(38)));
        content.addView(headingRow,new LinearLayout.LayoutParams(-1,dp(48)));
        FrameLayout listContainer = new FrameLayout(this);
        content.addView(listContainer,new LinearLayout.LayoutParams(-1,0,1));
        grid = new GridView(this);
        int width=getResources().getConfiguration().screenWidthDp;
        grid.setNumColumns(width>=1100?4:width>=760?3:2);
        grid.setHorizontalSpacing(dp(12)); grid.setVerticalSpacing(dp(12));
        grid.setVerticalScrollBarEnabled(false);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        adapter = new ChannelAdapter(); grid.setAdapter(adapter);
        listContainer.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        empty = TvUi.text(this,"没有匹配频道\n播放时按菜单键可收藏频道",18,TvUi.MUTED);
        empty.setGravity(Gravity.CENTER); listContainer.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        grid.setEmptyView(empty);
        grid.setOnItemClickListener((p,v,position,id) -> play(visible.get(position).id));
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> p) {}
            public void onItemSelected(AdapterView<?> p,View v,int position,long id) {
                if(position>=0 && position<visible.size()) showDetail(visible.get(position));
            }
        });
        grid.setOnKeyListener((v,key,event) -> {
            if(key==KeyEvent.KEYCODE_DPAD_LEFT && event.getAction()==KeyEvent.ACTION_DOWN &&
                    (grid.getSelectedItemPosition()<0 || grid.getSelectedItemPosition()%grid.getNumColumns()==0)) {
                for(int i=0;i<navigation.getChildCount();i++) {
                    View nav=navigation.getChildAt(i);
                    if(group.equals(nav.getTag())) {nav.requestFocus();return true;}
                }
            }
            return false;
        });
        grid.setOnItemLongClickListener((p,v,position,id) -> {
            Catalog.Channel c = visible.get(position);
            selectedId=c.id; store.toggleFavorite(c.id); refresh(); return true;
        });
        LinearLayout detail=TvUi.vertical(this); detail.setPadding(0,dp(10),0,0);
        detailTitle=TvUi.text(this,"选择频道",17,TvUi.TEXT);
        detailTitle.setSingleLine(); detailTitle.setEllipsize(TextUtils.TruncateAt.END);
        detailMeta=TvUi.text(this,"确定播放 · 长按确定收藏",12,TvUi.MUTED);
        detail.addView(detailTitle,new LinearLayout.LayoutParams(-1,dp(26)));
        detail.addView(detailMeta,new LinearLayout.LayoutParams(-1,dp(24)));
        content.addView(detail,new LinearLayout.LayoutParams(-1,dp(62)));
        footer = TvUi.text(this,"正在读取频道库…",12,TvUi.MUTED);
        root.addView(footer,new LinearLayout.LayoutParams(-1,dp(30)));
        root.addView(TvUi.text(this,"方向键选台   确定播放   长按确定收藏   播放时上下换台",12,TvUi.MUTED));
    }
    private Button addTop(LinearLayout parent, String text, View.OnClickListener listener) {
        Button b = TvUi.button(this,text); b.setOnClickListener(listener);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2,dp(44)); p.leftMargin=dp(10);
        parent.addView(b,p); return b;
    }
    private void navigation() {
        navigation.removeAllViews();
        resumeButton = TvUi.button(this,"继续观看");
        resumeButton.setOnClickListener(v -> play(store.prefs().getString("last_channel",catalog.channels.get(0).id)));
        addNav(resumeButton);
        Button official=TvUi.button(this,"央视官网 ↗");
        official.setOnClickListener(v -> officialChannels(""));
        official.setVisibility(catalog.webChannels.isEmpty()?View.GONE:View.VISIBLE);
        addNav(official);
        LinkedHashSet<String> groups = new LinkedHashSet<String>();
        groups.add("全部频道"); groups.add("我的收藏");
        for (Catalog.Channel c : catalog.channels) groups.add(c.group);
        if (!groups.contains(group)) group = "全部频道";
        for (String name : groups) {
            Button b = TvUi.button(this,name); b.setTag(name);
            b.setOnClickListener(v -> { group=name; query=""; selectedId=""; refresh(); grid.requestFocus(); });
            b.setOnKeyListener((v,key,event) -> {
                if(key==KeyEvent.KEYCODE_DPAD_RIGHT && event.getAction()==KeyEvent.ACTION_DOWN &&
                        !visible.isEmpty()) {grid.requestFocus();return true;}
                return false;
            });
            addNav(b);
        }
    }
    private void addNav(Button b) {
        b.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL); b.setTextSize(15);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,dp(44)); p.bottomMargin=dp(8);
        navigation.addView(b,p);
    }
    private void refresh() {
        visible.clear();
        String needle = query.toLowerCase(Locale.ROOT).replace("-","").replace(" ","");
        for (Catalog.Channel c : catalog.channels) {
            boolean selected = "全部频道".equals(group) || c.group.equals(group)
                    || ("我的收藏".equals(group) && store.favorite(c.id));
            if (selected && ((c.name+c.aliases).toLowerCase(Locale.ROOT).replace("-","").replace(" ","").contains(needle) || c.region.contains(query)
                    || String.valueOf(c.number).equals(query))) visible.add(c);
        }
        for (int i=0;i<navigation.getChildCount();i++) {
            View v=navigation.getChildAt(i); v.setActivated(group.equals(v.getTag()));
        }
        heading.setText((query.isEmpty()?group:"搜索："+query)+"  ·  "+visible.size()+" 台");
        clearButton.setVisibility(query.isEmpty()?View.GONE:View.VISIBLE);
        resumeButton.setEnabled(store.prefs().contains("last_channel"));
        resumeButton.setAlpha(resumeButton.isEnabled()?1f:.4f);
        summary.setText(catalog.channels.size()+" 个直播频道  ·  "+catalog.webChannels.size()+" 个央视官网入口");
        empty.setText("我的收藏".equals(group)?"还没有收藏\n选中频道，长按确定即可收藏":"没有匹配频道\n试试频道名称、省份或编号");
        adapter.notifyDataSetChanged();
        int selected=0;
        for(int i=0;i<visible.size();i++) if(visible.get(i).id.equals(selectedId)) {selected=i;break;}
        if(!visible.isEmpty()) {grid.setSelection(selected);showDetail(visible.get(selected));}
        else {detailTitle.setText("暂无频道");detailMeta.setText("可以切换分类或清除搜索");}
        if (!updating) footer.setText("频道库 "+catalog.revision+"  ·  "+catalog.channels.size()+" 台  ·  "+catalog.updatedAt.substring(0,Math.min(10,catalog.updatedAt.length())));
    }
    private void showDetail(Catalog.Channel c) {
        selectedId=c.id;
        detailTitle.setText(c.name+(store.favorite(c.id)?"  ★":""));
        detailMeta.setText(c.region+" · "+c.streams.size()+" 条线路 · 确定播放");
    }
    private void play(String id) {
        if (catalog != null) startActivity(new Intent(this,PlayerActivity.class).putExtra("channel",id));
    }
    private void officialChannels(String search) {
        ArrayList<Catalog.WebChannel> matches=new ArrayList<Catalog.WebChannel>();
        String needle=search.toLowerCase(Locale.ROOT).replace("-","").replace(" ","");
        for(Catalog.WebChannel c:catalog.webChannels)
            if((c.name+c.aliases).toLowerCase(Locale.ROOT).replace("-","").replace(" ","").contains(needle)) matches.add(c);
        if(matches.isEmpty()) return;
        String[] names=new String[matches.size()];
        for(int i=0;i<names.length;i++) names[i]=matches.get(i).name+"  · 官网 ↗";
        new AlertDialog.Builder(this).setTitle("央视官网 · 浏览器观看")
                .setItems(names,(d,w) -> openOfficial(matches.get(w))).setNegativeButton("返回",null).show();
    }
    private void openOfficial(Catalog.WebChannel c) {
        new AlertDialog.Builder(this).setTitle(c.name+" · 官方网页")
                .setMessage("将用系统浏览器打开央视官网直播页。\nAndroid 4.4 的旧浏览器可能无法播放。\n\n"+c.url)
                .setPositiveButton("打开官网",(d,w) -> {
                    try {startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(c.url)).addCategory(Intent.CATEGORY_BROWSABLE));}
                    catch(ActivityNotFoundException e) {
                        new AlertDialog.Builder(this).setTitle("未找到浏览器")
                                .setMessage("可在手机或电脑打开：\n"+c.url).setPositiveButton("知道了",null).show();
                    }
                }).setNeutralButton("复制网址",(d,w) -> {
                    ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE))
                            .setPrimaryClip(ClipData.newPlainText(c.name,c.url));
                    Toast.makeText(this,"官网网址已复制",Toast.LENGTH_SHORT).show();
                }).setNegativeButton("返回",null).show();
    }
    private void update() {
        if (updating) return;
        updating=true; updateButton.setEnabled(false); footer.setText("正在从 GitHub 更新频道库…");
        worker.execute(() -> {
            String message; Catalog loaded=null;
            try { boolean changed=store.update(); loaded=store.load(); message=changed?"频道库已更新":"已是当前可用版本"; }
            catch (Exception e) { message="更新未完成，继续使用本地频道库 · "+e.getMessage(); }
            final String result=message; final Catalog next=loaded;
            main.post(() -> {
                if (destroyed) return;
                updating=false; updateButton.setEnabled(true);
                if (next!=null) {
                    boolean navFocused=navigation.hasFocus();
                    catalog=next; navigation(); refresh();
                    if(navFocused) for(int i=0;i<navigation.getChildCount();i++) {
                        View nav=navigation.getChildAt(i);if(group.equals(nav.getTag())) {nav.requestFocus();break;}
                    }
                }
                footer.setText(result);
            });
        });
    }
    private void search() {
        final EditText input = new EditText(this); input.setSingleLine(); input.setText(query);
        input.setHint("如：中央一台、浙江、频道编号");
        new AlertDialog.Builder(this).setTitle("搜索频道").setView(input)
                .setPositiveButton("搜索",(d,w) -> {
                    query=input.getText().toString().trim(); group="全部频道"; selectedId=""; refresh(); grid.requestFocus();
                    if(visible.isEmpty()&&!query.isEmpty()) officialChannels(query);
                })
                .setNegativeButton("取消",null).show();
    }
    private void settings() {
        final String[] labels={"自动更新："+(store.prefs().getBoolean("auto_update",true)?"已开启":"已关闭"),
                "修改频道库地址","恢复 GitHub 默认地址","关于与来源"};
        new AlertDialog.Builder(this).setTitle("设置").setItems(labels,(d,w) -> {
            if ((w==1 || w==2) && updating) { Toast.makeText(this,"请等待本次更新结束",Toast.LENGTH_SHORT).show(); return; }
            if (w==0) { store.prefs().edit().putBoolean("auto_update",!store.prefs().getBoolean("auto_update",true)).apply(); settings(); }
            if (w==1) editSource();
            if (w==2) { store.prefs().edit().remove("catalog_url").apply(); update(); }
            if (w==3) new AlertDialog.Builder(this).setTitle("看电视 1.1 · Android 4.4+")
                    .setMessage("频道维护：github.com/BenEcon/tv-channels\n\n首次安装带有默认频道库；每12小时在打开应用时检查更新，也可手动更新。频道库更新不升级APK。\n\n播放时菜单 → 频道信息，可查看来源。节目、地区、网络和电视解码能力可能影响播放。")
                    .setPositiveButton("知道了",null).show();
        }).show();
    }
    private void editSource() {
        if (updating) { Toast.makeText(this,"请等待本次更新结束",Toast.LENGTH_SHORT).show(); return; }
        EditText input=new EditText(this); input.setSingleLine(); input.setText(store.prefs().getString("catalog_url",CatalogStore.DEFAULT_URL));
        final AlertDialog dialog=new AlertDialog.Builder(this).setTitle("HTTPS 频道库地址")
                .setView(input).setPositiveButton("保存并更新",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            try { String url=Catalog.url(input.getText().toString().trim(),true);
                store.prefs().edit().putString("catalog_url",url).apply(); dialog.dismiss(); update();
            } catch(Exception e) { input.setError(e.getMessage()); }
        })); dialog.show();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putString("group",group); state.putString("query",query); state.putString("selected",selectedId);
    }
    @Override protected void onDestroy() { destroyed=true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); super.onDestroy(); }
    private final class ChannelAdapter extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Object getItem(int p){return visible.get(p);}
        public long getItemId(int p){return visible.get(p).number;}
        public View getView(int position,View recycled,android.view.ViewGroup parent) {
            LinearLayout card;
            if (recycled==null) {
                card=TvUi.vertical(MainActivity.this); card.setBackground(TvUi.focus());
                card.setPadding(dp(15),dp(12),dp(15),dp(12));
                card.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,dp(112)));
                card.addView(TvUi.tileText(MainActivity.this,11,TvUi.ACCENT));
                TextView name=TvUi.tileText(MainActivity.this,18,TvUi.TEXT);
                name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END); name.setTypeface(null,1);
                card.addView(name,new LinearLayout.LayoutParams(-1,0,1));
                card.addView(TvUi.tileText(MainActivity.this,12,TvUi.MUTED));
            } else card=(LinearLayout)recycled;
            Catalog.Channel c=visible.get(position);
            ((TextView)card.getChildAt(0)).setText(String.format(Locale.ROOT,"%03d · 直播",c.number)+(store.favorite(c.id)?"   ★":""));
            ((TextView)card.getChildAt(1)).setText(c.name);
            ((TextView)card.getChildAt(2)).setText(c.region+" · "+c.group);
            return card;
        }
    }
}
