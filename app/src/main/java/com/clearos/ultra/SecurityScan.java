package com.clearos.ultra;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only security overview of installed apps: granted sensitive permissions, special access the
 * user turned on (accessibility, notification reading, device admin), where the app was installed
 * from and whether it has sat unused while keeping its permissions. Everything stays on the phone.
 */
public final class SecurityScan {
    private SecurityScan() {}

    /** A group of runtime permissions shown and revoked together. */
    public static final class Group {
        public final String key,label,why;public final int weight;public final String[] permissions;
        Group(String key,String label,int weight,String why,String... permissions){
            this.key=key;this.label=label;this.weight=weight;this.why=why;this.permissions=permissions;}
    }
    public static final Group[] GROUPS={
        new Group("sms","SMS",25,"Mesajlarını okuyabilir veya gönderebilir; doğrulama kodları dahil.",
                Manifest.permission.READ_SMS,Manifest.permission.SEND_SMS,Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS,Manifest.permission.RECEIVE_WAP_PUSH),
        new Group("calllog","Arama kayıtları",20,"Kimi ne zaman aradığını görebilir.",
                Manifest.permission.READ_CALL_LOG,Manifest.permission.WRITE_CALL_LOG,"android.permission.PROCESS_OUTGOING_CALLS"),
        new Group("bglocation","Arka planda konum",15,"Uygulama kapalıyken de konumunu alabilir.",
                Manifest.permission.ACCESS_BACKGROUND_LOCATION),
        new Group("mic","Mikrofon",12,"Ses kaydedebilir.",Manifest.permission.RECORD_AUDIO),
        new Group("location","Konum",10,"Uygulama açıkken konumunu alabilir.",
                Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),
        new Group("camera","Kamera",8,"Fotoğraf ve video çekebilir.",Manifest.permission.CAMERA),
        new Group("contacts","Kişiler",8,"Rehberini okuyabilir.",
                Manifest.permission.READ_CONTACTS,Manifest.permission.WRITE_CONTACTS,Manifest.permission.GET_ACCOUNTS),
        new Group("media","Fotoğraf ve medya",6,"Fotoğraflarına, videolarına veya müziklerine erişebilir.",
                "android.permission.READ_MEDIA_IMAGES","android.permission.READ_MEDIA_VIDEO","android.permission.READ_MEDIA_AUDIO",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",Manifest.permission.READ_EXTERNAL_STORAGE),
        new Group("calendar","Takvim",5,"Takvim etkinliklerini okuyabilir.",
                Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR),
        new Group("sensors","Vücut sensörleri ve hareket",5,"Nabız, adım ve fiziksel aktiviteni görebilir.",
                Manifest.permission.BODY_SENSORS,"android.permission.BODY_SENSORS_BACKGROUND",Manifest.permission.ACTIVITY_RECOGNITION),
        new Group("phone","Telefon",4,"Telefon numaranı ve arama durumunu görebilir, arama yapabilir.",
                Manifest.permission.READ_PHONE_STATE,Manifest.permission.READ_PHONE_NUMBERS,Manifest.permission.CALL_PHONE,
                Manifest.permission.ANSWER_PHONE_CALLS,Manifest.permission.ADD_VOICEMAIL,Manifest.permission.USE_SIP),
        new Group("nearby","Yakındaki cihazlar",3,"Bluetooth ve Wi-Fi ile çevredeki cihazları tarayabilir.",
                "android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT","android.permission.BLUETOOTH_ADVERTISE",
                "android.permission.NEARBY_WIFI_DEVICES","android.permission.UWB_RANGING"),
    };
    /** Groups whose access is a reason to look again at an app that is never opened. */
    private static final Set<String> FORGOTTEN=new HashSet<>(Arrays.asList("sms","calllog","bglocation","mic","location","camera","contacts"));
    /** Stores whose installs count as "store" (not a manual APK). */
    private static final Set<String> STORES=new HashSet<>(Arrays.asList(
            AppInsights.PLAY_STORE,"com.huawei.appmarket","com.sec.android.app.samsungapps","org.fdroid.fdroid",
            "com.aurora.store","com.amazon.venezia","com.xiaomi.market","com.heytap.market","com.oppo.market",
            "com.android.vending.billing.InAppBillingService.COIN","dev.imranr.obtainium","com.looker.droidify",
            "org.fdroid.basic","com.machiav3lli.fdroid","in.sunilpaulmathew.izzyondroid"));
    public static final int UNUSED_DAYS=90;

    /** Apps the user vouches for (e.g. their own builds): kept out of risk counts and the store filter. */
    public static Set<String> trusted(Context c){
        return new HashSet<>(c.getSharedPreferences("security",0).getStringSet("trusted",new HashSet<>()));
    }
    public static boolean isTrusted(Context c,String pkg){return trusted(c).contains(pkg);}
    public static void setTrusted(Context c,String pkg,boolean on){
        Set<String> t=trusted(c);if(on)t.add(pkg);else t.remove(pkg);
        c.getSharedPreferences("security",0).edit().putStringSet("trusted",t).apply();
    }

    public static final class Finding {
        public final String title,detail;public final int weight;
        Finding(String t,String d,int w){title=t;detail=d;weight=w;}
    }
    public static final class AppRisk {
        public String packageName,name,installer;public boolean system;public long idleDays=-1,firstInstall;
        public int uid;public String sourceDir;public String[] splitDirs;public long versionCode,lastUpdate;
        public final List<Group> granted=new ArrayList<>();
        public final Map<String,List<String>> grantedPermissions=new LinkedHashMap<>();
        public final List<Finding> findings=new ArrayList<>();
        public boolean accessibility,notificationReader,deviceAdmin,sideloaded,forgotten,requestsInstall,requestsOverlay,trusted;
        /** Counts toward "needs attention". */
        public boolean risky(){return !trusted&&score>=20;}
        public int score;
        public String level(){return score>=40?"Yüksek":score>=20?"Orta":score>0?"Düşük":"Temiz";}
        public String installerLabel(){return installerLabel(installer);}
        public static String installerLabel(String installer){
            if(installer==null)return "Bilinmiyor (ADB veya sistem)";
            switch(installer){
                case AppInsights.PLAY_STORE:return "Google Play";
                case "com.google.android.packageinstaller":case "com.android.packageinstaller":return "APK dosyası (elle kurulum)";
                case "org.fdroid.fdroid":case "org.fdroid.basic":return "F-Droid";
                case "com.aurora.store":return "Aurora Store";
                case "com.huawei.appmarket":return "Huawei AppGallery";
                case "com.sec.android.app.samsungapps":return "Galaxy Store";
                case "com.amazon.venezia":return "Amazon Appstore";
                case "dev.imranr.obtainium":return "Obtainium";
                default:return installer;
            }
        }
    }

    /** Package names with an enabled accessibility service. */
    public static Set<String> accessibilityPackages(Context c){
        return packagesIn(Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
    }
    public static Set<String> notificationReaders(Context c){
        String v=null;
        try{v=Settings.Secure.getString(c.getContentResolver(),"enabled_notification_listeners");}catch(Exception ignored){}
        return packagesIn(v);
    }
    public static Set<String> deviceAdmins(Context c){
        Set<String> out=new HashSet<>();
        try{android.app.admin.DevicePolicyManager dpm=c.getSystemService(android.app.admin.DevicePolicyManager.class);
            if(dpm!=null&&dpm.getActiveAdmins()!=null)for(android.content.ComponentName n:dpm.getActiveAdmins())out.add(n.getPackageName());
        }catch(Exception ignored){}
        return out;
    }
    private static Set<String> packagesIn(String list){
        Set<String> out=new HashSet<>();
        if(list==null)return out;
        for(String s:list.split(":")){int i=s.indexOf('/');if(i>0)out.add(s.substring(0,i));}
        return out;
    }

    /** Whole-device overview. includeSystem: also list preinstalled apps (most of them hold many permissions by design). */
    public static List<AppRisk> scan(Context c,boolean includeSystem){
        PackageManager pm=c.getPackageManager();
        Set<String> a11y=accessibilityPackages(c),readers=notificationReaders(c),admins=deviceAdmins(c);
        Map<String,Long> used=AppInsights.hasUsageAccess(c)?AppInsights.lastUse(c):null;
        List<AppRisk> out=new ArrayList<>();
        Set<String> trust=trusted(c);
        for(ApplicationInfo info:pm.getInstalledApplications(0)){
            if(info.packageName.equals(c.getPackageName()))continue;
            boolean system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
            if(system&&!includeSystem&&!a11y.contains(info.packageName)&&!admins.contains(info.packageName))continue;
            AppRisk r=assess(c,info.packageName,a11y,readers,admins,used);
            if(r!=null){r.trusted=trust.contains(r.packageName);out.add(r);}
        }
        out.sort((x,y)->x.trusted!=y.trusted?(x.trusted?1:-1):x.score!=y.score?Integer.compare(y.score,x.score):x.name.compareToIgnoreCase(y.name));
        return out;
    }
    /** One app, with fresh special-access lists. */
    public static AppRisk assess(Context c,String pkg){
        AppRisk r=assess(c,pkg,accessibilityPackages(c),notificationReaders(c),deviceAdmins(c),
                AppInsights.hasUsageAccess(c)?AppInsights.lastUse(c):null);
        if(r!=null)r.trusted=isTrusted(c,pkg);
        return r;
    }

    @SuppressWarnings("deprecation")
    static AppRisk assess(Context c,String pkg,Set<String> a11y,Set<String> readers,Set<String> admins,Map<String,Long> used){
        PackageManager pm=c.getPackageManager();
        PackageInfo pi;
        try{pi=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS);}catch(Exception e){return null;}
        ApplicationInfo info=pi.applicationInfo;if(info==null)return null;
        AppRisk r=new AppRisk();
        r.packageName=pkg;CharSequence label=pm.getApplicationLabel(info);r.name=label==null?pkg:label.toString();
        r.system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        r.uid=info.uid;r.sourceDir=info.sourceDir;r.splitDirs=info.splitSourceDirs;
        r.firstInstall=pi.firstInstallTime;r.lastUpdate=pi.lastUpdateTime;
        r.versionCode=android.os.Build.VERSION.SDK_INT>=28?pi.getLongVersionCode():pi.versionCode;
        try{r.installer=pm.getInstallSourceInfo(pkg).getInstallingPackageName();}catch(Exception ignored){}
        long idleDays=-1;
        if(used!=null){long last=Math.max(used.getOrDefault(pkg,0L),pi.firstInstallTime);
            idleDays=Math.max(0,(System.currentTimeMillis()-last)/AppInsights.DAY);}
        r.idleDays=idleDays;

        Set<String> grantedNames=new HashSet<>();
        if(pi.requestedPermissions!=null)for(int i=0;i<pi.requestedPermissions.length;i++){
            String p=pi.requestedPermissions[i];
            boolean ok=pi.requestedPermissionsFlags!=null&&i<pi.requestedPermissionsFlags.length
                    &&(pi.requestedPermissionsFlags[i]&PackageInfo.REQUESTED_PERMISSION_GRANTED)!=0;
            if(ok)grantedNames.add(p);
            if("android.permission.REQUEST_INSTALL_PACKAGES".equals(p))r.requestsInstall=true;
            if(Manifest.permission.SYSTEM_ALERT_WINDOW.equals(p))r.requestsOverlay=true;
        }
        for(Group g:GROUPS){
            List<String> have=new ArrayList<>();
            for(String p:g.permissions)if(grantedNames.contains(p))have.add(p);
            if(have.isEmpty())continue;
            r.granted.add(g);r.grantedPermissions.put(g.key,have);
        }

        r.accessibility=a11y.contains(pkg);r.notificationReader=readers.contains(pkg);r.deviceAdmin=admins.contains(pkg);
        if(r.accessibility)r.findings.add(new Finding("Erişilebilirlik hizmeti açık",
                "Ekrandaki her şeyi okuyabilir ve senin yerine dokunabilir. En güçlü izindir.",40));
        if(r.deviceAdmin)r.findings.add(new Finding("Cihaz yöneticisi",
                "Ekranı kilitleyebilir, parola kurallarını değiştirebilir; kaldırılmadan önce bu yetki kapatılmalıdır.",30));
        if(r.notificationReader)r.findings.add(new Finding("Bildirimleri okuyor",
                "Gelen tüm bildirimleri, mesaj içerikleri ve doğrulama kodları dahil görebilir.",25));
        for(Group g:r.granted)r.findings.add(new Finding(g.label,g.why,g.weight));

        r.sideloaded=!r.system&&(r.installer==null||!STORES.contains(r.installer));
        if(r.sideloaded)r.findings.add(new Finding("Mağaza dışından kuruldu",
                "Kaynak: "+r.installerLabel()+". Mağazanın güvenlik taramasından geçmemiş olabilir.",15));
        if(r.requestsInstall)r.findings.add(new Finding("Uygulama yükleme izni istiyor",
                "Verildiyse başka uygulamalar kurabilir. Durumu Ultra Mod ile görülür.",5));

        boolean sensitive=false;for(Group g:r.granted)if(FORGOTTEN.contains(g.key))sensitive=true;
        sensitive|=r.accessibility||r.notificationReader;
        r.forgotten=!r.system&&idleDays>=UNUSED_DAYS&&sensitive;
        if(r.forgotten)r.findings.add(new Finding("Unutulmuş izinler",
                idleDays+" gündür açılmadığı halde hassas izinlerini tutuyor.",10));

        int s=0;for(Finding f:r.findings)s+=f.weight;
        r.score=r.system?s/3:s; // preinstalled apps hold many permissions by design
        return r;
    }

    /** PackageManager flags that requestedGroups needs to see everything it checks. */
    public static final int GROUP_FLAGS=PackageManager.GET_PERMISSIONS|PackageManager.GET_SERVICES|PackageManager.GET_RECEIVERS;
    /** Keys of the sensitive groups an app asks for in its manifest (granted or not). Read with GROUP_FLAGS. */
    public static Set<String> requestedGroups(PackageInfo pi){
        Set<String> out=new java.util.TreeSet<>();
        if(pi==null||pi.requestedPermissions==null)return out;
        Set<String> asked=new HashSet<>(Arrays.asList(pi.requestedPermissions));
        for(Group g:GROUPS)for(String p:g.permissions)if(asked.contains(p)){out.add(g.key);break;}
        if(asked.contains("android.permission.REQUEST_INSTALL_PACKAGES"))out.add("install");
        if(asked.contains(Manifest.permission.SYSTEM_ALERT_WINDOW))out.add("overlay");
        if(asked.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))out.add("allfiles");
        if(pi.services!=null)for(ServiceInfo s:pi.services){
            if("android.permission.BIND_ACCESSIBILITY_SERVICE".equals(s.permission))out.add("a11y");
            if("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE".equals(s.permission))out.add("notif");
        }
        if(pi.receivers!=null)for(android.content.pm.ActivityInfo r:pi.receivers)
            if("android.permission.BIND_DEVICE_ADMIN".equals(r.permission))out.add("admin");
        return out;
    }
    public static String groupLabel(String key){
        for(Group g:GROUPS)if(g.key.equals(key))return g.label;
        switch(key){case "install":return "Uygulama yükleme";case "overlay":return "Üstte gösterme";
            case "allfiles":return "Tüm dosyalar";case "a11y":return "Erişilebilirlik hizmeti";
            case "notif":return "Bildirim okuma";case "admin":return "Cihaz yöneticisi";default:return key;}
    }

