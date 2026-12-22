import com.clearos.ultra.PermissionUsage;
import java.text.SimpleDateFormat;
import java.util.*;
/** dumpsys appops parsing: current-state and discrete-history formats, window, dedupe, ignored ops. */
public class PermissionUsageSelfTest {
    public static void main(String[] a){
        SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        long now=System.currentTimeMillis();
        String t1=f.format(new Date(now-3600_000)),t2=f.format(new Date(now-30L*86400_000));
        String d="Current AppOps Service state:\n  Uid u0a226:\n    COARSE_LOCATION: mode=foreground\n"
            +"    Package com.facebook.stella:\n      COARSE_LOCATION (allow / switch COARSE_LOCATION=allow):\n        null=[\n"
            +"          Access: [fg-s] "+t1+".123 (-1h) duration=+1ms\n        ]\n      WAKE_LOCK (allow):\n        Access: [bg-s] "+t1+".000\n"
            +"      CAMERA (allow):\n        Access: [top-s] "+t2+".000 (-30d)\n  Uid u0a100:\n    Package com.whatsapp:\n"
            +"      RECORD_AUDIO (allow):\n        Access: [top-s] "+t1+".500 (-1h)\n\n  Discrete accesses:\n    Uid: 10226\n"
            +"      Package: com.facebook.stella\n        COARSE_LOCATION:\n            Access: [fg-s] "+t1+".123 (-1h)\n"
            +"        READ_CLIPBOARD:\n            Access: [top-s] "+t1+".999\n"
            +"      Package: com.snap\n        Op: CAMERA\n            Access: [top-s] "+t1+".000\n";
        List<PermissionUsage.Event> e=PermissionUsage.parse(d,now-7L*86400_000);
        Set<String> got=new HashSet<>();for(PermissionUsage.Event x:e)got.add(x.packageName+"/"+x.op);
        Set<String> want=new HashSet<>(Arrays.asList("com.facebook.stella/COARSE_LOCATION","com.whatsapp/RECORD_AUDIO","com.facebook.stella/READ_CLIPBOARD","com.snap/CAMERA"));
        if(e.size()!=4||!got.equals(want))throw new AssertionError(got);
        System.out.println("PASS: izin kullanım geçmişi ayrıştırma (iki biçim, zaman aralığı, tekrar ayıklama)");
    }
}
