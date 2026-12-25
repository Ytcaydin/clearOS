package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** V5 main experience: a real tabbed dashboard, controlled review and offline scans. */
public final class MainActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancel=new AtomicBoolean(false);
    private final Set<String> picked=new HashSet<>();
    private List<SafeScanner.Candidate> candidates=new ArrayList<>();
    private SafeScanner.Type filter=null;
    private int tab=0, pageSize=70, mapPage=12, generation=0;
    private boolean scanning=false;
    private long scanned=0;
    private String progress="Hazır";
    private LinearLayout root, content, navigation;
    private ScrollView scroll;
    private TextView title;

    // Quarantine size is read from shared storage (one metadata file per entry over FUSE), so it is
    // computed off the UI thread and cached; home() only displays the last known value.
    private final ExecutorService stats=Executors.newSingleThreadExecutor();
    private volatile long quarantinedBytes=-1;
    /** Timestamp of the oldest quarantined file, 0 when empty/unknown. */
    private volatile long quarantineOldest=0;
    private final AtomicBoolean statsRunning=new AtomicBoolean(false);

    @Override public void onCreate(Bundle state) {super.onCreate(state); buildShell();render();
        try{InstallWatchService.ensure(this);}catch(Exception ignored){}}
    @Override public void onResume() {super.onResume();if(root!=null){render();refreshQuarantineStats();}}
    @Override public void onDestroy() {cancel.set(true);generation++;io.shutdownNow();stats.shutdownNow();super.onDestroy();}

    private void refreshQuarantineStats() {
        if(!statsRunning.compareAndSet(false,true))return;
        try {
            stats.execute(()->{
                long bytes=0,oldest=0;
                try{for(TrashStore.Entry e:new QuarantineManager(StorageRoots.available(this)).list()){
                        bytes+=e.size;if(oldest==0||e.timestamp<oldest)oldest=e.timestamp;}}
                catch(Exception e){bytes=-1;oldest=0;}
                long value=bytes,first=oldest;
                runOnUiThread(()->{statsRunning.set(false);if(isDestroyed())return;
                    boolean changed=value!=quarantinedBytes||first!=quarantineOldest;
                    quarantinedBytes=value;quarantineOldest=first;
                    if(changed&&tab==0)render();});
            });
        } catch(java.util.concurrent.RejectedExecutionException e){statsRunning.set(false);}
    }

    private void buildShell() {
        root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,in)->{
            Insets bars=in.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(bars.left,bars.top,bars.right,bars.bottom);return in;
        });
        setContentView(root);
        LinearLayout header=ModernUi.column(this);
        header.setPadding(ModernUi.dp(this,22),ModernUi.dp(this,20),ModernUi.dp(this,22),ModernUi.dp(this,16));
        title=ModernUi.pageTitle(this,"ClearOS");header.addView(title);
        header.addView(ModernUi.label(this,"V6.2 · Çevrimdışı · Temizlik ve güvenlik",10,ModernUi.FAINT),ModernUi.space(this,-1,-2,8));
        root.addView(header);
        scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);
        content=ModernUi.column(this);content.setPadding(ModernUi.dp(this,18),0,ModernUi.dp(this,18),ModernUi.dp(this,24));
        scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        navigation=ModernUi.row(this);
        android.graphics.drawable.GradientDrawable navLine=new android.graphics.drawable.GradientDrawable();
        navLine.setColor(ModernUi.BG);navLine.setStroke(ModernUi.dp(this,1),ModernUi.DIVIDER);
        int o=-ModernUi.dp(this,2);
        navigation.setBackground(new android.graphics.drawable.InsetDrawable(navLine,o,0,o,o));
        navigation.setPadding(ModernUi.dp(this,4),ModernUi.dp(this,6),ModernUi.dp(this,4),ModernUi.dp(this,6));
        root.addView(navigation);
    }
    private void render() {
        if(content==null)return;
        int y=scroll.getScrollY();content.removeAllViews();
        title.setText(new String[]{"ClearOS","Temizlik","Medya","Analiz","Araçlar"}[tab]);
        if(tab==0)home();else if(tab==1)clean();else if(tab==2)media();else if(tab==3)analysis();else tools();
        nav();scroll.post(()->scroll.scrollTo(0,y));
    }
    private void change(int n) {tab=n;pageSize=70;scroll.scrollTo(0,0);render();}
    private void nav() {
        navigation.removeAllViews();
        String[] names={"Ana Sayfa","Temizlik","Medya","Analiz","Araçlar"};
        for(int i=0;i<names.length;i++) {
            final int to=i;boolean active=i==tab;
            LinearLayout tile=ModernUi.column(this);tile.setGravity(Gravity.CENTER);
            tile.addView(new ModernUi.NavIcon(this,i,active),new LinearLayout.LayoutParams(ModernUi.dp(this,26),ModernUi.dp(this,26)));
            TextView label=ModernUi.label(this,names[i].equals("Ana Sayfa")?"Ana":names[i],9,active?ModernUi.TEXT:ModernUi.MUTED);
            label.setLetterSpacing(.08f);label.setGravity(Gravity.CENTER);tile.addView(label,ModernUi.space(this,-1,-2,5));
            View marker=ModernUi.dot(this,active?ModernUi.ACCENT:0x00000000,4);
            LinearLayout.LayoutParams mp=(LinearLayout.LayoutParams)marker.getLayoutParams();mp.topMargin=ModernUi.dp(this,5);
            tile.addView(marker,mp);
            navigation.addView(tile,new LinearLayout.LayoutParams(0,ModernUi.dp(this,64),1));
            tile.setClickable(true);tile.setFocusable(true);
            tile.setContentDescription(names[i]+(active?", seçili sekme":" sekmesine git"));
            tile.setOnClickListener(x->change(to));
        }
    }
    private void add(View v,int margin) {ModernUi.attach(content,v,this,margin);}
    private void section(String heading,String sub,int top) {add(ModernUi.section(this,heading,sub),top);}
    private long[] storage() {
        try {StatFs stat=new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            long total=stat.getTotalBytes(),free=stat.getAvailableBytes();return new long[]{total,total-free,free};}
        catch(Exception e){return new long[]{0,0,0};}
    }
    private long suggested() {long bytes=0;for(SafeScanner.Candidate c:candidates)if(c.suggested)bytes+=c.size;return bytes;}
    private long lastSuggested() {return getSharedPreferences("last_scan",0).getLong("suggested",0);}
    private int lastFound() {return getSharedPreferences("last_scan",0).getInt("found",0);}
    private void statBox(LinearLayout row,String number,String label,int accent) {statBox(row,number,label);}
    private void statBox(LinearLayout row,String number,String label) {
        LinearLayout box=ModernUi.card(this);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        if(row.getChildCount()>0)p.leftMargin=ModernUi.dp(this,10);
        row.addView(box,p);box.addView(ModernUi.label(this,label,10,ModernUi.MUTED));
        TextView value=ModernUi.text(this,number,19,ModernUi.TEXT,true);value.setSingleLine(true);
        box.addView(value,ModernUi.space(this,-1,-2,10));
    }
    private void home() {
        long[] s=storage();long used=s[1],total=s[0];
        float percent=total==0?0:used/(float)total;
        // Hero: reclaimable size, big and light, with the red status dot.
        LinearLayout hero=ModernUi.column(this);hero.setPadding(ModernUi.dp(this,2),0,0,0);
        LinearLayout tag=ModernUi.row(this);
        tag.addView(ModernUi.dot(this,ModernUi.ACCENT,8));
        TextView tagText=ModernUi.label(this,"Temizlenebilir",11,ModernUi.MUTED);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2,-2);tp.leftMargin=ModernUi.dp(this,8);tag.addView(tagText,tp);
        hero.addView(tag);
        String reclaim=ModernUi.bytes(candidates.isEmpty()?lastSuggested():suggested());
        int cut=reclaim.lastIndexOf(' ');
        LinearLayout figure=ModernUi.row(this);figure.setGravity(Gravity.BOTTOM);
        figure.addView(ModernUi.figure(this,cut>0?reclaim.substring(0,cut):reclaim,68,ModernUi.TEXT));
        if(cut>0){TextView unit=ModernUi.figure(this,reclaim.substring(cut+1),24,ModernUi.MUTED);
            LinearLayout.LayoutParams up=new LinearLayout.LayoutParams(-2,-2);up.leftMargin=ModernUi.dp(this,8);
            up.bottomMargin=ModernUi.dp(this,8);figure.addView(unit,up);}
        hero.addView(figure,ModernUi.space(this,-1,-2,10));
        long when=getSharedPreferences("last_scan",0).getLong("when",0);
        int found=candidates.isEmpty()?lastFound():candidates.size();
        hero.addView(ModernUi.label(this,when==0?"Henüz tamamlanan tarama yok":
                "Son tarama "+new java.text.SimpleDateFormat("dd.MM · HH:mm",Locale.getDefault()).format(new java.util.Date(when))+
                " · "+found+" sonuç",10,ModernUi.MUTED),ModernUi.space(this,-1,-2,12));
        long reviewable=candidates.isEmpty()?getSharedPreferences("last_scan",0).getLong("reviewable",0)
                :candidates.stream().mapToLong(c->c.size).sum();
        if(reviewable>0){
            // The big figure counts only safe auto-suggestions; show what the scan really found.
            TextView more=ModernUi.text(this,"+ "+ModernUi.bytes(reviewable)+" incelemeni bekliyor  ›",14,ModernUi.TEXT,false);
            more.setPadding(0,ModernUi.dp(this,8),0,ModernUi.dp(this,8));
            more.setOnClickListener(v->change(1));
            more.setContentDescription(ModernUi.bytes(reviewable)+" incelemeni bekliyor. Temizlik ekranını aç.");
            hero.addView(more,ModernUi.space(this,-1,-2,4));
        }
        add(hero,14);
        // Storage as a dot bar.
        LinearLayout disk=ModernUi.column(this);disk.setPadding(ModernUi.dp(this,2),0,ModernUi.dp(this,2),0);
        LinearLayout diskHead=ModernUi.row(this);
        diskHead.addView(ModernUi.label(this,"Depolama",11,ModernUi.MUTED),new LinearLayout.LayoutParams(0,-2,1));
        diskHead.addView(ModernUi.label(this,String.format(Locale.getDefault(),"%%%d · %s / %s",Math.round(percent*100),
                ModernUi.bytes(used),ModernUi.bytes(total)),11,ModernUi.TEXT));
        disk.addView(diskHead);
        disk.addView(new ModernUi.DotBar(this,percent),ModernUi.space(this,-1,-2,12));
        add(disk,26);
        LinearLayout counters=ModernUi.row(this);
        statBox(counters,quarantinedBytes<0?"…":ModernUi.bytes(quarantinedBytes),"Karantina");
        statBox(counters,ModernUi.bytes(s[2]),"Boş alan");
        statBox(counters,ModernUi.bytes(ActionLog.freedTotal(this)),"Açılan alan");
        add(counters,22);
        if(scanning){
            LinearLayout live=ModernUi.card(this);
            LinearLayout lr=ModernUi.row(this);lr.addView(ModernUi.dot(this,ModernUi.ACCENT,8));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=ModernUi.dp(this,8);
            lr.addView(ModernUi.label(this,"Dosyalar taranıyor",11,ModernUi.MUTED),lp);live.addView(lr);
            live.addView(ModernUi.figure(this,String.format(Locale.getDefault(),"%,d",scanned),44,ModernUi.TEXT),ModernUi.space(this,-1,-2,10));
            TextView where=ModernUi.label(this,progress,10,ModernUi.MUTED);where.setAllCaps(false);where.setSingleLine(true);
            where.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);live.addView(where,ModernUi.space(this,-1,-2,8));
            add(live,20);
        }
        android.widget.Button btn=ModernUi.button(this,scanning?"Durdur":"Taramayı başlat",!scanning);
        add(btn,scanning?12:22);btn.getLayoutParams().height=ModernUi.dp(this,54);
        btn.setOnClickListener(v->{if(scanning)cancel.set(true);else startScan();});
        if(!scanning)add(ModernUi.muted(this,"Dosyalar sen seçmeden silinmez; seçtiklerin önce karantinaya alınır.",12),10);
        long waitingDays=quarantineOldest>0?(System.currentTimeMillis()-quarantineOldest)/86_400_000L:0;
        if(quarantinedBytes>0&&waitingDays>=7){
            LinearLayout remind=ModernUi.card(this);
            LinearLayout rh=ModernUi.row(this);rh.addView(ModernUi.dot(this,ModernUi.ACCENT,8));
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.leftMargin=ModernUi.dp(this,8);
            rh.addView(ModernUi.label(this,"Karantina bekliyor",10,ModernUi.MUTED),rp);remind.addView(rh);
            remind.addView(ModernUi.text(this,ModernUi.bytes(quarantinedBytes)+" · "+waitingDays+" gündür",18,ModernUi.TEXT,true),
                    ModernUi.space(this,-1,-2,10));
            remind.addView(ModernUi.muted(this,"Karantinadaki dosyalar yer kaplamaya devam ediyor. Kontrol edip kalıcı silersen bu alan boşalır.",12),
                    ModernUi.space(this,-1,-2,6));
            android.widget.Button open=ModernUi.button(this,"Karantinayı aç",false);
            open.setOnClickListener(v->startActivity(new Intent(this,QuarantineActivity.class)));
            remind.addView(open,ModernUi.space(this,-1,-2,14));
            add(remind,22);
        }
        section("Hızlı işlemler",null,28);
        android.content.SharedPreferences dev=getSharedPreferences("device",0);
        long trimWhen=dev.getLong("last_trim_when",0),trimFreed=dev.getLong("last_trim_freed",0);
        String trimDetail=trimWhen==0?"Tüm uygulamaların önbelleği · Shizuku gerekir"
                :"Son: "+new java.text.SimpleDateFormat("dd.MM",Locale.getDefault()).format(new java.util.Date(trimWhen))
                +(trimFreed>0?" · "+ModernUi.bytes(trimFreed)+" açıldı":" · ölçülebilir alan yok");
        add(ModernUi.actionCard(this,"⚡","Önbelleği temizle",trimDetail,
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","ultra").putExtra("run_trim",true))),6);
        android.content.SharedPreferences unused=getSharedPreferences("unused_apps",0);
        int unusedCount=unused.getInt("count",-1);
        String unusedDetail=unusedCount<0?"Uzun süredir açılmayan uygulamaları bul"
                :unusedCount==0?"Şu an uzun süredir açılmayan uygulama yok"
                :unusedCount+" uygulama · "+ModernUi.bytes(unused.getLong("bytes",0));
        add(ModernUi.actionCard(this,"⌛","Kullanılmayan uygulamalar",unusedDetail,
                ()->startActivity(new Intent(this,UnusedAppsActivity.class))),0);
        add(ModernUi.actionCard(this,"♻","Karantina", "Geri yükle veya kalıcı sil",
                ()->startActivity(new Intent(this,QuarantineActivity.class))),0);
        add(ModernUi.actionCard(this,"▤","Depolama analizi", "Klasör haritası ve geçmiş",()->change(3)),0);
        add(ModernUi.actionCard(this,"▣","Medya", "Benzer fotoğraf, video ve mesajlaşma",()->change(2)),0);
        if(!candidates.isEmpty())add(ModernUi.actionCard(this,"✓",""+candidates.size()+" tarama sonucu",
                "Sonuçları incele ve dosya seç",()->change(1)),0);
    }
    private boolean permitted() {return Environment.isExternalStorageManager();}
    private void requestPermission() {
        try {startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:"+getPackageName())));}
        catch(Exception e){startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}
    }
    private void startScan() {
        if(scanning)return;
        if(!permitted()) {new AlertDialog.Builder(this).setTitle("Dosya izni gerekli")
                .setMessage("Paylaşılan depolamayı taramak için Tüm dosyalara erişim iznini açmalısın.")
                .setPositiveButton("İzni aç",(d,w)->requestPermission()).setNegativeButton("Vazgeç",null).show();return;}
        scanning=true;cancel.set(false);scanned=0;progress="Başlıyor";int job=++generation;
        render();
        android.content.SharedPreferences p=getSharedPreferences("excluded",0);
        ExcludedPaths exclusions=new ExcludedPaths(p.getBoolean("DCIM",false),p.getBoolean("Documents",false),p.getBoolean("Download",false));
        io.execute(()->{
            SafeScanner.ScanResult result=SafeScanner.scan(StorageRoots.available(this),new SafeScanner.Progress() {
                public boolean isCancelled(){return cancel.get()||Thread.currentThread().isInterrupted();}
                public boolean exclude(File f){return exclusions.excludes(f);}
                public void onUpdate(long count,String stage){
                    runOnUiThread(()->{if(job!=generation)return;
                        scanned=count;progress=stage==null?"Kontrol ediliyor":stage;
                        if(tab==0 && count%1500==0)render();});
                }
            });
            runOnUiThread(()->{
                if(job!=generation||isDestroyed())return;scanning=false;
                if(!result.cancelled){
                    candidates=result.candidates;picked.clear();
                    getSharedPreferences("last_scan",0).edit().putInt("found",candidates.size())
                            .putLong("suggested",result.suggestedBytes).putLong("visited",result.visitedFiles)
                            .putLong("reviewable",candidates.stream().mapToLong(c->c.size).sum())
                            .putLong("when",System.currentTimeMillis()).apply();
                    saveFolderMap(result.folderBytes);
                    mapPage=12;
                    try{StorageHistory.record(this);}catch(Exception ignored){}
                    tab=1;scroll.scrollTo(0,0);
                } else progress="Tarama durduruldu";
                render();
                if(!result.cancelled && result.limited)dialog("Tarama sınırı","Güvenlik kaynak limitine ulaşıldı. Sonuçlar kısmi olabilir.");
            });
        });
    }
    private void saveFolderMap(Map<String,Long> folders) {
        List<Map.Entry<String,Long>> top=new ArrayList<>(folders.entrySet());
        top.sort((a,b)->Long.compare(b.getValue(),a.getValue()));
        org.json.JSONArray arr=new org.json.JSONArray();
        for(int i=0;i<Math.min(70,top.size());i++){
            try {org.json.JSONObject obj=new org.json.JSONObject();obj.put("path",top.get(i).getKey());
                obj.put("bytes",top.get(i).getValue());arr.put(obj);}catch(Exception ignored){}
        }
        getSharedPreferences("folder_map",0).edit().putString("json",arr.toString()).apply();
    }
    private void clean() {
        section("Temizlik merkezi",candidates.isEmpty()?"Son tarama: "+lastFound()+" sonuç · Güncel liste için tekrar tara":
                candidates.size()+" dosya bulundu · "+ModernUi.bytes(suggested())+
                " otomatik öneri · Diğerleri inceleme gerektirir",7);
        LinearLayout actions=ModernUi.row(this);add(actions,12);
        android.widget.Button scan=ModernUi.button(this,scanning?"Durdur":"Yeniden tara",true);
        actions.addView(scan,new LinearLayout.LayoutParams(0,ModernUi.dp(this,46),1));
        scan.setOnClickListener(v->{if(scanning)cancel.set(true);else startScan();});
        if(!permitted())add(ModernUi.actionCard(this,"!","Dosya erişimi gerekli", "Tarama iznini aç",this::requestPermission),12);
        if(candidates.isEmpty()){add(ModernUi.actionCard(this,"⌕","Sonuçları göster","Taramayla güncel ve doğrulanmış sonuçlar oluştur",this::startScan),14);return;}
        HorizontalScrollView chips=new HorizontalScrollView(this);chips.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow=ModernUi.row(this);chips.addView(chipRow);
        String[] labels=new String[SafeScanner.Type.values().length+1];labels[0]="Tümü";
        for(int i=0;i<SafeScanner.Type.values().length;i++)labels[i+1]=SafeScanner.Type.values()[i].label;
        for(int i=0;i<labels.length;i++){
            SafeScanner.Type t=i==0?null:SafeScanner.Type.values()[i-1];
            TextView chip=ModernUi.badge(this,labels[i],filter==t?ModernUi.TEAL:ModernUi.MUTED);
            chip.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=ModernUi.dp(this,8);
            chipRow.addView(chip,cp);chip.setOnClickListener(v->{filter=t;pageSize=70;scroll.scrollTo(0,0);render();});
        }
        add(chips,17);
        LinearLayout mini=ModernUi.row(this);
        android.widget.Button all=ModernUi.button(this,filter==null?"Tümünü seç":"Bu filtreyi seç",false);
        mini.addView(all,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        android.widget.Button clear=ModernUi.button(this,"Seçimi kaldır",false);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);cp.leftMargin=ModernUi.dp(this,8);mini.addView(clear,cp);
        all.setOnClickListener(v->{selectAll(filter);render();});
        clear.setOnClickListener(v->{picked.clear();render();});add(mini,12);
        android.widget.Button suggest=ModernUi.button(this,"Yalnızca güvenli önerileri seç",false);
        suggest.setOnClickListener(v->{for(SafeScanner.Candidate c:candidates)if(c.suggested)picked.add(c.key());render();});
        add(suggest,8);
        long selectedSize=0;int count=0;
        for(SafeScanner.Candidate c:candidates)if(picked.contains(c.key())){selectedSize+=c.size;count++;}
        LinearLayout selection=ModernUi.card(this);
        selection.addView(ModernUi.text(this,count+" seçili  ·  "+ModernUi.bytes(selectedSize),17,ModernUi.AMBER,true));
        selection.addView(ModernUi.muted(this,"Karantina geri alınabilir ama yer açmaz. Kalıcı silme yer açar, geri alınamaz.",11),ModernUi.space(this,-1,-2,7));
        boolean active=count>0&&!scanning;
        LinearLayout buttons=ModernUi.row(this);
        android.widget.Button quarantine=ModernUi.button(this,"Karantina",true);
        buttons.addView(quarantine,new LinearLayout.LayoutParams(0,ModernUi.dp(this,50),1));
        android.widget.Button delete=ModernUi.button(this,"Kalıcı sil",false);
        delete.setTextColor(ModernUi.ACCENT_TEXT);
        android.graphics.drawable.GradientDrawable deleteBg=ModernUi.shape(this,0x00000000,28);
        deleteBg.setStroke(ModernUi.dp(this,1),ModernUi.ACCENT);delete.setBackground(deleteBg);
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,50),1);dp.leftMargin=ModernUi.dp(this,8);
        buttons.addView(delete,dp);
        for(android.widget.Button b:new android.widget.Button[]{quarantine,delete}){b.setEnabled(active);b.setAlpha(active?1:.45f);}
        selection.addView(buttons,ModernUi.space(this,-1,-2,12));
        quarantine.setOnClickListener(v->confirmMove(false));delete.setOnClickListener(v->confirmMove(true));
        add(selection,12);
        // Empty folders are 0 B and cannot be quarantined: one summary row instead of hundreds of rows.
        List<SafeScanner.Candidate> emptyDirs=new ArrayList<>();
        for(SafeScanner.Candidate c:candidates)if(c.type==SafeScanner.Type.EMPTY)emptyDirs.add(c);
        if(!emptyDirs.isEmpty()&&(filter==null||filter==SafeScanner.Type.EMPTY)){
            LinearLayout empties=ModernUi.card(this);
            empties.addView(ModernUi.text(this,emptyDirs.size()+" boş klasör",16,ModernUi.TEXT,true));
            empties.addView(ModernUi.muted(this,"İçinde hiç dosya yok, yer kaplamıyorlar; listeyi kalabalıklaştırıyorlar. "
                    +"Silme anında her klasör yeniden kontrol edilir, içi doluysa dokunulmaz.",12),ModernUi.space(this,-1,-2,6));
            android.widget.Button wipe=ModernUi.button(this,"Boş klasörleri sil",false);
            wipe.setEnabled(!scanning);wipe.setAlpha(scanning?.45f:1);
            wipe.setOnClickListener(v->deleteEmptyFolders(emptyDirs));
            empties.addView(wipe,ModernUi.space(this,-1,-2,12));
            add(empties,12);
        }
        int shown=0;
        for(SafeScanner.Candidate c:candidates) {
            if(filter!=null&&c.type!=filter)continue;
            if(filter==null&&c.type==SafeScanner.Type.EMPTY)continue;
            if(shown++>=pageSize)break;
            LinearLayout item=ModernUi.row(this);item.setPadding(ModernUi.dp(this,11),ModernUi.dp(this,12),ModernUi.dp(this,11),ModernUi.dp(this,12));
            item.setBackground(ModernUi.outlined(this,ModernUi.PANEL,15));
            CheckBox box=new CheckBox(this);box.setChecked(picked.contains(c.key()));
            box.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEAL));
            item.addView(box,new LinearLayout.LayoutParams(ModernUi.dp(this,43),ModernUi.dp(this,44)));
            LinearLayout txt=ModernUi.column(this);item.addView(txt,new LinearLayout.LayoutParams(0,-2,1));
            TextView name=ModernUi.text(this,c.file.getName(),13,ModernUi.TEXT,true);name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);txt.addView(name);
            txt.addView(ModernUi.muted(this,c.type.label+" · "+ModernUi.bytes(c.size)+" · "+RiskEngine.risk(c).label,11),ModernUi.space(this,-1,-2,5));
            TextView path=ModernUi.muted(this,c.file.getParent(),10);path.setSingleLine(true);path.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            txt.addView(path,ModernUi.space(this,-1,-2,4));
            boolean movable=c.type!=SafeScanner.Type.EMPTY;
            if(movable){
                ModernUi.LineIcon eye=new ModernUi.LineIcon(this,"◎",ModernUi.TEXT);
                eye.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                eye.setContentDescription(c.file.getName()+" dosyasını aç");
                eye.setClickable(true);eye.setFocusable(true);
                eye.setOnClickListener(v->openFile(c.file));
                item.addView(eye,new LinearLayout.LayoutParams(ModernUi.dp(this,44),ModernUi.dp(this,44)));
            }
            if(!movable){box.setEnabled(false);box.setAlpha(.35f);}
            Runnable toggle=()->{
                if(!movable){dialog("Boş klasör", "Bu sürüm boş klasörleri bilgi amaçlı gösterir; karantinaya klasör taşımak desteklenmiyor.");return;}
                if(!picked.add(c.key()))picked.remove(c.key());int y=scroll.getScrollY();render();scroll.post(()->scroll.scrollTo(0,y));
            };
            box.setOnClickListener(v->toggle.run());item.setOnClickListener(v->toggle.run());add(item,7);
        }
        long totalShown=candidates.stream().filter(c->filter==null?c.type!=SafeScanner.Type.EMPTY:c.type==filter).count();
        if(totalShown>pageSize) {
            android.widget.Button more=ModernUi.button(this,"Daha fazla göster ("+(totalShown-pageSize)+")",false);
            add(more,10);more.setOnClickListener(v->{pageSize+=70;render();});
        }
    }
    /**
     * Open a file in the phone's own viewer before deciding. Android's media scanner hands back a
     * content:// link for the path (no FileProvider needed, nothing is copied or exposed).
     */
    private void openFile(java.io.File file) {ModernUi.openFile(this,file);}
    /** Remove folders that are still empty right now. Never recursive, never outside a storage root. */
    private void deleteEmptyFolders(List<SafeScanner.Candidate> dirs) {
        new AlertDialog.Builder(this).setTitle("Boş klasörleri sil")
                .setMessage(dirs.size()+" boş klasör silinecek. Her biri silmeden hemen önce yeniden kontrol edilir; içine dosya girmişse atlanır.")
                .setNegativeButton("Vazgeç",null).setPositiveButton("Sil",(d,w)->{
                    if(scanning)return;scanning=true;render();
                    io.execute(()->{
                        int removed=0,skipped=0;Set<String> gone=new HashSet<>();
                        for(SafeScanner.Candidate c:dirs){
                            try{
                                java.io.File f=c.file;
                                String path=f.getCanonicalPath(),root=c.root.getCanonicalPath();
                                String[] kids=f.list();
                                boolean safe=f.isDirectory()&&!java.nio.file.Files.isSymbolicLink(f.toPath())
                                        &&path.startsWith(root+java.io.File.separator)&&!SafeScanner.forbidden(path)
                                        &&kids!=null&&kids.length==0;
                                if(safe&&f.delete()){removed++;gone.add(c.key());}else skipped++;
                            }catch(Exception e){skipped++;}
                        }
                        int ok=removed,skip=skipped;
                        runOnUiThread(()->{
                            scanning=false;candidates.removeIf(c->gone.contains(c.key()));render();
                            ActionLog.add(this,"Boş klasör",ok+" silindi · "+skip+" atlandı");
                            dialog("Boş klasörler",ok+" klasör silindi"+(skip>0?" · "+skip+" atlandı (artık boş değil ya da erişilemedi)":""));
                        });
                    });
                }).show();
    }

    /** Select every movable candidate of the given type (null = all), across all pages. */
    private void selectAll(SafeScanner.Type type) {
        for(SafeScanner.Candidate c:candidates)
            if((type==null||c.type==type)&&c.type!=SafeScanner.Type.EMPTY)picked.add(c.key());
        // Never select the copy that a duplicate group keeps: one copy of each content always stays.
        for(SafeScanner.Candidate c:candidates)
            if(c.type==SafeScanner.Type.DUPLICATE&&c.duplicateKeep!=null&&picked.contains(c.key()))
                picked.remove(c.duplicateKeep.getAbsolutePath());
    }

    private void confirmMove(boolean permanent) {
        List<SafeScanner.Candidate> moving=new ArrayList<>();long bytes=0;int important=0;
        for(SafeScanner.Candidate c:candidates)if(picked.contains(c.key())){
            moving.add(c);bytes+=c.size;
            if(RiskEngine.risk(c)==RiskEngine.Level.HIGH)important++;
        }
        if(moving.isEmpty())return;
        for(SafeScanner.Candidate c:moving)if(c.type==SafeScanner.Type.DUPLICATE&&c.duplicateKeep!=null
                && picked.contains(c.duplicateKeep.getAbsolutePath())) {
            dialog("Kopya koruması","Aynı içeriğin korunacak aslı da seçilmiş. En az bir kopyayı bırak.");return;
        }
        long total=bytes;
        String head=moving.size()+" dosya · "+ModernUi.bytes(total)+"\n\n";
        String warn=important>0?"Dikkat: "+important+" dosya önemli olabilir (kamera, mesajlaşma, ekran görüntüsü). "
                +"Bunları istemiyorsan önce filtreden seçimlerini kaldır.\n\n":"";
        if(permanent) {
            new AlertDialog.Builder(this).setTitle("Kalıcı olarak sil")
                    .setMessage(head+warn+"Dosyalar telefondan tamamen silinecek ve geri alınamayacak. Bu kadar yer açılır.")
                    .setNegativeButton("Vazgeç",null)
                    .setPositiveButton(important>0?"Yine de sil":"Sil",(d,w)->runMove(moving,true)).show();
        } else {
            new AlertDialog.Builder(this).setTitle("Güvenli karantinaya taşı")
                    .setMessage(head+warn+"Dosyalar aynı depolama birimindeki gizli karantinaya taşınacak. Gerçek boş alan henüz artmaz.")
                    .setNegativeButton("Vazgeç",null).setPositiveButton("Taşı",(d,w)->runMove(moving,false)).show();
        }
    }

    /**
     * Moves the files into quarantine (each re-verified on disk first). When permanent, the
     * quarantined copies are then deleted in one batch, so deletion uses the same safety checks.
     */
    private void runMove(List<SafeScanner.Candidate> moving,boolean permanent) {
        if(scanning)return;scanning=true;render();
        TextView status=ModernUi.muted(this,"Hazırlanıyor…",14);
        int pad=ModernUi.dp(this,22);status.setPadding(pad,pad/2,pad,pad/2);
        AlertDialog progress=new AlertDialog.Builder(this).setTitle(permanent?"Siliniyor":"Karantinaya taşınıyor")
                .setView(status).setCancelable(false).show();
        int total=moving.size();
        io.execute(()->{
            QuarantineManager manager=new QuarantineManager(StorageRoots.available(this));
            List<String> failure=new ArrayList<>();Set<String> moved=new HashSet<>();
            List<TrashStore.Entry> entries=new ArrayList<>();
            int step=0;
            for(SafeScanner.Candidate c:moving){
                try {entries.add(manager.move(c));moved.add(c.key());}
                catch(IOException|SecurityException ex){
                    if(failure.size()<40)failure.add(c.file.getName()+": "+ex.getMessage());
                }
                int n=++step;
                if(n==total||n%10==0)runOnUiThread(()->status.setText(
                        (permanent?"Doğrulanıyor ":"Taşınıyor ")+n+" / "+total));
            }
            int deleted=0;long freed=0;
            if(permanent&&!entries.isEmpty()){
                int count=entries.size();
                List<TrashStore.PurgeResult> outcomes=manager.purgeBatch(entries,(done,all)->{
                    if(done==all||done%10==0)runOnUiThread(()->status.setText("Siliniyor "+done+" / "+count));
                });
                for(TrashStore.PurgeResult r:outcomes){
                    if(r.deleted){deleted++;freed+=r.entry.size;}
                    else if(failure.size()<40)failure.add(r.entry.original.getName()+": "+r.reason+" (karantinada kaldı)");
                }
            }
            int success=moved.size();int failed=total-success;int gone=deleted;long space=freed;
            runOnUiThread(()->{
                if(progress.isShowing())try{progress.dismiss();}catch(RuntimeException ignored){}
                scanning=false;picked.removeAll(moved);candidates.removeIf(c->moved.contains(c.key()));render();
                refreshQuarantineStats();
                String message;
                if(permanent){
                    int kept=success-gone;
                    ActionLog.add(this,"Kalıcı silme",gone+" silindi · "+ModernUi.bytes(space)+" · "+(failed+kept)+" hata");
                    message=gone+" dosya silindi · "+ModernUi.bytes(space)+" yer açıldı"
                            +(failed>0?"\n"+failed+" dosya silinemedi (yerinde duruyor)":"")
                            +(kept>0?"\n"+kept+" dosya karantinada kaldı":"");
                } else {
                    ActionLog.add(this,"Karantina",success+" taşındı, "+failed+" başarısız");
                    message=success+" taşındı · "+failed+" taşınamadı";
                }
                AlertDialog.Builder done=new AlertDialog.Builder(this).setTitle(permanent?"Silme tamamlandı":"Karantina işlemi tamamlandı")
                        .setMessage(message+(failure.isEmpty()?"":"\n\n"+String.join("\n",failure)))
                        .setNegativeButton("Kapat",null);
                if(isFinishing()||isDestroyed())return;
                if(!permanent||success>gone)done.setPositiveButton("Karantinayı aç",(x,y)->startActivity(new Intent(this,QuarantineActivity.class)));
                done.show();
            });
        });
    }
    private void media() {
        section("Medya merkezi","Fotoğraf ve videoların kontrolü sende",7);
        int videoCount=0, screenshotCount=0;
        long videoBytes=0, screenshotBytes=0;
        for(SafeScanner.Candidate candidate:candidates) {
            String n=candidate.file.getName().toLowerCase(Locale.ROOT);
            if(candidate.type==SafeScanner.Type.LARGE &&
                    (n.endsWith(".mp4")||n.endsWith(".mov")||n.endsWith(".mkv")||n.endsWith(".webm"))) {
                videoCount++;videoBytes+=candidate.size;
            }
            if(candidate.type==SafeScanner.Type.SCREENSHOT) {screenshotCount++;screenshotBytes+=candidate.size;}
        }
        LinearLayout counts=ModernUi.row(this);
        statBox(counts,candidates.isEmpty()?"—":ModernUi.bytes(videoBytes),"Büyük video adayları · "+videoCount,ModernUi.BLUE);
        statBox(counts,candidates.isEmpty()?"—":ModernUi.bytes(screenshotBytes),"Ekran görüntüleri · "+screenshotCount,ModernUi.TEAL);
        add(counts,13);
        add(ModernUi.muted(this,candidates.isEmpty()?"Bu özet için önce Akıllı Tarama çalıştır.":
                "Bu sayılar son taramadaki inceleme adaylarıdır; tüm galeri boyutu değildir.",11),9);
        add(ModernUi.actionCard(this,"▤","Büyük dosyaları incele","Son taramanın büyük dosyalarını filtrele",
                ()->{filter=SafeScanner.Type.LARGE;change(1);}),17);
        add(ModernUi.actionCard(this,"▣","Benzer / bulanık / karanlık fotoğraflar","Görüntü karşılaştırması · Otomatik silme yok",
                ()->startActivity(new Intent(this,MediaReviewActivity.class).putExtra("section","photos"))),9);
        add(ModernUi.actionCard(this,"▸","Fotoğraf ve video sıkıştırma","Orijinali koruyarak daha küçük kopya üret",
                ()->startActivity(new Intent(this,MediaReviewActivity.class).putExtra("section","compress"))),9);
        add(ModernUi.actionCard(this,"◉","WhatsApp ve Telegram medyası","Erişilebilir fotoğraf, video ve belgeler",
                ()->startActivity(new Intent(this,MediaReviewActivity.class).putExtra("section","messenger"))),9);
    }
    private void analysis() {
        section("Depolama analizi","Telefonunun depolama kullanımını keşfet",7);
        long[] disk=storage();
        LinearLayout counter=ModernUi.row(this);
        statBox(counter,ModernUi.bytes(disk[1]),"Kullanılan",ModernUi.TEXT);
        statBox(counter,ModernUi.bytes(disk[2]),"Boş",ModernUi.TEAL);add(counter,15);
        section("Klasör haritası","Son taramada hesaplanan klasör büyüklükleri",25);
        String json=getSharedPreferences("folder_map",0).getString("json","[]");
        try {
            org.json.JSONArray folders=new org.json.JSONArray(json);
            if(folders.length()==0)add(ModernUi.muted(this,"Klasör haritası için önce tarama yap.",13),14);
            long biggest=folders.length()>0?folders.getJSONObject(0).optLong("bytes",1):1;
            for(int i=0;i<Math.min(folders.length(),mapPage);i++){
                org.json.JSONObject f=folders.optJSONObject(i);if(f==null)continue;
                LinearLayout c=ModernUi.card(this);
                TextView name=ModernUi.text(this,DisplayPaths.label(f.optString("path")),12,ModernUi.TEXT,true);
                name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                c.addView(name);c.addView(ModernUi.muted(this,ModernUi.bytes(f.optLong("bytes")),11),ModernUi.space(this,-1,-2,6));
                c.addView(ModernUi.progress(this,(int)(1000.0*f.optLong("bytes")/Math.max(1,biggest))),ModernUi.space(this,-1,7,10));add(c,8);
            }
            if(folders.length()>mapPage){
                Button more=ModernUi.button(this,"Sonraki klasörleri göster ("+(folders.length()-mapPage)+" kaldı)",false);
                add(more,10);more.setOnClickListener(v->{mapPage+=12;render();});
            }
        }catch(Exception ex){add(ModernUi.muted(this,"Harita verisi okunamadı; yeniden tara.",12),12);}
        section("Depolama geçmişi","Günlük yerel ölçümler · 365 güne kadar saklanır",24);
        LinearLayout period=ModernUi.row(this);add(period,12);
        Button week=ModernUi.button(this,"Son 7 gün",false);
        Button month=ModernUi.button(this,"Son 30 gün",false);
        period.addView(week,new LinearLayout.LayoutParams(0,ModernUi.dp(this,43),1));
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(0,ModernUi.dp(this,43),1);
        gap.leftMargin=ModernUi.dp(this,9);period.addView(month,gap);
        week.setOnClickListener(v->{getPreferences(0).edit().putInt("trend_days",7).apply();render();});
        month.setOnClickListener(v->{getPreferences(0).edit().putInt("trend_days",30).apply();render();});
        int days=getPreferences(0).getInt("trend_days",30);
        List<StorageHistory.Reading> history=new ArrayList<>();
        long today=StorageHistory.todayLocal();
        for(StorageHistory.Reading r:StorageHistory.list(this))if(r.day>=today-days+1 && r.day<=today)history.add(r);
        add(ModernUi.muted(this,"Gösterilen dönem: Son "+days+" gün",11),8);
        if(history.size()<2)add(ModernUi.muted(this,"Bu dönemde grafik için en az iki farklı günlük ölçüm gerekli.",12),12);
        else{
            LinearLayout card=ModernUi.card(this);
            card.addView(new ModernUi.Trend(this,history),ModernUi.space(this,-1,165,3));
            long delta=history.get(history.size()-1).used-history.get(0).used;
            card.addView(ModernUi.text(this,(delta>=0?"+":"−")+ModernUi.bytes(Math.abs(delta)),25,
                    delta>=0?ModernUi.AMBER:ModernUi.TEAL,true));
            card.addView(ModernUi.muted(this,"İlk kayda göre kullanılan alan değişimi",11),ModernUi.space(this,-1,-2,7));
            add(card,12);
        }
        add(ModernUi.actionCard(this,"▦","Uygulama analizi","Uygulamaların boyutu ve son kullanımı",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","apps"))),16);
    }
    private void tools() {
        section("Güvenlik ve gizlilik","Telefonda kalır · hiçbir veri gönderilmez",7);
        add(ModernUi.actionCard(this,"⛨","Güvenlik kontrolü","İzinler, özel erişimler, mağaza dışı kurulumlar, izleyiciler",
                ()->startActivity(new Intent(this,SecurityActivity.class))),15);
        add(ModernUi.actionCard(this,"◍","İnternet engelleme",
                Firewall.enabled(this)?Firewall.blocked(this).size()+" uygulamanın interneti kesik":"Seçtiğin uygulamaların internetini kes",
                ()->startActivity(new Intent(this,FirewallActivity.class))),9);
        add(ModernUi.actionCard(this,"▮","Pil ve veri kullanımı","Uygulama başına internet, pil ve ekran süresi",
                ()->startActivity(new Intent(this,AppImpactActivity.class))),9);
        add(ModernUi.actionCard(this,"⚿","Fotoğraf kasası","Şifreli, parmak iziyle açılır, galeride görünmez · yedeklenebilir",
                ()->startActivity(new Intent(this,VaultActivity.class))),9);
        add(ModernUi.actionCard(this,"◷","İzin kullanım geçmişi","Mikrofon, kamera, konum ve panoyu kim ne zaman kullandı",
                ()->startActivity(new Intent(this,PermissionUsageActivity.class))),9);
        add(ModernUi.actionCard(this,"◇","APK dosyaları","Kurmadan önce kontrol et · gereksiz kopyaları sil",
                ()->startActivity(new Intent(this,ApkCheckActivity.class))),9);
        section("Yönetim araçları","Önce güvenlik, sonra depolama tasarrufu",24);
        add(ModernUi.actionCard(this,"♻","Karantina & kurtarma","Toplu seçim, geri yükleme, kalıcı silme",
                ()->startActivity(new Intent(this,QuarantineActivity.class))),15);
        add(ModernUi.actionCard(this,"⚡","Ultra Mod kurulumu","Shizuku durum kontrolü ve önbellek yönetimi",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","ultra"))),9);
        add(ModernUi.actionCard(this,"⌛","Kullanılmayan uygulamalar","Aylardır açılmayanları kaldır veya arşivle",
                ()->startActivity(new Intent(this,UnusedAppsActivity.class))),9);
        add(ModernUi.actionCard(this,"⌕","Kayıp uygulamalar","Telefonda olup listede görünmeyenleri bul ve geri getir",
                ()->startActivity(new Intent(this,HiddenAppsActivity.class))),9);
        add(ModernUi.actionCard(this,"▦","Tüm uygulamalar","Boyut ve son kullanım listesi",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","apps"))),9);
        add(ModernUi.actionCard(this,"◇","Uygulama kalıntıları","Silinmiş uygulamalardan kalan klasörleri bul ve sil",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","residue"))),9);
        add(ModernUi.actionCard(this,"◷","Otomasyon ve ayarlar","Haftalık tarama, korunan klasörler",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","settings"))),9);
        add(ModernUi.actionCard(this,"✓","Cihaz tanılama", "Dosya izinleri ve servis durumunu kontrol et",
                ()->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","diagnostics"))),9);
        add(ModernUi.actionCard(this,"≡","İşlem günlüğü","Başarılı ve başarısız temizlik işlemleri",
                ()->startActivity(new Intent(this,ActionLogActivity.class))),9);
    }
    private void dialog(String title,String message){
        // Results can arrive after the screen was closed or rotated; a dialog there would crash.
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton("Tamam",null).show();}
}
