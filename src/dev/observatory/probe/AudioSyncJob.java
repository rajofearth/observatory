package dev.observatory.probe;

import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Inert unless a separate private audio origin, reader public key and audio-only writer token
 * have been deliberately configured. Never borrows the telemetry token or endpoint.
 */
public final class AudioSyncJob extends JobService {
    static final String ORIGIN="",READER_PUBLIC_KEY_DER_BASE64=""; // explicit private build configuration, not credentials
    private static final int JOB=4939,CHUNK=3*1024*1024;
    static volatile String uploadingId="",syncStatus="Waiting for private pairing";
    private static final class Run {final AtomicBoolean cancelled=new AtomicBoolean(false);volatile HttpURLConnection connection;}
    private volatile Run activeRun;
    private static final AtomicBoolean sending=new AtomicBoolean(false);
    static void tryImmediate(Context origin){
        Context c=origin.getApplicationContext();if(!configured(c)||!sending.compareAndSet(false,true))return;
        new Thread(()->{Run run=new Run();try{if(!eligible(c))return;List<AudioJournalStore.Clip> clips=AudioJournalStore.clips(c,AudioJournalService.activeId);Collections.reverse(clips);for(AudioJournalStore.Clip clip:clips){if(!clip.queued)continue;uploadingId=clip.id;syncStatus="Sending securely";uploadClip(c,clip,run);syncStatus="Segments confirmed";break;}}catch(Exception e){syncStatus="Waiting for Wi-Fi or private storage";}finally{uploadingId="";sending.set(false);schedule(c);}},"audio-immediate-transfer").start();
    }
    static String token(Context c)throws Exception{
        String sealed=c.getSharedPreferences("audio_journal_sync",Context.MODE_PRIVATE).getString("audio_writer_sealed","");
        return sealed.isEmpty()?"":Store.get(c).open(sealed);
    }
    static boolean pairingAvailable(){return ORIGIN.matches("https://[A-Za-z0-9][A-Za-z0-9.-]*\\.[A-Za-z]{2,}")&&!READER_PUBLIC_KEY_DER_BASE64.isEmpty();}
    static void pair(Context c,String writer)throws Exception{
        if(!pairingAvailable()||!writer.matches("[A-Za-z0-9_-]{32,128}"))throw new IOException("Invalid pairing code");
        // Dedicated encrypted preference; token never in app config, logs, or clipboard by the app.
        String sealed=Store.get(c).seal(writer);
        if(!c.getSharedPreferences("audio_journal_sync",Context.MODE_PRIVATE).edit().putString("audio_writer_sealed",sealed).commit())throw new IOException("Could not save pairing");
    }
    static boolean configured(Context c){
        if(!pairingAvailable())return false;
        try{return token(c).matches("[A-Za-z0-9_-]{32,128}");}catch(Exception e){return false;}
    }
    static void schedule(Context c){
        if(!configured(c))return;JobScheduler sched=c.getSystemService(JobScheduler.class);
        if(sched.getPendingJob(JOB)!=null)return;
        try{boolean queued=false;for(AudioJournalStore.Clip clip:AudioJournalStore.clips(c,AudioJournalService.activeId))if(clip.queued){queued=true;break;}
            if(!queued)return;
            sched.schedule(new JobInfo.Builder(JOB,new ComponentName(c,AudioSyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresBatteryNotLow(true)
                .setPersisted(true).setBackoffCriteria(15*60*1000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        }catch(Exception ignored){}
    }
    @Override public boolean onStartJob(JobParameters p){
        if(!configured(this))return false;
        if(activeRun!=null||!sending.compareAndSet(false,true)){new Handler(Looper.getMainLooper()).post(()->jobFinished(p,true));return true;}
        final Run run=new Run();activeRun=run;
        new Thread(()->{
            boolean retry=false;
            try{
                if(!eligible(this))throw new IOException("Deferred");syncStatus="Sending securely";
                List<AudioJournalStore.Clip> clips=AudioJournalStore.clips(this,AudioJournalService.activeId);Collections.reverse(clips);for(AudioJournalStore.Clip clip:clips){
                    if(!clip.queued)continue;
                    uploadingId=clip.id;uploadClip(this,clip,run);uploadingId="";syncStatus="Segments confirmed";
                    // Process oldest first; scheduler cancellation retains unacknowledged segments.
                    if(run.cancelled.get())break;
                }
            }catch(Exception failure){retry=true;syncStatus="Waiting for Wi-Fi or private storage";}finally{uploadingId="";activeRun=null;sending.set(false);if(!run.cancelled.get()){jobFinished(p,retry);new Handler(Looper.getMainLooper()).postDelayed(()->schedule(this),1500);}}
        },"audio-journal-upload").start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){
        Run run=activeRun;if(run!=null){run.cancelled.set(true);HttpURLConnection connection=run.connection;if(connection!=null)connection.disconnect();}return true;
    }
    private static String hex(byte[] bytes){StringBuilder b=new StringBuilder();for(byte x:bytes)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
    private static String digest(byte[] bytes,int n)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");d.update(bytes,0,n);return hex(d.digest());}
    private static boolean eligible(Context context){
        try{
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);NetworkCapabilities cap=cm.getNetworkCapabilities(cm.getActiveNetwork());
            Intent battery=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean unmetered=cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);

            boolean notLow=battery!=null&&!battery.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW,true);
            return JournalPolicy.mayUpload(true,true,configured(context),unmetered,notLow);
        }catch(Exception e){return false;}
    }
    private static void uploadClip(Context context,AudioJournalStore.Clip clip,Run run)throws Exception{
        if(run.cancelled.get()||!eligible(context))throw new IOException("Paused");
        byte[] der=Base64.decode(READER_PUBLIC_KEY_DER_BASE64,Base64.DEFAULT);
        PublicKey pub=KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        String readerKey=digest(der,der.length);
        File archive=AudioJournalStore.prepareUpload(context,clip.id,readerKey,new JournalCipher.KeyEnvelope(){
            @Override public byte[] wrap(byte[] key)throws Exception{
                Cipher c=Cipher.getInstance("RSA/ECB/OAEPPadding");c.init(Cipher.ENCRYPT_MODE,pub,new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));return c.doFinal(key);
            }
            @Override public byte[] unwrap(byte[] bytes)throws Exception{throw new GeneralSecurityException("Writer cannot decrypt reader envelope");}
        });
        JSONObject meta=AudioJournalStore.readMeta(context,clip.id);if(!meta.optBoolean("queued",false))throw new IOException("Queue revoked");
        String day=meta.getString("local_day");if(!day.matches("20[0-9]{2}-[0-9]{2}-[0-9]{2}"))throw new IOException("Invalid day");
        // Compute the complete ciphertext manifest first. The backend atomically reserves
        // day/active storage and rolling operation budget before any audio bytes are uploaded.
        byte[] block=new byte[CHUNK];MessageDigest whole=MessageDigest.getInstance("SHA-256");
        JSONArray chunks=new JSONArray();long total=0;
        try(InputStream input=new BufferedInputStream(new FileInputStream(archive))){
            int n;
            while((n=readChunk(input,block))>0){
                if(run.cancelled.get()||!eligible(context))throw new IOException("Paused");
                if(total+n>JournalCipher.MAX_AUDIO+65536L)throw new IOException("Archive exceeds limit");
                whole.update(block,0,n);chunks.put(new JSONObject().put("size",n).put("sha256",digest(block,n)));total+=n;
            }
        }
        String sha=hex(whole.digest());
        JSONObject commit=new JSONObject().put("action","reserve").put("clip_id",clip.id).put("day",day).put("started_ms",clip.timestamp)
            .put("duration_ms",clip.durationMs).put("reader_key_id",readerKey).put("archive_sha256",sha).put("bytes",total).put("chunks",chunks);
        if(meta.optBoolean("transient_stream",false)){commit.put("session_id",meta.getString("session_id")).put("segment_index",meta.getInt("segment_index"));}
        if(meta.optBoolean("transient_stream",false)&&chunks.length()==1){
            int n=(int)total;try(InputStream input=new FileInputStream(archive)){new DataInputStream(input).readFully(block,0,n);if(input.read()!=-1||!sha.equals(digest(block,n)))throw new IOException("Segment changed");}
            commit.put("action","segment").put("payload",Base64.encodeToString(block,0,n,Base64.NO_WRAP));
            JSONObject receipt=post(context,run,commit);
            if(!receipt.optBoolean("durable",false)||receipt.optLong("bytes",-1)!=total||!sha.equals(receipt.optString("archive_sha256")))throw new IOException("Receipt not verified");
            AudioJournalStore.markUploaded(context,clip.id,sha);return;
        }
        JSONObject reserve=post(context,run,commit);
        if(!reserve.optBoolean("reserved",false)||!sha.equals(reserve.optString("archive_sha256")))throw new IOException("Cloud budget deferred");
        JSONObject server=post(context,run,new JSONObject().put("action","status").put("clip_id",clip.id).put("day",day));
        Set<String> present=new HashSet<>();JSONArray existing=server.optJSONArray("chunks");
        if(existing!=null)for(int k=0;k<existing.length();k++){JSONObject part=existing.optJSONObject(k);if(part!=null)present.add(part.optInt("index",-1)+":"+part.optInt("size",-1)+":"+part.optString("sha256"));}
        int index=0;
        try(InputStream input=new BufferedInputStream(new FileInputStream(archive))){
            int n;
            while((n=readChunk(input,block))>0){
                if(run.cancelled.get()||!eligible(context))throw new IOException("Paused");
                String hash=digest(block,n);JSONObject expected=chunks.optJSONObject(index);
                if(expected==null||expected.optInt("size")!=n||!hash.equals(expected.optString("sha256")))throw new IOException("Reserved archive changed");
                if(!present.contains(index+":"+n+":"+hash))post(context,run,new JSONObject().put("action","chunk").put("clip_id",clip.id).put("day",day).put("index",index)
                    .put("sha256",hash).put("payload",Base64.encodeToString(block,0,n,Base64.NO_WRAP)));
                index++;
            }
        }
        if(index!=chunks.length()||run.cancelled.get()||!eligible(context))throw new IOException("Paused");
        commit.put("action","commit");
        JSONObject ack=post(context,run,commit);
        if(!sha.equals(ack.optString("archive_sha256")))throw new IOException("Commit not verified");
        AudioJournalStore.markUploaded(context,clip.id,sha);
    }
    private static int readChunk(InputStream input,byte[] block)throws IOException{
        int n=0;while(n<block.length){int got=input.read(block,n,block.length-n);if(got<0)break;if(got==0){int b=input.read();if(b<0)break;block[n++]=(byte)b;}else n+=got;}return n;
    }
    private static JSONObject post(Context context,Run run,JSONObject body)throws Exception{
        if(run.cancelled.get()||!eligible(context))throw new InterruptedIOException("Cancelled");
        HttpURLConnection c=(HttpURLConnection)new URL(ORIGIN+"/api/audio").openConnection();run.connection=c;
        try{
            c.setInstanceFollowRedirects(false);c.setRequestMethod("POST");c.setConnectTimeout(15000);c.setReadTimeout(25000);c.setDoOutput(true);
            c.setRequestProperty("Authorization","Bearer "+token(context));c.setRequestProperty("Content-Type","application/json");
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
            if(bytes.length>4300000)throw new IOException("Request too large");c.setFixedLengthStreamingMode(bytes.length);
            try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            if(c.getResponseCode()!=200)throw new IOException("Private sync deferred");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;while((n=in.read(b))>=0){if(out.size()+n>16384)throw new IOException("Invalid response");out.write(b,0,n);}
                JSONObject response=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));if(!response.optBoolean("ok",false))throw new IOException("Private sync deferred");return response;
            }
        }finally{run.connection=null;c.disconnect();}
    }
}
