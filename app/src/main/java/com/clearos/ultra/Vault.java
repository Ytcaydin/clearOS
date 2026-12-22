package com.clearos.ultra;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypted photo vault in app-private storage. AES-256-GCM with a hardware-backed Android Keystore
 * key that only works for 5 minutes after fingerprint / screen-lock verification. Files never touch
 * shared storage while in the vault. Uninstalling ClearOS or removing the phone's screen lock makes
 * the vault unreadable, which the screen states clearly.
 */
public final class Vault {
    private Vault() {}
    private static final String ALIAS="clearos_photo_vault_v1";
    private static final byte[] MAGIC={'C','V','0','1'};
    public static final int AUTH_SECONDS=300;
    public static final long MAX_BYTES=80L*1024*1024;

    public static final class Item {
        public String id,name,mime;public long taken,size,added;public Bitmap thumb;
        /** Small JPEG; decoded only for the items on screen. */
        public byte[] thumbJpeg;
    }

    public static File dir(Context c){File d=new File(c.getFilesDir(),"vault");if(!d.isDirectory())d.mkdirs();return d;}
    public static int count(Context c){String[] n=dir(c).list((d,f)->f.endsWith(".thumb"));return n==null?0:n.length;}

    private static SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(AUTH_SECONDS,KeyProperties.AUTH_BIOMETRIC_STRONG|KeyProperties.AUTH_DEVICE_CREDENTIAL)
                // Adding a new fingerprint must not destroy the vault.
                .setInvalidatedByBiometricEnrollment(false)
                .build());
        return g.generateKey();
    }
    /** Creates the key if needed. Throws if the phone has no secure screen lock. */
    public static void prepare() throws Exception {key();}

    private static byte[] encrypt(byte[] plain) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
        byte[] iv=c.getIV(),body=c.doFinal(plain);
        ByteArrayOutputStream out=new ByteArrayOutputStream(body.length+iv.length+5);
        out.write(MAGIC);out.write(iv.length);out.write(iv);out.write(body);return out.toByteArray();
    }
    private static byte[] decrypt(byte[] file) throws Exception {
        if(file.length<6||file[0]!=MAGIC[0]||file[1]!=MAGIC[1]||file[2]!=MAGIC[2]||file[3]!=MAGIC[3])throw new IOException("Kasa dosyası bozuk");
        int ivLen=file[4]&0xff;if(5+ivLen>file.length)throw new IOException("Kasa dosyası bozuk");
        byte[] iv=java.util.Arrays.copyOfRange(file,5,5+ivLen);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,iv));
        return c.doFinal(file,5+ivLen,file.length-5-ivLen);
    }
    private static byte[] read(File f) throws IOException {return java.nio.file.Files.readAllBytes(f.toPath());}
    private static void writeAtomic(File f,byte[] data) throws IOException {
        File tmp=new File(f.getPath()+".tmp");
        try(FileOutputStream o=new FileOutputStream(tmp)){o.write(data);o.getFD().sync();}
        if(!tmp.renameTo(f)){tmp.delete();throw new IOException("Yazılamadı");}
    }

    /** Copies one picture into the vault and verifies it decrypts back byte-for-byte. The source is left alone. */
    public static Item add(Context c,Uri src) throws Exception {
        ContentResolver r=c.getContentResolver();
        Item it=new Item();it.id=UUID.randomUUID().toString();it.added=System.currentTimeMillis();
        it.name="foto.jpg";it.mime=r.getType(src);if(it.mime==null)it.mime="image/jpeg";
        try(Cursor cur=r.query(src,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(cur!=null&&cur.moveToFirst()){if(!cur.isNull(0))it.name=cur.getString(0);if(!cur.isNull(1))it.size=cur.getLong(1);}
        }catch(Exception ignored){}
        if(it.size>MAX_BYTES)throw new IOException("Dosya çok büyük ("+ModernUi.bytes(it.size)+")");
        byte[] data;
        try(InputStream in=r.openInputStream(src)){
            if(in==null)throw new IOException("Okunamadı");
            ByteArrayOutputStream b=new ByteArrayOutputStream(it.size>0?(int)it.size:1<<20);
            byte[] buf=new byte[1<<16];int n;long total=0;
            while((n=in.read(buf))>0){total+=n;if(total>MAX_BYTES)throw new IOException("Dosya çok büyük");b.write(buf,0,n);}
            data=b.toByteArray();
        }
        return addBytes(c,it.name,it.mime,takenDate(c,src),it.added,data);
    }
    /** Stores bytes that are already in memory (new picture or a backup being restored). */
    public static Item addBytes(Context c,String name,String mime,long taken,long added,byte[] data) throws Exception {
        Item it=new Item();it.id=UUID.randomUUID().toString();
        it.name=name;it.mime=mime;it.taken=taken;it.added=added>0?added:System.currentTimeMillis();it.size=data.length;
        byte[] thumb=thumbnail(data,360);
        if(thumb==null)throw new IOException("Resim olarak açılamadı");

        ByteArrayOutputStream meta=new ByteArrayOutputStream();
        try(DataOutputStream o=new DataOutputStream(meta)){
            o.writeUTF(it.name);o.writeUTF(it.mime);o.writeLong(it.taken);o.writeLong(it.size);o.writeLong(it.added);
            o.writeInt(thumb.length);o.write(thumb);
        }
        File dataFile=new File(dir(c),it.id+".data"),thumbFile=new File(dir(c),it.id+".thumb");
        writeAtomic(dataFile,encrypt(data));
        byte[] check=decrypt(read(dataFile));
        if(!java.util.Arrays.equals(check,data)){dataFile.delete();throw new IOException("Doğrulama başarısız");}
        writeAtomic(thumbFile,encrypt(meta.toByteArray()));
        it.thumbJpeg=thumb;
        return it;
    }
    private static long takenDate(Context c,Uri src){
        try{Uri media=MediaStore.getMediaUri(c,src);
            if(media!=null)try(Cursor cur=c.getContentResolver().query(media,new String[]{MediaStore.Images.Media.DATE_TAKEN},null,null,null)){
                if(cur!=null&&cur.moveToFirst()&&!cur.isNull(0))return cur.getLong(0);}
        }catch(Exception ignored){}
        return 0;
    }

    public static List<Item> list(Context c) throws Exception {
        List<Item> out=new ArrayList<>();
        File[] files=dir(c).listFiles((d,f)->f.endsWith(".thumb"));
        if(files==null)return out;
        for(File f:files){
            Item it=new Item();it.id=f.getName().substring(0,f.getName().length()-6);
            byte[] meta=decrypt(read(f));
            try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(meta))){
                it.name=in.readUTF();it.mime=in.readUTF();it.taken=in.readLong();it.size=in.readLong();it.added=in.readLong();
                int n=in.readInt();if(n<0||n>4*1024*1024)throw new IOException("Kasa dosyası bozuk");
                byte[] t=new byte[n];in.readFully(t);it.thumbJpeg=t;
            }
            out.add(it);
        }
        out.sort((a,b)->Long.compare(Math.max(b.taken,b.added),Math.max(a.taken,a.added)));
        return out;
    }
    public static byte[] data(Context c,String id) throws Exception {return decrypt(read(new File(dir(c),id+".data")));}

    /** Writes the original bytes back to Pictures/ClearOS Kasa, then removes it from the vault. */
    public static Uri restore(Context c,Item it) throws Exception {
        byte[] data=data(c,it.id);
        ContentResolver r=c.getContentResolver();
        ContentValues v=new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME,it.name);
        v.put(MediaStore.Images.Media.MIME_TYPE,it.mime);
        v.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/ClearOS Kasa");
        if(it.taken>0)v.put(MediaStore.Images.Media.DATE_TAKEN,it.taken);
        v.put(MediaStore.Images.Media.IS_PENDING,1);
        Uri uri=r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),v);
        if(uri==null)throw new IOException("Galeriye yazılamadı");
        try(OutputStream o=r.openOutputStream(uri)){if(o==null)throw new IOException("Galeriye yazılamadı");o.write(data);}
        catch(Exception e){r.delete(uri,null,null);throw e;}
        ContentValues done=new ContentValues();done.put(MediaStore.Images.Media.IS_PENDING,0);r.update(uri,done,null,null);
        delete(c,it.id);
        return uri;
    }
    public static void delete(Context c,String id){
        new File(dir(c),id+".data").delete();new File(dir(c),id+".thumb").delete();
    }

    /** Decodes for display with EXIF rotation, at most maxSide pixels. */
    public static Bitmap decode(byte[] data,int maxSide){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<1||o.outHeight<1)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/(o.inSampleSize*2)>=maxSide)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(b==null)return null;
        int rot=0;
        try{int or=new ExifInterface(new ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);
            rot=or==ExifInterface.ORIENTATION_ROTATE_90?90:or==ExifInterface.ORIENTATION_ROTATE_180?180:or==ExifInterface.ORIENTATION_ROTATE_270?270:0;
        }catch(Exception ignored){}
        if(rot!=0){Matrix m=new Matrix();m.postRotate(rot);Bitmap r=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);
            if(r!=b)b.recycle();b=r;}
        return b;
    }
    private static byte[] thumbnail(byte[] data,int side){
        Bitmap b=decode(data,side*2);if(b==null)return null;
        int w=b.getWidth(),h=b.getHeight(),s=Math.min(w,h);
        Bitmap sq=Bitmap.createBitmap(b,(w-s)/2,(h-s)/2,s,s);
        Bitmap small=Bitmap.createScaledBitmap(sq,side,side,true);
        ByteArrayOutputStream out=new ByteArrayOutputStream();small.compress(Bitmap.CompressFormat.JPEG,82,out);
        if(small!=sq)small.recycle();if(sq!=b)sq.recycle();b.recycle();
        return out.toByteArray();
    }
}
