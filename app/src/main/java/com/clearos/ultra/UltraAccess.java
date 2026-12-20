package com.clearos.ultra;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;
import rikka.shizuku.Shizuku;

/** Genuine user-authorized Shizuku/Porter-compatible ADB feature.
 * Not a claim to access another app's private data. */
public final class UltraAccess {
    public interface Callback {void done(String message);}
    private final Context context;
    private IUltraService service;
    private ServiceConnection connection;
    private static final int REQUEST=44771;
    public UltraAccess(Context c) {context=c;}
    public boolean running() {
        try {return Shizuku.pingBinder();}catch(Throwable ignored){return false;}
    }
    public boolean approved() {
        try {return running() && Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}
        catch(Throwable ignored){return false;}
    }
    public void request() {
        try {if(running()&&!approved())Shizuku.requestPermission(REQUEST);}catch(Throwable ignored) { }
    }
    /** Optional stage updates for the UI ("Servis başlatılıyor…", "Önbellekler daraltılıyor…"). */
    public interface Stage {void update(String message);}

    // Generous: binding a cold user-service process + pm walking every package can take ~1 min.
    private static final long CONNECT_TIMEOUT_MS=20_000, TOTAL_TIMEOUT_MS=120_000;

    public void trimCaches(Callback cb) {trimCaches(null,cb);}

    /** The one fixed command ClearOS ever runs with shell identity. No user input reaches it. */
    private static final String[] TRIM={"/system/bin/pm","trim-caches","999G","internal"};

    /** Harmless probe: proves the Shizuku shell pipe works end-to-end before the real command. */
    private static final String[] PROBE={"/system/bin/id"};
    private static final long PROBE_TIMEOUT_MS=15_000, TRIM_TIMEOUT_MS=300_000;

