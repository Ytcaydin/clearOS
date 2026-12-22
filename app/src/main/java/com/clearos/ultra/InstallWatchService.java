package com.clearos.ultra;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Hourly check for newly installed apps (Android no longer delivers install broadcasts to apps in
 * the background). Each new app is assessed on the phone (permissions, source, trackers) and the
 * user gets one notification. Nothing is changed automatically.
 */
public final class InstallWatchService extends JobService {
    private static final int JOB_ID=303010;
    private static final String CHANNEL="install_watch",CHANNEL_UPDATE="permission_update";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> task;

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("install_watch",0);}
    public static boolean enabled(Context c){return prefs(c).getBoolean("enabled",true);}
    public static void setEnabled(Context c,boolean on){prefs(c).edit().putBoolean("enabled",on).apply();ensure(c);}

    /** Called when the app starts and when the setting changes. */
    public static void ensure(Context c){
        JobScheduler jobs=c.getSystemService(JobScheduler.class);
        if(jobs==null)return;
        if(!enabled(c)){jobs.cancel(JOB_ID);return;}
        if(prefs(c).getLong("checked",0)==0)prefs(c).edit().putLong("checked",System.currentTimeMillis()).apply();
        if(jobs.getPendingJob(JOB_ID)!=null)return;
        jobs.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(c,InstallWatchService.class))
                .setPeriodic(60L*60*1000,20L*60*1000).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters params){
        task=worker.submit(()->{
            try{check(this);}catch(Exception e){ActionLog.add(this,"Kurulum takibi","Hata: "+e.getClass().getSimpleName());}
            finally{jobFinished(params,false);}
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(task!=null)task.cancel(true);return true;}
    @Override public void onDestroy(){worker.shutdownNow();super.onDestroy();}

    /** Finds apps installed since the last check. Sequence numbers restart at boot, so time decides. */
    static void check(Context c){
        SharedPreferences p=prefs(c);
        long since=p.getLong("checked",0),now=System.currentTimeMillis();
        int boot=Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        int seq=p.getInt("boot",-2)==boot?p.getInt("seq",0):0;
        PackageManager pm=c.getPackageManager();
        ChangedPackages changed=pm.getChangedPackages(seq);
        List<String> fresh=new ArrayList<>();
        java.util.Map<String,java.util.Set<String>> gained=new java.util.LinkedHashMap<>();
        SharedPreferences snap=c.getSharedPreferences("perm_snapshot",0);
        boolean seeded=snap.getBoolean("_seeded2",false); // v2: also services and receivers
        if(!seeded){seedSnapshot(c);seeded=true;}
        if(changed!=null){
            SharedPreferences.Editor se=snap.edit();
            for(String pkg:changed.getPackageNames()){
                if(pkg.equals(c.getPackageName()))continue;
                try{PackageInfo pi=pm.getPackageInfo(pkg,SecurityScan.GROUP_FLAGS);
                    boolean system=pi.applicationInfo!=null&&(pi.applicationInfo.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0;
                    java.util.Set<String> now2=SecurityScan.requestedGroups(pi);
                    String before=snap.getString(pkg,null);
                    if(!system&&since>0&&pi.firstInstallTime>=since)fresh.add(pkg);
                    else if(!system&&before!=null&&pi.lastUpdateTime>=since){
                        java.util.Set<String> added=new java.util.TreeSet<>(now2);
                        if(!before.isEmpty())added.removeAll(java.util.Arrays.asList(before.split(",")));
                        if(!added.isEmpty())gained.put(pkg,added);
                    }
                    se.putString(pkg,String.join(",",now2));
                }catch(PackageManager.NameNotFoundException e){se.remove(pkg);}
            }
            se.apply();
            p.edit().putInt("seq",changed.getSequenceNumber()).apply();
        }
        p.edit().putInt("boot",boot).putLong("checked",now).apply();
        if(since==0)return; // first run: remember the starting point only
        java.util.Set<String> trusted=SecurityScan.trusted(c);
        for(String pkg:fresh)if(!trusted.contains(pkg))report(c,pkg);
        for(java.util.Map.Entry<String,java.util.Set<String>> e:gained.entrySet())
            if(!trusted.contains(e.getKey()))reportUpdate(c,e.getKey(),e.getValue());
    }

    /** What every user app asks for today, so the next update can be compared. */
    @SuppressWarnings("deprecation")
    static void seedSnapshot(Context c){
        SharedPreferences.Editor se=c.getSharedPreferences("perm_snapshot",0).edit();
        for(PackageInfo pi:c.getPackageManager().getInstalledPackages(SecurityScan.GROUP_FLAGS)){
            if(pi.applicationInfo==null||(pi.applicationInfo.flags&android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0)continue;
            se.putString(pi.packageName,String.join(",",SecurityScan.requestedGroups(pi)));
        }
        se.putBoolean("_seeded2",true).apply();
    }

    private static void reportUpdate(Context c,String pkg,java.util.Set<String> added){
        String name=pkg;
        try{CharSequence l=c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg,0));if(l!=null)name=l.toString();}
        catch(Exception ignored){}
        List<String> labels=new ArrayList<>();for(String k:added)labels.add(SecurityScan.groupLabel(k));
        String text="Güncellemeyle yeni izin istiyor: "+String.join(", ",labels);
        ActionLog.add(c,"Güncelleme izni",name+" · "+String.join(", ",labels));
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null)return;
        NotificationChannel ch=new NotificationChannel(CHANNEL_UPDATE,"Güncellemede yeni izinler",NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Bir uygulama güncellendikten sonra yeni hassas izin istemeye başlarsa haber verir");
        nm.createNotificationChannel(ch);
        PendingIntent open=PendingIntent.getActivity(c,pkg.hashCode()+1,
                new Intent(c,AppSecurityActivity.class).putExtra("package",pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        nm.notify(JOB_ID+20000+Math.abs(pkg.hashCode()%10000),new Notification.Builder(c,CHANNEL_UPDATE)
                .setSmallIcon(R.drawable.ic_clearos_status)
                .setContentTitle(name+" yeni izin istiyor")
                .setContentText(String.join(", ",labels))
                .setStyle(new Notification.BigTextStyle().bigText(text+"\nİzin verilmiş mi görmek ve kapatmak için dokun."))
                .setAutoCancel(true).setContentIntent(open).build());
    }

    private static void report(Context c,String pkg){
        SecurityScan.AppRisk a=SecurityScan.assess(c,pkg);
        if(a==null)return;
        TrackerScanner.Result t=TrackerScanner.scan(c,a);
        boolean a11y=SecurityScan.declaresAccessibility(c,pkg);
        List<String> notes=new ArrayList<>();
        if(a.sideloaded)notes.add("mağaza dışı ("+a.installerLabel()+")");
        if(a11y)notes.add("erişilebilirlik hizmeti içeriyor");
        if(a.requestsInstall)notes.add("uygulama yükleyebilir");
        if(!t.failed&&!t.found.isEmpty())notes.add(t.found.size()+" izleyici");
        if(!a.granted.isEmpty())notes.add(a.granted.size()+" hassas izin verildi");
        ActionLog.add(c,"Yeni kurulum",a.name+(notes.isEmpty()?" · temiz":" · "+String.join(", ",notes)));
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null)return;
        NotificationChannel ch=new NotificationChannel(CHANNEL,"Yeni kurulan uygulamalar",NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Yeni kurulan her uygulamanın izin ve izleyici özeti; hiçbir şey kendiliğinden değiştirilmez");
        nm.createNotificationChannel(ch);
        PendingIntent open=PendingIntent.getActivity(c,pkg.hashCode(),
                new Intent(c,AppSecurityActivity.class).putExtra("package",pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        boolean risky=a.sideloaded||a11y||a.requestsInstall;
        String text=notes.isEmpty()?"Hassas izin, izleyici veya mağaza dışı kurulum yok.":String.join(" · ",notes);
        nm.notify(JOB_ID+Math.abs(pkg.hashCode()%10000),new Notification.Builder(c,CHANNEL)
                .setSmallIcon(R.drawable.ic_clearos_status)
                .setContentTitle((risky?"Dikkat: ":"Yeni uygulama: ")+a.name)
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text+"\nAyrıntı için dokun."))
                .setAutoCancel(true).setContentIntent(open).build());
    }
}
