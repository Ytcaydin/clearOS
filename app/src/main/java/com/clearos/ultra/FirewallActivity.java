package com.clearos.ultra;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.VpnService;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pick apps whose internet is cut. Changes apply at once while blocking is on. */
public final class FirewallActivity extends Activity {
    private static final int REQ_VPN=6201;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content,list,head;
    private final List<Row> apps=new ArrayList<>();
    private final Map<String,Drawable> icons=new HashMap<>();
    private boolean showSystem;
    private String query="";

    private static final class Row {String pkg,name;boolean system;}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"İnternet engelleme","Seçtiğin uygulamalar internete çıkamaz · telefon içinde çalışan yerel VPN"));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
        load();
    }
    @Override protected void onResume(){super.onResume();if(!apps.isEmpty())render();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    @SuppressWarnings("deprecation")
    private void load(){
        content.removeAllViews();add(ModernUi.muted(this,"Uygulamalar yükleniyor…",13),8);
        io.execute(()->{
            PackageManager pm=getPackageManager();List<Row> out=new ArrayList<>();Map<String,Drawable> pics=new HashMap<>();
            for(PackageInfo pi:pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)){
                if(pi.packageName.equals(getPackageName())||pi.applicationInfo==null)continue;
                boolean internet=false;
                if(pi.requestedPermissions!=null)for(String p:pi.requestedPermissions)if(Manifest.permission.INTERNET.equals(p)){internet=true;break;}
                if(!internet)continue;
                Row r=new Row();r.pkg=pi.packageName;CharSequence l=pm.getApplicationLabel(pi.applicationInfo);
                r.name=l==null?r.pkg:l.toString();
                r.system=(pi.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
                out.add(r);
                try{pics.put(r.pkg,pm.getApplicationIcon(pi.applicationInfo));}catch(Exception ignored){}
            }
            out.sort((a,b)->a.name.compareToIgnoreCase(b.name));
            runOnUiThread(()->{if(isDestroyed())return;apps.clear();apps.addAll(out);icons.putAll(pics);render();});
        });
    }

    /** Whole screen. Toggling an app only refreshes the header and the list, so the search box keeps focus. */
    private void render(){
        content.removeAllViews();
        // Drop packages that are no longer installed.
        Set<String> blocked=Firewall.blocked(this);
        Set<String> present=new java.util.HashSet<>();for(Row r:apps)present.add(r.pkg);
        if(blocked.retainAll(present))Firewall.setBlocked(this,blocked);
        head=ModernUi.column(this);content.addView(head);
        renderHead();
        add(ModernUi.muted(this,"Telefon yeniden başladığında da çalışması için: Ayarlar › Ağ › VPN › ClearOS Ultra › "
                +"\"Her zaman açık VPN\". Başka bir VPN kullanıyorsan ikisi aynı anda çalışamaz.",11),10);
        add(ModernUi.actionCard(this,"◍","VPN ayarları","Her zaman açık VPN'i buradan aç",
                ()->{try{startActivity(new Intent(Settings.ACTION_VPN_SETTINGS));}catch(Exception ignored){}}),6);

        EditText search=new EditText(this);search.setHint("Uygulama ara");search.setText(query);search.setSingleLine(true);
        search.setTextColor(ModernUi.TEXT);search.setHintTextColor(ModernUi.FAINT);search.setTextSize(14);
        search.setBackground(ModernUi.outlined(this,ModernUi.PANEL,14));
        int p=ModernUi.dp(this,12);search.setPadding(p+2,p,p,p);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e){query=e.toString();fill();}
        });
        add(search,18);
        CheckBox sys=new CheckBox(this);sys.setText("Sistem uygulamalarını da göster");sys.setTextColor(ModernUi.TEXT);sys.setTextSize(13);
        sys.setChecked(showSystem);sys.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEXT));
        sys.setOnClickListener(v->{showSystem=sys.isChecked();fill();});
        add(sys,6);
        list=ModernUi.column(this);add(list,6);
        fill();
    }
    private void renderHead(){
        if(head==null)return;
        head.removeAllViews();
        Set<String> blocked=Firewall.blocked(this);
        boolean on=Firewall.enabled(this),running=FirewallService.isRunning();
        head.addView(ModernUi.label(this,on?(running||blocked.isEmpty()?"Açık":"Açık · VPN çalışmıyor"):"Kapalı",10,ModernUi.MUTED));
        head.addView(ModernUi.figure(this,String.valueOf(blocked.size()),40,on&&running&&!blocked.isEmpty()?ModernUi.ACCENT_TEXT:ModernUi.TEXT),
                ModernUi.space(this,-1,-2,4));
        head.addView(ModernUi.muted(this,blocked.size()+" uygulamanın interneti "+(on&&running?"kesik":on?"kesilecek":"engelleme açılınca kesilir"),13),
                ModernUi.space(this,-1,-2,4));
        LinearLayout buttons=ModernUi.row(this);
        if(on&&!running&&!blocked.isEmpty()){
            Button restart=ModernUi.button(this,"Yeniden başlat",true);restart.setOnClickListener(v->turnOn());
            buttons.addView(restart,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        }
        Button master=on?ModernUi.button(this,"Engellemeyi kapat",false):ModernUi.button(this,"Engellemeyi aç",true);
        master.setOnClickListener(v->{if(on){Firewall.setEnabled(this,false);Firewall.apply(this);renderHead();fill();}else turnOn();});
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);
        if(buttons.getChildCount()>0)mp.leftMargin=ModernUi.dp(this,8);
        buttons.addView(master,mp);
        head.addView(buttons,ModernUi.space(this,-1,-2,16));
        if(on&&!blocked.isEmpty()&&!running)head.addView(ModernUi.muted(this,"VPN çalışmıyor: başka bir VPN açılmış veya ClearOS "
                +"güncellenmiş olabilir. \"Yeniden başlat\"a dokun.",11),ModernUi.space(this,-1,-2,8));
    }
    private void fill(){
        if(list==null)return;
        list.removeAllViews();
        Set<String> blocked=Firewall.blocked(this);
        String q=query.trim().toLowerCase(new Locale("tr"));
        // Blocked apps first.
        List<Row> shown=new ArrayList<>();
        for(Row r:apps){
            if(r.system&&!showSystem&&!blocked.contains(r.pkg))continue;
            if(!q.isEmpty()&&!r.name.toLowerCase(new Locale("tr")).contains(q)&&!r.pkg.contains(q))continue;
            shown.add(r);
        }
        shown.sort((a,b)->{boolean x=blocked.contains(a.pkg),y=blocked.contains(b.pkg);
            return x!=y?(x?-1:1):a.name.compareToIgnoreCase(b.name);});
        for(Row r:shown)list.addView(row(r,blocked.contains(r.pkg)),ModernUi.space(this,-1,-2,8));
        if(shown.isEmpty())list.addView(ModernUi.muted(this,"Eşleşen uygulama yok.",12));
    }
    private View row(Row r,boolean isBlocked){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,10);row.setPadding(pad,pad,ModernUi.dp(this,4),pad);
        ImageView icon=new ImageView(this);Drawable d=icons.get(r.pkg);if(d!=null)icon.setImageDrawable(d);
        row.addView(icon,new LinearLayout.LayoutParams(ModernUi.dp(this,36),ModernUi.dp(this,36)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(text,tp);
        TextView name=ModernUi.text(this,r.name,14,ModernUi.TEXT,true);name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(name);
        text.addView(ModernUi.muted(this,isBlocked?"İnternet kesik":r.system?"Sistem uygulaması":"İnternete çıkabilir",11),ModernUi.space(this,-1,-2,3));
        CheckBox check=new CheckBox(this);check.setChecked(isBlocked);
        check.setButtonTintList(android.content.res.ColorStateList.valueOf(isBlocked?ModernUi.ACCENT:ModernUi.TEXT));
        check.setContentDescription(r.name+" internetini engelle");
        row.addView(check,new LinearLayout.LayoutParams(ModernUi.dp(this,44),ModernUi.dp(this,44)));
        check.setOnClickListener(v->{
            boolean block=check.isChecked();
            if(block&&r.system){
                new AlertDialog.Builder(this).setTitle("Sistem uygulaması").setMessage(r.name+" bir sistem uygulaması. "
                        +"İnternetini kesmek güncellemeleri, bildirimleri veya bazı telefon özelliklerini bozabilir.")
                        .setNegativeButton("Vazgeç",(d2,w)->check.setChecked(false))
                        .setOnCancelListener(d2->check.setChecked(false))
                        .setPositiveButton("Yine de engelle",(d2,w)->change(r,true)).show();
                return;
            }
            change(r,block);
        });
        row.setOnLongClickListener(v->{startActivity(new Intent(this,AppSecurityActivity.class).putExtra("package",r.pkg));return true;});
        return row;
    }
    private void change(Row r,boolean block){
        Firewall.setBlocked(this,r.pkg,block);
        ActionLog.add(this,"İnternet engelleme",r.name+(block?" engellendi":" serbest bırakıldı"));
        if(Firewall.enabled(this))Firewall.apply(this);
        renderHead();fill();
        if(Firewall.enabled(this))content.postDelayed(this::renderHead,700); // service state settles
    }
    private void turnOn(){
        if(Firewall.blocked(this).isEmpty()){message("Önce uygulama seç","Aşağıdaki listeden internetini kesmek istediğin uygulamaları işaretle.");return;}
        Intent prepare;try{prepare=VpnService.prepare(this);}catch(Exception e){prepare=null;}
        if(prepare!=null){
            Intent p=prepare;
            new AlertDialog.Builder(this).setTitle("VPN izni")
                    .setMessage("Android bir sonraki ekranda ClearOS için VPN izni isteyecek. Bu VPN telefonun içinde kalır; "
                            +"yalnızca seçtiğin uygulamaların trafiği ona girer ve atılır. Diğer uygulamalar etkilenmez.")
                    .setNegativeButton("Vazgeç",null)
                    .setPositiveButton("Devam",(d,w)->{try{startActivityForResult(p,REQ_VPN);}catch(Exception e){message("Açılamadı",e.toString());}})
                    .show();
            return;
        }
        Firewall.setEnabled(this,true);Firewall.apply(this);
        ActionLog.add(this,"İnternet engelleme","Açıldı · "+Firewall.blocked(this).size()+" uygulama");
        content.postDelayed(this::render,600);render();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=REQ_VPN)return;
        if(result==RESULT_OK){Firewall.setEnabled(this,true);Firewall.apply(this);
            ActionLog.add(this,"İnternet engelleme","Açıldı · "+Firewall.blocked(this).size()+" uygulama");
            content.postDelayed(this::render,600);}
        render();
    }
    private void message(String t,String m){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(t).setMessage(m).setPositiveButton("Tamam",null).show();
    }
}
