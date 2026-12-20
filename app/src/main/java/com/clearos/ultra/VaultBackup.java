package com.clearos.ultra;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Password-protected export of the photo vault, independent of this phone's keystore, so the
 * vault survives uninstalling ClearOS or moving to a new phone.
 * Format: "CVB1" | salt[16] | int iterations | int count | count × (int ivLen | iv | int len | AES-256-GCM(record)).
 * Each record is authenticated with its index, so records cannot be swapped or dropped silently.
 * Pure Java (no Android types) so it is tested offline.
 */
public final class VaultBackup {
    private VaultBackup() {}
    private static final byte[] MAGIC={'C','V','B','1'};
    public static final int ITERATIONS=210_000;
    private static final int MAX_RECORD=96*1024*1024;

    public static final class Record {
        public String name,mime;public long taken,added;public byte[] data;
        public Record(){}
        public Record(String name,String mime,long taken,long added,byte[] data){
            this.name=name;this.mime=mime;this.taken=taken;this.added=added;this.data=data;}
    }
    public interface Source {Record get(int index) throws Exception;}
    public interface Sink {void accept(Record r,int index,int count) throws Exception;}
    public static final class WrongPassword extends IOException {WrongPassword(){super("Parola yanlış veya dosya bozuk");}}

    private static SecretKeySpec derive(char[] password,byte[] salt,int iterations) throws Exception {
        PBEKeySpec spec=new PBEKeySpec(password,salt,iterations,256);
        try{return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),"AES");}
        finally{spec.clearPassword();}
    }
    private static byte[] aad(int index,int count){
        return ("CVB1:"+index+"/"+count).getBytes(StandardCharsets.US_ASCII);
    }

    public static void write(OutputStream raw,char[] password,int count,Source source) throws Exception {
        SecureRandom rnd=new SecureRandom();
        byte[] salt=new byte[16];rnd.nextBytes(salt);
        SecretKeySpec key=derive(password,salt,ITERATIONS);
        DataOutputStream out=new DataOutputStream(raw);
        out.write(MAGIC);out.write(salt);out.writeInt(ITERATIONS);out.writeInt(count);
        for(int i=0;i<count;i++){
            Record r=source.get(i);
            ByteArrayOutputStream plain=new ByteArrayOutputStream(r.data.length+256);
            try(DataOutputStream p=new DataOutputStream(plain)){
                p.writeUTF(r.name==null?"foto.jpg":r.name);p.writeUTF(r.mime==null?"image/jpeg":r.mime);
                p.writeLong(r.taken);p.writeLong(r.added);p.writeInt(r.data.length);p.write(r.data);
            }
            byte[] iv=new byte[12];rnd.nextBytes(iv);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));
            c.updateAAD(aad(i,count));
            byte[] ct=c.doFinal(plain.toByteArray());
            out.writeInt(iv.length);out.write(iv);out.writeInt(ct.length);out.write(ct);
        }
        out.flush();
    }

    /** Returns the number of records; throws WrongPassword if the first record does not authenticate. */
    public static int read(InputStream raw,char[] password,Sink sink) throws Exception {
        DataInputStream in=new DataInputStream(raw);
        byte[] magic=new byte[4];in.readFully(magic);
        if(magic[0]!=MAGIC[0]||magic[1]!=MAGIC[1]||magic[2]!=MAGIC[2]||magic[3]!=MAGIC[3])throw new IOException("Bu bir ClearOS kasa yedeği değil");
        byte[] salt=new byte[16];in.readFully(salt);
        int iterations=in.readInt(),count=in.readInt();
        if(iterations<10_000||iterations>5_000_000||count<0||count>100_000)throw new IOException("Yedek dosyası bozuk");
        SecretKeySpec key=derive(password,salt,iterations);
        for(int i=0;i<count;i++){
            int ivLen=in.readInt();if(ivLen<12||ivLen>32)throw new IOException("Yedek dosyası bozuk");
            byte[] iv=new byte[ivLen];in.readFully(iv);
            int len=in.readInt();if(len<16||len>MAX_RECORD)throw new IOException("Yedek dosyası bozuk");
            byte[] ct=new byte[len];
            try{in.readFully(ct);}catch(EOFException e){throw new IOException("Yedek dosyası eksik ("+i+"/"+count+")");}
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
            c.updateAAD(aad(i,count));
            byte[] plain;
            try{plain=c.doFinal(ct);}catch(AEADBadTagException e){if(i==0)throw new WrongPassword();throw new IOException("Yedek dosyası bozuk ("+(i+1)+". kayıt)");}
            Record r=new Record();
            try(DataInputStream p=new DataInputStream(new ByteArrayInputStream(plain))){
                r.name=p.readUTF();r.mime=p.readUTF();r.taken=p.readLong();r.added=p.readLong();
                int n=p.readInt();if(n<0||n>plain.length)throw new IOException("Yedek dosyası bozuk");
                r.data=new byte[n];p.readFully(r.data);
            }
            sink.accept(r,i,count);
        }
        return count;
    }
}
