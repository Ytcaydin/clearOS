package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Apps not opened for N days. Nothing is removed without the user's confirmation; with Ultra Mod
 * (Shizuku) the confirmed batch is removed in one go, otherwise Android asks for each app.
 */
public final class UnusedAppsActivity extends Activity {
    private static final int[] DAYS={30,90,180};
    private static final String[] DAY_LABELS={"1 ay","3 ay","6 ay"};
    private static final int REQ_UNINSTALL=5521;
    /** Rarely opened but important: never picked by "Tümünü seç". Matched on name and package. */
    private static final String[] CAREFUL={"authenticator","2fa","otp","auth","bank","banka","wallet","cüzdan","cuzdan",
            "edevlet","e-devlet","turkiye.gov","mhrs","ziraat","garanti","akbank","isbank","işcep","iscep","yapikredi",
            "yapı kredi","vakif","vakıf","halkbank","qnb","enpara","deniz","papara","ininal","ing","kuveyt","teb",
            "sağlık","saglik","nabız","nabiz","hes","password","şifre","sifre","bitwarden","1password","keepass","vpn"};

    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private UltraAccess access;
    private SharedPreferences prefs;
    private int days;
    private List<AppInsights.App> apps;
    private final Map<String,Drawable> icons=new HashMap<>();
    private final Set<String> selected=new HashSet<>();
    private boolean busy;
    private TextView selectionText;
    // System-dialog fallback queue (no Shizuku).
    private final ArrayDeque<AppInsights.App> queue=new ArrayDeque<>();
    private final List<AppInsights.App> queueDone=new ArrayList<>();
    private int queueTotal;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        access=new UltraAccess(this);
        prefs=getSharedPreferences("unused_apps",0);
        days=prefs.getInt("days",90);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Kullanılmayan uygulamalar","Uzun süredir açılmayanlar · onayınla kaldırılır"));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    @Override protected void onResume() {super.onResume();if(!busy&&queue.isEmpty())load();}
    @Override protected void onDestroy() {io.shutdownNow();super.onDestroy();}

    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void load() {
        content.removeAllViews();
        if(!AppInsights.hasUsageAccess(this)){
            add(ModernUi.section(this,"Kullanım erişimi gerekli",
                    "Bir uygulamanın en son ne zaman açıldığını yalnızca bu izinle görebiliriz. İzin ayarlarda ClearOS Ultra'yı seçip açılır."),2);
            Button grant=ModernUi.button(this,"Kullanım erişimi ver",true);
            grant.setOnClickListener(v->{try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}
                catch(Exception e){message("Ayar açılamadı",e.toString());}});
            add(grant,16);return;
        }
        add(ModernUi.muted(this,"Uygulamalar inceleniyor…",13),8);
        int d=days;
        io.execute(()->{
            List<AppInsights.App> found=AppInsights.unused(this,d);
            PackageManager pm=getPackageManager();Map<String,Drawable> pics=new HashMap<>();
            for(AppInsights.App a:found)try{pics.put(a.packageName,pm.getApplicationIcon(a.packageName));}catch(Exception ignored){}
            long total=AppInsights.total(found);
            prefs.edit().putInt("count",found.size()).putLong("bytes",total).putLong("when",System.currentTimeMillis()).apply();
            runOnUiThread(()->{
                if(isDestroyed())return;
                apps=found;icons.clear();icons.putAll(pics);
                Set<String> still=new HashSet<>();for(AppInsights.App a:found)still.add(a.packageName);
                selected.retainAll(still);
                render();
            });
        });
    }

    private boolean careful(AppInsights.App a) {
        String hay=(a.name+" "+a.packageName).toLowerCase(Locale.forLanguageTag("tr"));
        for(String k:CAREFUL){
            if(k.length()<=3){ // short words: whole-word only (avoid "ing" in "shopping")
                for(String part:hay.split("[^a-z0-9çğıöşü]+"))if(part.equals(k))return true;
            } else if(hay.contains(k))return true;
        }
        return false;
    }
    private boolean shizuku(){return access.approved();}
    private boolean canArchive(){return Build.VERSION.SDK_INT>=35&&shizuku();}

    private void render() {
        content.removeAllViews();
        // Period chips.
        LinearLayout chips=ModernUi.row(this);
        for(int i=0;i<DAYS.length;i++){
            int value=DAYS[i];
            TextView chip=ModernUi.badge(this,DAY_LABELS[i]+"+",days==value?ModernUi.TEAL:ModernUi.MUTED);
            chip.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);if(i>0)cp.leftMargin=ModernUi.dp(this,8);
            chip.setOnClickListener(v->{if(busy||days==value)return;days=value;prefs.edit().putInt("days",value).apply();load();});
            chips.addView(chip,cp);
        }
        add(chips,0);

        long total=AppInsights.total(apps);
        add(ModernUi.label(this,DAY_LABELS[indexOf(days)]+"dır açılmayan",10,ModernUi.MUTED),20);
        add(ModernUi.figure(this,ModernUi.bytes(total),40,ModernUi.TEXT),4);
        add(ModernUi.muted(this,apps.size()+" uygulama · uygulama + verileri",13),4);

        if(apps.isEmpty()){
            add(ModernUi.muted(this,"Bu süre boyunca açılmamış bir uygulama yok. Sistem uygulamaları, klavye, ana ekran, "
                    +"varsayılan tarayıcı/SMS/telefon, erişilebilirlik ve Shizuku hiçbir zaman listelenmez.",12),18);
            return;
        }

        LinearLayout pick=ModernUi.row(this);
        Button all=ModernUi.button(this,"Tümünü seç",false),none=ModernUi.button(this,"Seçimi kaldır",false);
        pick.addView(all,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);np.leftMargin=ModernUi.dp(this,8);
        pick.addView(none,np);add(pick,20);
        all.setOnClickListener(v->{for(AppInsights.App a:apps)if(!careful(a))selected.add(a.packageName);render();});
        none.setOnClickListener(v->{selected.clear();render();});

        selectionText=ModernUi.muted(this,"",12);add(selectionText,12);updateSelection();

        LinearLayout acts=ModernUi.row(this);
        Button remove=ModernUi.dangerButton(this,"Kaldır");
        if(canArchive()){
            Button archive=ModernUi.button(this,"Arşivle",true);
            acts.addView(archive,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);rp.leftMargin=ModernUi.dp(this,8);
            acts.addView(remove,rp);
            archive.setOnClickListener(v->confirm(true));
        } else acts.addView(remove,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        remove.setOnClickListener(v->confirm(false));
        add(acts,8);
        add(ModernUi.muted(this,canArchive()
                ?"Arşivle: uygulama silinir ama verilerin ve simgesi kalır; simgeye dokununca Play Store'dan geri iner. Kaldır: uygulama ve verileri tamamen silinir."
                :shizuku()?"Kaldır: uygulama ve verileri tamamen silinir. Seçilenler tek seferde kaldırılır."
                :"Ultra Mod (Shizuku) bağlı değil: Android her uygulama için ayrı onay isteyecek.",11),8);

        long now=System.currentTimeMillis();
        boolean anyCareful=false;
        for(AppInsights.App a:apps){
            boolean c=careful(a);anyCareful|=c;
            add(row(a,now,c),10);
        }
        if(anyCareful)add(ModernUi.muted(this,"● işaretliler (banka, kimlik doğrulayıcı, şifre, e-Devlet, VPN gibi) seyrek açılsa da önemli olabilir; "
                +"\"Tümünü seç\" bunları seçmez.",11),14);
        add(ModernUi.muted(this,"Uzun bas: uygulamanın sistem ayarlarını aç.",11),6);
    }
    private int indexOf(int d){for(int i=0;i<DAYS.length;i++)if(DAYS[i]==d)return i;return 1;}

    private String idleText(AppInsights.App a,long now){
        if(a.neverUsedInWindow()&&a.firstInstall>0&&now-a.firstInstall>400L*AppInsights.DAY)return "1 yıldan uzun süredir açılmadı";
        if(a.neverUsedInWindow())return "Kurulduğundan beri açılmadı";
        long d=a.idleDays(now);
        return d>=60?"Son açılış "+(d/30)+" ay önce":"Son açılış "+d+" gün önce";
    }
    private View row(AppInsights.App a,long now,boolean careful){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,4),pad);
        ImageView icon=new ImageView(this);Drawable d=icons.get(a.packageName);if(d!=null)icon.setImageDrawable(d);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,40),ModernUi.dp(this,40)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(text,tp);
        LinearLayout title=ModernUi.row(this);
        if(careful){title.addView(ModernUi.dot(this,ModernUi.ACCENT,6));}
        TextView name=ModernUi.text(this,a.name,14,ModernUi.TEXT,true);name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl=new LinearLayout.LayoutParams(-2,-2);if(careful)nl.leftMargin=ModernUi.dp(this,6);
        title.addView(name,nl);text.addView(title);
        text.addView(ModernUi.muted(this,idleText(a,now)+" · "+(a.storage>=0?ModernUi.bytes(a.storage):"boyut bilinmiyor"),11),
                ModernUi.space(this,-1,-2,4));
        CheckBox check=new CheckBox(this);check.setChecked(selected.contains(a.packageName));
        check.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEAL));
        check.setContentDescription(a.name+" seç");
        row.addView(check,new LinearLayout.LayoutParams(ModernUi.dp(this,44),ModernUi.dp(this,44)));
        check.setOnClickListener(v->{if(!selected.add(a.packageName))selected.remove(a.packageName);updateSelection();});
        row.setOnClickListener(v->check.performClick());
        row.setOnLongClickListener(v->{openAppSettings(a.packageName);return true;});
        return row;
    }
    private void updateSelection(){
        if(selectionText==null||apps==null)return;
        long b=0;int n=0;for(AppInsights.App a:apps)if(selected.contains(a.packageName)){n++;if(a.storage>0)b+=a.storage;}
        selectionText.setText(n==0?"Seçili uygulama yok":n+" uygulama seçili · "+ModernUi.bytes(b));
    }
    private void openAppSettings(String pkg){
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));}
        catch(Exception e){message("Ayar açılamadı",pkg);}
    }

    private List<AppInsights.App> chosen(){
        List<AppInsights.App> out=new ArrayList<>();
        for(AppInsights.App a:apps)if(selected.contains(a.packageName))out.add(a);return out;
    }
    private void confirm(boolean archive){
        if(busy)return;
        List<AppInsights.App> list=chosen();
        if(list.isEmpty()){message("Seçim gerekli","Önce kaldırılacak uygulamaları seç.");return;}
        long bytes=0;StringBuilder names=new StringBuilder();int careful=0;
        for(int i=0;i<list.size();i++){AppInsights.App a=list.get(i);
            bytes+=Math.max(0,archive?a.appBytes:a.storage);if(careful(a))careful++;
            if(i<8)names.append("\n• ").append(a.name);}
        if(list.size()>8)names.append("\n… ve ").append(list.size()-8).append(" uygulama daha");
        int notPlay=0;if(archive)for(AppInsights.App a:list)if(!a.fromPlayStore())notPlay++;
        String msg=(archive
                ?list.size()+" uygulama arşivlenecek · yaklaşık "+ModernUi.bytes(bytes)+" açılır.\nVeriler ve ana ekran simgeleri kalır."
                :list.size()+" uygulama kaldırılacak · "+ModernUi.bytes(bytes)+" açılır.\n\nUygulama verileri de silinir: giriş bilgileri, kayıtlı oyunlar, indirilen içerik. Geri alınamaz.")
                +names
                +(careful>0?"\n\n● "+careful+" seçili uygulama banka/kimlik doğrulayıcı/şifre gibi önemli olabilir. Emin misin?":"")
                +(notPlay>0?"\n\n"+notPlay+" uygulama Play Store'dan kurulmadığı için arşivlenemez; bunlar atlanacak.":"");
        new AlertDialog.Builder(this).setTitle(archive?"Arşivle":"Kaldır").setMessage(msg)
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton(archive?"Arşivle":"Kaldır",(d,w)->{
                    if(shizuku())runShizuku(list,archive);else startSystemQueue(list);
                }).show();
    }

    /** One batch through the Shizuku shell. Each package is re-checked right before removal. */
    private void runShizuku(List<AppInsights.App> list,boolean archive){
        busy=true;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,archive?"Arşivleniyor":"Kaldırılıyor",status);
        Set<String> keep=AppInsights.protectedPackages(this);
        io.execute(()->{
            int ok=0;long freed=0;List<String> fails=new ArrayList<>();Set<String> gone=new HashSet<>();
            List<Leftovers.Found> traces=new ArrayList<>();List<String> names=new ArrayList<>();
            for(int i=0;i<list.size();i++){
                AppInsights.App a=list.get(i);int n=i+1;
                runOnUiThread(()->status[0].setText(n+" / "+list.size()+"\n"+a.name));
                if(keep.contains(a.packageName)){fails.add(a.name+": korunan uygulama");continue;}
                if(archive&&!a.fromPlayStore()){fails.add(a.name+": Play Store dışı, atlandı");continue;}
                if(!installed(a.packageName)){gone.add(a.packageName);continue;}
                // Must be found before removal: Android forgets who created a shared file afterwards.
                Leftovers.Found trace=archive?null:Leftovers.collect(this,a.packageName,a.name);
                UltraAccess.Shell r=access.removePackage(a.packageName,archive);
                boolean removed=archive?r.ok:!installed(a.packageName);
                if(removed){ok++;gone.add(a.packageName);names.add(a.name);freed+=Math.max(0,archive?a.appBytes:a.storage);if(trace!=null)traces.add(trace);}
                else fails.add(a.name+": "+r.text.replace('\n',' '));
            }
            int done=ok;long space=freed;
            ActionLog.add(this,archive?"Uygulama arşivleme":"Uygulama kaldırma",done+" uygulama · "+ModernUi.bytes(space)
                    +(fails.isEmpty()?"":" · "+fails.size()+" başarısız")+(names.isEmpty()?"":" · "+String.join(", ",names)));
            runOnUiThread(()->{
                busy=false;
                try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                selected.removeAll(gone);
                Runnable summary=()->{message(archive?"Arşivleme tamamlandı":"Kaldırma tamamlandı",
                        done+" uygulama "+(archive?"arşivlendi":"kaldırıldı")+" · "+ModernUi.bytes(space)+" açıldı"
                                +(fails.isEmpty()?"":"\n\nYapılamayanlar:\n"+String.join("\n",fails)));
                    load();};
                if(archive||traces.isEmpty())summary.run();else Leftovers.offer(this,traces,access,summary);
            });
        });
    }
    private boolean installed(String pkg){
        try{getPackageManager().getPackageInfo(pkg,0);return true;}catch(PackageManager.NameNotFoundException e){return false;}
    }

    /** Without Shizuku: Android's own uninstall dialog, one app after another. */
    private void startSystemQueue(List<AppInsights.App> list){
        queue.clear();queue.addAll(list);queueDone.clear();queueTotal=list.size();busy=true;nextInQueue();
    }
    @SuppressWarnings("deprecation")
    private void nextInQueue(){
        AppInsights.App a=queue.poll();
        if(a==null){finishQueue();return;}
        if(!installed(a.packageName)){queueDone.add(a);nextInQueue();return;}
        io.execute(()->{
            Leftovers.Found trace=Leftovers.collect(this,a.packageName,a.name);
            runOnUiThread(()->{
                if(isDestroyed())return;
                queueTraces.put(a.packageName,trace);
                Intent i=new Intent(Intent.ACTION_UNINSTALL_PACKAGE,Uri.parse("package:"+a.packageName))
                        .putExtra(Intent.EXTRA_RETURN_RESULT,true);
                try{startActivityForResult(i,REQ_UNINSTALL);pending=a;}
                catch(Exception e){nextInQueue();}
            });
        });
    }
    private AppInsights.App pending;
    private final Map<String,Leftovers.Found> queueTraces=new HashMap<>();
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=REQ_UNINSTALL)return;
        AppInsights.App a=pending;pending=null;
        if(a!=null&&!installed(a.packageName))queueDone.add(a);
        if(result==RESULT_CANCELED&&a!=null&&installed(a.packageName)){
            // User tapped "Cancel": stop the whole run instead of opening the next dialog.
            queue.clear();
        }
        nextInQueue();
    }
    private void finishQueue(){
        busy=false;long freed=0;Set<String> gone=new HashSet<>();
        for(AppInsights.App a:queueDone){freed+=Math.max(0,a.storage);gone.add(a.packageName);}
        selected.removeAll(gone);
        List<String> names=new ArrayList<>();for(AppInsights.App a:queueDone)names.add(a.name);
        ActionLog.add(this,"Uygulama kaldırma",queueDone.size()+" / "+queueTotal+" · "+ModernUi.bytes(freed)
                +(names.isEmpty()?"":" · "+String.join(", ",names)));
        List<Leftovers.Found> traces=new ArrayList<>();
        for(AppInsights.App a:queueDone){Leftovers.Found t=queueTraces.get(a.packageName);if(t!=null)traces.add(t);}
        queueTraces.clear();
        String text=queueDone.size()+" / "+queueTotal+" uygulama kaldırıldı · "+ModernUi.bytes(freed)+" açıldı";
        Runnable summary=()->{message("Kaldırma tamamlandı",text);load();};
        if(traces.isEmpty())summary.run();else Leftovers.offer(this,traces,access,summary);
    }

    private void message(String t,String m){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(t).setMessage(m).setPositiveButton("Tamam",null).show();
    }
}