    /** Outcome of one remote command. Written by helper threads, read after join(). */
    private static final class Run {
        volatile boolean started,timedOut;volatile int code=-1;volatile Throwable error;
        final StringBuffer out=new StringBuffer(),err=new StringBuffer();
        String text(){String o=out.toString().trim(),e=err.toString().trim();
            return (o+(o.isEmpty()||e.isEmpty()?"":"\n")+e).trim();}
    }
    private static Thread drain(java.io.InputStream in,StringBuffer into,int cap){
        Thread t=new Thread(()->{
            try(java.io.InputStream s=in){byte[] b=new byte[8192];int n;
                while((n=s.read(b))!=-1) if(into.length()<cap)into.append(new String(b,0,n,java.nio.charset.StandardCharsets.UTF_8));}
            catch(Throwable ignored){}
        },"ultra-drain");t.setDaemon(true);t.start();return t;
    }
    /**
     * Completion = the process exiting (waitFor), not stdout EOF; stdout and stderr are drained
     * on their own threads and stdin is closed at once so nothing can wait on it.
     */
    private static Run run(java.lang.reflect.Method newProcess,String[] command,long timeoutMs){
        return run(newProcess,command,timeoutMs,262144);
    }
    private static Run run(java.lang.reflect.Method newProcess,String[] command,long timeoutMs,int cap){
        Run r=new Run();java.lang.Process p;
        try{p=(java.lang.Process)newProcess.invoke(null,command,null,null);r.started=true;}
        catch(Throwable e){r.error=e instanceof java.lang.reflect.InvocationTargetException&&e.getCause()!=null?e.getCause():e;return r;}
        try{p.getOutputStream().close();}catch(Throwable ignored){}
        Thread out=drain(p.getInputStream(),r.out,cap),err=drain(p.getErrorStream(),r.err,65536);
        Thread waiter=new Thread(()->{try{r.code=p.waitFor();}catch(Throwable e){r.error=e;}},"ultra-wait");
        waiter.setDaemon(true);waiter.start();
        try{waiter.join(timeoutMs);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        if(waiter.isAlive()){r.timedOut=true;try{p.destroy();}catch(Throwable ignored){}}
        try{out.join(1500);err.join(1500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        return r;
    }
    private static String describe(Throwable e){
        return e.getClass().getSimpleName()+(e.getMessage()==null?"":" — "+e.getMessage());
    }

    /** Result of a package command run through Shizuku. */
    public static final class Shell {
        public final boolean ok;public final String text;
        Shell(boolean ok,String text){this.ok=ok;this.text=text;}
    }
    private static java.lang.reflect.Method newProcessMethod() throws Exception {
        java.lang.reflect.Method m=Shizuku.class.getDeclaredMethod("newProcess",String[].class,String[].class,String.class);
        m.setAccessible(true);return m;
    }
    /**
     * Remove (or, on Android 15+, archive) one user app through the Shizuku shell. Blocking: call
     * from a worker thread. "archive" keeps the app's data and home-screen icon; tapping the icon
     * downloads it again from the store it came from.
     */
    /**
     * Read-only or restoring package commands for the "Kayıp uygulama" screen. Only pm / dumpsys
     * with a validated package name; no free-form shell.
     */
    public Shell packageCommand(String tool,String... args) {
        if(!approved())return new Shell(false,"Shizuku çalışmıyor veya izin yok");
        if(!tool.equals("pm")&&!tool.equals("dumpsys")&&!tool.equals("bmgr")&&!tool.equals("appops"))return new Shell(false,"İzin verilmeyen komut");
        for(String a:args)if(!a.matches("[A-Za-z0-9._/-]+")||a.contains(".."))return new Shell(false,"Geçersiz argüman");
        String[] cmd=new String[args.length+1];cmd[0]="/system/bin/"+tool;System.arraycopy(args,0,cmd,1,args.length);
        try{
            Run r=run(newProcessMethod(),cmd,30_000);
            if(!r.started)return new Shell(false,r.error==null?"Başlatılamadı":describe(r.error));
            if(r.timedOut)return new Shell(false,"Zaman aşımı");
            String text=r.text();
            return new Shell(r.code==0&&!text.toLowerCase(java.util.Locale.ROOT).contains("failure")
                    &&!text.toLowerCase(java.util.Locale.ROOT).contains("exception"),text.isEmpty()?"kod "+r.code:text);
        }catch(Throwable e){return new Shell(false,describe(e));}
    }
    /**
     * Battery use since the last full charge (dumpsys batterystats). The dump is several MB on a
     * busy phone, so it gets its own large buffer. Read-only.
     */
    public Shell batteryStats() {return dump("batterystats","--charged");}
    /** Large read-only system dumps: only "batterystats" and "appops". */
    public Shell dump(String service,String... args) {
        if(!approved())return new Shell(false,"Shizuku çalışmıyor veya izin yok");
        if(!service.equals("batterystats")&&!service.equals("appops"))return new Shell(false,"İzin verilmeyen komut");
        for(String x:args)if(!x.matches("[A-Za-z0-9._-]+"))return new Shell(false,"Geçersiz argüman");
        String[] cmd=new String[args.length+2];cmd[0]="/system/bin/dumpsys";cmd[1]=service;System.arraycopy(args,0,cmd,2,args.length);
        try{
            Run r=run(newProcessMethod(),cmd,60_000,8*1024*1024);
            if(!r.started)return new Shell(false,r.error==null?"Başlatılamadı":describe(r.error));
            if(r.timedOut)return new Shell(false,"Zaman aşımı");
            return new Shell(r.code==0,r.out.toString());
        }catch(Throwable e){return new Shell(false,describe(e));}
    }
    public Shell removePackage(String packageName,boolean archive) {
        if(!approved())return new Shell(false,"Shizuku çalışmıyor veya izin yok");
        if(!AppInsights.validPackage(packageName))return new Shell(false,"Geçersiz paket adı");
        String[] cmd=archive?new String[]{"/system/bin/pm","archive",packageName}
                :new String[]{"/system/bin/pm","uninstall",packageName};
        try{
            Run r=run(newProcessMethod(),cmd,60_000);
            String text=r.text();
            if(!r.started)return new Shell(false,r.error==null?"Başlatılamadı":describe(r.error));
            if(r.timedOut)return new Shell(false,"Zaman aşımı");
            boolean ok=r.code==0&&(archive||text.contains("Success"));
            return new Shell(ok,text.isEmpty()?"kod "+r.code:text);
        }catch(Throwable e){return new Shell(false,describe(e));}
    }

    /**
     * Primary path: run inside Shizuku's own shell process (Shizuku.newProcess, reached by reflection
     * because it is not public in API 13). A separate user-service process never came up on some
     * devices (Nothing Phone 2a, Shizuku 13.5). If newProcess cannot be used, the user service is tried.
     * Steps and timings go to the on-device action log.
     */
    public void trimCaches(Stage stage,Callback cb) {
        if(!approved()) {cb.done("Shizuku/Porter çalışmıyor veya izni verilmemiş.");return;}
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        java.lang.reflect.Method newProcess;
        try {
            newProcess=Shizuku.class.getDeclaredMethod("newProcess",String[].class,String[].class,String.class);
            newProcess.setAccessible(true);
        } catch(Throwable e) {ActionLog.add(context,"ADB önbellek","newProcess yok, UserService deneniyor: "+describe(e));
            trimViaUserService(stage,cb);return;}
        java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.function.Consumer<String> finish=message->main.post(()->{
            if(finished.compareAndSet(false,true))cb.done(message);
        });
        long t0=android.os.SystemClock.elapsedRealtime();
        if(stage!=null)stage.update("Shizuku kabuğu test ediliyor…");
        // Live elapsed-time ticker while the trim runs.
        Runnable[] tick=new Runnable[1];
        java.util.concurrent.atomic.AtomicBoolean trimming=new java.util.concurrent.atomic.AtomicBoolean(false);
        tick[0]=()->{
            if(finished.get())return;
            if(trimming.get()&&stage!=null){
                long sec=(android.os.SystemClock.elapsedRealtime()-t0)/1000;
                stage.update("Önbellekler daraltılıyor · "+sec+" sn\n(5 dakikaya kadar sürebilir)");
            }
            main.postDelayed(tick[0],1000);
        };
        main.post(tick[0]);
        // Last-resort watchdog in case a helper thread is stuck in a remote call.
        main.postDelayed(()->finish.accept("İşlem yanıt vermedi (zaman aşımı)."),TRIM_TIMEOUT_MS+PROBE_TIMEOUT_MS+30_000);
        new Thread(()->{
            Run probe=run(newProcess,PROBE,PROBE_TIMEOUT_MS);
            long probeMs=android.os.SystemClock.elapsedRealtime()-t0;
            if(!probe.started){
                ActionLog.add(context,"ADB önbellek","newProcess başlatılamadı ("+describe(probe.error)+"), UserService deneniyor");
                main.post(()->{if(finished.compareAndSet(false,true))trimViaUserService(stage,cb);});
                return;
            }
            String probeText=probe.text();
            // "uid=2000(shell) gid=… groups=…" -> "uid=2000(shell)"
            String probeShort=probeText.isEmpty()?"":probeText.split("\\s+")[0];
            ActionLog.add(context,"ADB önbellek","Kabuk testi "+probeMs+" ms · kod "+probe.code+(probe.timedOut?" · zaman aşımı":"")
                    +(probeShort.isEmpty()?"":" · "+probeShort));
            if(probe.timedOut||probe.code!=0){
                finish.accept("Shizuku kabuğu yanıt vermedi.\n\nTest komutu (id): "+(probe.timedOut?"15 sn'de bitmedi":"kod "+probe.code)
                        +(probeText.isEmpty()?"":"\n"+probeText)+"\n\nShizuku uygulamasında servisi durdurup yeniden başlatmayı dene.");
                return;
            }
            trimming.set(true);
            long trimStart=android.os.SystemClock.elapsedRealtime();
            Run trim=run(newProcess,TRIM,TRIM_TIMEOUT_MS);
            long trimMs=android.os.SystemClock.elapsedRealtime()-trimStart;
            String took=trimMs<1000?"1 saniyeden kısa":(trimMs/1000)+" sn";
            String text=trim.text();
            ActionLog.add(context,"ADB önbellek","trim-caches "+took+" · kod "+trim.code+(trim.timedOut?" · zaman aşımı":"")
                    +(trim.error!=null?" · "+describe(trim.error):"")+(text.isEmpty()?"":" · "+text));
            if(trim.timedOut){
                finish.accept("pm trim-caches 5 dakikada bitmedi (zaman aşımı).\nKabuk testi başarılıydı ("+probeShort+").");
            } else if(trim.error!=null){
                finish.accept("ADB işlemi başarısız: "+describe(trim.error));
            } else {
                finish.accept("pm trim-caches çıkış kodu: "+trim.code+"\nSüre: "+took+(text.isEmpty()?"":"\n"+text));
            }
        },"ultra-cache-cleaner").start();
    }

    /**
     * Fallback: bind UltraUserService in a Shizuku-spawned process. Always calls cb exactly once on
     * the main thread: with the result, an error, or a timeout.
     */
    private void trimViaUserService(Stage stage,Callback cb) {
        if(!approved()) {cb.done("Shizuku/Porter çalışmıyor veya izni verilmemiş.");return;}
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.atomic.AtomicBoolean connected=new java.util.concurrent.atomic.AtomicBoolean(false);
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(
                new ComponentName(context,UltraUserService.class))
                .daemon(false).processNameSuffix("ultra").version(4);
        java.util.function.Consumer<String> finish=message->main.post(()->{
            if(!finished.compareAndSet(false,true))return;
            cb.done(message);
            try {Shizuku.unbindUserService(args,connection,true);}catch(Throwable ignored){}
            service=null;
        });
        connection=new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name,IBinder binder) {
                if(binder==null||!binder.pingBinder()){finish.accept("Shizuku servisi bağlandı ama yanıt vermiyor. Shizuku'yu yeniden başlatıp tekrar dene.");return;}
                connected.set(true);
                service=IUltraService.Stub.asInterface(binder);
                if(stage!=null)main.post(()->stage.update("Önbellekler daraltılıyor… (1 dakikaya kadar sürebilir)"));
                IUltraService bound=service;
                new Thread(()->{
                    String result;
                    try {result=bound.trimCaches();}
                    catch(RemoteException|RuntimeException e){result="ADB işlemi başarısız: "+e.getMessage();}
                    finish.accept(result);
                },"ultra-cache-cleaner").start();
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                service=null;
                finish.accept("Shizuku servisi işlem sırasında kapandı.");
            }
        };
        if(stage!=null)stage.update("Shizuku servisi başlatılıyor…");
        main.postDelayed(()->{if(!connected.get())finish.accept(
                "Shizuku servisi 20 saniyede bağlanamadı. Shizuku uygulamasında servisin çalıştığını kontrol edip tekrar dene.");},
                CONNECT_TIMEOUT_MS);
        main.postDelayed(()->finish.accept("İşlem 2 dakikada tamamlanmadı (zaman aşımı)."),TOTAL_TIMEOUT_MS);
        try {Shizuku.bindUserService(args,connection);}
        catch(Throwable e) {finish.accept("Servis başlatılamadı: "+e.getClass().getSimpleName()+
                (e.getMessage()==null?"":" — "+e.getMessage()));}
    }
}
