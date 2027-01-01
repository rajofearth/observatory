package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Signed incoming file: receipt only after new destination is durable and verified. */
final class RelayIncoming {
    static final int MAX_CHUNK=3*1024*1024;
    static final class Item {
        final JSONObject manifest;final String signature,hash;final long fileLimit;
        Item(JSONObject m,String s,String h,long limit){manifest=m;signature=s;hash=h;fileLimit=limit;}
        String id(){return manifest.optString("id");}
    }
    static final class Meta {
        final String name,mime,hash;final long length;
        Meta(JSONObject m)throws Exception{this(m,RelayCrypto.MAX_FILE);}
        Meta(JSONObject m,long limit)throws Exception{
            name=m.getString("name");mime=m.getString("mime");hash=m.getString("plaintext_sha256");length=m.getLong("plaintext_bytes");
            if(name.isEmpty()||!name.equals(RelayFileQueue.name(name))||name.equals(".")||name.equals("..")||!mime.equals(RelayFileQueue.mime(mime))||!hash.matches("[0-9a-f]{64}")||length<0||length>limit)throw new SecurityException("Unsafe metadata");
        }
        String uniqueName(String id){String suffix="-"+id.substring(0,12);int dot=name.lastIndexOf('.');return dot>0?name.substring(0,dot)+suffix+name.substring(dot):name+suffix;}
    }
    static Item verifyNearby(JSONObject m,String sig,String hash,NearbyTrust.Pair pair)throws Exception{
        String id=m.getString("id"),kind=m.getString("kind");long maxFile=RelayFileQueue.NEARBY_MAX_FILE;
        if(m.getInt("v")!=1||m.getLong("expires_ms")!=0||m.getLong("created_ms")<=0||!RelayCrypto.uuid(id)||!pair.local.peer.id.equals(m.getString("to"))||!pair.remote.id.equals(m.getString("from"))||pair.remote.id.equals(pair.local.peer.id)||!"file".equals(kind)||!RelayHttp.hash(m).equals(hash)||!RelayCrypto.verify(pair.remote.signing,"OBS1-MANIFEST",m,sig))throw new SecurityException("Untrusted transfer");
        RelayCrypto.publicKey(m.getString("ephemeral_spki"));if(RelayCrypto.unb64(m.getString("nonce_prefix")).length!=8||m.getString("meta").length()>21848)throw new SecurityException("Metadata bounds");
        JSONArray a=m.getJSONArray("chunks");long bytes=0;if(a.length()<1||a.length()>1024)throw new SecurityException("Chunk count");
        for(int i=0;i<a.length();i++){JSONObject c=a.getJSONObject(i);int size=c.getInt("size");if(c.getInt("index")!=i||size<16||size>MAX_CHUNK||!c.getString("sha256").matches("[0-9a-f]{64}"))throw new SecurityException("Chunk descriptor");bytes+=size-16;}
        if(bytes>maxFile)throw new IOException("Mobile file limit");Item item=new Item(m,sig,hash,maxFile);Meta meta=metadata(item,pair.local);if(!NearbyFileExchange.ordinaryMime(meta.mime))throw new SecurityException("Reserved payload");return item;
    }
    interface Destination extends AutoCloseable{
        OutputStream openNew(Meta m,String id)throws Exception;void finish(Meta m)throws Exception;void abort();default void close(){}
    }
    interface Source {byte[] read(Item item,int i)throws Exception;}
    interface Ack {void send(Item item,JSONObject signed)throws Exception;}
    private static Meta metadata(Item item,byte[] key,byte[] prefix)throws Exception{return new Meta(new JSONObject(new String(RelayCrypto.decrypt(key,prefix,item.id(),RelayCrypto.META_INDEX,RelayCrypto.unb64(item.manifest.getString("meta"))),java.nio.charset.StandardCharsets.UTF_8)),item.fileLimit);}
    static Meta metadata(Item item,RelayCrypto.Identity i)throws Exception{
        byte[] k=RelayCrypto.key(i.exchange.getPrivate(),RelayCrypto.publicKey(item.manifest.getString("ephemeral_spki")),item.id());
        try{return metadata(item,k,RelayCrypto.unb64(item.manifest.getString("nonce_prefix")));}finally{Arrays.fill(k,(byte)0);}
    }
    private static JSONObject receipt(Item item,RelayCrypto.Identity local)throws Exception{
        JSONObject r=new JSONObject().put("v",1).put("id",item.id()).put("to",local.peer.id).put("manifest_sha256",item.hash).put("received_ms",System.currentTimeMillis());
        return new JSONObject().put("receipt",r).put("receipt_sig",RelayCrypto.sign(local.signing.getPrivate(),"OBS1-RECEIPT",r));
    }
    private static JSONObject readReceipt(File path,Item i,RelayCrypto.Identity local)throws Exception{
        JSONObject s=new JSONObject(new String(RelayHttp.bounded(new FileInputStream(path),16384),java.nio.charset.StandardCharsets.UTF_8)),r=s.getJSONObject("receipt");
        if(r.getInt("v")!=1||!i.id().equals(r.getString("id"))||!i.hash.equals(r.getString("manifest_sha256"))||!local.peer.id.equals(r.getString("to"))||!RelayCrypto.verify(local.signing.getPublic(),"OBS1-RECEIPT",r,s.getString("receipt_sig")))throw new SecurityException("Corrupt receipt");return s;
    }
    private static void save(File dir,File path,JSONObject signed)throws Exception{
        File tmp=File.createTempFile("receipt-",".partial",dir);try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(RelayCrypto.bytes(RelayCrypto.canonical(signed)));out.getFD().sync();}Files.move(tmp.toPath(),path.toPath(),StandardCopyOption.ATOMIC_MOVE);}finally{tmp.delete();}
    }
    static synchronized void receiveNearby(Item i,NearbyTrust.Pair pair,File receipts,Destination dest,Source source,Ack ack,RelayFileQueue.Progress progress)throws Exception{
        Item item=verifyNearby(i.manifest,i.signature,i.hash,pair);receiveVerified(item,pair.local,receipts,dest,source,ack,progress);
    }
    private static void receiveVerified(Item item,RelayCrypto.Identity local,File receipts,Destination dest,Source source,Ack ack,RelayFileQueue.Progress progress)throws Exception{
        if(!"file".equals(item.manifest.getString("kind"))||!NearbyFileExchange.ordinaryMime(metadata(item,local).mime))throw new SecurityException("Nearby ordinary file only");
        if(!receipts.isDirectory()&&!receipts.mkdirs())throw new IOException("Receipt storage unavailable");File saved=new File(receipts,item.id()+".json");
        if(saved.exists()){ack.send(item,readReceipt(saved,item,local));return;}
        if(dest==null)throw new IOException("Select destination first");
        byte[] key=RelayCrypto.key(local.exchange.getPrivate(),RelayCrypto.publicKey(item.manifest.getString("ephemeral_spki")),item.id()),prefix=RelayCrypto.unb64(item.manifest.getString("nonce_prefix"));boolean durable=false;
        try{
            Meta m=metadata(item,key,prefix);if(!NearbyFileExchange.ordinaryMime(m.mime))throw new SecurityException("Reserved payload");long total=0;MessageDigest digest=MessageDigest.getInstance("SHA-256");JSONArray chunks=item.manifest.getJSONArray("chunks");
            try(OutputStream out=dest.openNew(m,item.id())){if(out==null)throw new IOException("Destination unavailable");
                for(int n=0;n<chunks.length();n++){JSONObject d=chunks.getJSONObject(n);byte[] c=source.read(item,n);if(c.length!=d.getInt("size")||!RelayCrypto.hash(c).equals(d.getString("sha256")))throw new SecurityException("Ciphertext mismatch");
                    byte[] p=RelayCrypto.decrypt(key,prefix,item.id(),n,c);try{total+=p.length;if(total>m.length)throw new SecurityException("Plaintext too long");digest.update(p);out.write(p);if(progress!=null)progress.bytes(total);}finally{Arrays.fill(p,(byte)0);}}
                out.flush();}
            if(total!=m.length||!RelayCrypto.hex(digest.digest()).equals(m.hash))throw new SecurityException("Plaintext hash mismatch");
            dest.finish(m);durable=true;JSONObject signed=receipt(item,local);save(receipts,saved,signed);ack.send(item,signed);
        }finally{Arrays.fill(key,(byte)0);if(!durable)dest.abort();dest.close();}
    }
    static void verifyReadback(InputStream input,Meta m)throws Exception{
        if(input==null)throw new IOException("No readback");try(InputStream in=input){MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long n=0;int l;while((l=in.read(b))!=-1){if(l==0)continue;n+=l;if(n>m.length)throw new SecurityException("Destination length");digest.update(b,0,l);}if(n!=m.length||!RelayCrypto.hex(digest.digest()).equals(m.hash))throw new SecurityException("Destination readback mismatch");}
    }
}
