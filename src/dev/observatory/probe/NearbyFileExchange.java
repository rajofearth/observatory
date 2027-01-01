package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.util.*;

/** Pure direct file-transfer service. Only an exact previously approved peer can enumerate
 * the files explicitly staged for it. No owner data, general filesystem or controls. */
final class NearbyFileExchange {
    final java.util.function.LongSupplier publication; final NearbyTrust.Pair pair;final File outgoing;final NearbyTrust.Replay replay;
    NearbyFileExchange(NearbyTrust.Pair p,File root,NearbyTrust.Replay seen){this(p,root,seen,()->0L);}
    NearbyFileExchange(NearbyTrust.Pair p,File root,NearbyTrust.Replay seen,java.util.function.LongSupplier epoch){pair=p;outgoing=root;replay=seen;publication=epoch;}
    static final String RESERVED_MEDIA="application/vnd.observatory.media-v1+json",RESERVED_AUDIO="application/vnd.observatory.journal-v1",RESERVED_STATS="application/vnd.observatory.stats-v1+json";
    static boolean ordinaryMime(String mime){return !RESERVED_MEDIA.equals(mime)&&!RESERVED_AUDIO.equals(mime)&&!RESERVED_STATS.equals(mime);}
    RelayFileQueue.Transfer queue(InputStream source,String name,String mime,RelayFileQueue.Progress progress)throws Exception{
        if(!ordinaryMime(mime))throw new SecurityException("Nearby user files only");
        return RelayFileQueue.stageNearby(outgoing,source,name,mime,pair.local,pair.remote,progress);
    }
    private boolean eligible(RelayFileQueue.Transfer t)throws Exception{
        return pair.remote.id.equals(t.to())&&pair.local.peer.id.equals(t.manifest.optString("from"))&&"file".equals(t.manifest.optString("kind"))&&RelayCrypto.verify(pair.local.signing.getPublic(),"OBS1-MANIFEST",t.manifest,t.signature);
    }
    private RelayFileQueue.Transfer exact(String id)throws Exception{
        if(!RelayCrypto.uuid(id))throw new SecurityException("Transfer id");
        for(RelayFileQueue.Transfer t:RelayFileQueue.list(outgoing))if(id.equals(t.id())&&eligible(t))return t;throw new SecurityException("Selected transfer unavailable");
    }
    JSONObject process(JSONObject signed,long now)throws Exception{
        JSONObject b=NearbyTrust.verifyRequest(signed,pair,replay,now);JSONObject data=processVerified(b);if(data.has("payload")){String payload=data.getString("payload");byte[] bytes=RelayCrypto.unb64(payload);data.remove("payload");data.put("payload_bytes",bytes.length).put("payload_sha256",RelayCrypto.hash(bytes));return NearbyTrust.response(pair,b,data).put("chunk_payload",payload);}return NearbyTrust.response(pair,b,data);}
    private JSONObject processVerified(JSONObject b)throws Exception{JSONObject data=b.getJSONObject("data");String op=b.getString("op");
        if("list".equals(op)){RelayPairing.exact(data);long epoch=publication.getAsLong();JSONArray items=new JSONArray();if((epoch&1)==0)for(RelayFileQueue.Transfer t:RelayFileQueue.list(outgoing)){
                if(items.length()>=32)break;if(eligible(t)&&!t.accepted()&&!t.payloadRemoved())items.put(new JSONObject().put("manifest",t.manifest).put("manifest_sig",t.signature).put("manifest_sha256",RelayHttp.hash(t.manifest)));
            }if(publication.getAsLong()!=epoch)items=new JSONArray();return new JSONObject().put("items",items);}
        if("read".equals(op)){RelayPairing.exact(data,"id","index");RelayFileQueue.Transfer t=exact(data.getString("id"));int i=data.getInt("index");if(t.payloadRemoved()||i<0||i>=t.chunks())throw new SecurityException("Chunk unavailable");
            byte[] bytes=t.chunk(i);JSONObject desc=t.manifest.getJSONArray("chunks").getJSONObject(i);if(bytes.length!=desc.getInt("size")||!RelayCrypto.hash(bytes).equals(desc.getString("sha256")))throw new SecurityException("Spool integrity");
            return new JSONObject().put("id",t.id()).put("index",i).put("payload",RelayCrypto.b64(bytes));}
        if("ack".equals(op)){RelayPairing.exact(data,"receipt","receipt_sig");JSONObject receipt=data.getJSONObject("receipt");RelayFileQueue.Transfer t=exact(receipt.getString("id"));RelayFileQueue.acceptReceipt(t,pair.remote,receipt,data.getString("receipt_sig"));return new JSONObject().put("id",t.id()).put("accepted",true);}
        throw new SecurityException("Unsupported file command");
    }
    interface Channel {JSONObject call(JSONObject request)throws Exception;}
    private static JSONObject call(NearbyTrust.Pair pair,Channel client,String op,JSONObject data)throws Exception{JSONObject q=NearbyTrust.request(pair,op,data,System.currentTimeMillis());return NearbyTrust.verifyResponse(pair,q,client.call(q));}
    static List<RelayIncoming.Item> list(NearbyTrust.Pair pair,Channel client)throws Exception{
        JSONObject r=call(pair,client,"list",new JSONObject());RelayPairing.exact(r,"items");JSONArray a=r.getJSONArray("items");if(a.length()>32)throw new IOException("Inbox limit");ArrayList<RelayIncoming.Item> out=new ArrayList<>();Set<String> ids=new HashSet<>();
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);RelayPairing.exact(o,"manifest","manifest_sig","manifest_sha256");RelayIncoming.Item item=RelayIncoming.verifyNearby(o.getJSONObject("manifest"),o.getString("manifest_sig"),o.getString("manifest_sha256"),pair);if(!ids.add(item.id()))throw new SecurityException("Duplicate item");out.add(item);}
        return out;
    }
    static void receive(NearbyTrust.Pair pair,RelayIncoming.Item item,File receipts,RelayIncoming.Destination destination,Channel client,RelayFileQueue.Progress progress)throws Exception{
        receive(pair,item,receipts,destination,client,progress,null,null);
    }
    static void receive(NearbyTrust.Pair pair,RelayIncoming.Item item,File receipts,RelayIncoming.Destination destination,Channel client,RelayFileQueue.Progress progress,File cacheRoot,RelayFileQueue.Progress networkProgress)throws Exception{
        NearbyChunkCache cache=cacheRoot==null?null:new NearbyChunkCache(cacheRoot,item);final long[] network={0};
        RelayIncoming.receiveNearby(item,pair,receipts,destination,(entry,index)->{
            if(cache!=null){byte[] prior=cache.read(index);if(prior!=null)return prior;}
            JSONObject data=new JSONObject().put("id",entry.id()).put("index",index),r=call(pair,client,"read",data);RelayPairing.exact(r,"id","index","payload");
            if(!entry.id().equals(r.getString("id"))||index!=r.getInt("index")||r.getString("payload").length()>NearbyTrust.MAX_WIRE)throw new SecurityException("Wrong chunk");byte[] bytes=RelayCrypto.unb64(r.getString("payload"));if(cache!=null)cache.store(index,bytes);network[0]+=bytes.length;if(networkProgress!=null)networkProgress.bytes(network[0]);return bytes;
        },(entry,signed)->{JSONObject r=call(pair,client,"ack",signed);RelayPairing.exact(r,"id","accepted");if(!entry.id().equals(r.getString("id"))||!r.getBoolean("accepted"))throw new IOException("Receipt confirmation unavailable");},progress);
        if(cache!=null)try{cache.clear();}catch(IOException ignored){/* Signed receipt is durable; encrypted cache cleanup can retry later. */}
    }
}
