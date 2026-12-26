package dev.observatory.probe;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Read-only, non-exported single verified APK URI. No user history is accessible. */
public final class UpdateFileProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private File exact(Uri uri)throws FileNotFoundException{
        Context c=getContext();
        if(c==null||!UpdateManager.enabled(c)||!"content".equals(uri.getScheme())||!(c.getPackageName()+".updates").equals(uri.getAuthority())||!"/apk".equals(uri.getEncodedPath())||uri.getQuery()!=null||uri.getFragment()!=null)throw new FileNotFoundException("Invalid update URI");
        File f=UpdateManager.apkFile(c);if(!f.isFile())throw new FileNotFoundException("No verified update");return f;
    }
    @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException("Read only");return ParcelFileDescriptor.open(exact(u),ParcelFileDescriptor.MODE_READ_ONLY);}
    @Override public String getType(Uri u){try{exact(u);return "application/vnd.android.package-archive";}catch(FileNotFoundException e){return null;}}
    @Override public Cursor query(Uri u,String[] projection,String selection,String[] args,String sort){
        try{File f=exact(u);String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor cursor=new MatrixCursor(cols);Object[] row=new Object[cols.length];for(int i=0;i<cols.length;i++)row[i]=OpenableColumns.DISPLAY_NAME.equals(cols[i])?f.getName():OpenableColumns.SIZE.equals(cols[i])?f.length():null;cursor.addRow(row);return cursor;
        }catch(FileNotFoundException e){return null;}
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
