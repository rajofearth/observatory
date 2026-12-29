package dev.observatory.probe;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.StatFs;
import android.util.Base64;
import android.security.keystore.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Independent from telemetry, history backup, clipboard, gallery and normal sync. */
final class AudioJournalStore {
    private static final String ID="[0-9]{13}-[a-f0-9]{32}";
    static File dir(Context c)throws IOException{
        File d=new File(c.getNoBackupFilesDir(),"audio-journal");if(!d.isDirectory()&&!d.mkdirs())throw new IOException("Storage unavailable");return d;
    }
    static long free(Context c)throws IOException{return new StatFs(dir(c).getAbsolutePath()).getAvailableBytes();}
    static long used(Context c)throws IOException{
        long total=0;File[] files=dir(c).listFiles();if(files!=null)for(File f:files)if(f.isFile())total+=f.length();return total;
    }
    static String newId(long time){return time+"-"+UUID.randomUUID().toString().replace("-","");}
    static File file(Context c,String id,String ext)throws IOException{
        if(!id.matches(ID)||!Arrays.asList(".capture",".oaj",".oaj.tmp",".json",".json.tmp",".upload",".upload.tmp",".export").contains(ext))throw new IOException("Invalid clip");
        return new File(dir(c),id+ext);
    }
    static final class Clip{
        final String id;final long timestamp,durationMs,size;final boolean protectedClip,queued,uploaded,transientStream;
        Clip(String id,long timestamp,long durationMs,long size,boolean protectedClip,boolean queued,boolean uploaded,boolean transientStream){this.id=id;this.timestamp=timestamp;this.durationMs=durationMs;this.size=size;this.protectedClip=protectedClip;this.queued=queued;this.uploaded=uploaded;this.transientStream=transientStream;}
    }
    private static final String WRAP_KEY="observatory-audio-journal-wrap-v1";
    private static synchronized SecretKey wrapKey()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(WRAP_KEY)){
            KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(WRAP_KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }return (SecretKey)ks.getKey(WRAP_KEY,null);
    }
    static void markLocalCapture(Context c,String id,String sessionId,int index)throws Exception{
        if(!AudioJournalProtocol.id(id)||!AudioJournalProtocol.id(sessionId)||index<0||index>4095)throw new IOException("Invalid capture metadata");
        writeMeta(c,id,new JSONObject().put("transient_stream",false).put("session_id",sessionId).put("segment_index",index).put("queued",false).put("sync_state","capturing").put("timezone",TimeZone.getDefault().getID()));
    }
    static void markTransientCapture(Context c,String id,String sessionId,int index)throws Exception{writeMeta(c,id,new JSONObject().put("transient_stream",true).put("session_id",sessionId).put("segment_index",index).put("queued",false).put("sync_state","capturing"));}
    static void checkKey()throws Exception{if(wrapKey()==null)throw new GeneralSecurityException("No journal key");}
    static JournalCipher.KeyEnvelope localEnvelope(Context c){
        return new JournalCipher.KeyEnvelope(){
            public byte[] wrap(byte[] k)throws Exception{
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,wrapKey());byte[] iv=cipher.getIV();
                if(iv.length!=12)throw new GeneralSecurityException("Invalid nonce");
                byte[] sealed=cipher.doFinal(k);return java.nio.ByteBuffer.allocate(iv.length+sealed.length).put(iv).put(sealed).array();
            }
            public byte[] unwrap(byte[] envelope)throws Exception{
                if(envelope.length!=12+32+16)throw new GeneralSecurityException("Invalid envelope");
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,wrapKey(),new GCMParameterSpec(128,envelope,0,12));
                return cipher.doFinal(envelope,12,envelope.length-12);
            }
        };
    }
    static long validDuration(File raw){
        if(!raw.isFile()||raw.length()<128||raw.length()>JournalCipher.MAX_AUDIO)return 0;
        MediaMetadataRetriever r=new MediaMetadataRetriever();
        try{
            r.setDataSource(raw.getAbsolutePath());String audio=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            String d=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);long ms=Long.parseLong(d);
            return "yes".equals(audio)&&ms>0&&ms<=JournalPolicy.MAX_DURATION_MS+10000L?ms:0;
        }catch(Exception e){return 0;}finally{try{r.release();}catch(Exception ignored){}}
    }
    /** Protect a fully finalized capture; queue only after the encrypted archive is committed. */
    static void protect(Context c,String id,long duration,boolean approvedForUpload)throws Exception{protect(c,id,duration,approvedForUpload,false,"",0);}
    static void protect(Context c,String id,long duration,boolean approvedForUpload,boolean transientStream,String sessionId,int index)throws Exception{
        File raw=file(c,id,".capture"),archive=file(c,id,".oaj"),temp=file(c,id,".oaj.tmp");
        if(archive.exists())throw new IOException("Already saved");
        JSONObject captureMeta=readMeta(c,id);String zone=captureMeta.optString("timezone",TimeZone.getDefault().getID());
        if(raw.length()==0||raw.length()>JournalCipher.MAX_AUDIO||duration<=0)throw new IOException("Invalid recording");
        try{
            try(InputStream in=new BufferedInputStream(new FileInputStream(raw));FileOutputStream fos=new FileOutputStream(temp);BufferedOutputStream out=new BufferedOutputStream(fos)){
                JournalCipher.encrypt(in,out,localEnvelope(c));out.flush();fos.getFD().sync();
            }
            if(!temp.renameTo(archive))throw new IOException("Could not commit recording");
            JSONObject meta=new JSONObject().put("duration_ms",duration)
                .put("local_day",AudioJournalProtocol.day(Long.parseLong(id.substring(0,13)),zone))
                .put("timezone",zone)
                .put("sync_state",approvedForUpload?"queued":"local").put("queued",approvedForUpload)
                .put("transient_stream",transientStream).put("session_id",sessionId).put("segment_index",index);
            writeMeta(c,id,meta);syncDirectory(dir(c));syncDirectory(dir(c).getParentFile());
            if(!raw.delete())throw new IOException("Protected but private staging cleanup failed");
        }finally{if(temp.exists())temp.delete();}
    }
    static void markAutoFinalized(Context c,String clip,String scope)throws Exception{
        if(!RelayCrypto.uuid(scope)||!file(c,clip,".oaj").isFile())throw new SecurityException("Finalized clip only");
        JSONObject m=readMeta(c,clip);if(m.optLong("duration_ms",0)<=0||m.optBoolean("queued",false))throw new SecurityException("Finalized local clip only");
        m.put("auto_delivery_grant_id",scope);writeMeta(c,clip,m);syncDirectory(dir(c));
    }
    private static void syncDirectory(File dir)throws Exception{
        java.io.FileDescriptor fd=android.system.Os.open(dir.getAbsolutePath(),android.system.OsConstants.O_RDONLY,0);
        try{android.system.Os.fsync(fd);}finally{android.system.Os.close(fd);}
    }
    private static void writeMeta(Context c,String id,JSONObject meta)throws Exception{
        File f=file(c,id,".json"),tmp=file(c,id,".json.tmp");
        try(FileOutputStream out=new FileOutputStream(tmp)){out.write(meta.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        if(!tmp.renameTo(f))throw new IOException("Could not commit clip metadata");
    }
    static JSONObject readMeta(Context c,String id){
        try{File f=file(c,id,".json");if(f.length()==0||f.length()>10240)return new JSONObject();
            try(InputStream in=new FileInputStream(f)){byte[] b=new byte[(int)f.length()];new DataInputStream(in).readFully(b);return new JSONObject(new String(b,StandardCharsets.UTF_8));}
        }catch(Exception e){return new JSONObject();}
    }
    static List<Clip> clips(Context c,String activeId)throws IOException{
        File[] files=dir(c).listFiles();List<Clip> out=new ArrayList<>();Set<String> found=new HashSet<>();
        if(files==null)return out;
        for(File f:files)if(f.getName().endsWith(".oaj")){
            String id=f.getName().substring(0,f.getName().length()-4);if(!id.matches(ID)||id.equals(activeId))continue;
            JSONObject m=readMeta(c,id);found.add(id);out.add(new Clip(id,Long.parseLong(id.substring(0,13)),m.optLong("duration_ms",0),f.length(),true,m.optBoolean("queued",false),"uploaded".equals(m.optString("sync_state")),m.optBoolean("transient_stream",false)));
        }
        for(File f:files)if(f.getName().endsWith(".capture")){
            String id=f.getName().substring(0,f.getName().length()-8);if(!id.matches(ID)||id.equals(activeId)||found.contains(id))continue;
            out.add(new Clip(id,Long.parseLong(id.substring(0,13)),0,f.length(),false,false,false,readMeta(c,id).optBoolean("transient_stream",false)));
        }
        out.sort((a,b)->Long.compare(b.timestamp,a.timestamp));return out;
    }
    static void export(Context c,String id,OutputStream destination)throws Exception{
        // Validate the entire archive before writing any plaintext to a user-chosen destination.
        File archive=file(c,id,".oaj");
        try(InputStream in=new BufferedInputStream(new FileInputStream(archive))){
            JournalCipher.decrypt(in,new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int n){}},localEnvelope(c));
        }
        try(InputStream in=new BufferedInputStream(new FileInputStream(archive))){
            JournalCipher.decrypt(in,destination,localEnvelope(c));
        }
    }
    /** Fully authenticate the bounded protected clip in memory; no plaintext export file. */
    static byte[] readForPaired(Context c,String id)throws Exception{
        JSONObject m=readMeta(c,id);long duration=m.optLong("duration_ms",0);
        if(duration<1||duration>120000||m.optBoolean("queued",false))throw new IOException("Clip not eligible for paired delivery");
        File archive=file(c,id,".oaj");if(!archive.isFile()||archive.length()>AudioJournalProtocol.MAX_AUDIO+8192+4096)throw new IOException("Protected clip exceeds paired limit");
        class WipeBuffer extends ByteArrayOutputStream{WipeBuffer(int n){super(n);}void wipe(){Arrays.fill(buf,(byte)0);reset();}}
        WipeBuffer bytes=new WipeBuffer((int)Math.min(archive.length(),AudioJournalProtocol.MAX_AUDIO));
        OutputStream bounded=new OutputStream(){public void write(int b)throws IOException{if(bytes.size()>=AudioJournalProtocol.MAX_AUDIO)throw new IOException("Clip limit");bytes.write(b);}public void write(byte[] b,int off,int n)throws IOException{if(n>AudioJournalProtocol.MAX_AUDIO-bytes.size())throw new IOException("Clip limit");bytes.write(b,off,n);}};
        try{
            try(InputStream in=new BufferedInputStream(new FileInputStream(archive))){long size=JournalCipher.decrypt(in,bounded,localEnvelope(c));if(size<1||size!=bytes.size())throw new IOException("Clip verification failed");}
            byte[] data=bytes.toByteArray();try{verifyPairedFormat(data,duration);return data;}catch(Exception bad){Arrays.fill(data,(byte)0);throw bad;}
        }finally{bytes.wipe();}
    }
    /** Verify actual finalized AAC track metadata, not just requested encoder settings. */
    private static void verifyPairedFormat(byte[] data,long durationMs)throws Exception{
        android.media.MediaExtractor extractor=new android.media.MediaExtractor();
        android.media.MediaDataSource source=new android.media.MediaDataSource(){
            public long getSize(){return data.length;}
            public int readAt(long p,byte[] buffer,int offset,int length){if(p<0||p>=data.length)return -1;int n=(int)Math.min(length,data.length-p);System.arraycopy(data,(int)p,buffer,offset,n);return n;}
            public void close(){}
        };
        try{
            extractor.setDataSource(source);if(extractor.getTrackCount()!=1)throw new IOException("Expected one audio track");
            android.media.MediaFormat f=extractor.getTrackFormat(0);
            if(!"audio/mp4a-latm".equals(f.getString(android.media.MediaFormat.KEY_MIME))||f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)!=24000||f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)!=1)throw new IOException("Clip format incompatible with paired journal");
            if(!f.containsKey(android.media.MediaFormat.KEY_DURATION)||Math.abs(f.getLong(android.media.MediaFormat.KEY_DURATION)/1000-durationMs)>1000)throw new IOException("Clip duration incompatible with journal metadata");
        }catch(RuntimeException e){throw new IOException("Could not verify AAC metadata",e);}finally{extractor.release();source.close();}
    }
    /** Produces ciphertext only, wrapped for a separately configured owner-reader key.
     * No network operations or credentials belong to the recorder or this class. */
    static File prepareUpload(Context c,String id,String readerKeyId,JournalCipher.KeyEnvelope reader)throws Exception{
        JSONObject metadata=readMeta(c,id);if(!metadata.optBoolean("queued",false))throw new IOException("Not queued by owner");
        File output=file(c,id,".upload"),tmp=file(c,id,".upload.tmp");if(output.isFile()){if(!readerKeyId.equals(metadata.optString("upload_reader_key_id")))throw new IOException("Reader key changed; review queued clip before retry");return output;}boolean ok=false;
        try{
            try(InputStream in=new BufferedInputStream(new FileInputStream(file(c,id,".oaj")));FileOutputStream fo=new FileOutputStream(tmp);BufferedOutputStream out=new BufferedOutputStream(fo)){
                JournalCipher.rewrap(in,out,localEnvelope(c),reader);out.flush();fo.getFD().sync();
            }metadata.put("upload_reader_key_id",readerKeyId);writeMeta(c,id,metadata);if(!tmp.renameTo(output))throw new IOException("Could not commit encrypted upload");ok=true;return output;
        }finally{if(!ok&&tmp.exists())tmp.delete();}
    }
    static void cleanupReceipts(Context c)throws IOException{
        for(Clip clip:clips(c,AudioJournalService.activeId)){if(!clip.transientStream||!clip.uploaded||clip.queued)continue;JSONObject m=readMeta(c,clip.id);if(!m.optString("uploaded_archive_sha256").matches("[a-f0-9]{64}"))continue;File staged=file(c,clip.id,".upload"),archive=file(c,clip.id,".oaj");if(staged.exists()&&!staged.delete())continue;if(archive.exists()&&!archive.delete())continue;file(c,clip.id,".json").delete();}
    }
    static long streamSpoolBytes(Context c)throws IOException{long total=0;for(Clip clip:clips(c,""))if(clip.transientStream)total+=clip.size+file(c,clip.id,".upload").length();return total;}
    static void markUploaded(Context c,String id,String sha)throws Exception{
        JSONObject meta=readMeta(c,id);
        if(!meta.optBoolean("queued",false))throw new IOException("No queued recording");
        meta.put("queued",false).put("sync_state","uploaded").put("uploaded_archive_sha256",sha);
        writeMeta(c,id,meta);File copy=file(c,id,".upload");if(copy.exists())copy.delete();
        if(meta.optBoolean("transient_stream",false)){if(copy.exists())throw new IOException("Receipt saved; encrypted staging cleanup deferred");File archive=file(c,id,".oaj");long n=archive.length();if(!archive.delete())throw new IOException("Receipt saved; local cleanup deferred");AudioJournalService.acknowledgedBytes+=n;file(c,id,".json").delete();}
    }
    static void cancelQueue(Context c,String id)throws Exception{
        JSONObject meta=readMeta(c,id);if(!meta.optBoolean("queued",false))throw new IOException("Not queued");
        meta.put("queued",false).put("sync_state","local").put("transient_stream",false);writeMeta(c,id,meta);
        File copy=file(c,id,".upload");if(copy.exists()&&!copy.delete())throw new IOException("Could not delete local upload staging");
    }
    static void delete(Context c,String id)throws IOException{
        // No remote deletion is claimed; the prototype never sends audio.
        for(String ext:new String[]{".capture",".oaj",".oaj.tmp",".json",".json.tmp",".upload",".upload.tmp",".export"}){
            File f=file(c,id,ext);if(f.exists()&&!f.delete())throw new IOException("Could not delete clip");
        }
    }
}
