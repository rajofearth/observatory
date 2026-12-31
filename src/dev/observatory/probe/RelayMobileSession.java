package dev.observatory.probe;
import android.content.Context;
import java.io.File;
import java.util.List;

/** Native worker-side relay entry point. Only available to the isolated loopback QA harness.
 * A future owner-approved TLS channel can replace the fixture factory, not these identity/destination checks.
 */
final class RelayMobileSession implements RelayTransferActivity.Connection {
    private final Context app;private final RelayRegistry registry;private final RelayCrypto.Identity identity;private final RelayHttp http;private final File receipts;private final RelayEndpoint endpoint;
    private RelayMobileSession(Context c,Integer port,RelayHttp.Gate active)throws Exception{
        app=c.getApplicationContext();registry=RelayLocal.registry(app);identity=RelayLocal.identity(app);
        if(registry==null||identity==null)throw new SecurityException("Approved device pairing required");
        registry.own(identity);receipts=new File(app.getFilesDir(),"device-incoming-receipts");
        endpoint=port==null?RelayLocal.endpoint(app):null;if(port==null&&endpoint==null)throw new SecurityException("No owner-approved relay endpoint");
        http=port==null?RelayHttp.approved(endpoint,identity,registry,()->{active.verify();checkCurrent();}):RelayHttp.loopbackForTests(port,identity,registry,()->{active.verify();checkCurrent();});
    }
    static RelayMobileSession loopbackForTests(Context c,int port)throws Exception{return new RelayMobileSession(c,port,()->{});}
    static RelayMobileSession connected(Context c)throws Exception{return new RelayMobileSession(c,null,()->{});}
    static RelayMobileSession connected(Context c,RelayHttp.Gate active)throws Exception{return new RelayMobileSession(c,null,active);}
    private void checkCurrent()throws Exception{
        RelayRegistry r=RelayLocal.registry(app);RelayCrypto.Identity i=RelayLocal.identity(app);
        if(r==null||i==null||!r.fingerprint.equals(registry.fingerprint)||r.version!=registry.version||!i.peer.id.equals(identity.peer.id))throw new SecurityException("Device registry changed. Refresh before transfer.");
        // Same owner/version alone isn't sufficient if local persisted state changes unexpectedly.
        if(!RelayCrypto.canonical(r.signed).equals(RelayCrypto.canonical(registry.signed)))throw new SecurityException("Registry changed");
        r.own(i);if(endpoint!=null){RelayEndpoint current=RelayLocal.endpoint(app);if(current==null||!RelayCrypto.canonical(current.signed).equals(RelayCrypto.canonical(endpoint.signed)))throw new SecurityException("Relay endpoint changed");}
    }
    public List<RelayIncoming.Item> inbox()throws Exception{return http.inbox();}
    public RelayIncoming.Meta metadata(RelayIncoming.Item i)throws Exception{checkCurrent();return RelayIncoming.metadata(i,identity);}
    public boolean retry(RelayFileQueue.Transfer t,RelayFileQueue.Progress p)throws Exception{return retry(t,p,()->{});}
    boolean retry(RelayFileQueue.Transfer t,RelayFileQueue.Progress p,RelayHttp.Gate active)throws Exception{checkCurrent();return http.sendOrPoll(t,p,()->{active.verify();checkCurrent();if("audio".equals(t.manifest.optString("kind"))){AudioJournalProtocol.destination(registry,identity,t.to());if(t.audioClip()==null||t.audioCancelled())throw new SecurityException("No active journal staging authority");}MediaBrowseStore.allowQueued(app,t);});}
    public RelayDownloadsDestination.SavedFile saveFile(RelayIncoming.Item i,RelayFileQueue.Progress progress)throws Exception{
        checkCurrent();RelayIncoming.Meta meta=metadata(i);String mime=meta.mime;if(MediaBrowseProtocol.MIME.equals(mime)||StatsExportProtocol.MIME.equals(mime)||AudioJournalProtocol.MIME.equals(mime))throw new SecurityException("Media controls use dedicated inbox");RelayDownloadsDestination dest=new RelayDownloadsDestination(app);
        try{RelayIncoming.receive(i,identity,registry,receipts,dest,(item,index)->{checkCurrent();return http.read(item,index);},(item,signed)->{checkCurrent();http.acknowledge(item,signed);},progress);return dest.savedFile(meta);}catch(Exception e){if(dest.committed())throw new RelayDownloadsDestination.ReceiptPending(dest.savedFile(meta),e);throw e;}
    }
    /** Explicit user-selected desktop and calendar day only, bounded per action. */
    int receiveStatsDay(String desktop,String day)throws Exception{
        checkCurrent();
        RelayRegistry.Device own=registry.own(identity),peer=registry.devices.get(desktop);
        if(!own.receive||!own.stats||peer==null||peer.revoked||!peer.send||!peer.stats||!"desktop".equals(peer.kind)||peer.peer.id.equals(identity.peer.id)||!day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new SecurityException("Selected summary scope");
        java.time.LocalDate.parse(day);int received=0;
        for(RelayIncoming.Item item:http.inbox()){
            if(received>=8)break;
            checkCurrent();if(!"stats".equals(item.manifest.getString("kind"))||!desktop.equals(item.sender.peer.id))continue;
            RelayIncoming.Meta meta=metadata(item);
            if(!StatsExportProtocol.MIME.equals(meta.mime)||!meta.name.equals("obs-stats-"+day+".json"))continue;
            RelayIncoming.receiveStats(item,identity,registry,new File(app.getFilesDir(),"stats-incoming-receipts"),verified->{
                checkCurrent();if(!day.equals(verified.base.day))throw new SecurityException("Selected summary day changed");
                RelayStatsCache.accept(app,registry,identity,peer,verified);
            },(entry,index)->{checkCurrent();return http.read(entry,index);},(entry,signed)->{checkCurrent();http.acknowledge(entry,signed);});
            received++;
        }
        return received;
    }
    void receiveMediaControl(RelayIncoming.Item i,MediaBrowseStore.Scope scope,RelayIncoming.Destination dest)throws Exception{receiveMediaControl(i,scope,dest,()->{});}
    void receiveMediaControl(RelayIncoming.Item i,MediaBrowseStore.Scope scope,RelayIncoming.Destination dest,RelayHttp.Gate active)throws Exception{
        active.verify();
        checkCurrent();MediaBrowseStore.current(app,scope);if(!scope.grant.to.equals(i.sender.peer.id)||!MediaBrowseProtocol.MIME.equals(metadata(i).mime))throw new SecurityException("Not granted media control");
        RelayIncoming.receive(i,identity,registry,receipts,dest,(item,index)->{active.verify();checkCurrent();MediaBrowseStore.current(app,scope);return http.read(item,index);},(item,signed)->{active.verify();MediaBrowseStore.current(app,scope);http.acknowledge(item,signed);},null);
    }
}
