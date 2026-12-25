package dev.observatory.probe;

import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.StatFs;
import java.io.*;
import java.util.Arrays;

/** Local SAF entry points. This code has no networking, credentials or preference export. */
final class Backup {
 static final int REQUEST_EXPORT=7410,REQUEST_RESTORE=7411;
 static final long FREE_RESERVE=268435456L;
 private static final String PREFIX="observatory-backup-",SUFFIX=".partial";
 private Backup(){}
 static final class Result{
   final long records,inserted,duplicates;
   Result(long records,long inserted,long duplicates){this.records=records;this.inserted=inserted;this.duplicates=duplicates;}
 }
 static Intent createIntent(){
   return new Intent(Intent.ACTION_CREATE_DOCUMENT)
     .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
     .putExtra(Intent.EXTRA_LOCAL_ONLY,true)
     .putExtra(Intent.EXTRA_TITLE,"Observatory-"+Store.day(System.currentTimeMillis())+".obsbackup")
     .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
 }
 static Intent openIntent(){
   return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
 }
 private static void validateLocalUri(Context c,Uri uri)throws IOException{
   if(uri==null||!"content".equals(uri.getScheme())||!DocumentsContract.isDocumentUri(c,uri))throw new IOException("Choose a file in Android's local storage picker.");
   // EXTRA_LOCAL_ONLY requests local results. Restrict to the platform's local
   // storage providers as defense in depth; never send the archive to a cloud provider.
   String authority=uri.getAuthority();
   if(!"com.android.externalstorage.documents".equals(authority)&&!"com.android.providers.downloads.documents".equals(authority)&&!"com.android.providers.media.documents".equals(authority))
     throw new IOException("Choose Internal storage, Downloads or a local USB drive. Cloud providers are not supported.");
 }
 private static File temp(Context c)throws IOException{
   File cache=c.getCacheDir();File[] files=cache.listFiles();
   if(files!=null)for(File f:files)if(f.getName().startsWith(PREFIX)&&f.getName().endsWith(SUFFIX)&&System.currentTimeMillis()-f.lastModified()>86400000L)f.delete();
   checkSpace(cache);return File.createTempFile(PREFIX,SUFFIX,cache);
 }
 static void checkSpace(File dir)throws IOException{
   if(new StatFs(dir.getAbsolutePath()).getAvailableBytes()<FREE_RESERVE)throw new IOException("Not enough free storage to complete the backup safely.");
 }
 private static void copy(InputStream in,OutputStream out,File guardDir)throws IOException{
   byte[] buffer=new byte[65536];long total=0,nextCheck=0;int n;
   while((n=in.read(buffer))!=-1){
     if(n==0)continue;total+=n;if(total>BackupFormat.MAX_FILE_BYTES)throw new IOException("Backup exceeds the supported 1 GiB limit.");
     if(guardDir!=null&&total>=nextCheck){checkSpace(guardDir);nextCheck=total+4*1024*1024;}
     out.write(buffer,0,n);
   }
   out.flush();
 }
 private static void validatePassword(char[] p,boolean exporting)throws IOException{
   if(p==null||p.length<(exporting?10:1)||p.length>1024)throw new IOException(exporting?"Use a backup password of at least 10 characters.":"Enter the backup password.");
 }
 // Caller owns password input; wipe its transient array when done, including failure.
 static Result export(Context c,Uri target,char[] password)throws Exception{
   File file=null;
   try{
     validatePassword(password,true);validateLocalUri(c,target);
     file=temp(c);long count;
     try(FileOutputStream output=new FileOutputStream(file);BackupFormat.Writer writer=new BackupFormat.Writer(output,password)){
       count=Store.get(c).exportBackup(writer);writer.finish();output.getFD().sync();
     }
     // The selected file receives only a complete encrypted archive. A provider
     // error cannot delete or alter the source DB. If copying is interrupted,
     // the resulting document cannot pass the authenticated footer on restore.
     try(InputStream input=new BufferedInputStream(new FileInputStream(file));OutputStream output=c.getContentResolver().openOutputStream(target,"w")){
       if(output==null)throw new IOException("Could not write the selected backup file.");copy(input,output,null);
     }
     return new Result(count,0,0);
   }finally{if(file!=null)file.delete();if(password!=null)Arrays.fill(password,(char)0);}
 }
 static Result restore(Context c,Uri source,char[] password)throws Exception{
   File file=null;
   try{
     validatePassword(password,false);validateLocalUri(c,source);
     // Stage ciphertext in the private cache before acquiring the database lock.
     // Document providers may be slow; a bounded local file makes rollback reliable.
     file=temp(c);
     try(InputStream input=c.getContentResolver().openInputStream(source);OutputStream output=new FileOutputStream(file)){
       if(input==null)throw new IOException("Could not read the selected backup.");copy(input,output,c.getCacheDir());
     }
     try(FileInputStream input=new FileInputStream(file);BackupFormat.Reader reader=new BackupFormat.Reader(input,password)){
       return Store.get(c).restoreBackup(reader);
     }
   }finally{if(file!=null)file.delete();if(password!=null)Arrays.fill(password,(char)0);}
 }
}
