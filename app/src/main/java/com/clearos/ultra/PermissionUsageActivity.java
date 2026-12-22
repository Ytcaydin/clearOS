package com.clearos.ultra;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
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

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** "Who used the microphone / camera / location / clipboard, and when." Reads app-op history through Ultra Mod. */
public final class PermissionUsageActivity extends Activity {
    private static final String[] PERIODS={"Son 24 saat","7 gün"};
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private UltraAccess access;
    private String period="Son 24 saat",kind="Tümü";
    private boolean showSystem,loading,showAll;
    private List<PermissionUsage.Event> events=new ArrayList<>();
    private final Map<String,String> names=new HashMap<>();
    private final Map<String,Boolean> system=new HashMap<>();
    private final Map<String,Drawable> icons=new HashMap<>();
    private String error;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        access=new UltraAccess(this);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"İzin kullanım geçmişi","Mikrofonu, kamerayı, konumu ve panoyu hangi uygulama ne zaman kullandı"));
        scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    private ScrollView scroll;
    private long loadedAt;
    /** Reread only when stale, so coming back from an app's page keeps the list and scroll position. */
    @Override protected void onResume(){super.onResume();
        if(!loading&&(loadedAt==0||System.currentTimeMillis()-loadedAt>120_000))load();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void load(){
        content.removeAllViews();
        if(!access.approved()){
            add(ModernUi.section(this,"Ultra Mod gerekli","Bu geçmiş Android'in sistem kayıtlarından okunur; bunun için Shizuku bağlı olmalı."),2);
            Button ultra=ModernUi.button(this,"Ultra Mod kurulumu",true);
            ultra.setOnClickListener(v->startActivity(new Intent(this,DeviceToolsActivity.class).putExtra("section","ultra")));add(ultra,14);
            Button dash=ModernUi.button(this,"Android gizlilik paneli",false);
            dash.setOnClickListener(v->{
                try{startActivity(new Intent("android.intent.action.REVIEW_PERMISSION_USAGE"));}
                catch(Exception e){try{startActivity(new Intent(Settings.ACTION_PRIVACY_SETTINGS));}catch(Exception ignored){}}});
            add(dash,10);
            add(ModernUi.muted(this,"Android'in kendi gizlilik paneli son 24 saati gösterir; ClearOS 7 güne kadar ve uygulama bazında listeler.",11),10);
            return;
        }
        loading=true;add(ModernUi.muted(this,"Sistem kayıtları okunuyor…",13),8);
        long since=System.currentTimeMillis()-(period.equals("7 gün")?7:1)*AppInsights.DAY;
        io.execute(()->{
            UltraAccess.Shell r=access.dump("appops");
            List<PermissionUsage.Event> found=PermissionUsage.parse(r.text,since);
            PackageManager pm=getPackageManager();
            Map<String,String> n=new HashMap<>();Map<String,Boolean> sys=new HashMap<>();Map<String,Drawable> pics=new HashMap<>();
            for(PermissionUsage.Event e:found){
                if(n.containsKey(e.packageName))continue;
                try{ApplicationInfo ai=pm.getApplicationInfo(e.packageName,0);CharSequence l=pm.getApplicationLabel(ai);
                    n.put(e.packageName,l==null?e.packageName:l.toString());
                    sys.put(e.packageName,(ai.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0);
                    pics.put(e.packageName,pm.getApplicationIcon(ai));
                }catch(Exception ex){n.put(e.packageName,e.packageName);sys.put(e.packageName,true);}
            }
            String err=found.isEmpty()&&!r.ok?r.text:null;
            runOnUiThread(()->{loading=false;if(isDestroyed())return;loadedAt=System.currentTimeMillis();
                scroll.post(()->scroll.scrollTo(0,0));
                events=found;names.clear();names.putAll(n);system.clear();system.putAll(sys);icons.clear();icons.putAll(pics);
                error=err;render();});
        });
    }

    private void render(){
        content.removeAllViews();
        add(chips(PERIODS,period,p->{period=p;showAll=false;load();}),0);

        List<PermissionUsage.Event> visible=new ArrayList<>();
        Map<String,Integer> perKind=new LinkedHashMap<>();
        for(PermissionUsage.Event e:events){
            if(!showSystem&&Boolean.TRUE.equals(system.get(e.packageName)))continue;
            perKind.merge(e.label,1,Integer::sum);
            if(kind.equals("Tümü")||kind.equals(e.label))visible.add(e);
        }
        int nightCount=0;for(PermissionUsage.Event e:visible)if(PermissionUsage.night(e.time))nightCount++;
        add(ModernUi.label(this,"Erişim",10,ModernUi.MUTED),20);
        add(ModernUi.figure(this,String.valueOf(visible.size()),40,ModernUi.TEXT),4);
        add(ModernUi.muted(this,(kind.equals("Tümü")?"hassas erişim":kind+" erişimi")
                +(nightCount>0?" · "+nightCount+" tanesi gece 00:00–06:00 arası":""),13),4);
        if(error!=null)add(ModernUi.muted(this,"Okunamadı: "+error,11),8);

        List<String> kinds=new ArrayList<>();kinds.add("Tümü");kinds.addAll(perKind.keySet());
        if(!kinds.contains(kind))kind="Tümü";
        String[] labels=new String[kinds.size()];
        for(int i=0;i<kinds.size();i++){String k=kinds.get(i);labels[i]=k.equals("Tümü")?k:k+" "+perKind.get(k);}
        String activeLabel=kind.equals("Tümü")?"Tümü":kind+" "+perKind.get(kind);
        add(chips(labels,activeLabel,l->{kind=l.equals("Tümü")?"Tümü":l.substring(0,l.lastIndexOf(' '));showAll=false;render();}),16);

        android.widget.CheckBox sys=new android.widget.CheckBox(this);sys.setText("Sistem uygulamalarını da göster");
        sys.setTextColor(ModernUi.TEXT);sys.setTextSize(13);sys.setChecked(showSystem);
        sys.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEXT));
        sys.setOnClickListener(v->{showSystem=sys.isChecked();render();});add(sys,8);

        DateFormat day=DateFormat.getDateInstance(DateFormat.MEDIUM),time=DateFormat.getTimeInstance(DateFormat.SHORT);
        String lastDay=null;int limit=showAll?visible.size():Math.min(visible.size(),150);
        for(int i=0;i<limit;i++){
            PermissionUsage.Event e=visible.get(i);
            String d=dayLabel(e.time,day);
            if(!d.equals(lastDay)){add(ModernUi.label(this,d,10,ModernUi.MUTED),i==0?14:20);lastDay=d;}
            add(row(e,time.format(new Date(e.time))),8);
        }
        if(visible.size()>limit){Button more=ModernUi.button(this,"Tümünü göster ("+visible.size()+")",false);
            more.setOnClickListener(v->{showAll=true;render();});add(more,12);}
        if(visible.isEmpty())add(ModernUi.muted(this,"Bu dönemde kayıtlı erişim yok.",12),14);
        add(ModernUi.muted(this,"Android her uygulama ve izin için son erişimleri saklar; çok sık kullanılan izinlerde yalnızca "
                +"sonuncular görünebilir. Bir satıra dokununca o uygulamanın izinlerini kapatabilirsin.",11),18);
    }
    private static String dayLabel(long t,DateFormat df){
        Calendar now=Calendar.getInstance(),c=Calendar.getInstance();c.setTimeInMillis(t);
        if(now.get(Calendar.YEAR)==c.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==c.get(Calendar.DAY_OF_YEAR))return "Bugün";
        now.add(Calendar.DAY_OF_YEAR,-1);
        if(now.get(Calendar.YEAR)==c.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==c.get(Calendar.DAY_OF_YEAR))return "Dün";
        return df.format(new Date(t));
    }
    private View row(PermissionUsage.Event e,String clock){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,12),pad);
        TextView t=ModernUi.text(this,clock,13,PermissionUsage.night(e.time)?ModernUi.ACCENT_TEXT:ModernUi.TEXT,false);
        t.setTypeface(ModernUi.monoFont(this,false));
        row.addView(t,new LinearLayout.LayoutParams(ModernUi.dp(this,52),-2));
        ImageView icon=new ImageView(this);Drawable d=icons.get(e.packageName);if(d!=null)icon.setImageDrawable(d);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,30),ModernUi.dp(this,30)));
        TextView name=ModernUi.text(this,names.getOrDefault(e.packageName,e.packageName),14,ModernUi.TEXT,true);
        name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);np.leftMargin=ModernUi.dp(this,10);np.rightMargin=ModernUi.dp(this,8);
        row.addView(name,np);
        row.addView(ModernUi.badge(this,e.label,ModernUi.MUTED));
        row.setClickable(true);row.setFocusable(true);
        row.setContentDescription(clock+", "+names.get(e.packageName)+", "+e.label);
        row.setOnClickListener(v->startActivity(new Intent(this,AppSecurityActivity.class).putExtra("package",e.packageName)));
        return row;
    }
    private View chips(String[] labels,String active,java.util.function.Consumer<String> pick){
        android.widget.HorizontalScrollView hs=new android.widget.HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);
        LinearLayout r=ModernUi.row(this);hs.addView(r);
        for(String l:labels){
            TextView chip=ModernUi.badge(this,l,l.equals(active)?ModernUi.TEXT:ModernUi.MUTED);
            chip.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=ModernUi.dp(this,8);
            chip.setOnClickListener(v->{if(!loading)pick.accept(l);});r.addView(chip,cp);
        }
        return hs;
    }
}
