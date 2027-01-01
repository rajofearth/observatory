package dev.observatory.probe;

import android.content.*;
import android.net.*;
import android.net.nsd.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Android 11 DNS-SD discovery, one bounded resolver at a time. Advertises only
 * while the visible nearby screen is open; no subnet scans or permissions added. */
final class NearbyLan implements AutoCloseable {
    static final String TYPE="_observatory._tcp.",TAG="NearbyLan";
    static final class Device {final String service,id,label;final InetAddress address;final int port;Device(String service,String id,String label,InetAddress a,int p){this.service=service;this.id=id;this.label=label;address=a;port=p;}}
    interface Changed {void changed();}
    private final NsdManager nsd;private final NearbySocket.Server server;private final RelayCrypto.Identity identity;private final Changed changed;private final InetAddress localAddress;private final int prefix;private String ownService;
    private final LinkedHashMap<String,Device> devices=new LinkedHashMap<>();private final NearbyResolveQueue<NsdServiceInfo> resolve=new NearbyResolveQueue<>();
    private final Handler retryHandler=new Handler(Looper.getMainLooper());private final Runnable retry=this::next;
    private boolean closed,advertised,discovering;private String status="Looking for nearby devices";
    private final NsdManager.RegistrationListener registration=new NsdManager.RegistrationListener(){
        public void onServiceRegistered(NsdServiceInfo info){synchronized(NearbyLan.this){if(closed){try{nsd.unregisterService(this);}catch(Exception ignored){}return;}advertised=true;ownService=info.getServiceName();}Log.i(TAG,"DNS-SD registration succeeded");changed.changed();}
        public void onRegistrationFailed(NsdServiceInfo i,int code){Log.w(TAG,"DNS-SD registration failed: "+code);setStatus("Could not advertise on this network");}
        public void onServiceUnregistered(NsdServiceInfo i){}
        public void onUnregistrationFailed(NsdServiceInfo i,int code){}
    };
    private final NsdManager.DiscoveryListener discovery=new NsdManager.DiscoveryListener(){
        public void onDiscoveryStarted(String type){synchronized(NearbyLan.this){if(closed){try{nsd.stopServiceDiscovery(this);}catch(Exception ignored){}return;}discovering=true;}Log.i(TAG,"DNS-SD discovery started");changed.changed();}
        public void onServiceFound(NsdServiceInfo info){synchronized(NearbyLan.this){if(closed||info.getServiceName().equals(ownService))return;if(!NearbyResolveQueue.matchesType(info.getServiceType())){Log.i(TAG,"DNS-SD found unexpected service type");return;}NsdServiceInfo request=new NsdServiceInfo();request.setServiceName(info.getServiceName());request.setServiceType(TYPE);if(!resolve.found(info.getServiceName(),request,SystemClock.elapsedRealtime()))return;Log.i(TAG,"DNS-SD service found");next();}}
        public void onServiceLost(NsdServiceInfo info){synchronized(NearbyLan.this){resolve.lost(info.getServiceName());devices.remove(info.getServiceName());next();}changed.changed();}
        public void onDiscoveryStopped(String type){}
        public void onStartDiscoveryFailed(String type,int error){Log.w(TAG,"DNS-SD discovery failed: "+error);setStatus("Nearby discovery unavailable on this network");}
        public void onStopDiscoveryFailed(String type,int error){}
    };
    NearbyLan(Context c,RelayCrypto.Identity identity,NearbySocket.Handler handler,Changed cb)throws Exception{
        this.identity=identity;changed=cb;Context app=c.getApplicationContext();nsd=(NsdManager)app.getSystemService(Context.NSD_SERVICE);if(nsd==null)throw new java.io.IOException("DNS-SD unavailable");
        ConnectivityManager cm=(ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);Network network=selectLan(cm);NetworkCapabilities nc=network==null?null:cm.getNetworkCapabilities(network);LinkProperties lp=network==null?null:cm.getLinkProperties(network);
        if(nc==null||lp==null||(!nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))throw new java.io.IOException("Connect to Wi-Fi");
        InetAddress address=null;int bits=0;for(LinkAddress a:lp.getLinkAddresses())if(a.getAddress() instanceof Inet4Address&&NearbySocket.local(a.getAddress(),false)&&a.getPrefixLength()>=1&&a.getPrefixLength()<=30){address=a.getAddress();bits=a.getPrefixLength();break;}if(address==null)throw new java.io.IOException("Local IPv4 unavailable");localAddress=address;prefix=bits;ownService=NearbyResolveQueue.sessionName(identity.peer.id,RelayCrypto.hex(RelayCrypto.random(4)));
        server=new NearbySocket.Server(address,false,handler);
        try{NsdServiceInfo info=new NsdServiceInfo();info.setServiceType(TYPE);info.setServiceName(ownService);info.setPort(server.port());info.setAttribute("v","1");info.setAttribute("id",identity.peer.id);info.setAttribute("label",identity.peer.name);nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration);nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,discovery);}catch(Exception e){close();throw e;}
    }
    static Network selectLan(ConnectivityManager cm){Network active=cm.getActiveNetwork();NetworkCapabilities caps=active==null?null:cm.getNetworkCapabilities(active);if(caps!=null&&!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)&&(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return active;
        ArrayList<Network> wifi=new ArrayList<>();for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&!c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))wifi.add(n);}return wifi.size()==1?wifi.get(0):null;}
    private static String attr(NsdServiceInfo info,String key){byte[] b=info.getAttributes().get(key);return b==null?"":new String(b,StandardCharsets.UTF_8);}
    private void setStatus(String s){synchronized(this){if(closed)return;status=s;}changed.changed();}
    synchronized String status(){return status;}
    synchronized List<Device> devices(){LinkedHashMap<String,Device> latest=new LinkedHashMap<>();for(Device d:devices.values())latest.put(d.id,d);return new ArrayList<>(latest.values());}
    private synchronized void next(){
        retryHandler.removeCallbacks(retry);if(closed)return;
        long now=SystemClock.elapsedRealtime();NearbyResolveQueue.Entry<NsdServiceInfo> target=resolve.take(now);
        if(target==null){long delay=resolve.delay(now);if(delay!=Long.MAX_VALUE)retryHandler.postDelayed(retry,delay);return;}
        try{nsd.resolveService(target.info,new NsdManager.ResolveListener(){
            @Override public void onResolveFailed(NsdServiceInfo i,int e){Log.w(TAG,"DNS-SD resolution failed: "+e+" (attempt "+target.attempts+")");done(null,true);}
            @Override public void onServiceResolved(NsdServiceInfo i){
                String id=attr(i,"id"),name=attr(i,"label");InetAddress host=i.getHost();int port=i.getPort();
                if(identity.peer.id.equals(id)){done(null,false);return;}
                boolean fields="1".equals(attr(i,"v"))&&RelayCrypto.uuid(id)&&name.length()>0&&name.length()<=80&&name.equals(RelayFileQueue.name(name));
                boolean endpoint=NearbyResolveQueue.sameLink(localAddress,host,prefix)&&NearbySocket.local(host,false)&&port>0&&port<=65535;
                if(fields&&endpoint){Log.i(TAG,"DNS-SD peer resolved");done(new Device(target.name,id,name,host,port),false);}
                else{Log.w(TAG,"DNS-SD incomplete or rejected hint: fields="+fields+" IPv4="+(host instanceof Inet4Address)+" endpoint="+endpoint);done(null,true);}
            }
            private void done(Device d,boolean again){synchronized(NearbyLan.this){if(closed)return;if(resolve.complete(target,again,SystemClock.elapsedRealtime())&&d!=null)devices.put(target.name,d);next();}changed.changed();}
        });}catch(Exception e){Log.w(TAG,"DNS-SD resolve invocation failed");resolve.complete(target,true,SystemClock.elapsedRealtime());next();}
    }
    @Override public void close(){synchronized(this){if(closed)return;closed=true;devices.clear();resolve.clear();retryHandler.removeCallbacks(retry);}server.close();try{nsd.stopServiceDiscovery(discovery);}catch(Exception ignored){}try{nsd.unregisterService(registration);}catch(Exception ignored){}}
}
