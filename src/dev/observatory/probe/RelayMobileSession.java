package dev.observatory.probe;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.util.List;

/** Native worker-side relay entry point. Only available to the isolated loopback QA harness.
 * A future owner-approved TLS channel can replace the fixture factory, not these identity/destination checks.
 */
final class RelayMobileSession {
    private final Context app;private final RelayRegistry registry;private final RelayCrypto.Identity identity;private final RelayHttp http;private final File receipts;
    private RelayMobileSession(Context c,int port)throws Exception{
        app=c.getApplicationContext();registry=RelayLocal.registry(app);identity=RelayLocal.identity(app);
        if(registry==null||identity==null)throw new SecurityException("Approved device pairing required");
        registry.own(identity);receipts=new File(app.getFilesDir(),"device-incoming-receipts");
        http=RelayHttp.loopbackForTests(port,identity,registry,this::checkCurrent);
    }
    static RelayMobileSession loopbackForTests(Context c,int port)throws Exception{return new RelayMobileSession(c,port);}
    private void checkCurrent()throws Exception{
        RelayRegistry r=RelayLocal.registry(app);RelayCrypto.Identity i=RelayLocal.identity(app);
        if(r==null||i==null||!r.fingerprint.equals(registry.fingerprint)||r.version!=registry.version||!i.peer.id.equals(identity.peer.id))throw new SecurityException("Device registry changed. Refresh before transfer.");
        // Same owner/version alone isn't sufficient if local persisted state changes unexpectedly.
        if(!RelayCrypto.canonical(r.signed).equals(RelayCrypto.canonical(registry.signed)))throw new SecurityException("Registry changed");
        r.own(i);
    }
    List<RelayIncoming.Item> inbox()throws Exception{return http.inbox();}
    boolean retry(RelayFileQueue.Transfer t,RelayFileQueue.Progress p)throws Exception{checkCurrent();return http.sendOrPoll(t,p);}
    void saveFile(RelayIncoming.Item i,Intent approvedTree,RelayFileQueue.Progress progress)throws Exception{
        checkCurrent();RelaySafDestination dest=approvedTree==null?null:new RelaySafDestination(app,approvedTree);
        RelayIncoming.receive(i,identity,registry,receipts,dest,(item,index)->{checkCurrent();return http.read(item,index);},http::acknowledge,progress);
    }
}
