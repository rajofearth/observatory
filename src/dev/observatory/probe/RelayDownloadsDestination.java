package dev.observatory.probe;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.*;

/** App-owned scoped Downloads rows: never open or overwrite another application's file. */
final class RelayDownloadsDestination implements RelayIncoming.Destination {
    static final String LABEL="Downloads / Observatory-saves";
    private static final String PATH=Environment.DIRECTORY_DOWNLOADS+"/Observatory-saves/";
    private static final Uri COLLECTION=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    private final ContentResolver resolver;
    private final String owner;
    private final File state;
    private Uri row; private boolean published,verified; private String actualName;
    private AtomicFile journal;
    RelayDownloadsDestination(Context c){
        Context app=c.getApplicationContext();resolver=app.getContentResolver();owner=app.getPackageName();
        state=new File(app.getFilesDir(),"device-incoming-downloads");
    }
    static final class SavedFile { final String name,mime;final Uri uri;SavedFile(String n,String m,Uri u){name=n;mime=m;uri=u;} }
    static final class ReceiptPending extends IOException { final SavedFile file;ReceiptPending(SavedFile f,Throwable cause){super("Saved; receipt pending",cause);file=f;} }
    boolean committed(){return verified;}
    String actualName(){return actualName;}
    SavedFile savedFile(RelayIncoming.Meta m){return verified?new SavedFile(actualName,m.mime,row):null;}
    private static Uri checkedUri(String value)throws IOException{
        Uri uri=Uri.parse(value);
        if(!uri.toString().matches(java.util.regex.Pattern.quote(COLLECTION.toString())+"/[0-9]+"))throw new IOException("Unexpected Downloads row");
        return uri;
    }
    private int inspect(Uri uri)throws Exception{
        try(Cursor c=resolver.query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.RELATIVE_PATH,MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.IS_PENDING},null,null,null)){
            if(c==null)throw new IOException("Downloads provider unavailable");
            if(!c.moveToFirst())return -1;
            String n=c.getString(0);
            if(!PATH.equals(c.getString(1))||!owner.equals(c.getString(2))||!RelayFileQueue.name(n).equals(n))throw new SecurityException("Unexpected Downloads owner or path");
            int pending=c.getInt(3);if(c.moveToNext()||(pending!=0&&pending!=1))throw new IOException("Unexpected Downloads row");
            actualName=n;return pending;
        }
    }
    private void saveJournal(RelayIncoming.Meta m,String id)throws Exception{
        JSONObject j=new JSONObject().put("id",id).put("uri",row.toString()).put("name",m.name).put("mime",m.mime).put("length",m.length).put("sha256",m.hash);
        FileOutputStream out=journal.startWrite();try{out.write(j.toString().getBytes("UTF-8"));journal.finishWrite(out);}catch(Exception e){journal.failWrite(out);throw e;}
    }
    @Override public OutputStream openNew(RelayIncoming.Meta m,String id)throws Exception{
        if(row!=null||!RelayCrypto.uuid(id))throw new IOException("Invalid destination identity");
        if(!state.isDirectory()&&!state.mkdirs())throw new IOException("Cannot create private download state");
        journal=new AtomicFile(new File(state,id+".json"));
        if(journal.getBaseFile().exists()){
            JSONObject j=new JSONObject(new String(journal.readFully(),"UTF-8"));
            if(!id.equals(j.getString("id"))||!m.name.equals(j.getString("name"))||!m.mime.equals(j.getString("mime"))||m.length!=j.getLong("length")||!m.hash.equals(j.getString("sha256")))throw new SecurityException("Download identity changed");
            row=checkedUri(j.getString("uri"));int status=inspect(row);
            if(status==0){published=true;RelayIncoming.verifyReadback(resolver.openInputStream(row),m);return new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}};}
            if(status==1&&resolver.delete(row,null,null)!=1)throw new IOException("Cannot clear interrupted pending row");
            row=null;
        }
        ContentValues v=new ContentValues();String name=RelayFileQueue.name(m.name);if(name.startsWith("."))name="file"+name;
        v.put(MediaStore.MediaColumns.DISPLAY_NAME,RelayFileQueue.name(name));v.put(MediaStore.MediaColumns.MIME_TYPE,m.mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,PATH);v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri inserted=resolver.insert(COLLECTION,v);if(inserted==null)throw new IOException("Cannot create Downloads row");
        row=checkedUri(inserted.toString());if(inspect(row)!=1)throw new SecurityException("New Downloads row is not pending");
        saveJournal(m,id);ParcelFileDescriptor fd=resolver.openFileDescriptor(row,"w");if(fd==null)throw new IOException("No output descriptor");
        return new ParcelFileDescriptor.AutoCloseOutputStream(fd){@Override public void close()throws IOException{try{flush();getFD().sync();}finally{super.close();}}};
    }
    @Override public void finish(RelayIncoming.Meta m)throws Exception{
        if(row==null)throw new IOException("No Download row");
        int status=inspect(row);if(status!=(published?0:1))throw new SecurityException("Downloads row state changed");
        RelayIncoming.verifyReadback(resolver.openInputStream(row),m);
        if(!published){ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.IS_PENDING,0);if(resolver.update(row,v,null,null)!=1)throw new IOException("Download publish failed");published=true;}
        if(inspect(row)!=0)throw new IOException("Download not published");
        RelayIncoming.verifyReadback(resolver.openInputStream(row),m);verified=true;
    }
    @Override public void abort(){if(row!=null&&!published){try{if(inspect(row)==1)resolver.delete(row,null,null);}catch(Exception ignored){/* No receipt; never delete a published row. */}}}
}
