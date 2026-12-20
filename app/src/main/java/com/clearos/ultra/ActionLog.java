package com.clearos.ultra;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Local-only diagnostic history; no analytics, networking or file content. */
public final class ActionLog {
    private ActionLog(){}
    public static synchronized void add(Context context,String action,String result) {
        SharedPreferences prefs=context.getSharedPreferences("action_log",0);
        String stamp=new SimpleDateFormat("dd.MM.yyyy HH:mm:ss",Locale.getDefault()).format(new Date());
        String msg=stamp+" · "+safe(action)+" · "+safe(result);
        String old=prefs.getString("events","");
        StringBuilder next=new StringBuilder(msg);
        int count=1;
        for(String line:old.split("\\n")) {
            if(count++>=180)break;
            if(!line.isEmpty())next.append('\n').append(line);
        }
        prefs.edit().putString("events",next.toString()).apply();
        if(FREEING.contains(action)&&result!=null){
            SharedPreferences s=stats(context);
            if(s.getBoolean("seeded",false))s.edit().putLong("freed_total",s.getLong("freed_total",0)+parseBytes(result)).apply();
            else seed(context); // the new line is already in the history, seeding counts it
        }
    }
    /** Actions whose logged size is space actually given back to the phone. */
    private static final java.util.Set<String> FREEING=new java.util.HashSet<>(java.util.Arrays.asList(
            "Kalıcı silme","Fotoğraf silme","Mesajlaşma medyası silme","Uygulama kaldırma","İz temizliği","Kalıntı silme","APK temizliği"));
    private static final java.util.regex.Pattern SIZE=java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?) (B|KB|MB|GB|TB)(?![A-Za-z])");
    static long parseBytes(String text){
        java.util.regex.Matcher m=SIZE.matcher(text);if(!m.find())return 0;
        double n;try{n=Double.parseDouble(m.group(1).replace(',','.'));}catch(NumberFormatException e){return 0;}
        int p=java.util.Arrays.asList("B","KB","MB","GB","TB").indexOf(m.group(2));
        return (long)(n*Math.pow(1024,p));
    }
    private static SharedPreferences stats(Context c){return c.getSharedPreferences("stats",0);}
    /** Counted separately from the log, so clearing the history keeps the total. */
    public static synchronized void addFreed(Context c,long bytes){
        if(bytes<=0)return;seed(c);
        stats(c).edit().putLong("freed_total",stats(c).getLong("freed_total",0)+bytes).apply();
    }
    /** First run after the update: rebuild the total from the existing history. */
    private static void seed(Context c){
        SharedPreferences s=stats(c);if(s.getBoolean("seeded",false))return;
        long total=0,since=System.currentTimeMillis();
        SimpleDateFormat f=new SimpleDateFormat("dd.MM.yyyy HH:mm:ss",Locale.getDefault());
        for(String line:read(c).split("\\n")){
            String[] parts=line.split(" · ",3);if(parts.length<3)continue;
            try{Date d=f.parse(parts[0]);if(d!=null&&d.getTime()<since)since=d.getTime();}catch(Exception ignored){}
            if(FREEING.contains(parts[1]))total+=parseBytes(parts[2]);
        }
        s.edit().putBoolean("seeded",true).putLong("freed_total",total).putLong("since",since).apply();
    }
    public static long freedTotal(Context c){seed(c);return stats(c).getLong("freed_total",0);}
    public static long freedSince(Context c){seed(c);return stats(c).getLong("since",System.currentTimeMillis());}
    public static String read(Context context) {return context.getSharedPreferences("action_log",0).getString("events","");}
    private static String safe(String data) {
        if(data==null)return "";
        return data.replace('\n',' ').replace('\r',' ').substring(0,Math.min(data.length(),260));
    }
    public static void clear(Context c){c.getSharedPreferences("action_log",0).edit().remove("events").apply();}
}
