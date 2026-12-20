package com.clearos.ultra;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Share target "Konumu silip paylaş": makes a copy of each picture without GPS position, camera
 * serial numbers and similar personal metadata, then opens the share sheet with the copies.
 * The originals are not changed.
 */
public final class StripShareActivity extends Activity {
    private static final String[] TAGS={
        "GPSVersionID","GPSLatitude","GPSLatitudeRef","GPSLongitude","GPSLongitudeRef","GPSAltitude","GPSAltitudeRef",
        "GPSTimeStamp","GPSDateStamp","GPSProcessingMethod","GPSSpeed","GPSSpeedRef","GPSTrack","GPSTrackRef",
        "GPSImgDirection","GPSImgDirectionRef","GPSDestLatitude","GPSDestLatitudeRef","GPSDestLongitude","GPSDestLongitudeRef",
        "GPSDestBearing","GPSDestBearingRef","GPSDestDistance","GPSDestDistanceRef","GPSAreaInformation","GPSMapDatum",
        "GPSSatellites","GPSStatus","GPSMeasureMode","GPSDOP","GPSDifferential","GPSHPositioningError",
        "Make","Model","Software","Artist","Copyright","ImageUniqueID","CameraOwnerName","BodySerialNumber",
        "LensMake","LensModel","LensSerialNumber","UserComment","MakerNote","ImageDescription","Xmp"};
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView status;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=ModernUi.column(this);root.setBackgroundColor(ModernUi.BG);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets b=w.getInsets(WindowInsets.Type.systemBars());
            root.setPadding(ModernUi.dp(this,18)+b.left,ModernUi.dp(this,18)+b.top,ModernUi.dp(this,18)+b.right,b.bottom);return w;});
        root.addView(ModernUi.header(this,"Konumu sil","Fotoğrafın konum ve cihaz bilgileri silinmiş kopyası paylaşılır; orijinal değişmez"));
        status=ModernUi.muted(this,"Hazırlanıyor…",14);root.addView(status,ModernUi.space(this,-1,-2,24));
        setContentView(root);
        if(state==null)run(getIntent());
    }
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}

    @SuppressWarnings("deprecation")
    private void run(Intent in){
        List<Uri> sources=new ArrayList<>();
        if(Intent.ACTION_SEND.equals(in.getAction())){Uri u=in.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)sources.add(u);}
        else if(Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())){
            ArrayList<Uri> list=in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(list!=null)sources.addAll(list);}
        if(sources.isEmpty()){status.setText("Paylaşılacak fotoğraf bulunamadı.");return;}
        io.execute(()->{
            cleanOld();
            File dir=new File(ShareFileProvider.root(this),String.valueOf(System.currentTimeMillis()));dir.mkdirs();
            List<Uri> out=new ArrayList<>();List<String> fails=new ArrayList<>();int gps=0;
            for(int i=0;i<sources.size();i++){
                int n=i+1;runOnUiThread(()->status.setText(n+" / "+sources.size()+" temizleniyor…"));
                try{Clean r=clean(sources.get(i),dir,i);out.add(ShareFileProvider.uriFor(this,r.file));if(r.hadGps)gps++;}
                catch(Exception e){fails.add(e.getClass().getSimpleName());}
            }
            int located=gps;
            ActionLog.add(this,"Konumu silip paylaş",out.size()+" fotoğraf · "+located+" tanesinde konum vardı"
                    +(fails.isEmpty()?"":" · "+fails.size()+" başarısız"));
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(out.isEmpty()){status.setText("Fotoğraflar hazırlanamadı ("+String.join(", ",fails)+").");return;}
                Intent send=new Intent(out.size()==1?Intent.ACTION_SEND:Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if(out.size()==1)send.putExtra(Intent.EXTRA_STREAM,out.get(0));
                else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM,new ArrayList<>(out));
                ClipData clip=ClipData.newRawUri("",out.get(0));for(int k=1;k<out.size();k++)clip.addItem(new ClipData.Item(out.get(k)));
                send.setClipData(clip);
                String text=out.size()+" fotoğraf hazır"+(located>0?" · "+located+" tanesinden konum silindi":" · konum bilgisi yoktu")
                        +(fails.isEmpty()?"":" · "+fails.size()+" fotoğraf hazırlanamadı");
                android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_LONG).show();
                try{startActivity(Intent.createChooser(send,"Konumsuz paylaş"));}catch(Exception e){status.setText("Paylaşım açılamadı.");return;}
                finish();
            });
        });
    }

    private static final class Clean{File file;boolean hadGps;}
    private Clean clean(Uri src,File dir,int index) throws Exception {
        ContentResolver r=getContentResolver();
        String name="foto_"+(index+1)+".jpg";
        try(Cursor c=r.query(src,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))name=c.getString(0).replaceAll("[\\\\/:*?\"<>|]","_");
        }catch(Exception ignored){}
        String mime=r.getType(src);if(mime==null)mime="";
        String lower=name.toLowerCase(Locale.ROOT);
        boolean writable=mime.equals("image/jpeg")||mime.equals("image/png")||mime.equals("image/webp")
                ||lower.endsWith(".jpg")||lower.endsWith(".jpeg")||lower.endsWith(".png")||lower.endsWith(".webp");
        File raw=new File(dir,"_"+index+".tmp");
        try(InputStream in=r.openInputStream(src);OutputStream o=new FileOutputStream(raw)){
            if(in==null)throw new java.io.IOException("Okunamadı");
            byte[] b=new byte[1<<16];int n;long total=0;
            while((n=in.read(b))>0){total+=n;if(total>200L*1024*1024)throw new java.io.IOException("Çok büyük");o.write(b,0,n);}
        }
        Clean out=new Clean();
        try{out.hadGps=hasGps(raw);}catch(Exception ignored){}
        if(writable){
            if(!lower.matches(".*\\.(jpe?g|png|webp)$"))name=name+(mime.equals("image/png")?".png":mime.equals("image/webp")?".webp":".jpg");
            File f=unique(dir,name);
            if(!raw.renameTo(f))throw new java.io.IOException("Taşınamadı");
            try{
                ExifInterface e=new ExifInterface(f.getPath());
                for(String t:TAGS)e.setAttribute(t,null);
                e.saveAttributes();
                if(hasGps(f))throw new java.io.IOException("Konum silinemedi");
                out.file=f;
            }catch(Exception ex){out.file=reencode(f,dir,name);} // format not writable here: fall back
        } else out.file=reencode(raw,dir,name);
        return out;
    }
    /** HEIC and anything not editable: re-encode as JPEG, which carries no metadata at all. */
    private static File reencode(File source,File dir,String name) throws Exception {
        byte[] data=java.nio.file.Files.readAllBytes(source.toPath());source.delete();
        Bitmap b=Vault.decode(data,4096);if(b==null)throw new java.io.IOException("Resim açılamadı");
        int dot=name.lastIndexOf('.');File f=unique(dir,(dot>0?name.substring(0,dot):name)+".jpg");
        try(OutputStream o=new FileOutputStream(f)){b.compress(Bitmap.CompressFormat.JPEG,92,o);}finally{b.recycle();}
        return f;
    }
    private static boolean hasGps(File f) throws java.io.IOException {
        return new ExifInterface(f.getPath()).getLatLong(new float[2]);
    }
    private static File unique(File dir,String name){
        File f=new File(dir,name);int i=2;int dot=name.lastIndexOf('.');
        while(f.exists()){f=new File(dir,(dot>0?name.substring(0,dot):name)+" ("+i+")"+(dot>0?name.substring(dot):""));i++;}
        return f;
    }
    /** Copies are only needed while the receiving app reads them; keep the last hour. */
    private void cleanOld(){
        File[] dirs=ShareFileProvider.root(this).listFiles();if(dirs==null)return;
        long cut=System.currentTimeMillis()-3600_000L;
        for(File d:dirs)if(d.lastModified()<cut){File[] fs=d.listFiles();if(fs!=null)for(File f:fs)f.delete();d.delete();}
    }
}
