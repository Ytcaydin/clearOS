package com.clearos.ultra;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-app mobile data, Wi-Fi, background share, screen time and (with Ultra Mod) battery use. */
public final class AppImpact {
    private AppImpact() {}

    public static final class Usage {
        public int uid;public String packageName,name;public boolean system;
        public long mobile,wifi,background,foregroundMs;public double mAh=-1;
        public long data(){return mobile+wifi;}
    }
    public static final class Report {
        public final List<Usage> apps=new ArrayList<>();
        public long totalMobile,totalWifi;public double totalMah;public boolean battery,networkFailed;public String batteryNote;
    }

    public static Report build(Context c,long start,long end,boolean withBattery,UltraAccess access){
        Report rep=new Report();
        Map<Integer,Usage> byUid=new HashMap<>();
        PackageManager pm=c.getPackageManager();
        try{
            NetworkStatsManager nsm=c.getSystemService(NetworkStatsManager.class);
            collect(nsm,ConnectivityManager.TYPE_MOBILE,start,end,byUid,true);
            collect(nsm,ConnectivityManager.TYPE_WIFI,start,end,byUid,false);
        }catch(Exception e){rep.networkFailed=true;}

        Map<String,Long> screen=new HashMap<>();
        UsageStatsManager us=c.getSystemService(UsageStatsManager.class);
        if(us!=null)try{for(Map.Entry<String,UsageStats> e:us.queryAndAggregateUsageStats(start,end).entrySet())
            screen.put(e.getKey(),e.getValue().getTotalTimeInForeground());}catch(Exception ignored){}

        if(withBattery&&access!=null&&access.approved()){
            UltraAccess.Shell s=access.batteryStats();
            Map<Integer,Double> power=parseBattery(s.text);
            if(power.isEmpty())rep.batteryNote=s.ok?"Pil verisi bu Android sürümünde okunamadı.":"Pil verisi alınamadı: "+s.text;
            else{rep.battery=true;
                for(Map.Entry<Integer,Double> e:power.entrySet())usage(byUid,e.getKey()).mAh=e.getValue();}
        }

        // Screen time is per package; attach it to the package's uid.
        for(Map.Entry<String,Long> e:screen.entrySet()){
            if(e.getValue()<=0)continue;
            try{ApplicationInfo ai=pm.getApplicationInfo(e.getKey(),0);usage(byUid,ai.uid).foregroundMs+=e.getValue();}
            catch(Exception ignored){}
        }
        for(Usage u:byUid.values()){
            label(pm,u,c.getPackageName());
            if(u.packageName==null&&u.name==null)continue;
            rep.totalMobile+=u.mobile;rep.totalWifi+=u.wifi;if(u.mAh>0)rep.totalMah+=u.mAh;
            if(u.data()>0||u.foregroundMs>0||u.mAh>0)rep.apps.add(u);
        }
        return rep;
    }
    private static Usage usage(Map<Integer,Usage> m,int uid){
        Usage u=m.get(uid);if(u==null){u=new Usage();u.uid=uid;m.put(uid,u);}return u;
    }
    private static void collect(NetworkStatsManager nsm,int type,long start,long end,Map<Integer,Usage> out,boolean mobile) throws Exception {
        if(nsm==null)return;
        NetworkStats st=nsm.querySummary(type,null,start,end);
        if(st==null)return;
        try{
            NetworkStats.Bucket b=new NetworkStats.Bucket();
            while(st.hasNextBucket()){
                st.getNextBucket(b);
                int uid=b.getUid();
                if(uid<0)continue; // removed apps, tethering, totals
                long bytes=b.getRxBytes()+b.getTxBytes();
                Usage u=usage(out,uid);
                if(mobile)u.mobile+=bytes;else u.wifi+=bytes;
                if(b.getState()==NetworkStats.Bucket.STATE_DEFAULT)u.background+=bytes;
            }
        }finally{st.close();}
    }
    private static void label(PackageManager pm,Usage u,String self){
        if(u.uid==1000){u.name="Android sistemi";u.system=true;return;}
        if(u.uid==0){u.name="Çekirdek (root)";u.system=true;return;}
        if(u.uid<10000){u.name="Sistem hizmeti ("+u.uid+")";u.system=true;return;}
        String[] pkgs=pm.getPackagesForUid(u.uid);
        if(pkgs==null||pkgs.length==0){u.name="Kaldırılmış uygulama";return;}
        String best=pkgs[0];for(String p:pkgs)if(p.equals(self)){best=p;break;}
        u.packageName=best;
        try{ApplicationInfo ai=pm.getApplicationInfo(best,0);CharSequence l=pm.getApplicationLabel(ai);
            u.name=(l==null?best:l.toString())+(pkgs.length>1?" +"+(pkgs.length-1):"");
            u.system=(ai.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
        }catch(Exception e){u.name=best;}
    }

    /**
     * "UID u0a226: 104 fg: 80.1 …" (Android 12+) or "Uid u0a226: 104 ( cpu=… )" (older). Only the first
     * block that lists per-UID power is read; user apps are uNaNNN = N*100000 + 10000 + NNN.
     */
    private static final Pattern UID=Pattern.compile("(?im)^\\s*uid (u(\\d+)a(\\d+)|\\d+): ([0-9]+(?:[.,][0-9]+)?)");
    static Map<Integer,Double> parseBattery(String dump){
        Map<Integer,Double> out=new HashMap<>();
        if(dump==null)return out;
        int at=dump.indexOf("Estimated power use");
        if(at<0)return out;
        String section=dump.substring(at,Math.min(dump.length(),at+400_000));
        Matcher m=UID.matcher(section);
        while(m.find()){
            int uid;
            try{
                if(m.group(2)!=null)uid=Integer.parseInt(m.group(2))*100000+10000+Integer.parseInt(m.group(3));
                else uid=Integer.parseInt(m.group(1));
                double v=Double.parseDouble(m.group(4).replace(',','.'));
                out.putIfAbsent(uid,v);
            }catch(NumberFormatException ignored){}
        }
        return out;
    }
}
