package com.clearos.ultra;

import android.os.Environment;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Lists the shareable media folders of WhatsApp / Telegram. Never touches message databases. */
public final class MessengerInspector {
    public static final String PHOTO="Fotoğraf",VIDEO="Video",AUDIO="Ses",VOICE="Sesli mesaj",STICKER="Çıkartma",
            STATUS="Görülen durumlar",DOC="Belge / diğer";
    /** Display order of the kind cards. */
    public static final String[] KINDS={VIDEO,PHOTO,DOC,VOICE,AUDIO,STATUS,STICKER};

    public static final class Item {
        public final File file;
        public final String app,kind;
        public final long size,modified;
        /** In a "Sent" folder: the copy of something you sent yourself. */
        public final boolean sent;
        Item(File f,String app,String kind,boolean sent) {
            file=f;this.app=app;this.kind=kind;this.sent=sent;size=f.length();modified=f.lastModified();
        }
        public boolean visual() {return kind.equals(PHOTO)||kind.equals(VIDEO)||kind.equals(STICKER)||kind.equals(STATUS);}
        public boolean video() {return file.getName().toLowerCase(Locale.ROOT).matches(".*\\.(mp4|mov|mkv|avi|webm|3gp)");}
    }
    public static final class Result {
        public long total;
        public int count;
        /** Largest first. */
        public final List<Item> items=new ArrayList<>();
        public final Map<String,long[]> byKind=new LinkedHashMap<>(); // kind -> {count, bytes}
        public final Set<String> apps=new HashSet<>();
    }
    private MessengerInspector() { }

    private static final String[][] FOLDERS={
            {"Android/media/com.whatsapp/WhatsApp/Media","WhatsApp"},
            {"Android/media/com.whatsapp.w4b/WhatsApp Business/Media","WhatsApp Business"},
            {"Android/media/org.telegram.messenger/Telegram","Telegram"},
            {"Android/media/org.telegram.messenger.web/Telegram","Telegram"},
            {"Android/media/org.thunderdog.challegram/Telegram","Telegram X"},
            {"WhatsApp/Media","WhatsApp"},
            {"Telegram","Telegram"}};

    static String kindOf(String path,String name) {
        String p=path.toLowerCase(Locale.ROOT),n=name.toLowerCase(Locale.ROOT);
        if(p.contains("/.statuses/"))return STATUS;
        if(p.contains("/whatsapp stickers/")||p.contains("/stickers/"))return STICKER;
        if(p.contains("/whatsapp voice notes/")||p.contains("/voice/"))return VOICE;
        if(n.matches(".*\\.(jpg|jpeg|png|webp|heic|heif|gif)"))return PHOTO;
        if(n.matches(".*\\.(mp4|mov|mkv|avi|webm|3gp)"))return VIDEO;
        if(n.matches(".*\\.(mp3|opus|ogg|oga|m4a|aac|wav|amr)"))return AUDIO;
        return DOC;
    }

    public static Result scan() {
        File storage=Environment.getExternalStorageDirectory();
        Result result=new Result();
        Set<String> seen=new HashSet<>();
        for(String k:KINDS)result.byKind.put(k,new long[2]);
        for(String[] folder:FOLDERS){
            File root=new File(storage,folder[0]);
            if(!root.isDirectory())continue;
            ArrayDeque<File> pending=new ArrayDeque<>();pending.add(root);
            while(!pending.isEmpty()&&result.count<200_000){
                File entry=pending.removeLast();
                try{
                    if(Files.isSymbolicLink(entry.toPath()))continue;
                    if(entry.isDirectory()){
                        if(!seen.add(entry.getCanonicalPath()))continue;
                        File[] children=entry.listFiles();if(children!=null)for(File f:children)pending.add(f);
                    } else if(entry.isFile()){
                        String name=entry.getName();
                        if(name.equals(".nomedia")||entry.length()==0)continue;
                        String path=entry.getAbsolutePath();
                        if(SafeScanner.forbidden(path))continue;
                        String kind=kindOf(path,name);
                        boolean sent=path.toLowerCase(Locale.ROOT).contains("/sent/");
                        Item item=new Item(entry,folder[1],kind,sent);
                        result.items.add(item);result.apps.add(folder[1]);
                        result.count++;result.total+=item.size;
                        long[] k=result.byKind.get(kind);k[0]++;k[1]+=item.size;
                    }
                }catch(Exception ignored){}
            }
        }
        result.items.sort((a,b)->Long.compare(b.size,a.size));
        return result;
    }
}
