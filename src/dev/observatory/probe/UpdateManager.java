package dev.observatory.probe;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/** Update transport sends only HTTPS requests to a fixed public code-release origin. */
final class UpdateManager {
    static final int JOB=715;
    static final String PREF="observatory_updates";
    static final String APK_FILE="verified-update.apk";
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private UpdateManager(){}
    static boolean enabled(Context c){return !UpdatePolicy.HOST.isEmpty()&&UpdatePolicy.PACKAGE.equals(c.getPackageName());}
    static SharedPreferences pref(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    static long installedVersion(Context c)throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).getLongVersionCode();}
    static String installedName(Context c){try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}catch(Exception e){return "Unknown";}}
    static void schedule(Context c){
        if(!enabled(c))return;
        try{JobScheduler s=c.getSystemService(JobScheduler.class);if(s.getPendingJob(JOB)==null)s.schedule(new JobInfo.Builder(JOB,new ComponentName(c,UpdateCheckJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(UpdatePolicy.DAY).setPersisted(true).build());}catch(Exception ignored){}
    }
    static void checkAsync(Context c,boolean force,Runnable complete){
        if(!enabled(c)){if(complete!=null)complete.run();return;}
        Context app=c.getApplicationContext();WORK.submit(()->{try{check(app,force);}finally{if(complete!=null)complete.run();}});
    }
    static void check(Context c,boolean force){
        if(!enabled(c))return;
        SharedPreferences p=pref(c);long now=System.currentTimeMillis();
        if(!force&&!UpdatePolicy.due(now,p.getLong("checked_ms",0)))return;
        // The sole endpoint is code-only, with no auth, identifiers, GPS or telemetry body.
        try{
            String raw=fetchManifest();UpdatePolicy.Release r=UpdatePolicy.parse(raw,c.getPackageName(),installedVersion(c));
            SharedPreferences.Editor edit=p.edit().putLong("checked_ms",now).putString("status",r==null?"Up to date":"Update available");
            if(r==null)edit.remove("manifest");else edit.putString("manifest",raw);
            edit.apply();
        }catch(Exception e){p.edit().putLong("checked_ms",now).putString("status","Couldn’t check for updates").apply();}
    }
    static UpdatePolicy.Release available(Context c){
        if(!enabled(c))return null;
        try{String raw=pref(c).getString("manifest",null);return raw==null?null:UpdatePolicy.parse(raw,c.getPackageName(),installedVersion(c));}catch(Exception e){return null;}
    }
    private static HttpsURLConnection connection(String url)throws Exception{
        HttpsURLConnection conn=(HttpsURLConnection)new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(10000);conn.setReadTimeout(20000);conn.setUseCaches(false);conn.setRequestProperty("Accept-Encoding","identity");
        return conn;
    }
    private static String fetchManifest()throws Exception{
        HttpsURLConnection conn=connection(UpdatePolicy.MANIFEST_URL);conn.setRequestProperty("Accept","application/json");
        try{
            if(conn.getResponseCode()!=200)throw new IOException("Manifest unavailable");
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n,total=0;
                while((n=in.read(b))!=-1){if(n==0)continue;total+=n;if(total>UpdatePolicy.MAX_MANIFEST)throw new IOException("Manifest too large");out.write(b,0,n);}
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{conn.disconnect();}
    }
    static File apkFile(Context c){return new File(c.getCacheDir(),APK_FILE);}
    private static byte[][] signatures(PackageInfo p){
        if(p==null||p.signingInfo==null)return null;android.content.pm.Signature[] sigs=p.signingInfo.getApkContentsSigners();
        if(sigs==null)return null;byte[][] bytes=new byte[sigs.length][];for(int i=0;i<sigs.length;i++)bytes[i]=sigs[i].toByteArray();return bytes;
    }
    static void verifyArchive(Context c,File apk,UpdatePolicy.Release release)throws Exception{
        PackageManager pm=c.getPackageManager();PackageInfo installed=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo archive=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(archive==null||!UpdatePolicy.identityMatches(c.getPackageName(),installed.getLongVersionCode(),release,archive.packageName,archive.getLongVersionCode(),archive.versionName)
                ||!UpdatePolicy.certificateMatches(signatures(installed),signatures(archive)))throw new SecurityException("APK identity or certificate mismatch");
    }
    private static String hex(byte[] bytes){StringBuilder out=new StringBuilder(bytes.length*2);for(byte b:bytes){out.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));}return out.toString();}
    /** Download only when a foreground user selects the install action. */
    static synchronized File downloadVerified(Context c,UpdatePolicy.Release release)throws Exception{
        if(!enabled(c)||release==null||!UpdatePolicy.allowedArtifact(release.apkUrl)||release.versionCode<=installedVersion(c))throw new SecurityException("Invalid release");
        File target=apkFile(c);
        if(target.isFile()&&target.length()==release.sizeBytes){
            try{MessageDigest existing=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(target)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)if(n>0)existing.update(b,0,n);}
                if(MessageDigest.isEqual(hex(existing.digest()).getBytes(StandardCharsets.US_ASCII),release.sha256.getBytes(StandardCharsets.US_ASCII))){verifyArchive(c,target,release);pref(c).edit().putString("status","Verified update ready").apply();return target;}
            }catch(Exception ignored){}
        }
        File partial=new File(c.getCacheDir(),"verified-update.partial.apk");if(partial.exists())partial.delete();
        HttpsURLConnection conn=connection(release.apkUrl);MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try{
            if(conn.getResponseCode()!=200)throw new IOException("APK unavailable");
            long advertised=conn.getContentLengthLong();if(advertised>=0&&advertised!=release.sizeBytes)throw new IOException("APK size mismatch");
            try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(partial)){
                byte[] buf=new byte[32768];long total=0;int n;
                while((n=in.read(buf))!=-1){if(n==0)continue;total+=n;if(total>release.sizeBytes||total>UpdatePolicy.MAX_APK)throw new IOException("APK too large");digest.update(buf,0,n);out.write(buf,0,n);}
                if(total!=release.sizeBytes||!MessageDigest.isEqual(hex(digest.digest()).getBytes(StandardCharsets.US_ASCII),release.sha256.getBytes(StandardCharsets.US_ASCII)))throw new SecurityException("APK checksum mismatch");
                out.getFD().sync();
            }
            verifyArchive(c,partial,release); // parse and compare the real installed signer before offering installer
            java.nio.file.Files.move(partial.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            pref(c).edit().putString("status","Verified update ready").apply();return target;
        }finally{conn.disconnect();if(partial.exists())partial.delete();}
    }
    static Intent installPermission(Context c){return new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+c.getPackageName()));}
    static Intent installer(Context c){
        Uri uri=Uri.parse("content://"+c.getPackageName()+".updates/apk");
        Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("Verified Observatory update",uri));return i;
    }
}
