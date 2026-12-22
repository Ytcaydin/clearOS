package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.UserNotAuthenticatedException;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Fingerprint / screen-lock protected photo vault. Locks again whenever the screen is left. */
public final class VaultActivity extends Activity {
    private static final int REQ_PICK=6301,REQ_DELETE=6302,REQ_EXPORT=6303,REQ_IMPORT=6304;
    private char[] pendingPassword;
    private static final int AUTH=BiometricManager.Authenticators.BIOMETRIC_STRONG|BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private boolean unlocked,stayUnlocked,busy;
    private List<Vault.Item> items=new ArrayList<>();
    private static final int PAGE=60;
    private int page;
    /** Decoded thumbnails, capped at ~24 MB; emptied whenever the vault locks. */
    private final android.util.LruCache<String,Bitmap> thumbs=new android.util.LruCache<String,Bitmap>(24*1024*1024){
        @Override protected int sizeOf(String k,Bitmap b){return b.getByteCount();}
    };
    private Bitmap thumb(Vault.Item it){
        Bitmap b=thumbs.get(it.id);
        if(b==null&&it.thumbJpeg!=null){android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig=Bitmap.Config.RGB_565;
            b=android.graphics.BitmapFactory.decodeByteArray(it.thumbJpeg,0,it.thumbJpeg.length,o);
            if(b!=null)thumbs.put(it.id,b);}
        return b;
    }
    private final List<Uri> toDelete=new ArrayList<>();

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); // no screenshots, blank in recents
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Fotoğraf kasası","Şifreli · parmak izi veya ekran kilidiyle açılır · galeride görünmez"));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        content=ModernUi.column(this);content.setPadding(0,ModernUi.dp(this,14),0,ModernUi.dp(this,25));scroll.addView(content);
        setContentView(root);
    }
    @Override protected void onResume(){super.onResume();
        if(!unlocked){lockedView();if(!busy)authenticate(this::load);}}
    @Override protected void onStop(){super.onStop();
        if(!stayUnlocked&&!isChangingConfigurations()){unlocked=false;items=new ArrayList<>();thumbs.evictAll();page=0;content.removeAllViews();}}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void add(View v,int top){content.addView(v,ModernUi.space(this,-1,-2,top));}

    private void lockedView(){
        content.removeAllViews();
        add(ModernUi.section(this,"Kasa kilitli",Vault.count(this)+" fotoğraf"),4);
        Button open=ModernUi.button(this,"Kilidi aç",true);open.setOnClickListener(v->authenticate(this::load));add(open,16);
        add(ModernUi.muted(this,"Önemli: kasa yalnızca bu telefonda ve ClearOS'un içinde durur. ClearOS'u kaldırırsan veya "
                +"telefonun ekran kilidini (PIN/desen/parola) tamamen kapatırsan kasadaki fotoğraflar kalıcı olarak açılamaz hale gelir. "
                +"Bunu yapmadan önce kasayı açıp \"Yedekle\" ile parolalı bir yedek al ya da \"Tümünü geri yükle\" ile galeriye çıkar.",11),18);
    }

    private void authenticate(Runnable after){authenticate(after,null);}
    private void authenticate(Runnable after,Runnable cancelled){
        BiometricManager bm=getSystemService(BiometricManager.class);
        if(bm==null||bm.canAuthenticate(AUTH)!=BiometricManager.BIOMETRIC_SUCCESS){
            message("Ekran kilidi gerekli","Kasa için telefonda PIN, desen veya parola ile ekran kilidi açık olmalı.");
            if(cancelled!=null)cancelled.run();return;}
        busy=true;
        new BiometricPrompt.Builder(this).setTitle("Fotoğraf kasası").setSubtitle("Kilidi açmak için doğrula")
                .setAllowedAuthenticators(AUTH).build()
                .authenticate(new CancellationSignal(),getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r){
                        busy=false;unlocked=true;after.run();}
                    @Override public void onAuthenticationError(int code,CharSequence msg){busy=false;if(cancelled!=null)cancelled.run();}
                });
    }

    /** Runs a vault operation; if the 5-minute key window expired, asks again and retries once. */
    private interface Job{void run() throws Exception;}
    /** True when the job that just reported to onDone failed or was cancelled. */
    private boolean lastFailed;
    private void guarded(Job job,Runnable onDone){
        io.execute(()->{
            Exception err=null;
            try{job.run();}catch(Exception e){err=e;}
            Exception e=err;
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(e==null){lastFailed=false;onDone.run();return;}
                Throwable root=e;while(root.getCause()!=null&&root.getCause()!=root)root=root.getCause();
                if(e instanceof UserNotAuthenticatedException||root instanceof UserNotAuthenticatedException){
                    authenticate(()->guarded(job,onDone),()->{lastFailed=true;onDone.run();});return;}
                if(e instanceof KeyPermanentlyInvalidatedException||root instanceof KeyPermanentlyInvalidatedException){
                    message("Kasa açılamıyor","Telefonun ekran kilidi kaldırıldığı için kasa anahtarı geçersiz oldu. "
                            +"Bu durumda fotoğraflar kurtarılamaz. Yedek dosyan varsa onunla geri yükleyebilirsin.");
                    lastFailed=true;onDone.run();return;}
                if(e instanceof java.io.IOException&&e.getMessage()!=null)message("İşlem yapılamadı",e.getMessage());
                else message("İşlem yapılamadı",e.getClass().getSimpleName()+(e.getMessage()==null?"":": "+e.getMessage()));
                lastFailed=true;onDone.run();
            });
        });
    }

    private void load(){
        content.removeAllViews();add(ModernUi.muted(this,"Kasa açılıyor…",13),8);
        @SuppressWarnings("unchecked") List<Vault.Item>[] box=new List[1];
        guarded(()->{Vault.prepare();box[0]=Vault.list(this);},()->{
            if(!unlocked){lockedView();return;} // locked again while loading
            if(box[0]!=null)items=box[0];render();});
    }

    private void render(){
        if(!unlocked)return;
        content.removeAllViews();
        long total=0;for(Vault.Item i:items)total+=i.size;
        add(ModernUi.label(this,"Kasada",10,ModernUi.MUTED),0);
        add(ModernUi.figure(this,String.valueOf(items.size()),40,ModernUi.TEXT),4);
        add(ModernUi.muted(this,"fotoğraf · "+ModernUi.bytes(total),13),4);
        LinearLayout acts=ModernUi.row(this);
        Button addB=ModernUi.button(this,"Fotoğraf ekle",true),lock=ModernUi.button(this,"Kilitle",false);
        acts.addView(addB,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);lp.leftMargin=ModernUi.dp(this,8);
        acts.addView(lock,lp);add(acts,16);
        addB.setOnClickListener(v->pick());
        lock.setOnClickListener(v->{unlocked=false;items=new ArrayList<>();thumbs.evictAll();page=0;lockedView();});

        int cols=3,gap=ModernUi.dp(this,6);
        int width=getResources().getDisplayMetrics().widthPixels-ModernUi.dp(this,36);
        int cell=(width-gap*(cols-1))/cols;
        LinearLayout row=null;
        int pages=Math.max(1,(items.size()+PAGE-1)/PAGE);if(page>=pages)page=pages-1;
        int from=page*PAGE,to=Math.min(items.size(),from+PAGE);
        if(Vault.damaged>0)add(ModernUi.muted(this,Vault.damaged+" fotoğrafın bilgi dosyası okunamadı; fotoğrafın kendisi "
                +"\"kurtarilan_…\" adıyla listede. Geri yükleyebilirsin.",11),12);
        for(int i=from;i<to;i++){
            if((i-from)%cols==0){row=ModernUi.row(this);add(row,i==from?18:6);}
            Vault.Item it=items.get(i);
            ImageView iv=new ImageView(this);iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap tb=thumb(it);if(tb!=null)iv.setImageBitmap(tb);
            iv.setBackground(ModernUi.shape(this,ModernUi.PANEL2,6));iv.setClipToOutline(true);
            iv.setContentDescription(it.name);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(cell,cell);if((i-from)%cols!=0)p.leftMargin=gap;
            row.addView(iv,p);
            iv.setOnClickListener(v->view(it));
        }
        LinearLayout backup=ModernUi.row(this);
        Button exp=ModernUi.button(this,"Yedekle",false),imp=ModernUi.button(this,"Yedekten yükle",false);
        backup.addView(exp,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);bp.leftMargin=ModernUi.dp(this,8);
        backup.addView(imp,bp);add(backup,8);
        exp.setOnClickListener(v->startExport());imp.setOnClickListener(v->startImport());
        if(pages>1){
            LinearLayout nav=ModernUi.row(this);
            Button prev=ModernUi.button(this,"Önceki",false),next=ModernUi.button(this,"Sonraki",false);
            prev.setEnabled(page>0);next.setEnabled(page<pages-1);
            nav.addView(prev,new LinearLayout.LayoutParams(0,ModernUi.dp(this,44),1));
            TextView label=ModernUi.muted(this,(page+1)+" / "+pages,12);label.setGravity(android.view.Gravity.CENTER);
            nav.addView(label,new LinearLayout.LayoutParams(ModernUi.dp(this,72),-2));
            nav.addView(next,new LinearLayout.LayoutParams(0,ModernUi.dp(this,44),1));
            prev.setOnClickListener(v->{page--;thumbs.evictAll();render();});
            next.setOnClickListener(v->{page++;thumbs.evictAll();render();});
            add(nav,12);
        }
        if(items.isEmpty())add(ModernUi.muted(this,"Kasa boş. \"Fotoğraf ekle\" ile seçtiğin fotoğraflar şifrelenip buraya taşınır; "
                +"istersen galerideki orijinalleri sileriz.",12),18);
        else{
            Button all=ModernUi.button(this,"Tümünü geri yükle",false);all.setOnClickListener(v->restoreAll());add(all,20);
        }
        add(ModernUi.muted(this,"Kasa telefonun içindeki ClearOS klasöründe şifreli durur; ekran görüntüsü alınamaz. "
                +"Yedek dosyası senin belirlediğin parolayla şifrelenir; ClearOS silinse ya da telefon değişse bile o parolayla geri yüklenir. "
                +"Parolayı unutursan yedek açılamaz.",11),14);
    }

    private void pick(){
        stayUnlocked=true;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(i,REQ_PICK);}catch(Exception e){stayUnlocked=false;message("Açılamadı",e.toString());}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        stayUnlocked=false;
        if(request==REQ_EXPORT){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&pendingPassword!=null)runExport(data.getData());
            else wipePassword();
            return;
        }
        if(request==REQ_IMPORT){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){Uri u=data.getData();askPassword(false,pw->runImport(u,pw));}
            return;
        }
        if(request==REQ_DELETE){
            if(result==RESULT_OK)ActionLog.add(this,"Fotoğraf kasası",toDelete.size()+" orijinal galeriden silindi");
            toDelete.clear();return;
        }
        if(request!=REQ_PICK||result!=RESULT_OK||data==null)return;
        List<Uri> uris=new ArrayList<>();
        ClipData clip=data.getClipData();
        if(clip!=null)for(int k=0;k<clip.getItemCount();k++)uris.add(clip.getItemAt(k).getUri());
        else if(data.getData()!=null)uris.add(data.getData());
        if(!uris.isEmpty())importAll(uris);
    }

    private void importAll(List<Uri> uris){
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Kasaya ekleniyor",status);
        List<Uri> added=new ArrayList<>();List<String> fails=new ArrayList<>();
        guarded(()->{
            Vault.prepare();
            for(int k=0;k<uris.size();k++){
                if(added.size()+fails.size()>k)continue; // retry after re-auth: skip finished ones
                Uri u=uris.get(k);int n=k+1;
                runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+uris.size());});
                try{Vault.add(this,u);added.add(u);}
                catch(UserNotAuthenticatedException e){throw e;}
                catch(Exception e){fails.add(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());}
            }
        },()->{
            try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
            ActionLog.add(this,"Fotoğraf kasası",added.size()+" fotoğraf eklendi"+(fails.isEmpty()?"":" · "+fails.size()+" başarısız"));
            load();
            if(added.isEmpty()){if(!fails.isEmpty())message("Eklenemedi",String.join("\n",fails));return;}
            new AlertDialog.Builder(this).setTitle(added.size()+" fotoğraf kasada")
                    .setMessage("Şifreli kopyalar doğrulandı."+(fails.isEmpty()?"":"\n"+fails.size()+" dosya eklenemedi.")
                            +"\n\nOrijinaller galeriden silinsin mi? Silinmezse fotoğraflar hem galeride hem kasada durur.")
                    .setNegativeButton("Galeride kalsın",null)
                    .setPositiveButton("Orijinalleri sil",(d,w)->deleteOriginals(added)).show();
        });
    }

    private void deleteOriginals(List<Uri> docs){
        io.execute(()->{
            List<Uri> needAsk=new ArrayList<>();int deleted=0,unknown=0;
            for(Uri d:docs){
                Uri media=null;try{media=MediaStore.getMediaUri(this,d);}catch(Exception ignored){}
                if(media==null){unknown++;continue;} // not a gallery photo (cloud drive, other app): never delete it from here
                try{if(getContentResolver().delete(media,null,null)>0)deleted++;else needAsk.add(media);}
                catch(SecurityException e){needAsk.add(media);}
                catch(Exception e){unknown++;}
            }
            int done=deleted,left=unknown;
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(done>0)ActionLog.add(this,"Fotoğraf kasası",done+" orijinal galeriden silindi");
                if(!needAsk.isEmpty()){
                    toDelete.clear();toDelete.addAll(needAsk);
                    try{PendingIntent pi=MediaStore.createDeleteRequest(getContentResolver(),needAsk);
                        stayUnlocked=true;
                        startIntentSenderForResult(pi.getIntentSender(),REQ_DELETE,null,0,0,0);}
                    catch(Exception e){stayUnlocked=false;message("Silinemedi","Orijinaller galeride kaldı: "+e.getClass().getSimpleName());}
                }
                if(left>0)message("Bazı orijinaller yerinde bırakıldı",left+" dosya galeride değil (ör. bulut sürücü veya başka bir uygulama) "
                        +"ya da silinemedi. Güvenlik için bunlara dokunulmadı; istersen elle sil.");
            });
        });
    }

    private void view(Vault.Item it){
        Bitmap[] full=new Bitmap[1];
        guarded(()->{byte[] d=Vault.data(this,it.id);
                int max=Math.max(getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);
                full[0]=Vault.decode(d,Math.min(max,2560));},
            ()->{
                if(full[0]==null)return;
                Dialog dlg=new Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                LinearLayout box=ModernUi.column(this);box.setBackgroundColor(ModernUi.BG);
                int pad=ModernUi.dp(this,16);box.setPadding(pad,pad*2,pad,pad*2);
                ImageView iv=new ImageView(this);iv.setImageBitmap(full[0]);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                box.addView(iv,new LinearLayout.LayoutParams(-1,0,1));
                DateFormat df=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT);
                box.addView(ModernUi.muted(this,it.name+" · "+ModernUi.bytes(it.size)
                        +(it.taken>0?" · "+df.format(new Date(it.taken)):""),12),ModernUi.space(this,-1,-2,10));
                LinearLayout acts=ModernUi.row(this);
                Button back=ModernUi.button(this,"Geri yükle",false),del=ModernUi.dangerButton(this,"Sil"),close=ModernUi.button(this,"Kapat",true);
                acts.addView(back,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
                LinearLayout.LayoutParams p1=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);p1.leftMargin=ModernUi.dp(this,8);
                acts.addView(del,p1);
                LinearLayout.LayoutParams p2=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);p2.leftMargin=ModernUi.dp(this,8);
                acts.addView(close,p2);
                box.addView(acts,ModernUi.space(this,-1,-2,12));
                dlg.setContentView(box);
                dlg.setOnDismissListener(x->{iv.setImageDrawable(null);full[0].recycle();});
                close.setOnClickListener(v->dlg.dismiss());
                back.setOnClickListener(v->{dlg.dismiss();restore(java.util.Collections.singletonList(it));});
                del.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Kalıcı sil")
                        .setMessage(it.name+" kasadan silinecek. Galeride kopyası yoksa geri getirilemez.")
                        .setNegativeButton("Vazgeç",null).setPositiveButton("Sil",(d,w)->{dlg.dismiss();
                            Vault.delete(this,it.id);ActionLog.add(this,"Fotoğraf kasası","1 fotoğraf kalıcı silindi");load();}).show());
                dlg.show();
            });
    }
    private void restoreAll(){
        new AlertDialog.Builder(this).setTitle("Tümünü geri yükle")
                .setMessage(items.size()+" fotoğraf galeride \"Pictures/ClearOS Kasa\" klasörüne çıkarılacak ve kasadan kaldırılacak.")
                .setNegativeButton("Vazgeç",null).setPositiveButton("Geri yükle",(d,w)->restore(new ArrayList<>(items))).show();
    }
    private void restore(List<Vault.Item> list){
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Geri yükleniyor",status);
        int[] done={0};List<String> fails=new ArrayList<>();
        guarded(()->{
            for(int k=done[0]+fails.size();k<list.size();k++){
                Vault.Item it=list.get(k);int n=k+1;
                runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+list.size());});
                try{Vault.restore(this,it);done[0]++;}
                catch(UserNotAuthenticatedException e){throw e;}
                catch(Exception e){fails.add(it.name+": "+e.getClass().getSimpleName());}
            }
        },()->{
            try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
            ActionLog.add(this,"Fotoğraf kasası",done[0]+" fotoğraf geri yüklendi"+(fails.isEmpty()?"":" · "+fails.size()+" başarısız"));
            message("Geri yüklendi",done[0]+" fotoğraf Pictures/ClearOS Kasa klasörüne çıkarıldı."
                    +(fails.isEmpty()?"":"\n\nYapılamayanlar:\n"+String.join("\n",fails)));
            load();
        });
    }
    // ---- Backup
    private void wipePassword(){if(pendingPassword!=null){java.util.Arrays.fill(pendingPassword,'\0');pendingPassword=null;}}
    private void askPassword(boolean create,java.util.function.Consumer<char[]> done){
        LinearLayout box=ModernUi.column(this);int p=ModernUi.dp(this,22);box.setPadding(p,ModernUi.dp(this,8),p,0);
        android.widget.EditText a=passwordField(create?"Yeni yedek parolası (en az 8 karakter)":"Yedek parolası");
        box.addView(a);
        android.widget.EditText b=create?passwordField("Parolayı tekrar yaz"):null;
        if(b!=null)box.addView(b,ModernUi.space(this,-1,-2,10));
        if(create)box.addView(ModernUi.muted(this,"Bu parola hiçbir yerde saklanmaz. Unutursan yedek açılamaz.",11),ModernUi.space(this,-1,-2,10));
        AlertDialog d=new AlertDialog.Builder(this).setTitle(create?"Yedek parolası":"Yedeği aç").setView(box)
                .setNegativeButton("Vazgeç",null).setPositiveButton("Devam",null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            char[] pw=new char[a.length()];a.getText().getChars(0,a.length(),pw,0);
            if(create){
                if(pw.length<8){a.setError("En az 8 karakter");return;}
                String other=b.getText().toString();
                if(!other.equals(new String(pw))){b.setError("Parolalar aynı değil");return;}
            } else if(pw.length==0)return;
            a.setText("");if(b!=null)b.setText("");
            d.dismiss();done.accept(pw);
        });
    }
    private android.widget.EditText passwordField(String hint){
        android.widget.EditText e=new android.widget.EditText(this);e.setHint(hint);e.setSingleLine(true);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setTextColor(ModernUi.TEXT);e.setHintTextColor(ModernUi.FAINT);return e;
    }
    private void startExport(){
        if(items.isEmpty()){message("Kasa boş","Yedeklenecek fotoğraf yok.");return;}
        askPassword(true,pw->{
            wipePassword();pendingPassword=pw;stayUnlocked=true;
            String day=new java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.ROOT).format(new Date());
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"ClearOS-kasa-"+day+".cvb");
            try{startActivityForResult(i,REQ_EXPORT);}catch(Exception e){stayUnlocked=false;wipePassword();message("Açılamadı",e.toString());}
        });
    }
    private void runExport(Uri target){
        char[] pw=pendingPassword;
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Yedekleniyor",status);
        int[] count={0};
        guarded(()->{
            List<Vault.Item> list=Vault.list(this);count[0]=list.size();
            try(java.io.OutputStream o=getContentResolver().openOutputStream(target,"wt")){
                if(o==null)throw new java.io.IOException("Dosya yazılamadı");
                VaultBackup.write(new java.io.BufferedOutputStream(o,1<<16),pw,list.size(),i->{
                    Vault.Item it=list.get(i);int n=i+1;
                    runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+list.size());});
                    return new VaultBackup.Record(it.name,it.mime,it.taken,it.added,Vault.data(this,it.id));
                });
            }
        },()->{
            try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
            wipePassword();
            if(lastFailed){try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),target);}catch(Exception ignored){}return;}
            ActionLog.add(this,"Fotoğraf kasası",count[0]+" fotoğraf yedeklendi");
            message("Yedek hazır",count[0]+" fotoğraf şifreli olarak kaydedildi. Dosyayı bilgisayarına veya buluta kopyalayabilirsin; "
                    +"parolası olmadan açılamaz.");
        });
    }
    private void startImport(){
        stayUnlocked=true;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{startActivityForResult(i,REQ_IMPORT);}catch(Exception e){stayUnlocked=false;message("Açılamadı",e.toString());}
    }
    private void runImport(Uri source,char[] pw){
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,"Yedekten yükleniyor",status);
        int[] added={0},skipped={0};
        guarded(()->{
            added[0]=0;skipped[0]=0;
            java.util.Set<String> have=new java.util.HashSet<>();
            for(Vault.Item it:Vault.list(this))have.add(it.name+"|"+it.size+"|"+it.taken);
            try(java.io.InputStream in=getContentResolver().openInputStream(source)){
                if(in==null)throw new java.io.IOException("Dosya okunamadı");
                VaultBackup.read(new java.io.BufferedInputStream(in,1<<16),pw,(r,i,count)->{
                    int n=i+1;runOnUiThread(()->{if(status[0]!=null)status[0].setText(n+" / "+count);});
                    if(have.contains(r.name+"|"+r.data.length+"|"+r.taken)){skipped[0]++;return;}
                    Vault.addBytes(this,r.name,r.mime,r.taken,r.added,r.data);added[0]++;
                    have.add(r.name+"|"+r.data.length+"|"+r.taken);
                });
            }
        },()->{
            try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
            java.util.Arrays.fill(pw,'\0');
            if(lastFailed&&added[0]==0){load();return;}
            if(added[0]>0||skipped[0]>0){
                ActionLog.add(this,"Fotoğraf kasası",added[0]+" fotoğraf yedekten yüklendi"+(skipped[0]>0?" · "+skipped[0]+" zaten vardı":""));
                message("Yedekten yüklendi",added[0]+" fotoğraf kasaya eklendi"+(skipped[0]>0?", "+skipped[0]+" tanesi zaten vardı.":"."));
            }
            load();
        });
    }

    private void message(String t,String m){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(t).setMessage(m).setPositiveButton("Tamam",null).show();
    }
}
