package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What an app leaves behind outside its private storage, found BEFORE it is removed (Android forgets
 * which app created a shared file once the app is gone):
 *  1. its own folders: Android/media/&lt;package&gt; and folders named after the app (root, Documents, Download…);
 *  2. files it created in shared storage (MediaStore owner = the app);
 *  3. its Google backup (Ultra Mod only).
 * Android/data and Android/obb are deleted by Android itself during uninstall.
 */
public final class Leftovers {
    public static final class Found {
        public final String pkg,name;
        public final List<File> folders=new ArrayList<>();
        /** Folders inside Pictures, DCIM, Documents… that only share the app's name: they may be yours. */
        public final List<File> similar=new ArrayList<>();
        public final List<File> files=new ArrayList<>();
        public long folderBytes,similarBytes,fileBytes;
        Found(String pkg,String name){this.pkg=pkg;this.name=name;}
        public boolean empty(){return folders.isEmpty()&&similar.isEmpty()&&files.isEmpty();}
    }
    private Leftovers(){}

    /** Standard top-level folders: never deleted themselves, only searched one level deep. */
    private static final String[] SEARCH_IN={"","Documents","Download","Pictures","Movies","Music","DCIM","Audiobooks","Recordings"};
    private static final Set<String> PROTECTED=new HashSet<>(Arrays.asList(
            "android","dcim","download","downloads","documents","pictures","movies","music","alarms","notifications",
            "podcasts","ringtones","audiobooks","recordings","camera","screenshots","screenrecorder","bluetooth",
            ".thumbnails",".clearos_quarantine","clearos_ultra_private"));
    /** Too generic to identify one app by folder name. */
    private static final Set<String> GENERIC=new HashSet<>(Arrays.asList(
            "android","app","apps","game","games","mobile","free","pro","lite","plus","premium","main","client",
            "launcher","player","music","video","videos","photo","photos","camera","notes","files","file","backup",
            "data","media","download","downloads","documents","pictures","movies","cache","temp","tmp","logs","log",
            "release","debug","global","online","official","hd","tv","play","google","whatsapp","telegram",
            "kamera","galeri","gallery","belgeler","belgelerim","fotograf","fotoraf","fotoraflar","muzik","mzik","notlar",
            "notlarm","dosyalar","dosyalarm","indirilenler","yedek","yedekler","kiisel","kisisel","aile","family","work","personal"));

