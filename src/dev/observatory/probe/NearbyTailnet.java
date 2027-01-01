package dev.observatory.probe;

import android.content.*;
import android.net.*;
import java.net.*;
import java.util.*;
import javax.net.SocketFactory;

/** Existing user-selected Tailscale interface only. Android restricts VPN-owner
 * visibility to the owner app, so a signed trusted desktop confirmation of the exact
 * live VPN IP (or explicit user selection) is required. Installed app + live exact VPN address + non-default
 * covered route are all required. No generic recognition of CGNAT networks. */
final class NearbyTailnet {
 final Network network;final InetAddress own;final List<RouteInfo> routes;
 private NearbyTailnet(Network n,InetAddress a,List<RouteInfo> r){network=n;own=a;routes=r;}
 static String candidate(Context app){
  try{app.getPackageManager().getApplicationInfo("com.tailscale.ipn",0);ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);Set<String> found=new HashSet<>();for(Network n:cm.getAllNetworks()){NetworkCapabilities cap=cm.getNetworkCapabilities(n);LinkProperties lp=cm.getLinkProperties(n);if(cap==null||lp==null||!cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;for(LinkAddress a:lp.getLinkAddresses())try{found.add(NearbyRoute.address(a.getAddress().getHostAddress()));}catch(Exception ignored){}}
   return found.size()==1?found.iterator().next():"";
  }catch(Exception e){return "";}
 }
 static NearbyTailnet select(Context app,String selected){
  if(selected==null||selected.isEmpty())return null;
  try{
   NearbyRoute.address(selected);app.getPackageManager().getApplicationInfo("com.tailscale.ipn",0);
   ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);ArrayList<NearbyTailnet> choices=new ArrayList<>();
   for(Network n:cm.getAllNetworks()){NetworkCapabilities caps=cm.getNetworkCapabilities(n);LinkProperties lp=cm.getLinkProperties(n);if(caps==null||lp==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
    for(LinkAddress a:lp.getLinkAddresses())if(a.getAddress() instanceof Inet4Address&&selected.equals(a.getAddress().getHostAddress()))choices.add(new NearbyTailnet(n,a.getAddress(),new ArrayList<>(lp.getRoutes())));
   }
   return choices.size()==1?choices.get(0):null;
  }catch(Exception e){return null;}
 }
 boolean permits(InetAddress remote){
  try{if(remote.equals(own))return false;NearbyRoute.address(remote.getHostAddress());for(RouteInfo r:routes)if(r.getDestination().getPrefixLength()>=10&&r.matches(remote))return true;}catch(Exception ignored){}return false;
 }
 InetAddress resolve(String address,String dns)throws Exception{
  InetAddress exact=InetAddress.getByName(NearbyRoute.address(address));if(!permits(exact))throw new SecurityException("No exact VPN route");
  // A signed MagicDNS hostname may confirm a hint, but cannot substitute a different IP.
  if(!dns.isEmpty()){boolean matched=false;for(InetAddress candidate:network.getAllByName(dns))if(candidate.equals(exact))matched=true;if(!matched)throw new SecurityException("MagicDNS changed");}
  return exact;
 }
 SocketFactory sockets(){return network.getSocketFactory();}
 String key(){return network.toString()+":"+own.getHostAddress();}
}
