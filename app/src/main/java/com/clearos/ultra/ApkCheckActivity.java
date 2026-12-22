package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** APK files lying around in storage: what they would ask for, trackers, VirusTotal, and leftover copies of installed apps. */
public final class ApkCheckActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private final List<Apk> apks=new ArrayList<>();
    private boolean busy,scanned;

    static final class Apk {
        File file;String packageName,name,version;long versionCode;Drawable icon;Set<String> groups;
        /** -1 not installed, 0 same version installed, 1 newer installed, 2 this file is newer, 3 unreadable */
        int state;
        boolean installedCopy(){return state==0||state==1;}
    }

    @Override public void onCreate(Bundle s){
        super.onCreate(s);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"APK dosyaları","Kurmadan önce kontrol et · kurulmuş olanların kopyalarını sil"));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
        scan();
    }
    @Override protected void onResume(){super.onResume();if(!scanned&&!busy&&Environment.isExternalStorageManager())scan();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void scan(){
        if(!Environment.isExternalStorageManager()){
            content.removeAllViews();
            add(ModernUi.section(this,"Dosya erişimi gerekli","APK dosyalarını bulmak için ClearOS'un tüm dosyalara erişim izni açık olmalı."),2);
            Button grant=ModernUi.button(this,"İzni ver",true);
            grant.setOnClickListener(v->{try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:"+getPackageName())));}catch(Exception e){
                try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}catch(Exception ignored){}}});
            add(grant,14);
            return;
        }
        busy=true;content.removeAllViews();add(ModernUi.muted(this,"Depolama taranıyor…",13),8);
        io.execute(()->{
            List<File> files=find(Environment.getExternalStorageDirectory());
            PackageManager pm=getPackageManager();List<Apk> out=new ArrayList<>();
            for(File f:files){
                if(Thread.currentThread().isInterrupted())return;
                out.add(read(pm,f));
            }
            out.sort((a,b)->a.installedCopy()!=b.installedCopy()?(a.installedCopy()?-1:1):Long.compare(b.file.length(),a.file.length()));
            runOnUiThread(()->{busy=false;scanned=true;if(isDestroyed())return;apks.clear();apks.addAll(out);render();});
        });
    }
    /** Breadth-first walk of shared storage, skipping Android/ (app data) and hidden folders. */
    private static List<File> find(File root){
        List<File> out=new ArrayList<>();
        ArrayDeque<File> dirs=new ArrayDeque<>();ArrayDeque<Integer> depth=new ArrayDeque<>();
        dirs.add(root);depth.add(0);int visited=0;
        while(!dirs.isEmpty()&&visited<40_000){
            File d=dirs.poll();int dp=depth.poll();visited++;
            File[] list=d.listFiles();if(list==null)continue;
            for(File f:list){
                String n=f.getName();
                if(f.isDirectory()){
                    if(n.startsWith(".")||(dp==0&&n.equals("Android"))||dp>=7)continue;
                    dirs.add(f);depth.add(dp+1);
                } else if(n.toLowerCase(Locale.ROOT).endsWith(".apk")&&f.length()>0)out.add(f);
            }
        }
        return out;
    }
    @SuppressWarnings("deprecation")
    private static Apk read(PackageManager pm,File f){
        Apk a=new Apk();a.file=f;a.name=f.getName();a.state=3;
        PackageInfo pi=null;
        try{pi=pm.getPackageArchiveInfo(f.getPath(),SecurityScan.GROUP_FLAGS);}catch(Exception ignored){}
        if(pi==null||pi.applicationInfo==null)return a;
        ApplicationInfo ai=pi.applicationInfo;ai.sourceDir=f.getPath();ai.publicSourceDir=f.getPath();
        a.packageName=pi.packageName;a.version=pi.versionName;
        a.versionCode=Build.VERSION.SDK_INT>=28?pi.getLongVersionCode():pi.versionCode;
        try{CharSequence l=pm.getApplicationLabel(ai);if(l!=null)a.name=l.toString();}catch(Exception ignored){}
        try{a.icon=pm.getApplicationIcon(ai);}catch(Exception ignored){}
        a.groups=SecurityScan.requestedGroups(pi);
        try{PackageInfo inst=pm.getPackageInfo(pi.packageName,0);
            long iv=Build.VERSION.SDK_INT>=28?inst.getLongVersionCode():inst.versionCode;
            a.state=iv==a.versionCode?0:iv>a.versionCode?1:2;
        }catch(PackageManager.NameNotFoundException e){a.state=-1;}
        return a;
    }

    private static String stateText(Apk a){
        switch(a.state){
            case 0:return "Kurulu · aynı sürüm (dosya artık gereksiz)";
            case 1:return "Kurulu · daha yeni sürümü yüklü (dosya gereksiz)";
            case 2:return "Kurulu · bu dosya daha yeni";
            case -1:return "Kurulu değil";
            default:return "Okunamadı (bozuk veya bölünmüş APK)";
        }
    }
    private void render(){
        content.removeAllViews();
        long all=0,copies=0;int copyCount=0;
        for(Apk a:apks){all+=a.file.length();if(a.installedCopy()){copies+=a.file.length();copyCount++;}}
        add(ModernUi.label(this,"APK dosyası",10,ModernUi.MUTED),0);
        add(ModernUi.figure(this,String.valueOf(apks.size()),40,ModernUi.TEXT),4);
        add(ModernUi.muted(this,ModernUi.bytes(all)+(copyCount>0?" · "+copyCount+" tanesi zaten kurulu ("+ModernUi.bytes(copies)+")":""),13),4);
        if(copyCount>0){
            Button del=ModernUi.dangerButton(this,"Kurulu olanların kopyalarını sil ("+copyCount+")");
            del.setOnClickListener(v->deleteCopies());add(del,16);
        }
        Button again=ModernUi.button(this,"Yeniden tara",false);again.setOnClickListener(v->{if(!busy)scan();});add(again,copyCount>0?8:16);
        for(Apk a:apks)add(row(a),10);
        if(apks.isEmpty()&&scanned)add(ModernUi.muted(this,"Telefonda APK dosyası bulunmadı.",12),14);
        add(ModernUi.muted(this,"Bir dosyaya dokununca istediği izinler, izleyiciler ve VirusTotal sonucu görünür. "
                +"Android/ klasörü ve gizli klasörler taranmaz.",11),18);
    }
    private View row(Apk a){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,12),pad);
        ImageView icon=new ImageView(this);if(a.icon!=null)icon.setImageDrawable(a.icon);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,40),ModernUi.dp(this,40)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(text,tp);
        TextView n=ModernUi.text(this,a.name+(a.version!=null?" "+a.version:""),14,ModernUi.TEXT,true);
        n.setSingleLine(true);n.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(n);
        String groups=a.groups==null||a.groups.isEmpty()?"":" · "+a.groups.size()+" hassas izin";
        text.addView(ModernUi.muted(this,stateText(a)+groups+" · "+ModernUi.bytes(a.file.length()),11),ModernUi.space(this,-1,-2,4));
        TextView path=ModernUi.muted(this,DisplayPaths.label(a.file.getPath()),10);path.setTextColor(ModernUi.FAINT);
        text.addView(path,ModernUi.space(this,-1,-2,3));
        row.setClickable(true);row.setFocusable(true);row.setOnClickListener(v->detail(a));
        return row;
    }

    private void detail(Apk a){
        LinearLayout box=ModernUi.column(this);int p=ModernUi.dp(this,22);box.setPadding(p,ModernUi.dp(this,8),p,0);
        StringBuilder sb=new StringBuilder();
        if(a.packageName!=null)sb.append(a.packageName).append("\n");
        sb.append(stateText(a)).append("\n").append(DisplayPaths.label(a.file.getPath()));
        box.addView(ModernUi.muted(this,sb.toString(),12));
        if(a.groups!=null){
            List<String> labels=new ArrayList<>();for(String g:a.groups)labels.add(SecurityScan.groupLabel(g));
            box.addView(ModernUi.text(this,labels.isEmpty()?"Hassas izin istemiyor.":"İstediği hassas izinler:\n"+String.join(", ",labels),
                    13,ModernUi.TEXT,false),ModernUi.space(this,-1,-2,12));
        }
        TextView extra=ModernUi.muted(this,"İzleyiciler ve parmak izi hesaplanıyor…",12);box.addView(extra,ModernUi.space(this,-1,-2,12));
        ScrollView sv=new ScrollView(this);sv.addView(box);
        String[] hash=new String[1];
        AlertDialog d=new AlertDialog.Builder(this).setTitle(a.name).setView(sv)
                .setNegativeButton("Kapat",null)
                .setNeutralButton("Sil",(x,y)->confirmDelete(java.util.Collections.singletonList(a)))
                .setPositiveButton("VirusTotal",null).show();
        Button vt=d.getButton(AlertDialog.BUTTON_POSITIVE);vt.setEnabled(false);
        vt.setOnClickListener(v->{if(hash[0]==null)return;
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.virustotal.com/gui/file/"+hash[0])));}catch(Exception ignored){}});
        io.execute(()->{
            String h=null;try{h=SecurityScan.sha256(a.file.getPath());}catch(Exception ignored){}
            String trackers="";
            if(a.packageName!=null){
                SecurityScan.AppRisk r=new SecurityScan.AppRisk();
                r.packageName="apk:"+a.file.getPath();r.sourceDir=a.file.getPath();r.versionCode=a.versionCode;r.lastUpdate=a.file.lastModified();
                TrackerScanner.Result t=TrackerScanner.cached(this,r);if(t==null)t=TrackerScanner.scan(this,r);
                if(t.failed)trackers="İzleyiciler okunamadı.";
                else if(t.found.isEmpty())trackers="Bilinen izleyici yok.";
                else{List<String> n=new ArrayList<>();for(TrackerScanner.Tracker x:t.found)n.add(x.name);
                    trackers=t.found.size()+" izleyici: "+String.join(", ",n);}
            }
            String fh=h,ft=trackers;
            runOnUiThread(()->{
                if(isDestroyed()||!d.isShowing())return;
                hash[0]=fh;vt.setEnabled(fh!=null);
                extra.setText((ft.isEmpty()?"":ft+"\n\n")+(fh==null?"Parmak izi hesaplanamadı.":"SHA-256:\n"+fh));
                extra.setTextIsSelectable(true);
                if(fh!=null)extra.setOnLongClickListener(v->{ClipboardManager cm=getSystemService(ClipboardManager.class);
                    if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("SHA-256",fh));return false;});
            });
        });
    }
    private void deleteCopies(){
        List<Apk> list=new ArrayList<>();for(Apk a:apks)if(a.installedCopy())list.add(a);
        confirmDelete(list);
    }
    private void confirmDelete(List<Apk> list){
        if(list.isEmpty())return;
        long b=0;for(Apk a:list)b+=a.file.length();
        long bytes=b;
        new AlertDialog.Builder(this).setTitle("APK dosyalarını sil")
                .setMessage(list.size()+" dosya kalıcı olarak silinecek · "+ModernUi.bytes(bytes)+". Kurulu uygulamalar etkilenmez.")
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton("Sil",(d,w)->{
                    int ok=0;long freed=0;
                    for(Apk a:list){long len=a.file.length();if(a.file.delete()){ok++;freed+=len;apks.remove(a);}}
                    ActionLog.add(this,"APK temizliği",ok+" dosya silindi · "+ModernUi.bytes(freed));
                    if(ok<list.size())new AlertDialog.Builder(this).setTitle("Bazı dosyalar silinemedi")
                            .setMessage((list.size()-ok)+" dosya silinemedi (salt okunur konum veya başka bir uygulamanın klasörü).")
                            .setPositiveButton("Tamam",null).show();
                    render();
                }).show();
    }
}
