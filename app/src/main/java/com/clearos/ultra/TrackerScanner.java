package com.clearos.ultra;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds known advertising, analytics and crash-reporting libraries inside an app's APK by reading
 * the class names in its dex files, the same idea as Exodus Privacy. Done fully on the phone;
 * APK files are world-readable, nothing is executed. Presence of a library does not prove it runs.
 */
public final class TrackerScanner {
    private TrackerScanner() {}

    public static final class Tracker {
        public final String name,category;final String[] prefixes;
        Tracker(String name,String category,String... prefixes){this.name=name;this.category=category;this.prefixes=prefixes;}
    }
    private static final String AD="Reklam",AN="Analitik",CR="Çökme raporu",PR="Profilleme",MSG="Pazarlama bildirimi";
    /** Class-name prefixes in dex descriptor form ("Lcom/facebook/ads/"). Curated from Exodus Privacy signatures. */
    public static final Tracker[] KNOWN={
        new Tracker("Google AdMob",AD,"Lcom/google/android/gms/ads/","Lcom/google/ads/"),
        new Tracker("Google Firebase Analytics",AN,"Lcom/google/firebase/analytics/"),
        new Tracker("Google Analytics",AN,"Lcom/google/android/gms/analytics/","Lcom/google/analytics/"),
        new Tracker("Google Tag Manager",AN,"Lcom/google/android/gms/tagmanager/"),
        new Tracker("Google Crashlytics",CR,"Lcom/google/firebase/crashlytics/","Lcom/crashlytics/"),
        new Tracker("Facebook Ads",AD,"Lcom/facebook/ads/"),
        new Tracker("Facebook Analytics",AN,"Lcom/facebook/appevents/","Lcom/facebook/analytics/"),
        new Tracker("Facebook Login / Share",PR,"Lcom/facebook/login/","Lcom/facebook/share/"),
        new Tracker("AppsFlyer",PR,"Lcom/appsflyer/"),
        new Tracker("Adjust",PR,"Lcom/adjust/sdk/"),
        new Tracker("Branch",PR,"Lio/branch/"),
        new Tracker("Kochava",PR,"Lcom/kochava/"),
        new Tracker("Singular",PR,"Lcom/singular/sdk/"),
        new Tracker("Unity Ads",AD,"Lcom/unity3d/ads/","Lcom/unity3d/services/"),
        new Tracker("AppLovin",AD,"Lcom/applovin/"),
        new Tracker("ironSource",AD,"Lcom/ironsource/"),
        new Tracker("Vungle / Liftoff",AD,"Lcom/vungle/"),
        new Tracker("Chartboost",AD,"Lcom/chartboost/"),
        new Tracker("InMobi",AD,"Lcom/inmobi/"),
        new Tracker("Mintegral",AD,"Lcom/mbridge/msdk/","Lcom/mintegral/"),
        new Tracker("Pangle (ByteDance)",AD,"Lcom/bytedance/sdk/openadsdk/"),
        new Tracker("AdColony",AD,"Lcom/adcolony/"),
        new Tracker("Tapjoy",AD,"Lcom/tapjoy/"),
        new Tracker("Smaato",AD,"Lcom/smaato/"),
        new Tracker("Criteo",AD,"Lcom/criteo/"),
        new Tracker("MoPub",AD,"Lcom/mopub/"),
        new Tracker("Fyber / Digital Turbine",AD,"Lcom/fyber/"),
        new Tracker("Yandex Ads",AD,"Lcom/yandex/mobile/ads/"),
        new Tracker("Yandex AppMetrica",AN,"Lcom/yandex/metrica/","Lio/appmetrica/"),
        new Tracker("Huawei Ads",AD,"Lcom/huawei/hms/ads/"),
        new Tracker("Huawei Analytics",AN,"Lcom/huawei/hms/analytics/"),
        new Tracker("Amplitude",AN,"Lcom/amplitude/"),
        new Tracker("Mixpanel",AN,"Lcom/mixpanel/"),
        new Tracker("Segment",AN,"Lcom/segment/analytics/"),
        new Tracker("Flurry",AN,"Lcom/flurry/"),
        new Tracker("comScore",AN,"Lcom/comscore/"),
        new Tracker("Moat",AN,"Lcom/moat/"),
        new Tracker("Integral Ad Science",AN,"Lcom/integralads/"),
        new Tracker("New Relic",AN,"Lcom/newrelic/agent/"),
        new Tracker("Datadog",AN,"Lcom/datadog/android/"),
        new Tracker("Microsoft App Center",AN,"Lcom/microsoft/appcenter/"),
        new Tracker("Sentry",CR,"Lio/sentry/"),
        new Tracker("Bugsnag",CR,"Lcom/bugsnag/"),
        new Tracker("Instabug",CR,"Lcom/instabug/"),
        new Tracker("OneSignal",MSG,"Lcom/onesignal/"),
        new Tracker("Braze",MSG,"Lcom/braze/","Lcom/appboy/"),
        new Tracker("CleverTap",MSG,"Lcom/clevertap/"),
        new Tracker("Insider",MSG,"Lcom/useinsider/"),
        new Tracker("Netmera",MSG,"Lcom/netmera/"),
        new Tracker("Leanplum",MSG,"Lcom/leanplum/"),
        new Tracker("Airship",MSG,"Lcom/urbanairship/"),
    };

