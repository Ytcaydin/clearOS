package com.clearos.ultra;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.util.Set;

/**
 * Local "black hole" VPN. Only the blocked apps are added with addAllowedApplication, so only
 * their traffic enters the tunnel, where it is read and discarded. If no blocked app can be added
 * the tunnel is never opened: an empty allow-list would route EVERY app into it.
 */
public final class FirewallService extends VpnService {
    public static final String ACTION_APPLY="com.clearos.ultra.firewall.APPLY",ACTION_STOP="com.clearos.ultra.firewall.STOP";
    private static volatile boolean running;
    private static volatile int blockedCount;
    private ParcelFileDescriptor tun;
    private Thread drain;

    public static boolean isRunning(){return running;}
    public static int activeCount(){return running?blockedCount:0;}

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        String action=intent==null?ACTION_APPLY:intent.getAction(); // null intent: system restart / always-on VPN
        if(ACTION_STOP.equals(action)){shutdown();stopSelf();return START_NOT_STICKY;}
        if(!Firewall.enabled(this)){shutdown();stopSelf();return START_NOT_STICKY;}
        if(!establish()){stopSelf();return START_NOT_STICKY;}
        return START_STICKY;
    }

    private synchronized boolean establish(){
        Set<String> blocked=Firewall.blocked(this);
        blocked.remove(getPackageName());
        Builder b=new Builder().setSession("ClearOS internet engelleme")
                .addAddress("10.215.173.1",32).addRoute("0.0.0.0",0)
                .addAddress("fd00:c1ea:5:1::1",128).addRoute("::",0);
        if(Build.VERSION.SDK_INT>=29)b.setMetered(false);
        int added=0;
        for(String pkg:blocked){
            try{b.addAllowedApplication(pkg);added++;}catch(PackageManager.NameNotFoundException ignored){}
        }
        if(added==0){shutdown();return false;}
        ParcelFileDescriptor fresh;
        try{fresh=b.establish();}catch(Exception e){
            ActionLog.add(this,"İnternet engelleme","VPN açılamadı: "+e.getClass().getSimpleName());shutdown();return false;}
        if(fresh==null){shutdown();return false;} // VPN permission was revoked
        closeTunnel();
        tun=fresh;running=true;blockedCount=added;
        ParcelFileDescriptor mine=fresh;
        drain=new Thread(()->{
            byte[] buf=new byte[32767];
            // Non-blocking tunnel: drain what has queued up, then sleep. Packets are simply dropped;
            // when the queue is full the kernel drops them too, so a slow reader costs nothing.
            FileInputStream in=new FileInputStream(mine.getFileDescriptor());
            try{
                while(!Thread.currentThread().isInterrupted()){
                    int n;
                    try{n=in.read(buf);}catch(java.io.IOException e){if(Thread.currentThread().isInterrupted())break;n=0;}
                    if(n<0)break;
                    if(n==0)Thread.sleep(500);
                }
            }catch(Exception ignored){}
        },"clearos-firewall");
        drain.setDaemon(true);drain.start();
        return true;
    }
    private synchronized void closeTunnel(){
        if(drain!=null){drain.interrupt();drain=null;}
        if(tun!=null){try{tun.close();}catch(Exception ignored){}tun=null;}
    }
    private synchronized void shutdown(){closeTunnel();running=false;blockedCount=0;}

    @Override public void onRevoke(){
        // Another VPN took over, or the user turned it off in system settings.
        Firewall.setEnabled(this,false);
        ActionLog.add(this,"İnternet engelleme","Kapandı: sistem VPN iznini geri aldı veya başka bir VPN açıldı");
        shutdown();super.onRevoke();
    }
    @Override public void onDestroy(){shutdown();super.onDestroy();}
}
