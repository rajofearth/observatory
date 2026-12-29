package dev.observatory.probe;

import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;

/** v1 signed HTTP adapter. Literal loopback only in this isolated lab. */
final class RelayHttp implements RelayFileQueue.Transport {
    private static final int MAX_WIRE=4_300_000;
    private final URL url;private final RelayCrypto.Identity local;private final RelayRegistry registry;private final Gate gate;
    interface Gate {void verify()throws Exception;}
    private RelayHttp(URL endpoint,RelayCrypto.Identity i,RelayRegistry r,Gate g)throws Exception{
        url=endpoint;local=i;registry=r;gate=g;r.own(i);
        if(!r.ownerId.equals(i.peer.identity))throw new SecurityException("Owner mismatch");
    }
    static RelayHttp loopbackForTests(int port,RelayCrypto.Identity i,RelayRegistry r,Gate g)throws Exception{if(port<1||port>65535)throw new IllegalArgumentException("Port");return new RelayHttp(new URL("http://127.0.0.1:"+port+"/api/relay"),i,r,g);}
    static RelayHttp approved(RelayEndpoint channel,RelayCrypto.Identity i,RelayRegistry r,Gate g)throws Exception{
        RelayEndpoint verified=RelayEndpoint.parse(channel.signed,r,System.currentTimeMillis());return new RelayHttp(verified.url(),i,r,g);
    }
    static byte[] bounded(InputStream source,int max)throws IOException{
        if(source==null)throw new IOException("Missing stream");
        try(InputStream in=source;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){if(n==0)continue;total+=n;if(total>max)throw new IOException("Wire size");out.write(b,0,n);}return out.toByteArray();}
    }
    private JSONObject call(JSONObject req)throws Exception{
        gate.verify();registry.own(local);byte[] body=RelayCrypto.bytes(RelayCrypto.canonical(req));if(body.length>MAX_WIRE)throw new IOException("Request bound");
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);c.setConnectTimeout(8000);c.setReadTimeout(12000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
        c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Accept","application/json");
        for(Map.Entry<String,String> e:RelayCrypto.requestHeaders(local,System.currentTimeMillis(),RelayCrypto.hex(RelayCrypto.random(16)),body).entrySet())c.setRequestProperty(e.getKey(),e.getValue());
        try{try(OutputStream out=c.getOutputStream()){out.write(body);}int status=c.getResponseCode();if(status!=200)throw new IOException("Relay response "+status);
            if(c.getContentType()==null||!c.getContentType().toLowerCase(Locale.ROOT).startsWith("application/json")||c.getContentLengthLong()>MAX_WIRE)throw new IOException("Response format");
            JSONObject r=new JSONObject(new String(bounded(c.getInputStream(),MAX_WIRE),java.nio.charset.StandardCharsets.UTF_8));if(!r.optBoolean("ok"))throw new IOException("Relay rejected request");return r;
        }finally{c.disconnect();}
    }
    static String hash(JSONObject m)throws Exception{return RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(m)));}
    private static JSONObject action(String a)throws JSONException{return new JSONObject().put("action",a);}
    private static JSONObject id(String a,String id)throws Exception{if(!RelayCrypto.uuid(id))throw new SecurityException("Transfer ID");return action(a).put("id",id);}
    private RelayRegistry.Device destination(JSONObject m)throws Exception{
        RelayRegistry.Device self=registry.own(local),d=registry.devices.get(m.getString("to"));if(!self.send||d==null||d.revoked||!d.receive||!local.peer.id.equals(m.getString("from"))||("stats".equals(m.getString("kind"))&&(!self.stats||!d.stats)))throw new SecurityException("Destination not approved");return d;
    }
    private static void check(JSONObject r,String id,String sha)throws Exception{
        if(!id.equals(r.getString("id"))||!sha.equals(r.getString("manifest_sha256"))||!Arrays.asList("reserved","committed","acked","cleaning","released").contains(r.getString("state")))throw new SecurityException("Status mismatch");
    }
    private JSONObject reserveResponse(JSONObject m,String sig)throws Exception{
        destination(m);if(!RelayCrypto.verify(local.signing.getPublic(),"OBS1-MANIFEST",m,sig))throw new SecurityException("Manifest signature");
        JSONObject r=call(action("reserve").put("manifest",m).put("manifest_sig",sig));check(r,m.getString("id"),hash(m));return r;
    }
    public void reserve(JSONObject m,String sig)throws Exception{reserveResponse(m,sig);}
    JSONObject status(String id)throws Exception{return call(id("status",id));}
    static Set<Integer> presentIndices(JSONObject r,int max)throws Exception{
        Set<Integer> set=new HashSet<>();JSONArray a=r.getJSONArray("present");if(a.length()>max)throw new SecurityException("Chunk status");
        for(int i=0;i<a.length();i++){int n=a.getInt(i);if(n<0||n>=max||!set.add(n))throw new SecurityException("Chunk index");}return set;
    }
    public Set<Integer> present(String id)throws Exception{return presentIndices(status(id),1024);}
    public void chunk(String id,int i,byte[] bytes)throws Exception{
        if(i<0||i>=1024||bytes.length<16||bytes.length>RelayIncoming.MAX_CHUNK)throw new SecurityException("Chunk bounds");
        JSONObject r=call(id("chunk",id).put("index",i).put("payload",RelayCrypto.b64(bytes)));
        if(!id.equals(r.getString("id"))||r.getInt("index")!=i||!RelayCrypto.hash(bytes).equals(r.getString("sha256")))throw new SecurityException("Chunk response mismatch");
    }
    public void commit(String id)throws Exception{JSONObject r=call(id("commit",id));if(!id.equals(r.getString("id"))||"reserved".equals(r.getString("state")))throw new SecurityException("Commit mismatch");}
    /** Reserve repeats safely after interrupted requests, then reuses backend present indices. */
    synchronized boolean sendOrPoll(RelayFileQueue.Transfer t,RelayFileQueue.Progress progress)throws Exception{return sendOrPoll(t,progress,()->{});}
    synchronized boolean sendOrPoll(RelayFileQueue.Transfer t,RelayFileQueue.Progress progress,Gate allowance)throws Exception{
        allowance.verify();
        RelayRegistry.Device to=destination(t.manifest);String id=t.id(),hash=hash(t.manifest);
        if(t.accepted()){
            JSONObject stored=new JSONObject(new String(bounded(new FileInputStream(new File(t.dir,"receipt.json")),16384),java.nio.charset.StandardCharsets.UTF_8));
            RelayFileQueue.acceptReceipt(t,to.peer,stored.getJSONObject("receipt"),stored.getString("receipt_sig"));return true;
        }
        JSONObject r=reserveResponse(t.manifest,t.signature);String state=r.getString("state");
        if("reserved".equals(state)){
            Set<Integer> uploaded=presentIndices(r,t.chunks());long bytes=0;JSONArray a=t.manifest.getJSONArray("chunks");
            for(int i=0;i<t.chunks();i++){byte[] b=t.chunk(i);JSONObject d=a.getJSONObject(i);if(d.getInt("index")!=i||d.getInt("size")!=b.length||!RelayCrypto.hash(b).equals(d.getString("sha256")))throw new SecurityException("Local ciphertext damaged");
                if(!uploaded.contains(i)){allowance.verify();chunk(id,i,b);}bytes+=b.length;if(progress!=null)progress.bytes(bytes);}
            allowance.verify();r=call(id("commit",id));check(r,id,hash);state=r.getString("state");
        }
        if("committed".equals(state)){RelayFileQueue.markCommitted(t);return false;}
        if(Arrays.asList("acked","cleaning","released").contains(state)){RelayFileQueue.acceptReceipt(t,to.peer,r.getJSONObject("receipt"),r.getString("receipt_sig"));return true;}
        throw new IOException("Transfer not committed; retained");
    }
    List<RelayIncoming.Item> inbox()throws Exception{
        if(!registry.own(local).receive)throw new SecurityException("Receive scope");
        List<RelayIncoming.Item> items=new ArrayList<>();Set<String> seen=new HashSet<>();String after=null;
        for(int page=0;page<4;page++){JSONObject q=action("inbox");if(after!=null)q.put("after",after);
            JSONObject r=call(q);JSONArray a=r.getJSONArray("items");if(a.length()>50)throw new SecurityException("Inbox page");
            for(int i=0;i<a.length();i++){JSONObject row=a.getJSONObject(i);RelayIncoming.Item item=RelayIncoming.verify(row.getJSONObject("manifest"),row.getString("manifest_sig"),row.getString("manifest_sha256"),local,registry);if(!seen.add(item.id()))throw new SecurityException("Duplicate inbox");items.add(item);}
            if(r.isNull("next_cursor"))return items;String next=r.getString("next_cursor");if(!RelayCrypto.uuid(next)||next.equals(after))throw new SecurityException("Inbox cursor");after=next;
        }return items;
    }
    byte[] read(RelayIncoming.Item item,int index)throws Exception{
        JSONObject r=call(id("read",item.id()).put("index",index)),d=item.manifest.getJSONArray("chunks").getJSONObject(index);String encoded=r.getString("payload");
        if(encoded.length()>Math.ceil(RelayIncoming.MAX_CHUNK/3d)*4)throw new SecurityException("Response chunk bound");byte[] b=RelayCrypto.unb64(encoded);
        if(!item.id().equals(r.getString("id"))||index!=r.getInt("index")||!d.getString("sha256").equals(r.getString("sha256"))||d.getInt("size")!=b.length||!RelayCrypto.hash(b).equals(d.getString("sha256")))throw new SecurityException("Ciphertext response mismatch");return b;
    }
    void acknowledge(RelayIncoming.Item item,JSONObject signed)throws Exception{
        JSONObject r=signed.getJSONObject("receipt");String sig=signed.getString("receipt_sig");
        if(!item.id().equals(r.getString("id"))||!item.hash.equals(r.getString("manifest_sha256"))||!local.peer.id.equals(r.getString("to"))||!RelayCrypto.verify(local.signing.getPublic(),"OBS1-RECEIPT",r,sig))throw new SecurityException("Receipt identity");
        JSONObject reply=call(action("ack").put("receipt",r).put("receipt_sig",sig));check(reply,item.id(),item.hash);
        if(!Arrays.asList("acked","cleaning","released").contains(reply.getString("state"))||!RelayCrypto.canonical(r).equals(RelayCrypto.canonical(reply.getJSONObject("receipt")))||!RelayCrypto.verify(local.signing.getPublic(),"OBS1-RECEIPT",r,reply.getString("receipt_sig")))throw new SecurityException("Receipt response mismatch");
    }
}
