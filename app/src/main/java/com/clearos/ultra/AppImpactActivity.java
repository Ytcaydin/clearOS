package com.clearos.ultra;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Which apps use the most data, battery and screen time. Read-only; actions go to the app's security page. */
public final class AppImpactActivity extends Activity {
    private static final int[] DAYS={1,7,30};
    private static final String[] DAY_LABELS={"Son 24 saat","7 gün","30 gün"};
    private static final String[] SORTS={"Veri","Arka plan","Pil","Ekran süresi"};
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private UltraAccess access;
    private int days=7;
    private String sort="Veri";
    private AppImpact.Report report;
    private final Map<String,Drawable> icons=new HashMap<>();
    private boolean loading,showAll;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        access=new UltraAccess(this);
        days=getSharedPreferences("impact",0).getInt("days",7);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Pil ve veri kullanımı","Hangi uygulama ne kadar internet, pil ve ekran süresi harcıyor"));
        scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    private ScrollView scroll;
    private long loadedAt;
    /** Coming back from an app's page keeps the list and its scroll position; data older than 2 minutes is reread. */
    @Override protected void onResume(){super.onResume();
        if(!loading&&(report==null||System.currentTimeMillis()-loadedAt>120_000))load();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void load(){
        content.removeAllViews();
        if(!AppInsights.hasUsageAccess(this)){
            add(ModernUi.section(this,"Kullanım erişimi gerekli","Veri ve ekran süresi bu izinle okunur."),2);
            Button g=ModernUi.button(this,"Kullanım erişimi ver",true);
            g.setOnClickListener(v->{try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(Exception ignored){}});
            add(g,14);return;
        }
        loading=true;
        add(ModernUi.muted(this,access.approved()?"Veriler okunuyor… (pil verisi birkaç saniye sürebilir)":"Veriler okunuyor…",13),8);
        int d=days;
        io.execute(()->{
            long end=System.currentTimeMillis(),start=end-d*AppInsights.DAY;
            AppImpact.Report r=AppImpact.build(this,start,end,true,access);
            PackageManager pm=getPackageManager();Map<String,Drawable> pics=new HashMap<>();
            for(AppImpact.Usage u:r.apps)if(u.packageName!=null)try{pics.put(u.packageName,pm.getApplicationIcon(u.packageName));}catch(Exception ignored){}
            runOnUiThread(()->{loading=false;if(isDestroyed())return;report=r;loadedAt=System.currentTimeMillis();
                icons.clear();icons.putAll(pics);render();scroll.post(()->scroll.scrollTo(0,0));});
        });
    }

    private long key(AppImpact.Usage u){
        switch(sort){
            case "Arka plan":return u.background;
            case "Pil":return (long)(u.mAh*1000);
            case "Ekran süresi":return u.foregroundMs;
            default:return u.data();
        }
    }
    private void render(){
        content.removeAllViews();
        add(chips(DAY_LABELS,DAY_LABELS[indexOf(days)],label->{days=DAYS[java.util.Arrays.asList(DAY_LABELS).indexOf(label)];
            getSharedPreferences("impact",0).edit().putInt("days",days).apply();load();}),0);

        add(ModernUi.label(this,"Toplam veri",10,ModernUi.MUTED),20);
        add(ModernUi.figure(this,ModernUi.bytes(report.totalMobile+report.totalWifi),36,ModernUi.TEXT),4);
        add(ModernUi.muted(this,"Mobil "+ModernUi.bytes(report.totalMobile)+" · Wi-Fi "+ModernUi.bytes(report.totalWifi)
                +(report.battery?" · pil son tam şarjdan beri "+Math.round(report.totalMah)+" mAh":""),12),4);
        if(report.networkFailed)add(ModernUi.muted(this,"Ağ kullanımı okunamadı.",11),6);
        if(!access.approved())add(ModernUi.muted(this,"Pil kullanımı için Ultra Mod (Shizuku) gerekir.",11),8);
        else if(!report.battery&&report.batteryNote!=null)add(ModernUi.muted(this,report.batteryNote,11),8);

        List<String> sorts=new ArrayList<>();for(String s:SORTS)if(!s.equals("Pil")||report.battery)sorts.add(s);
        if(!sorts.contains(sort))sort="Veri";
        add(chips(sorts.toArray(new String[0]),sort,label->{sort=label;render();}),18);

        List<AppImpact.Usage> list=new ArrayList<>();
        for(AppImpact.Usage u:report.apps)if(key(u)>0)list.add(u);
        list.sort((a,b)->Long.compare(key(b),key(a)));
        long top=list.isEmpty()?1:Math.max(1,key(list.get(0)));
        int limit=showAll?list.size():Math.min(list.size(),30);
        for(int i=0;i<limit;i++)add(row(list.get(i),top),8);
        if(list.size()>limit){
            Button more=ModernUi.button(this,"Tümünü göster ("+list.size()+")",false);
            more.setOnClickListener(v->{showAll=true;render();});add(more,12);
        }
        if(list.isEmpty())add(ModernUi.muted(this,"Bu dönem için kayıt yok.",12),12);
        add(ModernUi.muted(this,"Arka plan: uygulama ekranda değilken kullanılan veri. Pil değerleri Android'in kendi tahminidir. "
                +"Bir uygulamaya dokununca izinlerini, interneti engellemeyi ve kaldırmayı görürsün.",11),16);
    }
    private int indexOf(int d){for(int i=0;i<DAYS.length;i++)if(DAYS[i]==d)return i;return 1;}
    private View chips(String[] labels,String active,java.util.function.Consumer<String> pick){
        android.widget.HorizontalScrollView hs=new android.widget.HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row=ModernUi.row(this);hs.addView(row);
        for(String l:labels){
            TextView chip=ModernUi.badge(this,l,l.equals(active)?ModernUi.TEXT:ModernUi.MUTED);
            chip.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=ModernUi.dp(this,8);
            chip.setOnClickListener(v->{if(!loading)pick.accept(l);});row.addView(chip,cp);
        }
        return hs;
    }
    private static String duration(long ms){
        long m=ms/60000;if(m<1)return "1 dk'dan az";if(m<60)return m+" dk";
        return (m/60)+" sa "+(m%60)+" dk";
    }
    private View row(AppImpact.Usage u,long top){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,12),pad);
        ImageView icon=new ImageView(this);Drawable d=u.packageName==null?null:icons.get(u.packageName);if(d!=null)icon.setImageDrawable(d);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,36),ModernUi.dp(this,36)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(text,tp);
        LinearLayout title=ModernUi.row(this);
        TextView name=ModernUi.text(this,u.name==null?String.valueOf(u.uid):u.name,14,ModernUi.TEXT,true);
        name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        String main;
        switch(sort){
            case "Arka plan":main=ModernUi.bytes(u.background);break;
            case "Pil":main=String.format(Locale.getDefault(),"%.0f mAh",u.mAh);break;
            case "Ekran süresi":main=duration(u.foregroundMs);break;
            default:main=ModernUi.bytes(u.data());
        }
        title.addView(ModernUi.text(this,main,13,ModernUi.TEXT,false));
        text.addView(title);
        ProgressBarLike bar=new ProgressBarLike(this,(float)key(u)/top);
        text.addView(bar,ModernUi.space(this,-1,3,6));
        List<String> parts=new ArrayList<>();
        if(u.mobile>0)parts.add("mobil "+ModernUi.bytes(u.mobile));
        if(u.wifi>0)parts.add("Wi-Fi "+ModernUi.bytes(u.wifi));
        if(u.data()>0)parts.add("arka plan %"+Math.round(100.0*u.background/Math.max(1,u.data())));
        if(u.mAh>0&&!sort.equals("Pil"))parts.add(String.format(Locale.getDefault(),"%.0f mAh",u.mAh));
        if(u.foregroundMs>0&&!sort.equals("Ekran süresi"))parts.add("ekranda "+duration(u.foregroundMs));
        if(Firewall.isBlocked(this,u.packageName==null?"":u.packageName))parts.add("interneti kesik");
        text.addView(ModernUi.muted(this,String.join(" · ",parts),11),ModernUi.space(this,-1,-2,5));
        if(u.packageName!=null&&!u.system){
            row.setClickable(true);row.setFocusable(true);
            row.setOnClickListener(v->startActivity(new Intent(this,AppSecurityActivity.class).putExtra("package",u.packageName)));
        }
        return row;
    }
    /** Thin proportional bar (white on dark grey). */
    private static final class ProgressBarLike extends View {
        private final float f;private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        ProgressBarLike(Activity a,float fraction){super(a);f=Math.max(0.02f,Math.min(1f,fraction));}
        @Override protected void onDraw(android.graphics.Canvas c){
            float h=getHeight(),w=getWidth();
            p.setColor(ModernUi.PANEL2);c.drawRoundRect(0,0,w,h,h/2,h/2,p);
            p.setColor(ModernUi.TEXT);c.drawRoundRect(0,0,w*f,h,h/2,h/2,p);
        }
    }
}
