package com.clearos.ultra;

import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Process;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Installed application inventory. Reading only; removal is a separate, user-confirmed step. */
public final class AppInsights {
    public static final long DAY=86_400_000L;
    /** Usage history window. Android keeps yearly buckets for about two years. */
    private static final long HISTORY=400L*DAY;
    public static final String PLAY_STORE="com.android.vending";

    public static final class App {
        public final String packageName, name, installer;
        /** Last foreground / visible / foreground-service use; 0 = none inside the history window. */
        public final long lastUsed, firstInstall;
        /** storage = app + data; -1 when unknown. appBytes is what archiving frees. */
        public final long storage, appBytes;
        public final boolean system, launchable;
        App(String p,String n,long used,long installed,long bytes,long app,boolean system,boolean launchable,String installer) {
            packageName=p;name=n;lastUsed=used;firstInstall=installed;storage=bytes;appBytes=app;
            this.system=system;this.launchable=launchable;this.installer=installer;
        }
        /** Days since the app was last used, counting a fresh install as use. */
        public long idleDays(long now) {return Math.max(0,(now-Math.max(lastUsed,firstInstall))/DAY);}
        public boolean neverUsedInWindow() {return lastUsed<=0;}
        public boolean fromPlayStore() {return PLAY_STORE.equals(installer);}
    }

    public static boolean hasUsageAccess(Context c) {
        AppOpsManager ops=(AppOpsManager)c.getSystemService(Context.APP_OPS_SERVICE);
        return ops!=null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),c.getPackageName())==AppOpsManager.MODE_ALLOWED;
    }

    /** Last use per package inside the usage history window (empty without usage access). */
    public static Map<String,Long> lastUse(Context context) {
        Map<String,Long> activity=new HashMap<>();
        UsageStatsManager us=(UsageStatsManager)context.getSystemService(Context.USAGE_STATS_SERVICE);
        if(us==null)return activity;
        long now=System.currentTimeMillis();
        List<UsageStats> stats=us.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY,now-HISTORY,now);
        if(stats!=null) for(UsageStats u:stats) {
            long t=u.getLastTimeUsed();
            // Music players, navigation, step counters: running in the foreground counts as use too.
            if(Build.VERSION.SDK_INT>=29) t=Math.max(t,Math.max(u.getLastTimeVisible(),u.getLastTimeForegroundServiceUsed()));
            if(t>now)t=0; // clock glitches
            activity.merge(u.getPackageName(),t,Math::max);
        }
        return activity;
    }

    public static List<App> getApps(Context context) {
        PackageManager pm=context.getPackageManager();
        boolean permission=hasUsageAccess(context);
        Map<String,Long> activity=permission?lastUse(context):new HashMap<>();
        Set<String> launchable=new HashSet<>();
        Intent main=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for(ResolveInfo r:pm.queryIntentActivities(main,0))launchable.add(r.activityInfo.packageName);
        StorageStatsManager store=(StorageStatsManager)context.getSystemService(Context.STORAGE_STATS_SERVICE);
        ArrayList<App> apps=new ArrayList<>();
        for(ApplicationInfo info:pm.getInstalledApplications(0)) {
            if(info.packageName.equals(context.getPackageName())) continue;
            boolean system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
            long last=activity.getOrDefault(info.packageName,0L);
            long bytes=-1,app=-1;
            if(permission && store!=null) {
                try {
                    StorageStats details=store.queryStatsForPackage(StorageManager.UUID_DEFAULT,
                            info.packageName, Process.myUserHandle());
                    app=details.getAppBytes();bytes=app+details.getDataBytes();
                } catch (Exception ignored) { }
            }
            long installed=0;
            try {PackageInfo p=pm.getPackageInfo(info.packageName,0);installed=p.firstInstallTime;} catch(Exception ignored){}
            String installer=null;
            try {installer=pm.getInstallSourceInfo(info.packageName).getInstallingPackageName();} catch(Exception ignored){}
            CharSequence name=pm.getApplicationLabel(info);
            apps.add(new App(info.packageName,name==null?info.packageName:name.toString(),last,installed,bytes,app,
                    system,launchable.contains(info.packageName),installer));
        }
        // Unused first (when usage access is granted), then biggest apps.
        apps.sort(Comparator.comparing((App a)->a.system)
                .thenComparingLong(a->permission ? a.lastUsed : -a.storage)
                .thenComparing(a->a.name));
        return apps;
    }

    /** Packages that must never be offered for removal even if they look idle. */
    public static Set<String> protectedPackages(Context c) {
        Set<String> keep=new HashSet<>();
        keep.add(c.getPackageName());
        keep.add("moe.shizuku.privileged.api");      // Ultra Mod needs it
        keep.add(PLAY_STORE);
        PackageManager pm=c.getPackageManager();
        // Current launcher, keyboard(s), browser, SMS and dialer: rarely "opened", always needed.
        String[][] roles={{Intent.ACTION_MAIN,Intent.CATEGORY_HOME},{Intent.ACTION_VIEW,Intent.CATEGORY_BROWSABLE}};
        for(String[] role:roles){
            Intent i=new Intent(role[0]).addCategory(role[1]);
            if(role[1].equals(Intent.CATEGORY_BROWSABLE))i.setData(android.net.Uri.parse("https://example.com"));
            ResolveInfo r=pm.resolveActivity(i,PackageManager.MATCH_DEFAULT_ONLY);
            if(r!=null&&r.activityInfo!=null)keep.add(r.activityInfo.packageName);
        }
        InputMethodManager imm=(InputMethodManager)c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(imm!=null)for(InputMethodInfo i:imm.getEnabledInputMethodList())keep.add(i.getPackageName());
        try{String sms=android.provider.Telephony.Sms.getDefaultSmsPackage(c);if(sms!=null)keep.add(sms);}catch(Exception ignored){}
        try{android.telecom.TelecomManager t=(android.telecom.TelecomManager)c.getSystemService(Context.TELECOM_SERVICE);
            if(t!=null&&t.getDefaultDialerPackage()!=null)keep.add(t.getDefaultDialerPackage());}catch(Exception ignored){}
        // Accessibility services and device admins the user turned on.
        String a11y=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(a11y!=null)for(String s:a11y.split(":"))if(s.contains("/"))keep.add(s.substring(0,s.indexOf('/')));
        android.app.admin.DevicePolicyManager dpm=(android.app.admin.DevicePolicyManager)c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if(dpm!=null&&dpm.getActiveAdmins()!=null)for(android.content.ComponentName n:dpm.getActiveAdmins())keep.add(n.getPackageName());
        return keep;
    }

    /**
     * User-installed apps with a home-screen icon that have not been used for at least {@code days}.
     * Sorted by size, largest first. Needs usage access; returns empty without it.
     */
    public static List<App> unused(Context c,int days) {
        if(!hasUsageAccess(c))return new ArrayList<>();
        long now=System.currentTimeMillis();
        Set<String> keep=protectedPackages(c);
        ArrayList<App> out=new ArrayList<>();
        for(App a:getApps(c)) {
            if(a.system||!a.launchable||keep.contains(a.packageName))continue;
            if(a.idleDays(now)>=days)out.add(a);
        }
        out.sort((x,y)->Long.compare(y.storage,x.storage));
        return out;
    }
    public static long total(List<App> apps) {long t=0;for(App a:apps)if(a.storage>0)t+=a.storage;return t;}

    /** Package names come from PackageManager; still check before handing one to a shell command. */
    public static boolean validPackage(String p) {
        return p!=null&&p.length()<=255&&p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }
}
