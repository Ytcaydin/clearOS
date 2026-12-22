package com.clearos.ultra;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses "dumpsys appops" (read through Ultra Mod) into "which app used the microphone, camera,
 * location, clipboard… and when". Handles the current-state section ("Package x:" / "CAMERA (allow):")
 * and the discrete history section ("Package: x" / "CAMERA:"). Pure Java so it can be tested offline.
 */
public final class PermissionUsage {
    private PermissionUsage() {}

    public static final Map<String,String> OPS=new LinkedHashMap<>();
    static {
        OPS.put("RECORD_AUDIO","Mikrofon");
        OPS.put("CAMERA","Kamera");
        OPS.put("FINE_LOCATION","Konum");
        OPS.put("COARSE_LOCATION","Konum");
        OPS.put("READ_CLIPBOARD","Pano");
        OPS.put("READ_CONTACTS","Kişiler");
        OPS.put("READ_SMS","SMS");
        OPS.put("READ_CALL_LOG","Arama kayıtları");
        OPS.put("READ_CALENDAR","Takvim");
        OPS.put("BODY_SENSORS","Vücut sensörleri");
    }

    public static final class Event {
        public final String packageName,op,label;public final long time;
        Event(String p,String op,long t){packageName=p;this.op=op;label=OPS.get(op);time=t;}
    }

    private static final Pattern PACKAGE=Pattern.compile("^\\s*Package:? ([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+):?\\s*$");
    private static final Pattern OP=Pattern.compile("^\\s*(?:Op: )?([A-Z][A-Z0-9_]+)(?: \\(.*\\))?:?\\s*$");
    private static final Pattern ACCESS=Pattern.compile("Access: \\[[^\\]]*\\] (\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})");

    /** Events at or after {@code since}, newest first, one per package+op+second. */
    public static List<Event> parse(String dump,long since){
        List<Event> out=new ArrayList<>();
        if(dump==null)return out;
        SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT); // device local time
        String pkg=null,op=null;Set<String> seen=new HashSet<>();
        for(String line:dump.split("\n")){
            Matcher m=PACKAGE.matcher(line);
            if(m.find()){pkg=m.group(1);op=null;continue;}
            if(line.trim().startsWith("Uid")){pkg=null;op=null;continue;}
            m=OP.matcher(line);
            if(m.find()){op=OPS.containsKey(m.group(1))?m.group(1):null;continue;}
            if(pkg==null||op==null)continue;
            m=ACCESS.matcher(line);
            if(!m.find())continue;
            long t;try{t=f.parse(m.group(1)).getTime();}catch(ParseException e){continue;}
            if(t<since||t>System.currentTimeMillis()+60_000)continue;
            if(seen.add(pkg+"|"+op+"|"+t/1000))out.add(new Event(pkg,op,t));
        }
        out.sort((a,b)->Long.compare(b.time,a.time));
        return out;
    }
    /** Night accesses (00:00–05:59) deserve a second look. */
    public static boolean night(long time){
        java.util.Calendar c=java.util.Calendar.getInstance();c.setTimeInMillis(time);
        int h=c.get(java.util.Calendar.HOUR_OF_DAY);return h<6;
    }
}
