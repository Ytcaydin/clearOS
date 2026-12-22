package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Permission, special-access, install-source and tracker overview. Changes happen on the detail screen. */
public final class SecurityActivity extends Activity {
    private static final String[] FILTERS={"Riskli","Tümü","Mağaza dışı","Unutulmuş","Özel erişim","İzleyicili","Güvenilir"};
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private SharedPreferences prefs;
    private List<SecurityScan.AppRisk> apps;
    private final Map<String,Drawable> icons=new HashMap<>();
    private final Map<String,TrackerScanner.Result> trackers=new HashMap<>();
    private String filter="Riskli";
    private boolean busy;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("security",0);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Güvenlik kontrolü","İzinler, özel erişimler, kurulum kaynağı ve izleyiciler · her şey telefonda kalır"));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    @Override protected void onResume(){super.onResume();if(!busy)load();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void load(){
        if(apps==null){content.removeAllViews();add(ModernUi.muted(this,"Uygulamalar inceleniyor…",13),8);}
        boolean system=prefs.getBoolean("system",false);
        io.execute(()->{
            List<SecurityScan.AppRisk> found=SecurityScan.scan(this,system);
            PackageManager pm=getPackageManager();Map<String,Drawable> pics=new HashMap<>();
            Map<String,TrackerScanner.Result> cached=new HashMap<>();
            for(SecurityScan.AppRisk a:found){
                try{pics.put(a.packageName,pm.getApplicationIcon(a.packageName));}catch(Exception ignored){}
                TrackerScanner.Result t=TrackerScanner.cached(this,a);if(t!=null)cached.put(a.packageName,t);
            }
            runOnUiThread(()->{
                if(isDestroyed())return;
                apps=found;icons.clear();icons.putAll(pics);trackers.clear();trackers.putAll(cached);render();
            });
        });
    }

    private boolean matches(SecurityScan.AppRisk a){
        if(filter.equals("Güvenilir"))return a.trusted;
        if(a.trusted&&!filter.equals("Tümü"))return false;
        switch(filter){
            case "Riskli":return a.score>=20;
            case "Mağaza dışı":return a.sideloaded;
            case "Unutulmuş":return a.forgotten;
            case "Özel erişim":return a.accessibility||a.notificationReader||a.deviceAdmin;
            case "İzleyicili":{TrackerScanner.Result t=trackers.get(a.packageName);return t!=null&&!t.found.isEmpty();}
            default:return true;
        }
    }

    private void render(){
        content.removeAllViews();
        int high=0,mid=0,side=0,forgot=0,special=0,trustedCount=0;
        for(SecurityScan.AppRisk a:apps){
            if(a.trusted){trustedCount++;continue;}
            if(a.score>=40)high++;else if(a.score>=20)mid++;
            if(a.sideloaded)side++;if(a.forgotten)forgot++;
            if(a.accessibility||a.notificationReader||a.deviceAdmin)special++;
        }
        add(ModernUi.label(this,"Dikkat isteyen",10,ModernUi.MUTED),0);
        add(ModernUi.figure(this,String.valueOf(high+mid),40,high>0?ModernUi.ACCENT_TEXT:ModernUi.TEXT),4);
        add(ModernUi.muted(this,high+" yüksek · "+mid+" orta risk · "+apps.size()+" uygulama incelendi"
                +(trustedCount>0?" · "+trustedCount+" güvenilir":""),13),4);

        LinearLayout stats=ModernUi.row(this);
        stats.addView(stat(String.valueOf(side),"Mağaza dışı"),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,-2,1);sp.leftMargin=ModernUi.dp(this,8);
        stats.addView(stat(String.valueOf(forgot),"Unutulmuş izin"),sp);
        LinearLayout.LayoutParams sp2=new LinearLayout.LayoutParams(0,-2,1);sp2.leftMargin=ModernUi.dp(this,8);
        stats.addView(stat(String.valueOf(special),"Özel erişim"),sp2);
        add(stats,16);

        if(!AppInsights.hasUsageAccess(this)){
            add(ModernUi.actionCard(this,"!","Kullanım erişimi kapalı","Unutulmuş izinleri bulmak için gerekli · aç",
                    ()->{try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(Exception ignored){}}),12);
        }
        boolean ultra=new UltraAccess(this).approved();
        add(ModernUi.muted(this,ultra?"Ultra Mod bağlı: izinleri bu ekrandan tek dokunuşla geri alabilirsin."
                :"Ultra Mod bağlı değil: izin geri alma için uygulamanın sistem ayarları açılır.",11),12);

        add(ModernUi.actionCard(this,"◷","İzin kullanım geçmişi","Mikrofon, kamera, konum ve panoyu kim ne zaman kullandı",
                ()->startActivity(new Intent(this,PermissionUsageActivity.class))),12);
        add(ModernUi.actionCard(this,"◇","APK dosyaları","Kurmadan önce kontrol et · kurulu olanların kopyalarını sil",
                ()->startActivity(new Intent(this,ApkCheckActivity.class))),0);
        add(ModernUi.actionCard(this,"⌛","Kullanılmazsa izinleri kaldır",ultra?"Tüm uygulamalarda tek seferde aç (Ultra Mod)"
                        :"Tüm uygulamalarda açmak için Ultra Mod gerekir",
                ()->{if(ultra)confirmAutoRevoke();else startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","ultra"));}),0);

        // Options
        CheckBox watch=check("Yeni kurulan uygulamaları incele ve bildir",InstallWatchService.enabled(this));
        watch.setOnClickListener(v->{InstallWatchService.setEnabled(this,watch.isChecked());});
        add(watch,12);
        CheckBox system=check("Sistem uygulamalarını da göster",prefs.getBoolean("system",false));
        system.setOnClickListener(v->{prefs.edit().putBoolean("system",system.isChecked()).apply();apps=null;load();});
        add(system,2);

        int missing=0;for(SecurityScan.AppRisk a:apps)if(!trackers.containsKey(a.packageName))missing++;
        boolean rescan=missing==0;
        Button scan=ModernUi.button(this,rescan?"İzleyicileri yeniden tara":"İzleyicileri tara ("+missing+" uygulama)",!rescan);
        scan.setOnClickListener(v->scanTrackers(rescan));
        add(scan,14);
        int withTrackers=0;for(TrackerScanner.Result t:trackers.values())if(!t.found.isEmpty())withTrackers++;
        if(!trackers.isEmpty())add(ModernUi.muted(this,trackers.size()+" uygulamadan "+withTrackers
                +" tanesinde reklam/analitik kütüphanesi var. Kütüphanenin bulunması her zaman çalıştığı anlamına gelmez.",11),8);

        // Filters
        android.widget.HorizontalScrollView hs=new android.widget.HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips=ModernUi.row(this);hs.addView(chips);
        for(String f:FILTERS){
            TextView chip=ModernUi.badge(this,f,f.equals(filter)?ModernUi.TEXT:ModernUi.MUTED);
            chip.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=ModernUi.dp(this,8);
            chip.setOnClickListener(v->{filter=f;render();});
            chips.addView(chip,cp);
        }
        add(hs,20);

        int shown=0;
        for(SecurityScan.AppRisk a:apps)if(matches(a)){add(row(a),10);shown++;}
        if(shown==0)add(ModernUi.muted(this,filter.equals("Güvenilir")?"Güvenilir olarak işaretlediğin uygulama yok. Bir uygulamaya uzun bas."
                :filter.equals("Riskli")?"Orta veya yüksek riskli uygulama yok."
                :filter.equals("İzleyicili")&&trackers.isEmpty()?"Önce izleyici taramasını çalıştır."
                :"Bu filtreye uyan uygulama yok.",12),14);
        add(ModernUi.muted(this,"Risk puanı yalnızca izinlere ve erişimlere bakar; uygulamanın kötü niyetli olduğunu "
                +"göstermez. Ayrıntı için uygulamaya dokun; kendi uygulamalarını \"güvenilir\" yapmak için uzun bas.",11),18);
    }
    private LinearLayout stat(String value,String label){
        LinearLayout c=ModernUi.card(this);c.setPadding(ModernUi.dp(this,12),ModernUi.dp(this,12),ModernUi.dp(this,12),ModernUi.dp(this,12));
        c.addView(ModernUi.figure(this,value,22,ModernUi.TEXT));
        c.addView(ModernUi.muted(this,label,11),ModernUi.space(this,-1,-2,4));return c;
    }
    private CheckBox check(String text,boolean on){
        CheckBox b=new CheckBox(this);b.setText(text);b.setTextColor(ModernUi.TEXT);b.setTextSize(13);b.setChecked(on);
        b.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEXT));return b;
    }
    private View row(SecurityScan.AppRisk a){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,12),pad);
        ImageView icon=new ImageView(this);Drawable d=icons.get(a.packageName);if(d!=null)icon.setImageDrawable(d);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,40),ModernUi.dp(this,40)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);tp.rightMargin=ModernUi.dp(this,8);row.addView(text,tp);
        TextView name=ModernUi.text(this,a.name,14,ModernUi.TEXT,true);name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(name);
        StringBuilder line=new StringBuilder(SecurityScan.summary(a));
        if(a.sideloaded)line.append(" · mağaza dışı");
        if(a.forgotten)line.append(" · ").append(a.idleDays).append(" gündür açılmadı");
        TrackerScanner.Result t=trackers.get(a.packageName);
        if(t!=null&&!t.found.isEmpty())line.append(" · ").append(t.found.size()).append(" izleyici");
        text.addView(ModernUi.muted(this,line.toString(),11),ModernUi.space(this,-1,-2,4));
        int color=a.trusted?ModernUi.FAINT:a.score>=40?ModernUi.ACCENT_TEXT:a.score>=20?ModernUi.TEXT:ModernUi.MUTED;
        row.addView(ModernUi.badge(this,a.trusted?"Güvenilir":a.level(),color));
        if(a.trusted)row.setAlpha(.6f);
        row.setClickable(true);row.setFocusable(true);
        row.setOnLongClickListener(v->{toggleTrust(a);return true;});
        row.setContentDescription(a.name+", risk "+a.level()+". "+line);
        row.setOnClickListener(v->startActivity(new Intent(this,AppSecurityActivity.class).putExtra("package",a.packageName)));
        return row;
    }

    /** Turns on Android's "remove permissions if app is unused" for every user app except protected and trusted ones. */
    private void confirmAutoRevoke(){
        if(busy)return;
        java.util.Set<String> keep=AppInsights.protectedPackages(this);keep.addAll(SecurityScan.trusted(this));
        keep.addAll(SecurityScan.notificationReaders(this)); // watch / fitness companions must keep running
        List<SecurityScan.AppRisk> list=new ArrayList<>();
        for(SecurityScan.AppRisk a:apps)if(!a.system&&!keep.contains(a.packageName))list.add(a);
        if(list.isEmpty())return;
        new AlertDialog.Builder(this).setTitle("Kullanılmazsa izinleri kaldır")
                .setMessage("Android, birkaç ay açılmayan uygulamaların izinlerini kendisi geri alır ve onları uyku moduna koyar. "
                        +"Bu ayar bazı uygulamalarda kapalı geliyor.\n\n"+list.size()+" uygulamada açılacak. Klavye, ana ekran, "
                        +"varsayılan SMS/telefon/tarayıcı, erişilebilirlik hizmetleri, bildirim okuyan uygulamalar (saat, bileklik) ve güvendiğin uygulamalar hariç tutulur.")
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton("Aç",(d,w)->runAutoRevoke(list)).show();
    }
    private void runAutoRevoke(List<SecurityScan.AppRisk> list){
        busy=true;UltraAccess access=new UltraAccess(this);
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Ayarlanıyor",status);
        io.execute(()->{
            int ok=0;List<String> fails=new ArrayList<>();
            for(int i=0;i<list.size();i++){
                SecurityScan.AppRisk a=list.get(i);int n=i+1;
                runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+list.size()+"\n"+a.name);});
                UltraAccess.Shell r=access.packageCommand("appops","set","--uid",a.packageName,"AUTO_REVOKE_PERMISSIONS_IF_UNUSED","allow");
                if(!r.ok)r=access.packageCommand("appops","set",a.packageName,"AUTO_REVOKE_PERMISSIONS_IF_UNUSED","allow");
                if(r.ok)ok++;else{fails.add(a.name+": "+r.text.replace('\n',' '));
                    if(i==0&&r.text.toLowerCase(java.util.Locale.ROOT).contains("unknown"))break;} // op missing on this Android
            }
            int done=ok;
            ActionLog.add(this,"Otomatik izin sıfırlama",done+" uygulamada açıldı"+(fails.isEmpty()?"":" · "+fails.size()+" başarısız"));
            runOnUiThread(()->{busy=false;try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("Tamamlandı")
                        .setMessage(done+" uygulamada açıldı."+(fails.isEmpty()?"":"\n\nYapılamayanlar:\n"
                                +String.join("\n",fails.subList(0,Math.min(fails.size(),15)))))
                        .setPositiveButton("Tamam",null).show();});
        });
    }
    private void toggleTrust(SecurityScan.AppRisk a){
        boolean now=!a.trusted;
        new AlertDialog.Builder(this).setTitle(a.name)
                .setMessage(now?"Güvendiğim uygulama olarak işaretlensin mi? Riskli sayısına ve \"Mağaza dışı\" filtresine girmez; "
                        +"\"Güvenilir\" filtresinde görünür. İzinleri yine aynı şekilde listelenir."
                        :"Güvenilir işareti kaldırılsın mı?")
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton(now?"İşaretle":"Kaldır",(d,w)->{
                    SecurityScan.setTrusted(this,a.packageName,now);a.trusted=now;
                    apps.sort((x,y)->x.trusted!=y.trusted?(x.trusted?1:-1):x.score!=y.score?Integer.compare(y.score,x.score)
                            :x.name.compareToIgnoreCase(y.name));
                    render();}).show();
    }
    private void scanTrackers(boolean all){
        if(busy)return;
        List<SecurityScan.AppRisk> todo=new ArrayList<>();
        for(SecurityScan.AppRisk a:apps)if(all||!trackers.containsKey(a.packageName))todo.add(a);
        if(todo.isEmpty())return;
        busy=true;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"İzleyiciler taranıyor",status);
        io.execute(()->{
            Map<String,TrackerScanner.Result> out=new HashMap<>();int failed=0;
            for(int i=0;i<todo.size();i++){
                if(Thread.currentThread().isInterrupted())break;
                SecurityScan.AppRisk a=todo.get(i);int n=i+1;
                runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+todo.size()+"\n"+a.name);});
                TrackerScanner.Result r=TrackerScanner.scan(this,a);
                if(r.failed)failed++;else out.put(a.packageName,r);
            }
            int fails=failed;
            runOnUiThread(()->{
                busy=false;
                try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                trackers.putAll(out);
                if(fails>0)new AlertDialog.Builder(this).setTitle("Tarama tamamlandı")
                        .setMessage(fails+" uygulamanın dosyası okunamadı; bunlar atlandı.").setPositiveButton("Tamam",null).show();
                filter="İzleyicili";render();
            });
        });
    }
}