    public static final class Result {
        public final List<Tracker> found=new ArrayList<>();public boolean failed;public String error;public int classes;
    }

    /** Cached by package + version + update time; a full scan of a big app takes a second or two. */
    public static Result cached(Context c,SecurityScan.AppRisk app){
        SharedPreferences p=c.getSharedPreferences("trackers",0);
        String v=p.getString(app.packageName,null),stamp=app.versionCode+":"+app.lastUpdate+"|";
        if(v==null||!v.startsWith(stamp))return null;
        Result r=new Result();String body=v.substring(stamp.length());
        if(!body.isEmpty())for(String n:body.split(","))for(Tracker t:KNOWN)if(t.name.equals(n))r.found.add(t);
        return r;
    }
    public static Result scan(Context c,SecurityScan.AppRisk app){
        Result r=new Result();
        Set<Tracker> hits=new LinkedHashSet<>();
        List<String> apks=new ArrayList<>();
        if(app.sourceDir!=null)apks.add(app.sourceDir);
        if(app.splitDirs!=null)for(String s:app.splitDirs)apks.add(s);
        for(String apk:apks){
            try(ZipFile zip=new ZipFile(apk)){
                java.util.Enumeration<? extends ZipEntry> e=zip.entries();
                while(e.hasMoreElements()){
                    ZipEntry z=e.nextElement();String n=z.getName();
                    if(n.indexOf('/')>=0||!n.startsWith("classes")||!n.endsWith(".dex"))continue;
                    if(z.getSize()>64L*1024*1024)continue;
                    byte[] dex;try(InputStream in=zip.getInputStream(z)){dex=readAll(in,z.getSize());}
                    if(dex==null)continue;
                    r.classes+=scanDex(dex,hits);
                }
            }catch(Exception ex){r.failed=true;r.error=ex.getClass().getSimpleName();}
            catch(OutOfMemoryError oom){r.failed=true;r.error="bellek yetmedi";}
        }
        r.found.addAll(hits);
        if(!r.failed){
            List<String> names=new ArrayList<>();for(Tracker t:r.found)names.add(t.name);
            c.getSharedPreferences("trackers",0).edit()
                    .putString(app.packageName,app.versionCode+":"+app.lastUpdate+"|"+String.join(",",names)).apply();
        }
        return r;
    }
    /** Reads straight into an array of the known size (no second copy); null if larger than 64 MB. */
    private static byte[] readAll(InputStream in,long size) throws java.io.IOException {
        if(size>0){
            byte[] d=new byte[(int)size];int off=0,n;
            while(off<d.length&&(n=in.read(d,off,d.length-off))>0)off+=n;
            return off==d.length?d:java.util.Arrays.copyOf(d,off);
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream(1<<20);
        byte[] b=new byte[1<<16];int n;
        while((n=in.read(b))>0){out.write(b,0,n);if(out.size()>64*1024*1024)return null;}
        return out.toByteArray();
    }
    private static int u32(byte[] d,int o){return (d[o]&0xff)|(d[o+1]&0xff)<<8|(d[o+2]&0xff)<<16|(d[o+3]&0xff)<<24;}

    /** Walks the dex type list; returns the number of types read. */
    static int scanDex(byte[] d,Set<Tracker> hits){
        if(d.length<0x70||d[0]!='d'||d[1]!='e'||d[2]!='x')return 0;
        int stringCount=u32(d,0x38),stringOff=u32(d,0x3C),typeCount=u32(d,0x40),typeOff=u32(d,0x44);
        if(typeCount<0||typeOff<0||stringOff<0||(long)typeOff+4L*typeCount>d.length)return 0;
        byte[] buf=new byte[96];
        for(int t=0;t<typeCount;t++){
            int si=u32(d,typeOff+4*t);
            if(si<0||si>=stringCount)continue;
            int so=stringOff+4*si;if(so<0||so+4>d.length)continue;
            int p=u32(d,so);if(p<0||p>=d.length)continue;
            while(p<d.length&&(d[p]&0x80)!=0)p++; // uleb128 length
            p++;
            if(p>=d.length||d[p]!='L')continue;
            int n=0;while(p+n<d.length&&d[p+n]!=0&&n<buf.length){buf[n]=d[p+n];n++;}
            String s=new String(buf,0,n,java.nio.charset.StandardCharsets.ISO_8859_1);
            for(Tracker tr:KNOWN){
                if(hits.contains(tr))continue;
                for(String pre:tr.prefixes)if(s.startsWith(pre)){hits.add(tr);break;}
            }
        }
        return typeCount;
    }
}
