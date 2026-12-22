package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One app: what it can reach, take it back, trackers, VirusTotal lookup, block internet, remove. */
public final class AppSecurityActivity extends Activity {
    private static final int REQ_VPN=6101,REQ_UNINSTALL=6102;
    /** App-op name, label, the mode used to turn it off. */
    private static final String[][] OPS={
        {"RUN_ANY_IN_BACKGROUND","Arka planda çalışma","ignore"},
        {"READ_CLIPBOARD","Panoyu okuma","ignore"},
        {"SYSTEM_ALERT_WINDOW","Diğer uygulamaların üzerinde gösterme","deny"},
        {"REQUEST_INSTALL_PACKAGES","Uygulama yükleme","deny"},
        {"MANAGE_EXTERNAL_STORAGE","Tüm dosyalara erişim","deny"},
        {"GET_USAGE_STATS","Kullanım verilerine erişim","deny"},
        {"SCHEDULE_EXACT_ALARM","Kesin alarm kurma","deny"},
        {"AUTO_REVOKE_PERMISSIONS_IF_UNUSED","Kullanılmazsa izinleri kaldır","ignore"},
    };
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout root,content;
    private UltraAccess access;
    private String pkg;
    private SecurityScan.AppRisk app;
    private Drawable icon;
    private Map<String,String> ops;           // null = not read (no Ultra Mod)
    private TrackerScanner.Result trackers;
    private String hash;
    private boolean busy;
    private Leftovers.Found pendingTrace;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        pkg=getIntent().getStringExtra("package");
        if(pkg==null||!AppInsights.validPackage(pkg)){finish();return;}
        access=new UltraAccess(this);
        root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Uygulama güvenliği",null));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    @Override protected void onResume(){super.onResume();if(!busy)load();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void load(){
        io.execute(()->{
            SecurityScan.AppRisk a=SecurityScan.assess(this,pkg);
            Drawable d=null;try{d=getPackageManager().getApplicationIcon(pkg);}catch(Exception ignored){}
            Map<String,String> o=access.approved()?readOps():null;
            TrackerScanner.Result t=a==null?null:TrackerScanner.cached(this,a);
            Drawable pic=d;
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(a==null){content.removeAllViews();
                    add(ModernUi.section(this,"Uygulama artık kurulu değil",pkg),4);return;}
                app=a;icon=pic;ops=o;if(t!=null)trackers=t;render();
            });
        });
    }
    /** "RUN_ANY_IN_BACKGROUND: ignore" or "Uid mode: MANAGE_EXTERNAL_STORAGE: allow". */
    private static final Pattern OP_LINE=Pattern.compile("(?m)^\\s*(Uid mode: )?([A-Z_]+): ([a-z]+)");
    private final java.util.Set<String> uidOps=new java.util.HashSet<>();
    private Map<String,String> readOps(){
        UltraAccess.Shell r=access.packageCommand("appops","get",pkg);
        Map<String,String> out=new LinkedHashMap<>();
        if(!r.ok&&r.text.isEmpty())return out;
        Matcher m=OP_LINE.matcher(r.text);
        java.util.Set<String> uid=new java.util.HashSet<>();
        while(m.find()){
            if(m.group(1)!=null){uid.add(m.group(2));out.put(m.group(2),m.group(3));} // the uid mode wins
            else out.putIfAbsent(m.group(2),m.group(3));
        }
        synchronized(uidOps){uidOps.clear();uidOps.addAll(uid);}
        return out;
    }

    private void render(){
        content.removeAllViews();
        LinearLayout top=ModernUi.row(this);
        ImageView iv=new ImageView(this);if(icon!=null)iv.setImageDrawable(icon);
        top.addView(iv,new LinearLayout.LayoutParams(ModernUi.dp(this,52),ModernUi.dp(this,52)));
        LinearLayout names=ModernUi.column(this);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);
        np.leftMargin=ModernUi.dp(this,14);top.addView(names,np);
        names.addView(ModernUi.text(this,app.name,18,ModernUi.TEXT,true));
        names.addView(ModernUi.muted(this,app.packageName,11),ModernUi.space(this,-1,-2,3));
        int color=app.trusted?ModernUi.MUTED:app.score>=40?ModernUi.ACCENT_TEXT:app.score>=20?ModernUi.TEXT:ModernUi.MUTED;
        top.addView(ModernUi.badge(this,app.trusted?"Güvenilir":"Risk: "+app.level(),color));
        add(top,0);

        DateFormat df=DateFormat.getDateInstance(DateFormat.MEDIUM);
        StringBuilder info=new StringBuilder();
        info.append("Kaynak: ").append(app.installerLabel());
        if(app.firstInstall>0)info.append("\nKuruldu: ").append(df.format(new Date(app.firstInstall)));
        if(app.lastUpdate>0&&app.lastUpdate!=app.firstInstall)info.append(" · güncellendi: ").append(df.format(new Date(app.lastUpdate)));
        if(app.idleDays>=0)info.append("\nSon kullanım: ").append(app.idleDays==0?"bugün":app.idleDays+" gün önce");
        add(ModernUi.muted(this,info.toString(),12),12);

        // ---- Special access
        if(app.accessibility||app.notificationReader||app.deviceAdmin){
            add(ModernUi.section(this,"Özel erişimler","Android bunları yalnızca ayarlarından kapatmaya izin verir."),22);
            if(app.accessibility)add(item("Erişilebilirlik hizmeti","Ekranı okuyabilir, senin yerine dokunabilir.","Ayarlarda kapat",
                    ()->open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))),10);
            if(app.notificationReader)add(item("Bildirim okuma","Tüm bildirimleri ve içeriklerini görebilir.","Ayarlarda kapat",
                    ()->open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))),10);
            if(app.deviceAdmin)add(item("Cihaz yöneticisi","Kaldırmadan önce bu yetkinin kapatılması gerekir.","Ayarlarda kapat",
                    ()->open(new Intent(Settings.ACTION_SECURITY_SETTINGS))),10);
        }

        // ---- Runtime permissions
        boolean ultra=access.approved();
        add(ModernUi.section(this,"Verilmiş izinler",app.granted.isEmpty()?"Hassas bir izni yok.":
                ultra?"Geri al: izin hemen kapanır. Uygulama yeniden isteyebilir; reddedersen kapalı kalır."
                        :"Ultra Mod bağlı olmadığı için izinler uygulamanın ayarlarından kapatılır."),22);
        for(SecurityScan.Group g:app.granted){
            List<String> perms=app.grantedPermissions.get(g.key);
            add(item(g.label,g.why,ultra?"Geri al":"Ayarlar",()->{
                if(ultra)revoke(g,perms);else openAppSettings();}),10);
        }

        // ---- App ops (Ultra Mod)
        if(ops!=null){
            add(ModernUi.section(this,"Özel yetkiler (Ultra Mod)","Android'in ayrıca tuttuğu yetkiler. Kapatınca uygulama o işi yapamaz."),22);
            for(String[] op:OPS){
                String mode=ops.get(op[0]);
                boolean general=op[0].equals("RUN_ANY_IN_BACKGROUND")||op[0].equals("READ_CLIPBOARD")
                        ||op[0].equals("AUTO_REVOKE_PERMISSIONS_IF_UNUSED");
                if(mode==null&&!general)continue;
                boolean on=mode==null||mode.equals("allow")||mode.equals("foreground")
                        ||(general&&mode.equals("default"));
                String state=on?"Açık":"Kapalı";
                add(item(op[1]+" · "+state,opHelp(op[0]),on?"Kapat":"Aç",()->setOp(op[0],on?op[2]:"allow")),10);
            }
        } else if(!app.system){
            add(ModernUi.muted(this,"Ultra Mod bağlanırsa arka planda çalışma, panoyu okuma ve diğer özel yetkiler de buradan kapatılabilir.",11),14);
        }

        // ---- Trackers
        add(ModernUi.section(this,"İzleyiciler","Uygulamanın içinde bulunan reklam, analitik ve pazarlama kütüphaneleri."),22);
        if(trackers==null){
            Button b=ModernUi.button(this,"İzleyicileri tara",false);b.setOnClickListener(v->scanTrackers());add(b,10);
        } else if(trackers.found.isEmpty()){
            add(ModernUi.muted(this,"Bilinen bir izleyici kütüphanesi bulunmadı.",12),10);
        } else {
            LinearLayout card=ModernUi.card(this);
            for(TrackerScanner.Tracker t:trackers.found){
                LinearLayout r=ModernUi.row(this);
                r.addView(ModernUi.text(this,t.name,13,ModernUi.TEXT,false),new LinearLayout.LayoutParams(0,-2,1));
                r.addView(ModernUi.muted(this,t.category,11));
                card.addView(r,ModernUi.space(this,-1,-2,card.getChildCount()==0?0:8));
            }
            add(card,10);
            add(ModernUi.muted(this,"Kütüphanenin bulunması her zaman çalıştığı anlamına gelmez. İnterneti engellemek bu "
                    +"kütüphanelerin veri göndermesini de durdurur.",11),8);
        }

        // ---- VirusTotal
        add(ModernUi.section(this,"Virüs kontrolü","Uygulama dosyasının parmak izi (SHA-256) telefonda hesaplanır. "
                +"Dosyanın kendisi gönderilmez; tarayıcıda 70'e yakın antivirüs motorunun sonucunu görürsün."),22);
        if(hash==null){
            Button h=ModernUi.button(this,"Parmak izini hesapla",false);h.setOnClickListener(v->computeHash());add(h,10);
        } else {
            TextView ht=ModernUi.muted(this,hash,11);ht.setTypeface(ModernUi.monoFont(this,false));ht.setTextIsSelectable(true);add(ht,10);
            LinearLayout acts=ModernUi.row(this);
            Button vt=ModernUi.button(this,"VirusTotal'da aç",true),copy=ModernUi.button(this,"Kopyala",false);
            acts.addView(vt,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);cp.leftMargin=ModernUi.dp(this,8);
            acts.addView(copy,cp);add(acts,10);
            vt.setOnClickListener(v->open(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.virustotal.com/gui/file/"+hash))));
            copy.setOnClickListener(v->{ClipboardManager cm=getSystemService(ClipboardManager.class);
                if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("SHA-256",hash));});
            add(ModernUi.muted(this,"VirusTotal \"bulunamadı\" derse dosya daha önce hiç taranmamış demektir; "
                    +"bu tek başına iyi ya da kötü bir işaret değildir. Mağaza dışından kurulan uygulamalarda yaygındır.",11),8);
        }

        // ---- Internet
        boolean blocked=Firewall.isBlocked(this,pkg);
        add(ModernUi.section(this,"İnternet",blocked?(Firewall.enabled(this)?"Bu uygulamanın interneti kesik.":
                "Engelleme listesinde ama internet engelleme şu an kapalı."):"Uygulama internete çıkabiliyor."),22);
        Button net=blocked?ModernUi.button(this,"İnternete izin ver",false):ModernUi.dangerButton(this,"İnterneti engelle");
        net.setOnClickListener(v->toggleInternet(!blocked));add(net,10);

        // ---- Other
        add(ModernUi.section(this,"Diğer",null),22);
        add(ModernUi.actionCard(this,"⛨",app.trusted?"Güvenilir işaretini kaldır":"Güvendiğim uygulama",
                app.trusted?"Yeniden riskli sayısına ve mağaza dışı filtresine girer":"Riskli sayısına ve mağaza dışı filtresine girmesin",
                ()->{SecurityScan.setTrusted(this,pkg,!app.trusted);app.trusted=!app.trusted;render();}),0);
        add(ModernUi.actionCard(this,"▦","Uygulama ayarları",ops==null?"İzinler ve \"Kullanılmıyorsa uygulama etkinliğini duraklat\" burada"
                :"Android'in uygulama bilgisi ekranı",this::openAppSettings),6);
        if(!app.system){
            Button remove=ModernUi.dangerButton(this,"Uygulamayı kaldır");remove.setOnClickListener(v->confirmRemove());add(remove,16);
        }
    }

    private static String opHelp(String op){
        switch(op){
            case "RUN_ANY_IN_BACKGROUND":return "Kapatınca uygulama sen açmadıkça çalışmaz; bildirimleri gecikebilir.";
            case "READ_CLIPBOARD":return "Kopyaladığın metinleri okuyabilir.";
            case "SYSTEM_ALERT_WINDOW":return "Diğer uygulamaların üstünde pencere açabilir.";
            case "REQUEST_INSTALL_PACKAGES":return "Başka uygulamalar indirip kurabilir.";
            case "MANAGE_EXTERNAL_STORAGE":return "Telefondaki tüm dosyaları okuyup silebilir.";
            case "GET_USAGE_STATS":return "Hangi uygulamayı ne zaman kullandığını görebilir.";
            case "SCHEDULE_EXACT_ALARM":return "Telefonu tam zamanında uyandırabilir.";
            case "AUTO_REVOKE_PERMISSIONS_IF_UNUSED":return "Açıkken, aylarca açmadığında Android izinlerini kendisi geri alır.";
            default:return "";
        }
    }
    private View item(String title,String detail,String action,Runnable run){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,12);row.setPadding(pad+2,pad,pad,pad);
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.rightMargin=ModernUi.dp(this,10);row.addView(text,tp);
        text.addView(ModernUi.text(this,title,14,ModernUi.TEXT,true));
        if(detail!=null&&!detail.isEmpty())text.addView(ModernUi.muted(this,detail,11),ModernUi.space(this,-1,-2,3));
        TextView b=ModernUi.badge(this,action,ModernUi.TEXT);
        b.setPadding(ModernUi.dp(this,12),ModernUi.dp(this,9),ModernUi.dp(this,12),ModernUi.dp(this,9));
        b.setClickable(true);b.setFocusable(true);b.setOnClickListener(v->run.run());
        b.setContentDescription(title+": "+action);
        row.addView(b);return row;
    }
    private boolean open(Intent i){
        try{startActivity(i);return true;}catch(Exception e){return false;}
    }
    private void openAppSettings(){open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));}

    private void revoke(SecurityScan.Group g,List<String> perms){
        if(busy||perms==null)return;busy=true;
        io.execute(()->{
            List<String> failed=new ArrayList<>();
            for(String p:perms){
                UltraAccess.Shell r=access.packageCommand("pm","revoke",pkg,p);
                if(!r.ok)failed.add(p.substring(p.lastIndexOf('.')+1)+": "+r.text.replace('\n',' '));
            }
            ActionLog.add(this,"İzin geri alma",app.name+" · "+g.label+(failed.isEmpty()?"":" · "+failed.size()+" başarısız"));
            runOnUiThread(()->{busy=false;if(isDestroyed())return;
                if(!failed.isEmpty())message(g.label,"Bazı izinler geri alınamadı:\n"+String.join("\n",failed)
                        +"\n\nSistem izinleri ve eski Android için yazılmış uygulamalar bu şekilde değiştirilemeyebilir.");
                load();});
        });
    }
    private void setOp(String op,String mode){
        if(busy)return;busy=true;
        io.execute(()->{
            boolean uid;synchronized(uidOps){uid=uidOps.contains(op);}
            UltraAccess.Shell r=uid?access.packageCommand("appops","set","--uid",pkg,op,mode)
                    :access.packageCommand("appops","set",pkg,op,mode);
            ActionLog.add(this,"Özel yetki",app.name+" · "+op+" → "+mode+(r.ok?"":" · başarısız"));
            runOnUiThread(()->{busy=false;if(isDestroyed())return;
                if(!r.ok)message("Değiştirilemedi",r.text);load();});
        });
    }
    private void scanTrackers(){
        if(busy)return;busy=true;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"İzleyiciler taranıyor",status);
        status[0].setText(app.name);
        io.execute(()->{
            TrackerScanner.Result r=TrackerScanner.scan(this,app);
            runOnUiThread(()->{busy=false;try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                if(r.failed)message("Taranamadı","Uygulama dosyası okunamadı ("+r.error+").");else trackers=r;
                render();});
        });
    }
    private void computeHash(){
        if(busy||app.sourceDir==null)return;busy=true;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Parmak izi hesaplanıyor",status);
        io.execute(()->{
            String h=null,err=null;
            try{h=SecurityScan.sha256(app.sourceDir);}catch(Exception e){err=e.getClass().getSimpleName();}
            String fh=h,fe=err;
            runOnUiThread(()->{busy=false;try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                if(fh==null)message("Hesaplanamadı",fe);else{hash=fh;render();}});
        });
    }

    // ---- Internet
    private boolean pendingBlock;
    private void toggleInternet(boolean block){
        Firewall.setBlocked(this,pkg,block);
        if(block){
            Intent prepare;try{prepare=VpnService.prepare(this);}catch(Exception e){prepare=null;}
            if(prepare!=null){
                pendingBlock=true;
                new AlertDialog.Builder(this).setTitle("İnternet engelleme")
                        .setMessage("Android bir sonraki ekranda ClearOS için VPN izni isteyecek. Bu VPN telefonun içinde "
                                +"kalır; yalnızca engellediğin uygulamaların trafiği ona girer ve atılır. Başka bir VPN "
                                +"kullanıyorsan ikisi aynı anda çalışamaz.")
                        .setNegativeButton("Vazgeç",(d,w)->{Firewall.setBlocked(this,pkg,false);pendingBlock=false;render();})
                        .setOnCancelListener(d->{Firewall.setBlocked(this,pkg,false);pendingBlock=false;render();})
                        .setPositiveButton("Devam",(d,w)->{
                            Intent p;try{p=VpnService.prepare(this);}catch(Exception e){p=null;}
                            if(p!=null)try{startActivityForResult(p,REQ_VPN);}catch(Exception e){message("Açılamadı",e.toString());}
                            else{Firewall.setEnabled(this,true);Firewall.apply(this);render();}
                        }).show();
                return;
            }
            Firewall.setEnabled(this,true);
        }
        Firewall.apply(this);
        ActionLog.add(this,"İnternet engelleme",app.name+(block?" engellendi":" serbest bırakıldı"));
        render();
    }

    // ---- Remove
    private void confirmRemove(){
        new AlertDialog.Builder(this).setTitle("Kaldır")
                .setMessage(app.name+" ve verileri silinecek. Geri alınamaz."+(app.deviceAdmin?"\n\nÖnce cihaz yöneticisi yetkisini kapatman gerekir.":""))
                .setNegativeButton("Vazgeç",null).setPositiveButton("Kaldır",(d,w)->remove()).show();
    }
    @SuppressWarnings("deprecation")
    private void remove(){
        if(busy)return;busy=true;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Kaldırılıyor",status);status[0].setText(app.name);
        io.execute(()->{
            Leftovers.Found trace=Leftovers.collect(this,pkg,app.name);
            if(access.approved()){
                UltraAccess.Shell r=access.removePackage(pkg,false);
                boolean gone=!installed();
                if(gone){ActionLog.add(this,"Uygulama kaldırma","1 uygulama · "+app.name);Firewall.setBlocked(this,pkg,false);}
                runOnUiThread(()->{busy=false;try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                    if(isDestroyed())return;
                    if(!gone){message("Kaldırılamadı",r.text);return;}
                    List<Leftovers.Found> l=new ArrayList<>();if(trace!=null)l.add(trace);
                    if(l.isEmpty())finish();else Leftovers.offer(this,l,access,this::finish);
                });
            } else runOnUiThread(()->{
                busy=false;try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                pendingTrace=trace;
                try{startActivityForResult(new Intent(Intent.ACTION_UNINSTALL_PACKAGE,Uri.parse("package:"+pkg))
                        .putExtra(Intent.EXTRA_RETURN_RESULT,true),REQ_UNINSTALL);}
                catch(Exception e){message("Açılamadı",e.toString());}
            });
        });
    }
    private boolean installed(){
        try{getPackageManager().getPackageInfo(pkg,0);return true;}catch(PackageManager.NameNotFoundException e){return false;}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REQ_VPN){
            if(result==RESULT_OK){Firewall.setEnabled(this,true);Firewall.apply(this);
                ActionLog.add(this,"İnternet engelleme",(app==null?pkg:app.name)+" engellendi");}
            else if(pendingBlock)Firewall.setBlocked(this,pkg,false);
            pendingBlock=false;if(app!=null)render();
        } else if(request==REQ_UNINSTALL){
            if(!installed()){
                ActionLog.add(this,"Uygulama kaldırma","1 uygulama · "+(app==null?pkg:app.name));
                Firewall.setBlocked(this,pkg,false);
                List<Leftovers.Found> l=new ArrayList<>();if(pendingTrace!=null)l.add(pendingTrace);pendingTrace=null;
                if(l.isEmpty())finish();else Leftovers.offer(this,l,access,this::finish);
            }
        }
    }
    private void message(String t,String m){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(t).setMessage(m).setPositiveButton("Tamam",null).show();
    }
}
