package dev.observatory.probe;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Explicit worker actions only. Signed, encrypted control messages are not ordinary inbox files. */
final class MediaBrowseController {
    static final int MAX_PER_RUN=5;
    private static final java.util.concurrent.atomic.AtomicBoolean processing=new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.function.BooleanSupplier enabled;
    private void active()throws Exception{if(!enabled.getAsBoolean())throw new InterruptedIOException("Media session stopped");MediaBrowseStore.current(app,scope);}
    private final Context app;private final MediaBrowseStore.Scope scope;private final RelayCrypto.Identity identity;private final RelayRegistry.Device desktop;private final RelayMobileSession relay;
    MediaBrowseController(Context c)throws Exception{this(c,()->true);}
    MediaBrowseController(Context c,java.util.function.BooleanSupplier enabled)throws Exception{
        this.enabled=enabled;
        app=c.getApplicationContext();scope=MediaBrowseStore.load(app);identity=RelayLocal.identity(app);RelayRegistry r=RelayLocal.registry(app);
        if(scope==null||identity==null||r==null)throw new SecurityException("No active media grant");
        desktop=r.devices.get(scope.grant.to);if(desktop==null||desktop.revoked)throw new SecurityException("Desktop unavailable");relay=RelayMobileSession.connected(app);
    }
    private RelayFileQueue.Transfer stage(JSONObject doc)throws Exception{
        active();JSONObject signed=MediaBrowseProtocol.sign(doc,identity);
        return RelayFileQueue.stageMedia(new File(app.getFilesDir(),"device-transfers"),new ByteArrayInputStream(RelayCrypto.bytes(RelayCrypto.canonical(signed))),MediaBrowseProtocol.name(doc),identity,desktop.peer,scope.grant.id,doc.getLong("expires_ms"));
    }
    boolean publish()throws Exception{RelayFileQueue.Transfer t=stage(scope.grant.document());return relay.retry(t,null);}
    /** Local revocation is effective first. A signed notice carries only previously shared opaque IDs. */
    static String revoke(Context c)throws Exception{
        MediaBrowseStore.Scope previous=null;try{previous=MediaBrowseStore.load(c);}catch(Exception ignored){}
        MediaBrowseStore.revoke(c); // local access must be removed even if owner registry is unreadable
        if(previous==null)return "Access revoked locally.";
        RelayCrypto.Identity local;RelayRegistry registry;try{local=RelayLocal.identity(c);registry=RelayLocal.registry(c);}catch(Exception ignored){return "Access revoked locally.";}
        if(local==null||registry==null)return "Access revoked locally.";
        RelayRegistry.Device peer=registry.devices.get(previous.grant.to);if(peer==null||peer.revoked||!peer.receive)return "Access revoked locally.";
        long now=System.currentTimeMillis();JSONObject notice=MediaBrowseProtocol.base("revoke",RelayCrypto.newId(),previous.grant.id,local.peer.id,peer.peer.id,now,now+MediaBrowseProtocol.REQUEST_MS);
        JSONObject signed=MediaBrowseProtocol.sign(notice,local);RelayFileQueue.Transfer queued;
        try{queued=RelayFileQueue.stage(new File(c.getFilesDir(),"device-transfers"),new ByteArrayInputStream(RelayCrypto.bytes(RelayCrypto.canonical(signed))),MediaBrowseProtocol.name(notice),MediaBrowseProtocol.MIME,"file",local,peer.peer,null);}
        catch(Exception e){return "Access revoked locally. Desktop grant expires; notification could not be queued.";}
        try{boolean received=RelayMobileSession.connected(c).retry(queued,null);return received?"Access revoked. Desktop confirmed the notice.":"Access revoked locally; signed desktop notification submitted.";}
        catch(Exception e){return "Access revoked locally. Signed desktop notification queued.";}
    }
    private File controls()throws IOException{File dir=new File(new File(app.getFilesDir(),"media-control-inbox"),scope.grant.id);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Media inbox unavailable");return dir;}
    private File controlFile(String id)throws Exception{if(!RelayCrypto.uuid(id))throw new SecurityException("Invalid ID");return new File(controls(),id+".sealed");}
    private final class ControlDestination implements RelayIncoming.Destination {
        final RelayIncoming.Item item;final File target;ByteArrayOutputStream bytes;boolean durable=false;
        ControlDestination(RelayIncoming.Item i)throws Exception{item=i;target=controlFile(i.id());}
        public OutputStream openNew(RelayIncoming.Meta m,String id)throws Exception{
            if(!MediaBrowseProtocol.MIME.equals(m.mime)||m.length<=0||m.length>MediaBrowseProtocol.MAX_REQUEST||target.exists())throw new IOException("Invalid or already stored control");
            bytes=new ByteArrayOutputStream((int)m.length);return new FilterOutputStream(bytes){@Override public void write(byte[] b,int off,int len)throws IOException{if(bytes.size()+len>MediaBrowseProtocol.MAX_REQUEST)throw new IOException("Control limit");out.write(b,off,len);}};
        }
        public void finish(RelayIncoming.Meta m)throws Exception{
            byte[] data=bytes.toByteArray();RelayIncoming.verifyReadback(new ByteArrayInputStream(data),m);
            JSONObject signed=new JSONObject(new String(data,java.nio.charset.StandardCharsets.UTF_8));JSONObject doc=MediaBrowseProtocol.verify(signed,desktop.peer,identity,System.currentTimeMillis());
            if(!"request".equals(doc.getString("type"))||!MediaBrowseProtocol.name(doc).equals(m.name)||!scope.grant.permits(doc.getString("from"),doc.getString("scope"),doc.getString("op"),System.currentTimeMillis()))throw new SecurityException("Not approved request");
            active();File tmp=File.createTempFile("media-control-",".partial",controls());
            try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(RelayCrypto.bytes(Store.get(app).seal(RelayCrypto.canonical(signed))));out.getFD().sync();}Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);durable=true;}finally{tmp.delete();}
        }
        public void abort(){/* No existing file is touched. A partial temp is always removed above. */}
    }
    private JSONObject readControl(File f)throws Exception{
        byte[] raw=RelayHttp.bounded(new FileInputStream(f),32768);
        JSONObject signed=new JSONObject(Store.get(app).open(new String(raw,java.nio.charset.StandardCharsets.UTF_8)));JSONObject d=MediaBrowseProtocol.verify(signed,desktop.peer,identity,System.currentTimeMillis());
        if(!"request".equals(d.getString("type"))||!scope.grant.permits(d.getString("from"),d.getString("scope"),d.getString("op"),System.currentTimeMillis()))throw new SecurityException("Scope denied");return d;
    }
    private JSONObject result(JSONObject request)throws Exception{
        active();if(System.currentTimeMillis()>=request.getLong("expires_ms"))throw new SecurityException("Request expired");String op=request.getString("op"),status="ok";JSONObject a=request.getJSONObject("args"),data=new JSONObject();
        try{boolean list="list".equals(op);
            if(list&&a.has("folder_id")&&!scope.grant.ops.contains("navigate"))throw new SecurityException("Folder navigation not granted");
            MediaBrowseStore.Snapshot snapshot=list?MediaBrowseStore.snapshot(app,scope,a.isNull("folder_id")?null:a.getString("folder_id"),a.isNull("cursor")):MediaBrowseStore.snapshotForItem(app,scope,a.getString("item_id"));
            if("list".equals(op))data=snapshot.catalog.page(a.isNull("cursor")?null:a.getString("cursor"),a.getInt("limit"));
            else if("thumbnail".equals(op))data=MediaBrowseStore.thumbnail(app,scope,snapshot,a.getString("item_id"),a.getString("revision"));
            else data=MediaBrowseStore.range(app,scope,snapshot,a.getString("item_id"),a.getString("revision"),a.getLong("offset"),a.getInt("length"));
        }catch(FileNotFoundException e){status="not_found";}catch(SecurityException e){status="stale";}catch(IOException e){status="unsupported";}
        active();return MediaBrowseProtocol.response(request,scope.grant,status,data,System.currentTimeMillis());
    }
    /** Processes bounded batch only after owner presses "Respond to requests". Never automatically scans/serves. */
    int process()throws Exception{if(!processing.compareAndSet(false,true))return 0;try{return processOnce();}finally{processing.set(false);}}
    private int processOnce()throws Exception{
        active();int accepted=0,processed=0;
        File[] existing=controls().listFiles((d,n)->n.endsWith(".sealed"));int count=existing==null?0:existing.length;if(count>1000)throw new IOException("Media inbox limit");
        for(RelayIncoming.Item item:relay.inbox()){
            active();
            if(count+accepted>=1000||accepted>=MAX_PER_RUN||!desktop.peer.id.equals(item.sender.peer.id)||!"file".equals(item.manifest.getString("kind")))continue;
            RelayIncoming.Meta meta=relay.metadata(item);if(!MediaBrowseProtocol.MIME.equals(meta.mime)||meta.length>MediaBrowseProtocol.MAX_REQUEST)continue;
            File local=controlFile(item.id());
            try{relay.receiveMediaControl(item,scope,new ControlDestination(item),this::active);}catch(Exception e){if(!local.isFile())continue;}
            if(local.isFile())accepted++;
        }
        File[] pending=controls().listFiles((d,n)->n.endsWith(".sealed"));if(pending==null)return 0;Arrays.sort(pending,Comparator.comparingLong(File::lastModified).reversed());
        int examined=0;for(File file:pending){if(processed>=MAX_PER_RUN||++examined>30)break;active();JSONObject request;try{request=readControl(file);}catch(Exception bad){continue;}
            if(!MediaBrowseStore.claim(app,scope,request))continue;active();
            // Claim precedes any provider reads. A crash after claim never triggers a duplicate read.
            JSONObject reply=result(request);RelayFileQueue.Transfer t=stage(reply);processed++;
            try{relay.retry(t,null,this::active);}catch(Exception ignored){/* Encrypted response remains queued; only explicit retry or another authorised session may send. */}
        }return processed;
    }
}
