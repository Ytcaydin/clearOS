package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finds apps that still exist on the phone but do not show up: removed for this user with data kept,
 * disabled, suspended, archived, installed only in another profile, or without a home-screen icon.
 */
public final class HiddenAppsActivity extends Activity {
    private static final class Pkg {
        String pkg,name,version,installer;long firstInstall;Drawable icon;
        boolean system,notInstalled,disabled,suspended,archived,noLauncher;
        boolean problem(){return notInstalled||disabled||suspended||archived;}
        String state(){
            List<String> s=new ArrayList<>();
            if(archived)s.add("Arşivlenmiş");
            if(notInstalled)s.add("Bu kullanıcı için kaldırılmış, kaydı duruyor");
            if(disabled)s.add("Devre dışı");
            if(suspended)s.add("Askıya alınmış");
            if(s.isEmpty()&&noLauncher)s.add("Kurulu · ana ekran simgesi yok");
            if(s.isEmpty())s.add("Kurulu ve görünür");
            return String.join(" · ",s);
        }
    }

    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content,list;
    private UltraAccess access;
    private List<Pkg> all=new ArrayList<>();
    private String query="";

    @Override public void onCreate(Bundle state){
        super.onCreate(state);access=new UltraAccess(this);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Kayıp uygulamalar","Telefonda olup listede görünmeyenler"));
        EditText search=new EditText(this);search.setHint("Uygulama ara (ör. zarchiver)");search.setSingleLine(true);
        search.setTextColor(ModernUi.TEXT);search.setHintTextColor(ModernUi.FAINT);
        search.setBackground(ModernUi.outlined(this,ModernUi.PANEL,14));
        int p=ModernUi.dp(this,14);search.setPadding(p,p,p,p);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e){query=e.toString().trim().toLowerCase(Locale.ROOT);render();}
        });
        root.addView(search,ModernUi.space(this,-1,-2,14));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,10),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
        String q=getIntent().getStringExtra("query");if(q!=null){search.setText(q);}
    }
    @Override protected void onResume(){super.onResume();load();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    @SuppressWarnings("deprecation")
    private List<ApplicationInfo> everything(PackageManager pm){
        long flags=PackageManager.MATCH_UNINSTALLED_PACKAGES|PackageManager.MATCH_DISABLED_COMPONENTS;
        if(Build.VERSION.SDK_INT>=35)flags|=PackageManager.MATCH_ARCHIVED_PACKAGES;
        if(Build.VERSION.SDK_INT>=33)return pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags));
        return pm.getInstalledApplications((int)flags);
    }
    private void load(){
        if(all.isEmpty()){content.removeAllViews();add(ModernUi.muted(this,"Uygulama kayıtları okunuyor…",13),6);}
        io.execute(()->{
            PackageManager pm=getPackageManager();
            Set<String> launchable=new HashSet<>();
            for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0))
                launchable.add(r.activityInfo.packageName);
            List<Pkg> out=new ArrayList<>();
            for(ApplicationInfo info:everything(pm)){
                if(info.packageName.equals(getPackageName()))continue;
                Pkg k=new Pkg();k.pkg=info.packageName;
                CharSequence label=null;try{label=pm.getApplicationLabel(info);}catch(Exception ignored){}
                k.name=label==null?info.packageName:label.toString();
                k.system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
                k.notInstalled=(info.flags&ApplicationInfo.FLAG_INSTALLED)==0;
                k.suspended=(info.flags&ApplicationInfo.FLAG_SUSPENDED)!=0;
                k.archived=Build.VERSION.SDK_INT>=35&&info.isArchived;
                if(k.archived)k.notInstalled=false;
                int setting=PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
                try{setting=pm.getApplicationEnabledSetting(info.packageName);}catch(Exception ignored){}
                k.disabled=!info.enabled||setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                        ||setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
                k.noLauncher=!launchable.contains(info.packageName);
                try{PackageInfo pi=pm.getPackageInfo(info.packageName,PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    k.version=pi.versionName;k.firstInstall=pi.firstInstallTime;}catch(Exception ignored){}
                try{k.installer=pm.getInstallSourceInfo(info.packageName).getInstallingPackageName();}catch(Exception ignored){}
                try{k.icon=pm.getApplicationIcon(info);}catch(Exception ignored){}
                out.add(k);
            }
            out.sort((a,b)->a.name.compareToIgnoreCase(b.name));
            runOnUiThread(()->{if(isDestroyed())return;all=out;render();});
        });
    }

    private void render(){
        content.removeAllViews();
        if(all.isEmpty())return;
        if(!query.isEmpty()){
            List<Pkg> hits=new ArrayList<>();
            for(Pkg k:all)if(k.name.toLowerCase(Locale.ROOT).contains(query)||k.pkg.toLowerCase(Locale.ROOT).contains(query))hits.add(k);
            add(ModernUi.section(this,hits.size()+" sonuç","Sistem uygulamaları dahil tüm kayıtlar"),2);
            if(hits.isEmpty())add(ModernUi.muted(this,"Telefonda bu isimde bir uygulama kaydı yok. Uygulama tamamen silinmiş; yeni sürüm normal şekilde kurulabilmeli.",12),8);
            for(Pkg k:hits)add(row(k),8);
            return;
        }
        List<Pkg> problems=new ArrayList<>(),iconless=new ArrayList<>();
        for(Pkg k:all){
            // Phone makers ship many system parts "not installed" for the main profile (e.g. Private Space):
            // only apps you installed yourself count as lost. System ones are still found by search.
            if(k.system||platformPart(k.pkg))continue;
            if(k.problem())problems.add(k);
            else if(k.noLauncher)iconless.add(k);
        }
        add(ModernUi.section(this,problems.isEmpty()?"Kayıp uygulama yok":problems.size()+" kayıp uygulama",
                "Kaldırılmış ama kaydı duran, devre dışı, askıda veya arşivlenmiş"),2);
        if(problems.isEmpty())add(ModernUi.muted(this,"Aradığın uygulama burada yoksa yukarıdan adıyla ara.",12),8);
        for(Pkg k:problems)add(row(k),8);
        if(!iconless.isEmpty()){
            add(ModernUi.section(this,"Simgesi olmayanlar","Kurulu ama ana ekranda görünmüyor (klavye, eklenti vb. olabilir)"),24);
            for(Pkg k:iconless)add(row(k),8);
        }
        if(!access.approved())
            add(ModernUi.muted(this,"Ultra Mod (Shizuku) bağlanırsa uygulamalar buradan geri getirilebilir ve diğer profillerdeki (Gizli Alan, iş profili) kurulumlar da görünür.",11),18);
    }

    /** Google / Android / phone-maker components delivered through the store: not user apps. */
    private static boolean platformPart(String p){
        return p.startsWith("com.google.android.")||p.startsWith("com.android.")||p.startsWith("android.")
                ||p.startsWith("com.nothing.")||p.startsWith("com.qualcomm.")||p.startsWith("com.mediatek.")
                ||p.startsWith("vendor.")||p.equals("com.google.ar.core");
    }
    private View row(Pkg k){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,pad,pad);
        ImageView icon=new ImageView(this);if(k.icon!=null)icon.setImageDrawable(k.icon);
        if(k.problem())icon.setAlpha(.45f);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,40),ModernUi.dp(this,40)));
        LinearLayout t=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(t,tp);
        t.addView(ModernUi.text(this,k.name,14,ModernUi.TEXT,true));
        t.addView(ModernUi.text(this,k.state(),11,k.problem()?ModernUi.ACCENT_TEXT:ModernUi.MUTED,false),ModernUi.space(this,-1,-2,3));
        TextView id=ModernUi.muted(this,k.pkg,10);id.setSingleLine(true);t.addView(id,ModernUi.space(this,-1,-2,2));
        row.setOnClickListener(v->details(k));
        return row;
    }

    private String installerName(String p){
        if(p==null)return "bilinmiyor";
        if(p.equals("com.android.vending"))return "Play Store";
        if(p.contains("packageinstaller"))return "APK dosyasından";
        return p;
    }
    /** Per-user lines from dumpsys: "User 0: … installed=false hidden=false suspended=false … enabled=0". */
    private String userStates(String dump){
        StringBuilder b=new StringBuilder();
        for(String line:dump.split("\n")){
            String l=line.trim();
            if(!l.startsWith("User ")||!l.contains("installed="))continue;
            String user=l.substring(5,l.indexOf(':')>5?l.indexOf(':'):l.length());
            boolean inst=l.contains("installed=true"),hidden=l.contains("hidden=true"),susp=l.contains("suspended=true");
            boolean arch=l.contains("isArchived=true")||l.contains("archiveState=");
            String who=user.equals("0")?"Ana profil":"Profil "+user+" (Gizli Alan / iş profili / klon)";
            b.append("\n• ").append(who).append(": ").append(inst?"kurulu":"kurulu değil")
                    .append(hidden?" · gizli":"").append(susp?" · askıda":"").append(arch&&!inst?" · arşivde":"");
        }
        return b.toString();
    }

    private void details(Pkg k){
        String base=k.name+"\n"+k.pkg
                +"\n\nDurum: "+k.state()
                +"\nSürüm: "+(k.version==null?"?":k.version)
                +"\nKaynak: "+installerName(k.installer)
                +(k.firstInstall>0?"\nİlk kurulum: "+new SimpleDateFormat("d MMM yyyy",Locale.forLanguageTag("tr")).format(new Date(k.firstInstall)):"");
        if(!access.approved()){showDetails(k,base+"\n\nProfil bilgisi ve geri getirme için Ultra Mod (Shizuku) gerekir.");return;}
        AlertDialog wait=new AlertDialog.Builder(this).setTitle(k.name).setMessage("Profiller kontrol ediliyor…").show();
        io.execute(()->{
            UltraAccess.Shell dump=access.packageCommand("dumpsys","package",k.pkg);
            String users=dump.text==null?"":userStates(dump.text);
            runOnUiThread(()->{
                try{wait.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                showDetails(k,base+(users.isEmpty()?"":"\n\nProfiller:"+users)
                        +(k.problem()?"\n\nAynı uygulamanın farklı imzalı bir APK'sı (ör. başka siteden indirilmiş sürüm) bu kayıt durdukça kurulamaz: Android bunu güncelleme sayar ve imza uyuşmadığı için reddeder.":""));
            });
        });
    }
    private void showDetails(Pkg k,String text){
        AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(k.name).setMessage(text).setNegativeButton("Kapat",null);
        boolean shizuku=access.approved();
        if(k.archived)d.setPositiveButton("Play Store'da aç",(x,w)->openStore(k.pkg));
        else if(k.problem()&&shizuku)d.setPositiveButton("Geri getir",(x,w)->restore(k));
        else d.setPositiveButton("Uygulama bilgisi",(x,w)->openSettings(k.pkg));
        if(!k.system)d.setNeutralButton("Tamamen kaldır",(x,w)->confirmPurge(k));
        d.show();
    }

    private void restore(Pkg k){
        AlertDialog wait=new AlertDialog.Builder(this).setTitle("Geri getiriliyor").setMessage(k.name).setCancelable(false).show();
        io.execute(()->{
            StringBuilder log=new StringBuilder();boolean ok=true;
            if(k.notInstalled){UltraAccess.Shell r=access.packageCommand("pm","install-existing","--user","0",k.pkg);
                ok&=r.ok;log.append("install-existing: ").append(r.text).append('\n');}
            if(k.disabled){UltraAccess.Shell r=access.packageCommand("pm","enable","--user","0",k.pkg);
                ok&=r.ok;log.append("enable: ").append(r.text).append('\n');}
            if(k.suspended){UltraAccess.Shell r=access.packageCommand("pm","unsuspend","--user","0",k.pkg);
                ok&=r.ok;log.append("unsuspend: ").append(r.text).append('\n');}
            boolean done=ok;
            ActionLog.add(this,"Uygulama geri getirme",k.name+" ("+k.pkg+") · "+(done?"başarılı":"başarısız"));
            runOnUiThread(()->{
                try{wait.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                Intent launch=getPackageManager().getLaunchIntentForPackage(k.pkg);
                AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(done?"Geri getirildi":"Geri getirilemedi")
                        .setMessage(done?k.name+" yeniden kullanılabilir."
                                :"Android uygulamayı geri getiremedi. Uygulamanın dosyaları silinmiş olabilir; bu durumda kaydı tamamen kaldırıp yeniden kurmak gerekir.\n\n"+log.toString().trim())
                        .setNegativeButton("Kapat",null);
                if(done&&launch!=null)b.setPositiveButton("Aç",(x,w)->startActivity(launch));
                else if(!done&&!k.system)b.setPositiveButton("Tamamen kaldır",(x,w)->confirmPurge(k));
                b.show();load();
            });
        });
    }
    private void confirmPurge(Pkg k){
        new AlertDialog.Builder(this).setTitle("Tamamen kaldır")
                .setMessage(k.name+" ve kalan verileri telefondan silinecek. Ardından uygulamanın istediğin sürümünü sıfırdan kurabilirsin.\n\nAyarları ve uygulama içi veriler geri gelmez.")
                .setNegativeButton("Vazgeç",null).setPositiveButton("Kaldır",(x,w)->purge(k)).show();
    }
    @SuppressWarnings("deprecation")
    private void purge(Pkg k){
        if(!access.approved()){
            try{startActivity(new Intent(Intent.ACTION_UNINSTALL_PACKAGE,Uri.parse("package:"+k.pkg)));}
            catch(Exception e){openSettings(k.pkg);}
            return;
        }
        io.execute(()->{
            Leftovers.Found trace=Leftovers.collect(this,k.pkg,k.name);
            UltraAccess.Shell r=access.removePackage(k.pkg,false);
            boolean gone=true;
            try{getPackageManager().getPackageInfo(k.pkg,PackageManager.MATCH_UNINSTALLED_PACKAGES);gone=false;}
            catch(PackageManager.NameNotFoundException e){gone=true;}
            boolean ok=gone;
            ActionLog.add(this,"Uygulama kaydı kaldırma",k.name+" ("+k.pkg+") · "+(ok?"başarılı":r.text));
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(ok){Leftovers.offer(this,java.util.Collections.singletonList(trace),access,()->{
                    new AlertDialog.Builder(this).setTitle("Kaldırıldı")
                            .setMessage(k.name+" telefondan tamamen silindi. İstersen yeni APK'yı şimdi kurabilirsin.")
                            .setPositiveButton("Tamam",null).show();load();});return;}
                new AlertDialog.Builder(this).setTitle(ok?"Kaldırıldı":"Kaldırılamadı")
                        .setMessage(ok?k.name+" telefondan tamamen silindi. Yeni APK'yı şimdi kurabilirsin."
                                :"Android kaydı silmedi: "+r.text+"\n\nUygulama başka bir profilde (Gizli Alan) kuruluysa önce oradan kaldırılması gerekebilir.")
                        .setPositiveButton("Tamam",null).show();
                load();
            });
        });
    }
    private void openSettings(String pkg){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));}
        catch(Exception e){new AlertDialog.Builder(this).setMessage("Ayar açılamadı").setPositiveButton("Tamam",null).show();}
    }
    private void openStore(String pkg){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+pkg)));}
        catch(Exception e){startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id="+pkg)));}
    }
}