    /** Short line for list rows. */
    public static String summary(AppRisk r){
        List<String> parts=new ArrayList<>();
        if(r.accessibility)parts.add("erişilebilirlik");
        if(r.deviceAdmin)parts.add("cihaz yöneticisi");
        if(r.notificationReader)parts.add("bildirim okuma");
        for(Group g:r.granted)if(parts.size()<5)parts.add(g.label.toLowerCase(new Locale("tr")));
        if(parts.isEmpty())return "Hassas izni yok";
        String s=String.join(", ",parts);
        int more=r.granted.size()+(r.accessibility?1:0)+(r.deviceAdmin?1:0)+(r.notificationReader?1:0)-parts.size();
        return s+(more>0?" +"+more:"");
    }

    /** Apps that run an accessibility service declared in the manifest (enabled or not). */
    public static boolean declaresAccessibility(Context c,String pkg){
        Intent i=new Intent("android.accessibilityservice.AccessibilityService").setPackage(pkg);
        List<ResolveInfo> list=c.getPackageManager().queryIntentServices(i,PackageManager.GET_META_DATA);
        for(ResolveInfo r:list){ServiceInfo s=r.serviceInfo;
            if(s!=null&&"android.permission.BIND_ACCESSIBILITY_SERVICE".equals(s.permission))return true;}
        return false;
    }

    /** SHA-256 of the base APK, lowercase hex. Used for a VirusTotal lookup in the browser. */
    public static String sha256(String path) throws Exception {
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=new java.io.BufferedInputStream(new java.io.FileInputStream(path),1<<16)){
            byte[] b=new byte[1<<16];int n;while((n=in.read(b))>0)md.update(b,0,n);
        }
        StringBuilder sb=new StringBuilder();for(byte x:md.digest())sb.append(String.format(Locale.ROOT,"%02x",x));
        return sb.toString();
    }
}
