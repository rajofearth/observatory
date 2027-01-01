package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Durable ciphertext-only transfer spool and exact authenticated receipt boundary. */
final class RelayFileQueue {
    interface Progress {void bytes(long n);}
    static final long NEARBY_MAX_FILE=256L*1024*1024, NEARBY_MAX_SPOOL=512L*1024*1024;
    static final class Transfer {
        final File dir;final JSONObject manifest;final String signature;
        Transfer(File dir,JSONObject manifest,String signature){this.dir=dir;this.manifest=manifest;this.signature=signature;}
        String id(){return manifest.optString("id");}String to(){return manifest.optString("to");}
        int chunks(){return manifest.optJSONArray("chunks").length();}
        long ciphertextBytes(){long sum=0;JSONArray a=manifest.optJSONArray("chunks");for(int i=0;i<a.length();i++)sum+=a.optJSONObject(i).optLong("size");return sum;}
        boolean accepted(){return new File(dir,"receipt.json").isFile();}
        boolean payloadRemoved(){return new File(dir,"payload-removed").isFile();}
        byte[] chunk(int i)throws IOException{return read(new File(dir,i+".bin"),RelayCrypto.CHUNK+16);}
    }
    static String name(String value){
        if(value==null||value.trim().isEmpty())return "Shared file";
        if(value.length()>240){int end=240;if(Character.isHighSurrogate(value.charAt(end-1)))end--;value=value.substring(0,end);}
        String s=value.replaceAll("[\\\\/\\p{Cntrl}<>:\"|?*\u202a-\u202e\u2066-\u2069]","_").trim().replaceAll("[. ]+$","");
        if(s.isEmpty()||s.equals(".")||s.equals(".."))s="Shared file";
        String lower=s.toLowerCase(Locale.ROOT);
        if(lower.matches("(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?")||lower.equals(".receive.lock")||lower.startsWith(".observatory-")||lower.startsWith(".incoming-"))s="_"+s;
        while(s.length()>0&&RelayCrypto.bytes(s).length>240)s=s.substring(0,s.offsetByCodePoints(s.length(),-1));
        s=s.replaceAll("[. ]+$","");return s.isEmpty()?"Shared file":s;
    }
    static String mime(String value){return value!=null&&value.matches("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")&&value.length()<=100?value:"application/octet-stream";}
    private static void write(File file,byte[] bytes)throws IOException{try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);out.getFD().sync();}}
    private static byte[] read(File f,int max)throws IOException{
        if(!f.isFile()||f.length()>max)throw new IOException("Invalid queue file");try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){if(n==0)continue;total+=n;if(total>max)throw new IOException("Queue file too large");out.write(b,0,n);}return out.toByteArray();}
    }
    private static void remove(File dir){File[] a=dir.listFiles();if(a!=null)for(File f:a)if(f.isFile())f.delete();dir.delete();}
    private static long spool(File root){long n=0;File[] dirs=root.listFiles();if(dirs!=null)for(File dir:dirs){File[] files=dir.listFiles();if(files!=null)for(File f:files)n+=f.length();}return n;}
    static synchronized Transfer stageNearby(File root,InputStream source,String name,String mime,RelayCrypto.Identity from,RelayCrypto.Peer to,Progress progress)throws Exception{
        if(!NearbyFileExchange.ordinaryMime(mime))throw new SecurityException("Nearby ordinary file only");
        return stageWithLimit(root,source,name,mime,from,to,progress);
    }
    private static Transfer stageWithLimit(File root,InputStream source,String name,String mime,RelayCrypto.Identity from,RelayCrypto.Peer to,Progress progress)throws Exception{
        final long maxFile=NEARBY_MAX_FILE,maxSpool=NEARBY_MAX_SPOOL;
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Could not open encrypted queue");
        long usedSpool=spool(root);long available=Math.max(0,maxSpool-usedSpool-1024*1024);if(available<=0)throw new IOException("Local transfer queue is full.");
        String id=RelayCrypto.newId();File partial=new File(root,id+".partial"),finalDir=new File(root,id);if(!partial.mkdir())throw new IOException("Could not stage transfer");
        KeyPair ephemeral=RelayCrypto.pair();byte[] key=RelayCrypto.key(ephemeral.getPrivate(),to.exchange,id),prefix=RelayCrypto.random(8);
        boolean done=false;try{
            JSONArray chunks=new JSONArray();MessageDigest digest=MessageDigest.getInstance("SHA-256");long total=0;byte[] buf=new byte[RelayCrypto.CHUNK];int index=0;
            for(;;){int used=0;while(used<buf.length){int n=source.read(buf,used,buf.length-used);if(n<0)break;if(n==0)continue;used+=n;}
                if(used==0){if(index==0)throw new IOException("Empty files are not supported.");break;}
                total+=used;if(total>maxFile||total>available)throw new IOException("File exceeds the transfer or remaining queue limit.");
                byte[] plain=Arrays.copyOf(buf,used);digest.update(plain);byte[] cipher=RelayCrypto.encrypt(key,prefix,id,index,plain);Arrays.fill(plain,(byte)0);
                write(new File(partial,index+".bin"),cipher);chunks.put(new JSONObject().put("index",index).put("size",cipher.length).put("sha256",RelayCrypto.hash(cipher)));index++;
                if(progress!=null)progress.bytes(total);if(used<buf.length)break;
            }
            Arrays.fill(buf,(byte)0);
            JSONObject meta=new JSONObject().put("name",name(name)).put("mime",mime(mime)).put("plaintext_bytes",total).put("plaintext_sha256",RelayCrypto.hex(digest.digest()));
            byte[] encryptedMeta=RelayCrypto.encrypt(key,prefix,id,RelayCrypto.META_INDEX,RelayCrypto.bytes(RelayCrypto.canonical(meta)));
            JSONObject manifest=RelayCrypto.manifest(id,from.peer,to,"file",System.currentTimeMillis(),ephemeral.getPublic(),prefix,encryptedMeta,chunks);
            String signature=RelayCrypto.sign(from.signing.getPrivate(),"OBS1-MANIFEST",manifest);
            write(new File(partial,"manifest.json"),RelayCrypto.bytes(RelayCrypto.canonical(manifest)));write(new File(partial,"manifest.sig"),RelayCrypto.bytes(signature));
            Files.move(partial.toPath(),finalDir.toPath(),StandardCopyOption.ATOMIC_MOVE);done=true;
            return new Transfer(finalDir,manifest,signature);
        }finally{Arrays.fill(key,(byte)0);if(!done)remove(partial);}
    }
    static List<Transfer> list(File root)throws Exception{
        List<Transfer> out=new ArrayList<>();File[] dirs=root.listFiles();if(dirs==null)return out;
        for(File d:dirs)if(d.isDirectory()&&RelayCrypto.uuid(d.getName())){try{JSONObject m=new JSONObject(new String(read(new File(d,"manifest.json"),65536),java.nio.charset.StandardCharsets.UTF_8));if(!d.getName().equals(m.getString("id")))continue;String sig=new String(read(new File(d,"manifest.sig"),1024),java.nio.charset.StandardCharsets.UTF_8);out.add(new Transfer(d,m,sig));}catch(Exception ignored){}}
        out.sort((a,b)->Long.compare(b.manifest.optLong("created_ms"),a.manifest.optLong("created_ms")));return out;
    }
    static boolean verifiedReceipt(Transfer t,RelayCrypto.Peer peer){
        if(!t.accepted()||peer==null)return false;
        try{JSONObject signed=new JSONObject(new String(read(new File(t.dir,"receipt.json"),16384),java.nio.charset.StandardCharsets.UTF_8));
            checkReceipt(t,peer,signed.getJSONObject("receipt"),signed.getString("receipt_sig"));return true;}catch(Exception e){return false;}
    }
    /** Explicit post-receipt retention action. Never touches original or destination files. */
    static synchronized void removeAcknowledgedPayload(Transfer t,RelayCrypto.Peer recipient)throws Exception{
        if(!verifiedReceipt(t,recipient))throw new SecurityException("Verified recipient receipt required");
        for(int i=0;i<t.chunks();i++){File f=new File(t.dir,i+".bin");if(f.exists()&&!f.delete())throw new IOException("Could not remove all encrypted chunks");}
        write(new File(t.dir,"payload-removed"),RelayCrypto.bytes("confirmed"));
    }
    private static void checkReceipt(Transfer t,RelayCrypto.Peer recipient,JSONObject receipt,String signature)throws Exception{
        if(receipt.getInt("v")!=1||!t.id().equals(receipt.getString("id"))||!t.to().equals(recipient.id)||!recipient.id.equals(receipt.getString("to"))
             ||!RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(t.manifest))).equals(receipt.getString("manifest_sha256"))
             ||receipt.getLong("received_ms")<=0||!RelayCrypto.verify(recipient.signing,"OBS1-RECEIPT",receipt,signature))throw new SecurityException("Receipt mismatch");
    }
    static void acceptReceipt(Transfer t,RelayCrypto.Peer recipient,JSONObject receipt,String signature)throws Exception{
        checkReceipt(t,recipient,receipt,signature);
        // Receipt itself is durable. Payload retained locally; deletion/retention is a separate user policy.
        File p=new File(t.dir,"receipt.partial"),f=new File(t.dir,"receipt.json");write(p,RelayCrypto.bytes(new JSONObject().put("receipt",receipt).put("receipt_sig",signature).toString()));Files.move(p.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
}
