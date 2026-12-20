import com.clearos.ultra.VaultBackup;
import java.io.*;
import java.util.*;
/** Vault backup: round trip, wrong password, tampering, truncation, wrong file. */
public class VaultBackupSelfTest {
    static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
    public static void main(String[] a) throws Exception {
        Random r=new Random(7);
        List<VaultBackup.Record> in=new ArrayList<>();
        for(int i=0;i<3;i++){byte[] d=new byte[1000+i*5000];r.nextBytes(d);in.add(new VaultBackup.Record("IMG_"+i+".jpg","image/jpeg",1000L*i,2000L*i,d));}
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        VaultBackup.write(out,"doğru parola".toCharArray(),in.size(),i->in.get(i));
        byte[] file=out.toByteArray();
        List<VaultBackup.Record> got=new ArrayList<>();
        int n=VaultBackup.read(new ByteArrayInputStream(file),"doğru parola".toCharArray(),(rec,i,c)->got.add(rec));
        check(n==3&&got.size()==3,"count");
        for(int i=0;i<3;i++){check(Arrays.equals(in.get(i).data,got.get(i).data),"data "+i);
            check(in.get(i).name.equals(got.get(i).name)&&in.get(i).taken==got.get(i).taken,"meta "+i);}
        try{VaultBackup.read(new ByteArrayInputStream(file),"yanlış".toCharArray(),(rec,i,c)->{});check(false,"wrong pw accepted");}
        catch(VaultBackup.WrongPassword expected){}
        byte[] bad=file.clone();bad[bad.length-5]^=1;
        try{VaultBackup.read(new ByteArrayInputStream(bad),"doğru parola".toCharArray(),(rec,i,c)->{});check(false,"tamper accepted");}
        catch(IOException expected){}
        try{VaultBackup.read(new ByteArrayInputStream(Arrays.copyOf(file,file.length-100)),"doğru parola".toCharArray(),(rec,i,c)->{});check(false,"truncation accepted");}
        catch(IOException expected){}
        try{VaultBackup.read(new ByteArrayInputStream("PK\3\4xxxxxxxxxxxxxxxxxxxxxxxxx".getBytes()),"x".toCharArray(),(rec,i,c)->{});check(false,"zip accepted");}
        catch(IOException expected){}
        System.out.println("PASS: kasa yedeği (geri yükleme, yanlış parola, kurcalama, eksik dosya, yanlış dosya)");
    }
}
