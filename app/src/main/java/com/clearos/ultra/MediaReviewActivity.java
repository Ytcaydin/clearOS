package com.clearos.ultra;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import android.widget.CheckBox;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Media review, original-preserving compression and message-media inventory. */
public final class MediaReviewActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AtomicBoolean stopped=new AtomicBoolean(false);
    private static final int CHOOSE_PHOTO=101,CHOOSE_VIDEO=102;
    private LinearLayout root,items;
    private String section;
    private boolean busy=false;
    private ImageInspector.Results photoResults;
    private final Set<String> photoSelected=new HashSet<>();
    private int photoPage=0;
    private int photoLimit=6000;
    private TextView selectedSummary;
    @Override public void onCreate(Bundle b){super.onCreate(b);section=getIntent().getStringExtra("section");
        if(section==null)section="photos";build();}
    @Override public void onDestroy(){stopped.set(true);io.shutdownNow();thumbs.shutdownNow();super.onDestroy();}
    private void build(){
        root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setPadding(ModernUi.dp(this,19),ModernUi.dp(this,18),ModernUi.dp(this,19),0);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets bars=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,19)+bars.left,ModernUi.dp(this,18)+bars.top,ModernUi.dp(this,19)+bars.right,bars.bottom);return w;});
        setContentView(root);
        String heading=section.equals("compress")?"Medya sıkıştırma":section.equals("messenger")?"Mesajlaşma medyası":"Fotoğraf dedektifi";
        root.addView(ModernUi.header(this,heading,"Dosyaların iznin olmadan silinmez. Sonuçlar yalnızca cihazında işlenir."));
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        items=ModernUi.column(this);items.setPadding(0,ModernUi.dp(this,18),0,ModernUi.dp(this,18));scroll.addView(items);
        if(section.equals("compress"))compression();
        else if(section.equals("messenger"))messenger();
        else photos();
    }
    private void add(android.view.View view,int top){items.addView(view,ModernUi.space(this,-1,-2,top));}
    private void info(String message){add(ModernUi.muted(this,message,12),8);}
    private void message(String title,String text){new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("Tamam",null).show();}
    private void compression(){
        add(ModernUi.section(this,"Orijinaller korunur","Sıkıştırma sonucunda daha küçük bir kopya varsa kaydedilir."),2);
        add(ModernUi.actionCard(this,"▣","Fotoğraf sıkıştır","JPEG kalite 82 · en fazla 2560 piksel",
                ()->pick("image/*",CHOOSE_PHOTO)),16);
        add(ModernUi.actionCard(this,"▸","Video sıkıştır","H.264 · mevcut çözünürlük 720p'den düşükse büyütülmez",
                ()->pick("video/*",CHOOSE_VIDEO)),10);
        info("Kalite / boyut kontrolü tamamlandıktan sonra kopya oluşur. Orijinal dosyayı otomatik silmeyiz. Video dönüştürme cihazın medya kodeklerine bağlıdır.");
    }
    private void pick(String mime,int code){Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType(mime);intent.addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(intent,code);}catch(Exception e){message("Seçici açılamadı",e.getMessage());}}
    @Override protected void onActivityResult(int code,int result,Intent data){super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri file=data.getData();
        new AlertDialog.Builder(this).setTitle("Sıkıştırma başlatılsın mı?")
                .setMessage("Orijinal dosya korunur. Yeni çıktı ayrı bir dosya olarak kaydedilir.")
                .setNegativeButton("İptal",null).setPositiveButton("Başlat",(d,w)->{
                    if(code==CHOOSE_PHOTO){
                        add(ModernUi.badge(this,"Fotoğraf işleniyor…",ModernUi.AMBER),12);
                        io.execute(()->{String text;
                            try{text=MediaCompressor.compressPhoto(this,file);}catch(Exception e){text=e.toString();}
                            String output=text;runOnUiThread(()->{ActionLog.add(this,"Fotoğraf sıkıştırma",output);message("Sonuç",output);});});
                    }else if(code==CHOOSE_VIDEO){
                        add(ModernUi.badge(this,"Video dönüştürülüyor…",ModernUi.AMBER),12);
                        MediaCompressor.compressVideo(this,file,new MediaCompressor.Listener(){
                            public void success(String result){ActionLog.add(MediaReviewActivity.this,"Video sıkıştırma",result);message("Video hazır",result);}
                            public void error(String error){ActionLog.add(MediaReviewActivity.this,"Video sıkıştırma hatası",error);message("Video dönüştürülemedi",error);}
                        });
                    }
                }).show();
    }
    private void photos(){
        add(ModernUi.section(this,"Görüntü analizi","Benzerlik veya bulanıklık tespiti kesin silme kararı değildir."),4);
        Button scan=ModernUi.button(this,"Hızlı tarama · 6.000 fotoğraf",true);
        add(scan,15);scan.setOnClickListener(v->{if(!busy)scanPhotos(6000);});
        Button extensive=ModernUi.button(this,"Ayrıntılı tarama · 20.000 fotoğraf",false);
        add(extensive,9);extensive.setOnClickListener(v->{if(!busy)new AlertDialog.Builder(this)
                .setTitle("Ayrıntılı fotoğraf taraması")
                .setMessage("20.000 fotoğrafa kadar analiz uzun sürebilir ve pil tüketebilir. Fotoğrafların hiçbiri otomatik silinmez.")
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton("Taramayı başlat",(d,w)->scanPhotos(20000)).show();});
        info("Benzer fotoğrafları tek başına silmiyoruz. En iyi görüntü önerisi kesin sonuç değildir; önce görüntüleri incele.");
    }
    private void scanPhotos(int requestedLimit){
        photoLimit=requestedLimit;
        if(!Environment.isExternalStorageManager()){message("İzin gerekli","Tüm dosyalara erişim iznini açmalısın.");return;}
        busy=true;stopped.set(false);items.removeAllViews();
        TextView running=ModernUi.text(this,"Fotoğraflar inceleniyor (0 / "+photoLimit+")…",16,ModernUi.TEAL,true);
        add(running,0);
        Button stopButton=ModernUi.button(this,"Taramayı durdur",false);add(stopButton,14);
        stopButton.setOnClickListener(v->{stopped.set(true);stopButton.setText("Durduruluyor…");stopButton.setEnabled(false);});
        android.content.SharedPreferences p=getSharedPreferences("excluded",0);
        ExcludedPaths exclusions=new ExcludedPaths(p.getBoolean("DCIM",false),p.getBoolean("Documents",false),p.getBoolean("Download",false));
        io.execute(()->{
            ImageInspector.Results report=ImageInspector.inspect(this,StorageRoots.available(this),new SafeScanner.Progress(){
                public boolean isCancelled(){return stopped.get()||Thread.currentThread().isInterrupted();}
                public boolean exclude(File file){return exclusions.excludes(file);}
                public void onUpdate(long count,String path){
                    runOnUiThread(()->{if(!isDestroyed()&&busy)running.setText(
                            count+" / "+photoLimit+" fotoğraf değerlendirildi…");});
                }
            },photoLimit);
            runOnUiThread(()->{
                if(isDestroyed())return;busy=false;items.removeAllViews();
                if(report.cancelled){add(ModernUi.text(this,"Tarama durduruldu. Yeniden başlatabilirsin.",15,ModernUi.AMBER,true),0);
                    Button repeat=ModernUi.button(this,"Yeniden tara",true);add(repeat,14);repeat.setOnClickListener(v->scanPhotos(photoLimit));return;}
                add(ModernUi.text(this,report.inspected+" fotoğraf analiz edildi",19,ModernUi.TEXT,true),0);
                info(report.similarGroups+" benzer grup · "+report.blurryCandidates+" olası bulanık · "+report.darkCandidates+" karanlık görüntü"
                        +(report.limited?" · "+photoLimit+" sınırına ulaşıldı":""));
                photoResults=report;photoSelected.clear();photoPage=0;
                drawPhotoResults();
            });
        });
    }
    private void drawPhotoResults(){
        items.removeAllViews();
        if(photoResults==null)return;
        add(ModernUi.text(this,photoResults.inspected+" fotoğraf kontrol edildi",19,ModernUi.TEXT,true),0);
        info(photoResults.similarGroups+" benzer grup · "+photoResults.blurryCandidates+" olası bulanık · "+photoResults.darkCandidates+" karanlık görüntü"+
                (photoResults.limited?" · "+photoLimit+" sınırı doldu":""));
        selectedSummary=ModernUi.text(this,photoSelected.size()+" fotoğraf seçili",13,ModernUi.AMBER,true);
        add(selectedSummary,17);
        LinearLayout pick=ModernUi.row(this);
        Button all=ModernUi.button(this,"Tümünü seç",false);
        pick.addView(all,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        Button clear=ModernUi.button(this,"Seçimi temizle",false);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);
        p.leftMargin=ModernUi.dp(this,8);pick.addView(clear,p);
        add(pick,10);
        LinearLayout actions=ModernUi.row(this);
        Button move=ModernUi.button(this,"Karantina",true);
        actions.addView(move,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        Button delete=ModernUi.dangerButton(this,"Kalıcı sil");
        LinearLayout.LayoutParams p2=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);
        p2.leftMargin=ModernUi.dp(this,8);actions.addView(delete,p2);
        add(actions,8);
        info("Her benzer grubun en net/en yüksek çözünürlüklü fotoğrafı listede yoktur; o hep korunur.");
        all.setOnClickListener(v->{selectAllPhotos();drawPhotoResults();});
        clear.setOnClickListener(v->{photoSelected.clear();drawPhotoResults();});
        move.setOnClickListener(v->moveSelectedPhotos(false));
        delete.setOnClickListener(v->moveSelectedPhotos(true));
        if(photoPage*50>=photoResults.candidates.size())photoPage=Math.max(0,(photoResults.candidates.size()-1)/50);
        int start=photoPage*50;
        int end=Math.min(start+50,photoResults.candidates.size());
        info(photoResults.candidates.isEmpty()?"İncelenmesi gereken aday bulunmadı.":
                (start+1)+"–"+end+" / "+photoResults.candidates.size()+" sonuç · Sayfa "+(photoPage+1));
        File lastKeep=null;
        for(int i=start;i<end;i++){
            SafeScanner.Candidate c=photoResults.candidates.get(i);
            if(c.duplicateKeep!=null&&!c.duplicateKeep.equals(lastKeep))renderKeep(c.duplicateKeep,i==start?14:22);
            lastKeep=c.duplicateKeep;
            renderPhoto(c);
        }
        if(photoResults.candidates.size()>50){
            LinearLayout pages=ModernUi.row(this);
            Button previous=ModernUi.button(this,"Önceki 50",false);
            Button next=ModernUi.button(this,"Sonraki 50",false);
            pages.addView(previous,new LinearLayout.LayoutParams(0,ModernUi.dp(this,45),1));
            LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(0,ModernUi.dp(this,45),1);
            gap.leftMargin=ModernUi.dp(this,8);pages.addView(next,gap);
            previous.setEnabled(photoPage>0);next.setEnabled(end<photoResults.candidates.size());
            previous.setOnClickListener(v->{photoPage--;drawPhotoResults();});
            next.setOnClickListener(v->{photoPage++;drawPhotoResults();});
            add(pages,12);
        }
    }
    /** Every listed photo; a group's kept photo is never listed, and never selected if it is listed elsewhere. */
    private void selectAllPhotos(){
        if(photoResults==null)return;
        for(SafeScanner.Candidate c:photoResults.candidates)photoSelected.add(c.key());
        for(SafeScanner.Candidate c:photoResults.candidates)
            if(c.duplicateKeep!=null)photoSelected.remove(c.duplicateKeep.getAbsolutePath());
    }
    private void moveSelectedPhotos(boolean permanent){
        if(photoResults==null||photoSelected.isEmpty()){
            message("Seçim gerekli","Önce inceleyip bir fotoğraf seç.");return;
        }
        for(SafeScanner.Candidate c:photoResults.candidates)
            if(c.duplicateKeep!=null&&photoSelected.contains(c.key())&&photoSelected.contains(c.duplicateKeep.getAbsolutePath())){
                message("Koruma","Bir grubun korunacak fotoğrafı da seçili. Her gruptan en az bir fotoğraf kalmalı.");return;
            }
        ArrayList<SafeScanner.Candidate> targets=new ArrayList<>();Set<String> seen=new HashSet<>();long bytes=0;
        for(SafeScanner.Candidate c:photoResults.candidates){
            if(photoSelected.contains(c.key())&&seen.add(c.key())){targets.add(c);bytes+=c.size;}
        }
        final long amount=bytes;
        if(permanent){
            new AlertDialog.Builder(this).setTitle("Fotoğrafları kalıcı sil")
                    .setMessage(targets.size()+" fotoğraf · "+ModernUi.bytes(amount)+"\n\nBenzerlik tahmini hatalı olabilir. "
                            +"Her grubun korunan fotoğrafı silinmez. Silinen fotoğraflar geri alınamaz.")
                    .setNegativeButton("Vazgeç",null).setPositiveButton("Sil",(d,w)->runPhotoBatch(targets,true)).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Fotoğrafları karantinaya taşı")
                .setMessage(targets.size()+" fotoğraf · "+ModernUi.bytes(amount)+".\n\nBenzerlik/bulanıklık tahmini hatalı olabilir. Önemli fotoğrafları kontrol ettiğinden emin ol. Karantina alan boşaltmaz.")
                .setNegativeButton("Vazgeç",null).setPositiveButton("Taşı",(d,w)->runPhotoBatch(targets,false)).show();
    }
    private void runPhotoBatch(List<SafeScanner.Candidate> targets,boolean permanent){
        TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,permanent?"Siliniyor":"Karantinaya taşınıyor",status);
        io.execute(()->{
            ModernUi.BatchOutcome o=ModernUi.moveOrDelete(this,targets,permanent,t->status[0].setText(t));
            ActionLog.add(this,permanent?"Fotoğraf silme":"Medya karantina",
                    permanent?o.deleted+" silindi · "+ModernUi.bytes(o.freed):o.moved.size()+" taşındı");
            runOnUiThread(()->{
                if(progress.isShowing())try{progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                photoSelected.removeAll(o.moved);photoResults.candidates.removeIf(c->o.moved.contains(c.key()));
                drawPhotoResults();
                message(permanent?"Silme tamamlandı":"Karantina sonucu",ModernUi.outcomeText(o,targets.size(),permanent));
            });
        });
    }
    private Bitmap thumb(File f,int max){
        try {BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(f.getAbsolutePath(),o);o.inJustDecodeBounds=false;
            o.inPreferredConfig=Bitmap.Config.RGB_565;
            o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>max)o.inSampleSize*=2;
            return BitmapFactory.decodeFile(f.getAbsolutePath(),o);
        }catch(Exception|OutOfMemoryError e){return null;}
    }
    /** Group header: the photo that stays. */
    private void renderKeep(File keep,int top){
        LinearLayout row=ModernUi.row(this);row.setPadding(ModernUi.dp(this,2),0,0,ModernUi.dp(this,2));
        ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);img.setImageBitmap(thumb(keep,120));
        img.setContentDescription("Korunacak fotoğraf: "+keep.getName()+". Açmak için dokun.");
        img.setOnClickListener(v->ModernUi.openFile(this,keep));
        row.addView(img,new LinearLayout.LayoutParams(ModernUi.dp(this,40),ModernUi.dp(this,40)));
        LinearLayout t=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(t,tp);
        LinearLayout tag=ModernUi.row(this);tag.addView(ModernUi.dot(this,ModernUi.TEXT,6));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=ModernUi.dp(this,6);
        tag.addView(ModernUi.label(this,"Korunacak",10,ModernUi.TEXT),lp);t.addView(tag);
        TextView n=ModernUi.muted(this,keep.getName(),12);n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);t.addView(n,ModernUi.space(this,-1,-2,4));
        add(row,top);
    }
    private void renderPhoto(SafeScanner.Candidate c){
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        row.setPadding(ModernUi.dp(this,9),ModernUi.dp(this,9),ModernUi.dp(this,9),ModernUi.dp(this,9));
        ImageView preview=new ImageView(this);preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        try {BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(c.file.getAbsolutePath(),o);o.inJustDecodeBounds=false;
            o.inPreferredConfig=Bitmap.Config.RGB_565;
            o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>180)o.inSampleSize*=2;
            Bitmap img=BitmapFactory.decodeFile(c.file.getAbsolutePath(),o);preview.setImageBitmap(img);
        }catch(Exception|OutOfMemoryError ignored) { }
        row.addView(preview,new LinearLayout.LayoutParams(ModernUi.dp(this,64),ModernUi.dp(this,64)));
        LinearLayout labels=ModernUi.column(this);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        p.leftMargin=ModernUi.dp(this,12);row.addView(labels,p);
        TextView name=ModernUi.text(this,c.file.getName(),13,ModernUi.TEXT,true);
        name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);labels.addView(name);
        labels.addView(ModernUi.muted(this,c.type.label+" · "+ModernUi.bytes(c.size),11),ModernUi.space(this,-1,-2,5));
        CheckBox check=new CheckBox(this);check.setChecked(photoSelected.contains(c.key()));
        check.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEAL));
        row.addView(check,new LinearLayout.LayoutParams(ModernUi.dp(this,43),ModernUi.dp(this,45)));
        check.setOnClickListener(v->{if(!photoSelected.add(c.key()))photoSelected.remove(c.key());
            selectedSummary.setText(photoSelected.size()+" fotoğraf seçili");});
        // Thumbnail opens the photo full screen; the rest of the row toggles selection.
        preview.setContentDescription(c.file.getName()+" fotoğrafını aç");
        preview.setOnClickListener(v->ModernUi.openFile(this,c.file));
        row.setOnClickListener(v->check.performClick());add(row,8);
    }
    // ---- Messenger media: browse by kind, age and app; preview; quarantine or delete ----
    private MessengerInspector.Result msg;
    private String msgKind=null,msgApp=null;
    private int msgAge=0,msgPage=0;
    private final Set<String> msgSelected=new HashSet<>();
    private TextView msgSelText;
    private final ExecutorService thumbs=Executors.newFixedThreadPool(3);
    private final android.util.LruCache<String,Bitmap> thumbCache=new android.util.LruCache<String,Bitmap>(16*1024*1024){
        @Override protected int sizeOf(String k,Bitmap b){return b.getByteCount();}
    };
    private static final int MSG_PAGE=40;
    private static final int[] AGES={0,30,180,365};
    private static final String[] AGE_LABELS={"Tüm tarihler","1 ay+","6 ay+","1 yıl+"};

    private void messenger(){
        items.removeAllViews();
        add(ModernUi.section(this,"Mesajlaşma analizi","WhatsApp / Telegram medya klasörleri"),4);
        info("Sohbetler ve mesaj veritabanları okunmaz. Yalnızca telefonda duran fotoğraf, video, ses ve belgeler listelenir.");
        Button scan=ModernUi.button(this,"Medya dosyalarını tara",true);add(scan,15);
        scan.setOnClickListener(v->{scan.setEnabled(false);scan.setText("Taranıyor…");
            io.execute(()->{
                MessengerInspector.Result report=MessengerInspector.scan();
                runOnUiThread(()->{if(isDestroyed())return;msg=report;msgSelected.clear();msgPage=0;drawMessenger();});
            });
        });
    }
    private List<MessengerInspector.Item> msgFiltered(){
        long now=System.currentTimeMillis();List<MessengerInspector.Item> out=new ArrayList<>();
        for(MessengerInspector.Item it:msg.items){
            if(msgKind!=null&&!msgKind.equals(it.kind))continue;
            if(msgApp!=null&&!msgApp.equals(it.app))continue;
            if(msgAge>0&&now-it.modified<msgAge*86_400_000L)continue;
            out.add(it);
        }
        return out;
    }
    private TextView chip(String text,boolean on,Runnable click){
        TextView c=ModernUi.badge(this,text,on?ModernUi.TEAL:ModernUi.MUTED);
        c.setPadding(ModernUi.dp(this,14),ModernUi.dp(this,10),ModernUi.dp(this,14),ModernUi.dp(this,10));
        c.setOnClickListener(v->click.run());return c;
    }
    private void chipRow(List<TextView> chips,int top){
        android.widget.HorizontalScrollView sc=new android.widget.HorizontalScrollView(this);sc.setHorizontalScrollBarEnabled(false);
        LinearLayout row=ModernUi.row(this);sc.addView(row);
        for(int i=0;i<chips.size();i++){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            if(i>0)lp.leftMargin=ModernUi.dp(this,8);row.addView(chips.get(i),lp);}
        add(sc,top);
    }
    private void drawMessenger(){
        items.removeAllViews();
        add(ModernUi.label(this,"Mesajlaşma medyası",10,ModernUi.MUTED),4);
        add(ModernUi.figure(this,ModernUi.bytes(msg.total),40,ModernUi.TEXT),4);
        List<String> appNames=new ArrayList<>(msg.apps);java.util.Collections.sort(appNames);
        info(msg.count+" dosya"+(appNames.isEmpty()?"":" · "+String.join(", ",appNames)));
        if(msg.count==0){info("WhatsApp veya Telegram medya klasörü bulunamadı.");return;}

        // Kind cards, two per row. Tap to filter, tap again to clear.
        LinearLayout line=null;int col=0;
        for(String k:MessengerInspector.KINDS){
            long[] v=msg.byKind.get(k);if(v==null||v[0]==0)continue;
            if(col%2==0){line=ModernUi.row(this);add(line,col==0?16:8);}
            LinearLayout card=ModernUi.card(this);
            boolean on=k.equals(msgKind);
            if(on){android.graphics.drawable.GradientDrawable bg=ModernUi.outlined(this,ModernUi.PANEL2,18);
                bg.setStroke(ModernUi.dp(this,1),ModernUi.TEXT);card.setBackground(bg);}
            card.addView(ModernUi.label(this,k,10,on?ModernUi.TEXT:ModernUi.MUTED));
            card.addView(ModernUi.text(this,ModernUi.bytes(v[1]),18,ModernUi.TEXT,true),ModernUi.space(this,-1,-2,6));
            card.addView(ModernUi.muted(this,v[0]+" dosya",11),ModernUi.space(this,-1,-2,2));
            card.setOnClickListener(x->{msgKind=on?null:k;msgPage=0;drawMessenger();});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(col%2==1)lp.leftMargin=ModernUi.dp(this,8);
            line.addView(card,lp);col++;
        }
        if(col%2==1&&line!=null)line.addView(new android.view.View(this),new LinearLayout.LayoutParams(0,1,1));

        List<TextView> ages=new ArrayList<>();
        for(int i=0;i<AGES.length;i++){int a=AGES[i];ages.add(chip(AGE_LABELS[i],msgAge==a,()->{msgAge=a;msgPage=0;drawMessenger();}));}
        chipRow(ages,16);
        if(appNames.size()>1){
            List<TextView> apps=new ArrayList<>();
            apps.add(chip("Tüm uygulamalar",msgApp==null,()->{msgApp=null;msgPage=0;drawMessenger();}));
            for(String a:appNames)apps.add(chip(a,a.equals(msgApp),()->{msgApp=a;msgPage=0;drawMessenger();}));
            chipRow(apps,8);
        }

        List<MessengerInspector.Item> shown=msgFiltered();
        long bytes=0;for(MessengerInspector.Item it:shown)bytes+=it.size;
        add(ModernUi.section(this,(msgKind==null?"Tüm medya":msgKind)+" · "+ModernUi.bytes(bytes),
                shown.size()+" dosya · büyükten küçüğe"),20);
        if(shown.isEmpty()){info("Bu filtreye uyan dosya yok.");return;}

        LinearLayout pick=ModernUi.row(this);
        Button all=ModernUi.button(this,"Tümünü seç",false),none=ModernUi.button(this,"Seçimi kaldır",false);
        pick.addView(all,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);np.leftMargin=ModernUi.dp(this,8);
        pick.addView(none,np);add(pick,10);
        all.setOnClickListener(v->{for(MessengerInspector.Item it:shown)msgSelected.add(it.file.getAbsolutePath());drawMessenger();});
        none.setOnClickListener(v->{msgSelected.clear();drawMessenger();});
        msgSelText=ModernUi.muted(this,"",12);add(msgSelText,10);updateMsgSelection();
        LinearLayout acts=ModernUi.row(this);
        Button move=ModernUi.button(this,"Karantina",true),del=ModernUi.dangerButton(this,"Kalıcı sil");
        acts.addView(move,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);dp.leftMargin=ModernUi.dp(this,8);
        acts.addView(del,dp);add(acts,8);
        move.setOnClickListener(v->confirmMessenger(false));del.setOnClickListener(v->confirmMessenger(true));

        int pages=(shown.size()+MSG_PAGE-1)/MSG_PAGE;if(msgPage>=pages)msgPage=pages-1;
        int start=msgPage*MSG_PAGE,end=Math.min(shown.size(),start+MSG_PAGE);
        for(int i=start;i<end;i++)add(msgRow(shown.get(i)),8);
        if(pages>1){
            LinearLayout nav=ModernUi.row(this);
            Button prev=ModernUi.button(this,"Önceki",false),next=ModernUi.button(this,"Sonraki",false);
            nav.addView(prev,new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1));
            LinearLayout.LayoutParams r=new LinearLayout.LayoutParams(0,ModernUi.dp(this,48),1);r.leftMargin=ModernUi.dp(this,8);
            nav.addView(next,r);add(nav,14);
            prev.setEnabled(msgPage>0);next.setEnabled(msgPage<pages-1);
            prev.setOnClickListener(v->{msgPage--;drawMessenger();});next.setOnClickListener(v->{msgPage++;drawMessenger();});
            info("Sayfa "+(msgPage+1)+" / "+pages);
        }
        info("Küçük resme dokun: aç. Satıra dokun: seç.");
    }
    private void updateMsgSelection(){
        if(msgSelText==null||msg==null)return;
        long b=0;int n=0;for(MessengerInspector.Item it:msg.items)if(msgSelected.contains(it.file.getAbsolutePath())){n++;b+=it.size;}
        msgSelText.setText(n==0?"Seçili dosya yok":n+" dosya seçili · "+ModernUi.bytes(b));
    }
    private android.view.View msgRow(MessengerInspector.Item it){
        String key=it.file.getAbsolutePath();
        LinearLayout row=ModernUi.row(this);row.setBackground(ModernUi.outlined(this,ModernUi.PANEL,16));
        int pad=ModernUi.dp(this,9);row.setPadding(pad,pad,ModernUi.dp(this,4),pad);
        android.view.View thumb;
        if(it.visual()){
            ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackground(ModernUi.shape(this,ModernUi.PANEL2,10));img.setClipToOutline(true);
            img.setTag(key);loadThumb(img,it);thumb=img;
        } else {
            String name=it.file.getName();int dot=name.lastIndexOf('.');
            String ext=dot>0&&name.length()-dot<=6?name.substring(dot+1).toUpperCase(java.util.Locale.ROOT):"DOSYA";
            TextView t=ModernUi.label(this,ext,10,ModernUi.MUTED);t.setGravity(android.view.Gravity.CENTER);
            t.setBackground(ModernUi.shape(this,ModernUi.PANEL2,10));thumb=t;
        }
        thumb.setContentDescription(it.file.getName()+" aç");
        thumb.setOnClickListener(v->ModernUi.openFile(this,it.file));
        row.addView(thumb,new LinearLayout.LayoutParams(ModernUi.dp(this,56),ModernUi.dp(this,56)));
        LinearLayout text=ModernUi.column(this);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);
        tp.leftMargin=ModernUi.dp(this,12);row.addView(text,tp);
        text.addView(ModernUi.text(this,ModernUi.bytes(it.size)+(it.video()&&!it.kind.equals(MessengerInspector.VIDEO)?" · video":""),14,ModernUi.TEXT,true));
        String date=new java.text.SimpleDateFormat("d MMM yyyy",java.util.Locale.forLanguageTag("tr")).format(new java.util.Date(it.modified));
        text.addView(ModernUi.muted(this,it.app+" · "+date+(it.sent?" · gönderilen":""),11),ModernUi.space(this,-1,-2,3));
        TextView name=ModernUi.muted(this,it.file.getName(),10);name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);text.addView(name,ModernUi.space(this,-1,-2,2));
        CheckBox check=new CheckBox(this);check.setChecked(msgSelected.contains(key));
        check.setButtonTintList(android.content.res.ColorStateList.valueOf(ModernUi.TEAL));
        row.addView(check,new LinearLayout.LayoutParams(ModernUi.dp(this,44),ModernUi.dp(this,44)));
        check.setOnClickListener(v->{if(!msgSelected.add(key))msgSelected.remove(key);updateMsgSelection();});
        row.setOnClickListener(v->check.performClick());
        return row;
    }
    /** Off the UI thread; ImageDecoder-based, so animated WebP stickers and videos work too. */
    private void loadThumb(ImageView img,MessengerInspector.Item it){
        String key=it.file.getAbsolutePath();
        Bitmap cached=thumbCache.get(key);if(cached!=null){img.setImageBitmap(cached);return;}
        thumbs.execute(()->{
            Bitmap b=null;android.util.Size size=new android.util.Size(168,168);
            try{b=it.video()?android.media.ThumbnailUtils.createVideoThumbnail(it.file,size,null)
                    :android.media.ThumbnailUtils.createImageThumbnail(it.file,size,null);}
            catch(Throwable ignored){}
            if(b==null)return;
            Bitmap done=b;thumbCache.put(key,done);
            runOnUiThread(()->{if(key.equals(img.getTag()))img.setImageBitmap(done);});
        });
    }
    private void confirmMessenger(boolean permanent){
        if(busy||msg==null)return;
        List<SafeScanner.Candidate> list=new ArrayList<>();long bytes=0;int sent=0;
        List<File> roots=StorageRoots.available(this);
        for(MessengerInspector.Item it:msg.items){
            if(!msgSelected.contains(it.file.getAbsolutePath()))continue;
            File root=null;
            try{String p=it.file.getCanonicalPath();for(File r:roots)if(p.startsWith(r.getCanonicalPath()+File.separator))root=r;}
            catch(Exception ignored){}
            if(root==null)continue;
            list.add(new SafeScanner.Candidate(it.file,root,it.size,it.modified,SafeScanner.Type.MESSENGER,false,
                    it.app+" · "+it.kind,null,null));
            bytes+=it.size;if(it.sent)sent++;
        }
        if(list.isEmpty()){message("Seçim gerekli","Önce dosya seç.");return;}
        String text=list.size()+" dosya · "+ModernUi.bytes(bytes)+"\n\n"
                +"Mesajların kendisi silinmez; sohbette bu medya \"bulunamadı\" olarak görünür."
                +(sent>0?"\n\n"+sent+" tanesi senin gönderdiğin dosyaların telefondaki kopyası.":"")
                +(permanent?"\n\nKalıcı silinen dosyalar geri alınamaz.":"\n\nKarantinadaki dosyalar geri yüklenebilir; yer açmak için sonra karantinadan silinmeleri gerekir.");
        List<SafeScanner.Candidate> targets=list;
        new AlertDialog.Builder(this).setTitle(permanent?"Kalıcı sil":"Karantinaya taşı").setMessage(text)
                .setNegativeButton("Vazgeç",null)
                .setPositiveButton(permanent?"Sil":"Taşı",(d,w)->runMessenger(targets,permanent)).show();
    }
    private void runMessenger(List<SafeScanner.Candidate> targets,boolean permanent){
        busy=true;TextView[] status=new TextView[1];
        AlertDialog progress=ModernUi.progressDialog(this,permanent?"Siliniyor":"Karantinaya taşınıyor",status);
        io.execute(()->{
            ModernUi.BatchOutcome o=ModernUi.moveOrDelete(this,targets,permanent,t->status[0].setText(t));
            ActionLog.add(this,permanent?"Mesajlaşma medyası silme":"Mesajlaşma medyası karantina",
                    permanent?o.deleted+" silindi · "+ModernUi.bytes(o.freed):o.moved.size()+" taşındı");
            runOnUiThread(()->{
                busy=false;
                try{if(progress.isShowing())progress.dismiss();}catch(RuntimeException ignored){}
                if(isDestroyed())return;
                // Drop moved files from the report and its totals.
                java.util.Iterator<MessengerInspector.Item> iter=msg.items.iterator();
                while(iter.hasNext()){MessengerInspector.Item it=iter.next();
                    if(!o.moved.contains(it.file.getAbsolutePath()))continue;
                    iter.remove();msg.count--;msg.total-=it.size;
                    long[] k=msg.byKind.get(it.kind);if(k!=null){k[0]--;k[1]-=it.size;}
                }
                msgSelected.removeAll(o.moved);
                drawMessenger();
                message(permanent?"Silme tamamlandı":"Karantina sonucu",ModernUi.outcomeText(o,targets.size(),permanent));
            });
        });
    }
}
