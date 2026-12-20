package com.clearos.ultra;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.VpnService;

import java.util.HashSet;
import java.util.Set;

/**
 * Per-app internet block list. Enforcement is a local VPN that only blocked apps are routed into
 * and whose packets are dropped; other apps never touch it. No traffic leaves through ClearOS.
 */
public final class Firewall {
    private Firewall() {}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("firewall",0);}

    public static Set<String> blocked(Context c){return new HashSet<>(prefs(c).getStringSet("blocked",new HashSet<>()));}
    public static boolean isBlocked(Context c,String pkg){return blocked(c).contains(pkg);}
    public static boolean enabled(Context c){return prefs(c).getBoolean("enabled",false);}
    public static void setEnabled(Context c,boolean on){prefs(c).edit().putBoolean("enabled",on).apply();}
    public static void setBlocked(Context c,String pkg,boolean block){
        Set<String> s=blocked(c);if(block)s.add(pkg);else s.remove(pkg);
        prefs(c).edit().putStringSet("blocked",s).apply();
    }
    public static void setBlocked(Context c,Set<String> pkgs){prefs(c).edit().putStringSet("blocked",new HashSet<>(pkgs)).apply();}
    /** True once the user has accepted Android's VPN dialog for ClearOS. */
    public static boolean prepared(Context c){try{return VpnService.prepare(c)==null;}catch(Exception e){return false;}}

    /** Starts, refreshes or stops the VPN to match the saved state. Safe to call any time. */
    public static void apply(Context c){
        boolean run=enabled(c)&&!blocked(c).isEmpty()&&prepared(c);
        Intent i=new Intent(c,FirewallService.class);
        try{
            if(run)c.startService(i.setAction(FirewallService.ACTION_APPLY));
            else if(FirewallService.isRunning())c.startService(i.setAction(FirewallService.ACTION_STOP));
        }catch(Exception e){ActionLog.add(c,"İnternet engelleme","Başlatılamadı: "+e.getClass().getSimpleName());}
    }
}