    static String norm(String s){return s==null?"":s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");}

    /** Names a folder could carry for this app. */
    private static Set<String> keys(String pkg,String label){
        Set<String> k=new LinkedHashSet<>();
        String l=norm(label);if(l.length()>=5&&!GENERIC.contains(l))k.add(l);
        k.add(norm(pkg));
        String[] parts=pkg.split("\\.");
        String last=norm(parts[parts.length-1]);
        if(last.length()>=5&&!GENERIC.contains(last))k.add(last);
        return k;
    }

    public static Found collect(Context c,String pkg,String label){
        Found f=new Found(pkg,label);
        if(!AppInsights.validPackage(pkg))return f;
        List<File> roots=StorageRoots.available(c);
        Set<String> seen=new HashSet<>();
        Set<String> names=keys(pkg,label);
        for(File root:roots){
            File media=new File(root,"Android/media/"+pkg);
            if(media.isDirectory())addFolder(f,media,seen,false);
            for(String dir:SEARCH_IN){
                File base=dir.isEmpty()?root:new File(root,dir);
                File[] kids=base.listFiles();if(kids==null)continue;
                for(File k:kids){
                    if(!k.isDirectory())continue;
                    String n=norm(k.getName());
                    if(PROTECTED.contains(k.getName().toLowerCase(Locale.ROOT)))continue;
                    if(names.contains(n))addFolder(f,k,seen,!dir.isEmpty()&&!n.equals(norm(pkg)));
                }
            }
        }
        // Files the app created anywhere in shared storage.
        try{
            for(String volume:MediaStore.getExternalVolumeNames(c)){
                Uri uri=MediaStore.Files.getContentUri(volume);
                try(Cursor cur=c.getContentResolver().query(uri,
                        new String[]{MediaStore.MediaColumns.DATA,MediaStore.MediaColumns.SIZE},
                        MediaStore.MediaColumns.OWNER_PACKAGE_NAME+"=?",new String[]{pkg},null)){
                    if(cur==null)continue;
                    while(cur.moveToNext()&&f.files.size()<5000){
                        String path=cur.getString(0);if(path==null)continue;
                        File file=new File(path);
                        if(!file.isFile()||insideAny(file,f.folders)||insideAny(file,f.similar)||!safe(file,roots))continue;
                        if(seen.add(file.getAbsolutePath())){f.files.add(file);f.fileBytes+=file.length();}
                    }
                }
            }
        }catch(Exception ignored){}
        return f;
    }
    private static void addFolder(Found f,File dir,Set<String> seen,boolean onlyName){
        try{
            if(Files.isSymbolicLink(dir.toPath()))return;
            String p=dir.getCanonicalPath();
            if(!seen.add(p)||SafeScanner.forbidden(p))return;
            if(onlyName){f.similar.add(dir);f.similarBytes+=size(dir);}else{f.folders.add(dir);f.folderBytes+=size(dir);}
        }catch(IOException ignored){}
    }
    private static boolean insideAny(File file,List<File> dirs){
        String p=file.getAbsolutePath();
        for(File d:dirs)if(p.startsWith(d.getAbsolutePath()+File.separator))return true;
        return false;
    }
    /** Under a storage root, deeper than a standard folder, not a symlink, not off-limits. */
    static boolean safe(File f,List<File> roots){
        try{
            if(Files.isSymbolicLink(f.toPath()))return false;
            String p=f.getCanonicalPath();
            if(SafeScanner.forbidden(p))return false;
            for(File r:roots){
                String rp=r.getCanonicalPath();
                if(!p.startsWith(rp+File.separator))continue;
                String rel=p.substring(rp.length()+1);
                String[] seg=rel.split("/");
                if(seg.length==1&&PROTECTED.contains(seg[0].toLowerCase(Locale.ROOT)))return false;
                if(rel.equalsIgnoreCase("Android/media")||rel.equalsIgnoreCase("Android"))return false;
                return true;
            }
        }catch(IOException ignored){}
        return false;
    }
    private static long size(File dir){
        long[] t={0};
        try{Files.walkFileTree(dir.toPath(),new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a){if(a.isRegularFile())t[0]+=a.size();return FileVisitResult.CONTINUE;}
            @Override public FileVisitResult visitFileFailed(Path p,IOException e){return FileVisitResult.CONTINUE;}
        });}catch(IOException ignored){}
        return t[0];
    }

    public static final class Cleaned {public int folders,files;public long bytes;public final List<String> failed=new ArrayList<>();public String backup;}

    /** Permanent delete (the user asked for no trace). Re-checks every path; never follows links. */
    public static Cleaned delete(Context c,List<File> folders,List<File> files){
        Cleaned out=new Cleaned();List<File> roots=StorageRoots.available(c);List<String> scan=new ArrayList<>();
        for(File d:folders){
            if(!d.isDirectory()||!safe(d,roots)){out.failed.add(d.getName()+": güvenlik kontrolü");continue;}
            long[] b={0};boolean[] ok={true};
            try{Files.walkFileTree(d.toPath(),new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a){
                    long s=a.size();
                    try{Files.delete(p);b[0]+=s;if(scan.size()<3000)scan.add(p.toString());}catch(IOException e){ok[0]=false;}
                    return FileVisitResult.CONTINUE;}
                @Override public FileVisitResult postVisitDirectory(Path p,IOException e){
                    try{Files.delete(p);}catch(IOException x){ok[0]=false;}return FileVisitResult.CONTINUE;}
                @Override public FileVisitResult visitFileFailed(Path p,IOException e){ok[0]=false;return FileVisitResult.CONTINUE;}
            });}catch(IOException e){ok[0]=false;}
            out.bytes+=b[0];
            if(ok[0])out.folders++;else out.failed.add(d.getName()+": bazı dosyalar silinemedi");
        }
        for(File f:files){
            if(!f.isFile()||!safe(f,roots))continue;
            long s=f.length();
            if(f.delete()){out.files++;out.bytes+=s;if(scan.size()<3000)scan.add(f.getAbsolutePath());}
            else out.failed.add(f.getName());
        }
        // Drop the deleted paths from Android's media index (gallery, file pickers).
        if(!scan.isEmpty())android.media.MediaScannerConnection.scanFile(c,scan.toArray(new String[0]),null,null);
        return out;
    }

    /** Remove the app's data from the phone's current backup service (Google). Ultra Mod only. */
    public static String wipeBackup(UltraAccess access,String pkg){
        UltraAccess.Shell list=access.packageCommand("bmgr","list","transports");
        String transport=null;
        for(String line:list.text.split("\n")){String l=line.trim();if(l.startsWith("*")){transport=l.substring(1).trim();break;}}
        if(transport==null)return "yedekleme kapalı veya bulunamadı";
        UltraAccess.Shell r=access.packageCommand("bmgr","wipe",transport,pkg);
        return r.ok?"silindi":"silinemedi ("+r.text.replace('\n',' ')+")";
    }

    private static String rel(File f){
        String p=f.getAbsolutePath(),root=Environment.getExternalStorageDirectory().getAbsolutePath();
        return p.startsWith(root+"/")?p.substring(root.length()+1):p;
    }

    /**
     * After removal: show what was left and delete it on confirmation. The app's own folders are
     * pre-ticked; folders inside Pictures/Documents that only share its name and files it saved into
     * shared folders are not, because they may be your own (photos, screenshots, exports).
     */
    public static void offer(Activity a,List<Found> found,UltraAccess access,Runnable after){
        List<Found> real=new ArrayList<>();for(Found f:found)if(!f.empty())real.add(f);
        boolean shizuku=access!=null&&access.approved();
        if(real.isEmpty()&&!shizuku){if(after!=null)after.run();return;}
        List<File> folders=new ArrayList<>(),similar=new ArrayList<>(),files=new ArrayList<>();long fb=0,sb=0,xb=0;
        for(Found f:real){folders.addAll(f.folders);similar.addAll(f.similar);files.addAll(f.files);
            fb+=f.folderBytes;sb+=f.similarBytes;xb+=f.fileBytes;}
        LinearLayout box=ModernUi.column(a);int pad=ModernUi.dp(a,22);box.setPadding(pad,ModernUi.dp(a,8),pad,0);
        CheckBox cf=null,cs=null,cx=null,cb=null;
        if(!folders.isEmpty()){
            cf=check(a,"Uygulama klasörleri · "+folders.size()+" klasör · "+ModernUi.bytes(fb),true);box.addView(cf);
            box.addView(ModernUi.muted(a,paths(folders),11),ModernUi.space(a,-1,-2,2));
        }
        if(!similar.isEmpty()){
            cs=check(a,"Adı uygulamayla aynı klasörler · "+similar.size()+" klasör · "+ModernUi.bytes(sb),false);
            box.addView(cs,ModernUi.space(a,-1,-2,12));
            box.addView(ModernUi.muted(a,paths(similar)+"\nKaydettiğin fotoğraf veya belgeler olabilir; silmeden önce bak.",11),
                    ModernUi.space(a,-1,-2,2));
        }
        if(!files.isEmpty()){
            cx=check(a,"Oluşturduğu dosyalar · "+files.size()+" dosya · "+ModernUi.bytes(xb),false);
            box.addView(cx,ModernUi.space(a,-1,-2,12));
            box.addView(ModernUi.muted(a,"Ortak klasörlere kaydettiği fotoğraf, video, belge. Ekran görüntüsü veya dışa aktardığın dosyalar olabilir.",11),
                    ModernUi.space(a,-1,-2,2));
        }
        if(shizuku){
            cb=check(a,"Google yedeğindeki verilerini de sil",true);box.addView(cb,ModernUi.space(a,-1,-2,12));
            box.addView(ModernUi.muted(a,"Yeniden kurulursa eski ayarlar ve kayıtlar geri gelmez.",11),ModernUi.space(a,-1,-2,2));
        }
        if(real.isEmpty())box.addView(ModernUi.muted(a,"Telefonda geride klasör veya dosya kalmadı.",12),0);
        CheckBox fCheck=cf,sCheck=cs,xCheck=cx,bCheck=cb;
        String names=real.size()==1?real.get(0).name:(real.size()==0?(found.size()==1?found.get(0).name:found.size()+" uygulama"):real.size()+" uygulama");
        ScrollView scroll=new ScrollView(a);scroll.addView(box);
        new AlertDialog.Builder(a).setTitle("Geride kalanlar · "+names).setView(scroll)
                // Back or a tap outside means "Bırak": the caller still has to refresh its list.
                .setOnCancelListener(d->{if(after!=null)after.run();})
                .setNegativeButton("Bırak",(d,w)->{if(after!=null)after.run();})
                .setPositiveButton("Temizle",(d,w)->{
                    List<File> df=new ArrayList<>();
                    if(fCheck!=null&&fCheck.isChecked())df.addAll(folders);
                    if(sCheck!=null&&sCheck.isChecked())df.addAll(similar);
                    List<File> dx=xCheck!=null&&xCheck.isChecked()?files:new ArrayList<>();
                    boolean wipe=bCheck!=null&&bCheck.isChecked();
                    TextView[] st=new TextView[1];
                    AlertDialog prog=ModernUi.progressDialog(a,"İzler siliniyor",st);
                    new Thread(()->{
                        Cleaned r=delete(a,df,dx);
                        StringBuilder backups=new StringBuilder();
                        if(wipe)for(Found f:found){a.runOnUiThread(()->st[0].setText("Google yedeği · "+f.name));
                            backups.append("\n").append(f.name).append(": ").append(wipeBackup(access,f.pkg));}
                        ActionLog.add(a,"İz temizliği",r.folders+" klasör · "+r.files+" dosya · "+ModernUi.bytes(r.bytes));
                        a.runOnUiThread(()->{
                            try{prog.dismiss();}catch(RuntimeException ignored){}
                            if(a.isFinishing()||a.isDestroyed())return;
                            new AlertDialog.Builder(a).setTitle("Temizlendi")
                                    .setMessage(r.folders+" klasör ve "+r.files+" dosya silindi · "+ModernUi.bytes(r.bytes)
                                            +(backups.length()>0?"\n\nGoogle yedeği:"+backups:"")
                                            +(r.failed.isEmpty()?"":"\n\nSilinemeyenler:\n"+String.join("\n",r.failed.subList(0,Math.min(20,r.failed.size())))))
                                    .setOnCancelListener(x->{if(after!=null)after.run();})
                                    .setPositiveButton("Tamam",(x,y)->{if(after!=null)after.run();}).show();
                        });
                    },"leftovers").start();
                }).show();
    }
    private static String paths(List<File> dirs){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<Math.min(6,dirs.size());i++)s.append(i==0?"":"\n").append(rel(dirs.get(i)));
        if(dirs.size()>6)s.append("\n… ve ").append(dirs.size()-6).append(" klasör daha");
        return s.toString();
    }
    private static CheckBox check(Activity a,String text,boolean on){
        CheckBox c=new CheckBox(a);c.setText(text);c.setTextColor(ModernUi.TEXT);c.setChecked(on);
        c.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEAL));return c;
    }
}
