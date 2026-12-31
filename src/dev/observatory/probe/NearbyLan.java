package dev.observatory.probe;

import android.content.*;
import android.net.*;
import android.net.nsd.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Android 11 DNS-SD discovery, one bounded resolver at a time. Advertises only
 * while the visible nearby screen is open; no subnet scans or permissions added. */
final class NearbyLan implements AutoCloseable {
    static final String TYPE="_observatory._tcp.";
    static final class Device {final String service,id,label;final InetAddress address;final int port;Device(String service,String id,String label,InetAddress a,int p){this.service=service;this.id=id;this.label=label;address=a;port=p;}}
    interface Changed {void changed();}
    private final NsdManager nsd;private final NearbySocket.Server server;private final RelayCrypto.Identity identity;private final Changed changed;private final InetAddress localAddress;
    private final LinkedHashMap<String,Device> devices=new LinkedHashMap<>();private final Set<String> found=new HashSet<>();private final ArrayDeque<NsdServiceInfo> resolve=new ArrayDeque<>();
    private boolean closed,resolving,advertised,discovering;private String status="Looking for nearby devices";
    private final NsdManager.RegistrationListener registration=new NsdManager.RegistrationListener(){
        public void onServiceRegistered(NsdServiceInfo info){synchronized(NearbyLan.this){if(closed){try{nsd.unregisterService(this);}catch(Exception ignored){}return;}advertised=true;}changed.changed();}
        public void onRegistrationFailed(NsdServiceInfo i,int code){setStatus("Could not advertise on this network");}
        public void onServiceUnregistered(NsdServiceInfo i){}
        public void onUnregistrationFailed(NsdServiceInfo i,int code){}
    };
    private final NsdManager.DiscoveryListener discovery=new NsdManager.DiscoveryListener(){
        public void onDiscoveryStarted(String type){synchronized(NearbyLan.this){if(closed){try{nsd.stopServiceDiscovery(this);}catch(Exception ignored){}return;}discovering=true;}changed.changed();}
        public void onServiceFound(NsdServiceInfo info){synchronized(NearbyLan.this){if(closed||!TYPE.replace(".","").equals(info.getServiceType().replace(".",""))||found.size()>=32||!found.add(info.getServiceName()))return;resolve.addLast(info);next();}}
        public void onServiceLost(NsdServiceInfo info){synchronized(NearbyLan.this){found.remove(info.getServiceName());devices.remove(info.getServiceName());}changed.changed();}
        public void onDiscoveryStopped(String type){}
        public void onStartDiscoveryFailed(String type,int error){setStatus("Nearby discovery unavailable on this network");}
        public void onStopDiscoveryFailed(String type,int error){}
    };
    NearbyLan(Context c,RelayCrypto.Identity identity,NearbySocket.Handler handler,Changed cb)throws Exception{
        this.identity=identity;changed=cb;Context app=c.getApplicationContext();nsd=(NsdManager)app.getSystemService(Context.NSD_SERVICE);if(nsd==null)throw new java.io.IOException("DNS-SD unavailable");
        ConnectivityManager cm=(ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);Network network=cm.getActiveNetwork();NetworkCapabilities nc=network==null?null:cm.getNetworkCapabilities(network);LinkProperties lp=network==null?null:cm.getLinkProperties(network);
        if(nc==null||lp==null||(!nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))throw new java.io.IOException("Connect to Wi-Fi");
        InetAddress address=null;for(LinkAddress a:lp.getLinkAddresses())if(a.getAddress() instanceof Inet4Address&&NearbySocket.local(a.getAddress(),false)){address=a.getAddress();break;}if(address==null)throw new java.io.IOException("Local IPv4 unavailable");localAddress=address;
        server=new NearbySocket.Server(address,false,handler);
        try{NsdServiceInfo info=new NsdServiceInfo();info.setServiceType(TYPE);info.setServiceName("Observatory-"+identity.peer.id.substring(0,8));info.setPort(server.port());info.setAttribute("v","1");info.setAttribute("id",identity.peer.id);info.setAttribute("label",identity.peer.name);nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration);nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,discovery);}catch(Exception e){close();throw e;}
    }
    private static String attr(NsdServiceInfo info,String key){byte[] b=info.getAttributes().get(key);return b==null?"":new String(b,StandardCharsets.UTF_8);}
    private void setStatus(String s){synchronized(this){if(closed)return;status=s;}changed.changed();}
    synchronized String status(){return status;}
    synchronized List<Device> devices(){return new ArrayList<>(devices.values());}
    private synchronized void next(){if(closed||resolving||resolve.isEmpty())return;NsdServiceInfo target=resolve.removeFirst();if(!found.contains(target.getServiceName())){next();return;}resolving=true;
        try{nsd.resolveService(target,new NsdManager.ResolveListener(){
            @Override public void onResolveFailed(NsdServiceInfo i,int e){done(i,null);}
            @Override public void onServiceResolved(NsdServiceInfo i){String id=attr(i,"id"),name=attr(i,"label");InetAddress host=i.getHost();int port=i.getPort();Device d=null;
                if("1".equals(attr(i,"v"))&&RelayCrypto.uuid(id)&&!identity.peer.id.equals(id)&&name.length()>0&&name.length()<=80&&name.equals(RelayFileQueue.name(name))&&NearbySocket.local(host,false)&&!host.equals(localAddress)&&port>0&&port<=65535)d=new Device(i.getServiceName(),id,name,host,port);
                done(i,d);}
            private void done(NsdServiceInfo i,Device d){synchronized(NearbyLan.this){resolving=false;if(!closed&&found.contains(i.getServiceName())&&d!=null)devices.put(i.getServiceName(),d);next();}changed.changed();}
        });}catch(Exception e){resolving=false;next();}
    }
    @Override public void close(){synchronized(this){if(closed)return;closed=true;devices.clear();resolve.clear();found.clear();}server.close();try{nsd.stopServiceDiscovery(discovery);}catch(Exception ignored){}try{nsd.unregisterService(registration);}catch(Exception ignored){}}
}
