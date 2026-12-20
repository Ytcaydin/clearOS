package com.clearos.ultra;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Read-only access to cleaned copies in cache/share, handed to the app the user shares with
 * through a one-time URI grant. Not exported; nothing outside that folder can be reached.
 */
public final class ShareFileProvider extends ContentProvider {
    public static String authority(android.content.Context c){return c.getPackageName()+".share";}
    public static File root(android.content.Context c){return new File(c.getCacheDir(),"share");}
    public static Uri uriFor(android.content.Context c,File f){
        String rel=root(c).toURI().relativize(f.toURI()).getPath();
        return new Uri.Builder().scheme("content").authority(authority(c)).encodedPath("/"+Uri.encode(rel,"/")).build();
    }
    private File file(Uri uri) throws FileNotFoundException {
        if(getContext()==null||uri.getPath()==null)throw new FileNotFoundException();
        try{
            File base=root(getContext()).getCanonicalFile(),f=new File(base,uri.getPath()).getCanonicalFile();
            if(!f.getPath().startsWith(base.getPath()+File.separator)||!f.isFile())throw new FileNotFoundException(uri.toString());
            return f;
        }catch(IOException e){throw new FileNotFoundException(e.getMessage());}
    }
    @Override public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(mode!=null&&!mode.equals("r"))throw new FileNotFoundException("salt okunur");
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        File f;try{f=file(uri);}catch(FileNotFoundException e){return null;}
        String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor c=new MatrixCursor(cols,1);Object[] row=new Object[cols.length];
        for(int i=0;i<cols.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]=f.getName();
            else if(OpenableColumns.SIZE.equals(cols[i]))row[i]=f.length();
        }
        c.addRow(row);return c;
    }
    @Override public String getType(Uri uri){
        String p=uri.getPath()==null?"":uri.getPath().toLowerCase(java.util.Locale.ROOT);
        return p.endsWith(".png")?"image/png":p.endsWith(".webp")?"image/webp":"image/jpeg";
    }
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] a){return 0;}
    @Override public int update(Uri uri,ContentValues v,String s,String[] a){return 0;}
}
