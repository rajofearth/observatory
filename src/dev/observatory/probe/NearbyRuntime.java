package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Single process owner. UI attaches to snapshots; the already-authorized foreground
 * collector may keep the same transport alive after the sharing Activity closes.
 * No new Android permission, no foreground service start from the background. */
final class NearbyRuntime {
 private static NearbyRuntime singleton;
 static synchronized void collectorState(Context c,boolean running){if(singleton!=null)singleton.collector(running);else if(running&&c.getSharedPreferences("nearby_runtime",Context.MODE_PRIVATE).getBoolean("enabled",false))get(c).collector(true);}
 static synchronized NearbyRuntime get(Context c){if(singleton==null)singleton=new NearbyRuntime(c.getApplicationContext());return singleton;}
 final Context app;
 final NearbyTrustStore trust;
 final NearbyTrust.Replay replay=new NearbyTrust.Replay();
 final NearbyOutboundMeter outboundMeter=new NearbyOutboundMeter();
 final AtomicLong publication=new AtomicLong();
 final NearbyAutoReceive autoReceive=new NearbyAutoReceive();
 final NearbyPresence presence=new NearbyPresence(),tailPresence=new NearbyPresence();
 final NearbyTrust.Replay routeReplay=new NearbyTrust.Replay();
 private volatile NearbyTailnet tailnet;private volatile NearbySocket.Server tailListener;private volatile List<NearbyLan.Device> tailDevices=Collections.emptyList();private volatile Set<InetAddress> tailAllowed=Collections.emptySet();private final Map<String,Long> routeRefresh=new HashMap<>();private volatile long nextTailCheck;
 final ScheduledExecutorService io=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"Nearby-runtime");t.setDaemon(true);return t;});
 final SharedPreferences prefs;
 volatile NearbyLan lan;volatile NearbyPairBroker pairing;volatile RelayCrypto.Identity local;
 volatile NearbyProgress progress;volatile RelayDownloadsDestination.SavedFile lastSaved;
 volatile String status="Nearby unavailable";
 private volatile NearbySocket.Client receiving;
 private volatile Object uiOwner;private volatile boolean collector,enabled;private volatile Runnable listener;
 private NearbyProgress pendingBatch;private String pendingPeer="";private List<String> pendingItems=Collections.emptyList();
 private String networkKey="";private long nextStart;private int retries,cursor;private long nextPoll;private long notifyAt;
 private NearbyRuntime(Context c){app=c;trust=new NearbyTrustStore(c);prefs=c.getSharedPreferences("nearby_runtime",Context.MODE_PRIVATE);enabled=prefs.getBoolean("enabled",false);collector=MotionService.running&&Store.active(c);if(prefs.getBoolean("paused",false))autoReceive.pause();io.scheduleWithFixedDelay(this::tickSafe,0,1200,TimeUnit.MILLISECONDS);}
 String selectedVpn(){return prefs.getString("selected_tailnet_ip","");}
 void selectedVpn(String address){if(!address.isEmpty()&&!"@auto".equals(address))NearbyRoute.address(address);prefs.edit().putString("selected_tailnet_ip",address).remove("confirmed_tailnet_ip").apply();nextTailCheck=0;wake();changed();}
 boolean tailnetReady(){return tailListener!=null;}
 boolean enabled(){return enabled;} boolean background(){return enabled&&collector;}
 boolean active(){return NearbyRunPolicy.active(uiOwner!=null,collector,enabled);}
 synchronized void attach(Object owner,Runnable cb){uiOwner=owner;listener=cb;wake();}
 synchronized void detach(Object owner){if(uiOwner!=owner)return;uiOwner=null;listener=null;if(pairing!=null)pairing.clear();if(!active())interrupt();wake();}
 void collector(boolean running){collector=running;if(!active())interrupt();wake();}
 void enabled(boolean value){enabled=value;prefs.edit().putBoolean("enabled",value).apply();if(!active())interrupt();wake();changed();}
 void paused(boolean value){if(value){autoReceive.pause();interrupt();}else autoReceive.resume();prefs.edit().putBoolean("paused",value).apply();wake();changed();}
 void revoke(String id)throws Exception{if(pairing!=null)pairing.forgetPeer(id);else trust.forget(id);tailAllowed=Collections.emptySet();tailDevices=Collections.emptyList();interrupt();wake();changed();}
 private void interrupt(){NearbySocket.Client c=receiving;if(c!=null)c.close();}
 private void changed(){Runnable cb=listener;if(cb!=null)cb.run();}
 private void wake(){try{io.execute(this::tickSafe);}catch(RejectedExecutionException ignored){}}
 private File outgoing(){return new File(app.getFilesDir(),"nearby-file-outgoing");}
 private String network(){try{ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);Network n=NearbyLan.selectLan(cm);NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);LinkProperties p=n==null?null:cm.getLinkProperties(n);if(caps==null||p==null||(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return "";return n.toString()+":"+p.getLinkAddresses().toString();}catch(Exception e){return "";}}
 private void stopLan(){NearbyLan n=lan;lan=null;if(n!=null)n.close();presence.reset();networkKey="";}
 private void stopTail(){NearbySocket.Server n=tailListener;tailListener=null;if(n!=null)n.close();tailnet=null;tailDevices=Collections.emptyList();tailAllowed=Collections.emptySet();tailPresence.reset();routeRefresh.clear();}
 private void stopNetwork(){stopLan();stopTail();NearbyPairBroker p=pairing;pairing=null;if(p!=null)p.clear();local=null;}
 private void tickSafe(){try{tick();}catch(Exception e){status="Waiting to reconnect";changed();}}
 private NearbySocket.Handler handler(boolean vpn){return new NearbySocket.Handler(){public JSONObject handle(JSONObject q)throws Exception{return serve(q,vpn);}public void sent(JSONObject q,JSONObject r){try{JSONObject b=q.getJSONObject("body");if("read".equals(b.getString("op"))){JSONObject d=r.getJSONObject("body").getJSONObject("data");outboundMeter.sent(d.getString("id"),d.getInt("index"),d.getInt("payload_bytes"),System.nanoTime());}}catch(Exception ignored){}}};}
 private String currentCandidate(){String selection=selectedVpn();return "@auto".equals(selection)?NearbyTailnet.candidate(app):selection;}
 private void refreshTail(long now,Map<String,RelayCrypto.Peer> pins){
  if(now>=nextTailCheck){nextTailCheck=now+5000;String candidateIp=currentCandidate();if("@auto".equals(selectedVpn())&&!candidateIp.equals(prefs.getString("confirmed_tailnet_ip",""))){stopTail();return;}NearbyTailnet candidate=NearbyTailnet.select(app,candidateIp);if(candidate==null){stopTail();return;}
   if(tailnet==null||!candidate.key().equals(tailnet.key())){stopTail();tailnet=candidate;}
   if(tailListener==null)try{tailListener=new NearbySocket.Server(candidate.own,a->tailAllowed.contains(a),handler(true));}catch(Exception ignored){tailnet=null;return;}}
  NearbyTailnet vpn=tailnet;if(vpn==null||tailListener==null)return;
  ArrayList<NearbyLan.Device> ds=new ArrayList<>();Set<InetAddress> allow=new HashSet<>();
  for(RelayCrypto.Peer p:pins.values())try{JSONObject hint=trust.route(p,System.currentTimeMillis());if(hint==null||hint.length()==0)continue;InetAddress a=InetAddress.getByName(NearbyRoute.address(hint.getString("ip")));if(!vpn.permits(a))continue;allow.add(a);ds.add(new NearbyLan.Device("tailnet",p.id,p.name,a,NearbyRoute.PORT));}catch(Exception ignored){}
  tailAllowed=Collections.unmodifiableSet(allow);tailDevices=Collections.unmodifiableList(ds);
 }
 private void tick()throws Exception{
  long now=SystemClock.elapsedRealtime();if(!active()){if(lan!=null||pairing!=null||tailListener!=null)stopNetwork();status="Open Nearby or enable it while tracking runs";return;}
  if(local==null){local=trust.identity();pairing=new NearbyPairBroker(local,trust);}
  Map<String,RelayCrypto.Peer> pins=new LinkedHashMap<>();for(RelayCrypto.Peer p:trust.peers())pins.put(p.id,p);presence.retain(pins.keySet());tailPresence.retain(pins.keySet());routeRefresh.keySet().retainAll(pins.keySet());
  refreshTail(now,pins);
  String network=network();if(network.isEmpty()){if(lan!=null)stopLan();}
  else{if(!network.equals(networkKey)){stopLan();networkKey=network;nextStart=0;retries=0;}
   if(lan==null&&now>=nextStart)try{lan=new NearbyLan(app,local,handler(false),this::changed);retries=0;status="Looking for nearby devices";changed();}
   catch(Exception ex){nextStart=now+Math.min(30000,1000L<<Math.min(5,retries++));}}
  if(lan==null&&tailListener==null){if(!"No Wi-Fi or configured Tailscale route".equals(status)){status="No Wi-Fi or configured Tailscale route";changed();}return;}
  if(now<nextPoll)return;nextPoll=now+1200;
  List<NearbyLan.Device> lanVisible=lan==null?Collections.emptyList():lan.devices();
  ArrayList<NearbyLan.Device> candidates=new ArrayList<>();for(NearbyLan.Device d:lanVisible)if(pins.containsKey(d.id))candidates.add(d);
  for(NearbyLan.Device d:tailDevices){boolean lanOnline=false;for(NearbyLan.Device l:lanVisible)if(l.id.equals(d.id)&&online(l))lanOnline=true;if(!lanOnline)candidates.add(d);}
  if(candidates.isEmpty())return;
  for(int k=0;k<candidates.size();k++){NearbyLan.Device d=candidates.get(Math.floorMod(cursor++,candidates.size()));if(!state(d).due(d.id,endpoint(d),now))continue;probe(d,pins.get(d.id));break;}
 }
 static String endpoint(NearbyLan.Device d){return d.service+"/"+d.address.getHostAddress()+":"+d.port;}
 static boolean vpn(NearbyLan.Device d){return "tailnet".equals(d.service);}
 private NearbyPresence state(NearbyLan.Device d){return vpn(d)?tailPresence:presence;}
 boolean online(NearbyLan.Device d){return state(d).online(d.id,endpoint(d),SystemClock.elapsedRealtime());}
 List<NearbyLan.Device> devices(){LinkedHashMap<String,NearbyLan.Device> found=new LinkedHashMap<>();NearbyLan l=lan;if(l!=null)for(NearbyLan.Device d:l.devices())found.put(d.id,d);for(NearbyLan.Device d:tailDevices){NearbyLan.Device prior=found.get(d.id);if(prior==null||!online(prior)&&online(d))found.put(d.id,d);}return new ArrayList<>(found.values());}
 NearbySocket.Client client(NearbyLan.Device d)throws Exception{if(vpn(d)){NearbyTailnet t=tailnet;if(t==null||!tailAllowed.contains(d.address))throw new IOException("Tailscale endpoint unavailable");return new NearbySocket.Client(d.address,t.own,t.sockets(),a->tailAllowed.contains(a)&&t.permits(a));}return new NearbySocket.Client(d.address,d.port,false);}
 private JSONObject currentHint(long now)throws Exception{NearbyTailnet t=tailnet;String ip=t!=null&&tailListener!=null?t.own.getHostAddress():currentCandidate();if(!ip.isEmpty()&&NearbyTailnet.select(app,ip)==null)ip="";return NearbyRoute.hint(ip,"",now);}
 private JSONObject routeRequest(JSONObject q,boolean vpn)throws Exception{JSONObject b=q.getJSONObject("request").getJSONObject("body");RelayCrypto.Peer peer=trust.known(b.getString("from"));if(peer==null||local==null)throw new SecurityException("Unverified route peer");
  NearbyTrust.Pair pair=NearbyTrust.restored(local,peer);long now=System.currentTimeMillis();JSONObject verified=NearbyRoute.verifyRequest(pair,q,routeReplay,now);
  if(!selectedVpn().isEmpty())trust.rememberRoute(peer,verified.getJSONObject("endpoint"),now);
  return NearbyRoute.answer(pair,verified,currentHint(now),now);
 }
 private void exchangeRoute(NearbyLan.Device d,NearbyTrust.Pair pair){if(selectedVpn().isEmpty()||currentCandidate().isEmpty())return;long now=SystemClock.elapsedRealtime();if(routeRefresh.getOrDefault(d.id,0L)>now)return;routeRefresh.put(d.id,now+(tailListener==null?3500:60000));
  try(NearbySocket.Client socket=client(d)){long wall=System.currentTimeMillis();JSONObject q=NearbyRoute.make(pair,currentHint(wall),wall);JSONObject response=socket.call(q);JSONObject hint=NearbyRoute.verifyAnswer(pair,q,response,System.currentTimeMillis());trust.rememberRoute(pair.remote,hint,System.currentTimeMillis());if(tailListener!=null&&hint.length()!=0)routeRefresh.put(d.id,now+12L*60*60*1000);
   String confirmed=response.getJSONObject("body").getString("confirmed_ip");if("@auto".equals(selectedVpn())&&!confirmed.isEmpty()&&confirmed.equals(currentCandidate())&&hint.length()!=0){NearbyTailnet candidate=NearbyTailnet.select(app,confirmed);if(candidate!=null&&candidate.permits(InetAddress.getByName(NearbyRoute.address(hint.getString("ip"))))){prefs.edit().putString("confirmed_tailnet_ip",confirmed).apply();nextTailCheck=0;}}}catch(Exception ignored){}
 }
 private JSONObject serve(JSONObject q,boolean vpn)throws Exception{
  if(!active()||pairing==null||local==null)throw new SecurityException("Nearby stopped");
  if(q.has("type")){if("route".equals(q.optString("type")))return routeRequest(q,vpn);if(vpn)throw new SecurityException("New device verification requires LAN");if(uiOwner==null)throw new SecurityException("Open Nearby to verify a new device");JSONObject r;String type=q.getString("type");if("hello".equals(type)){RelayPairing.exact(q,"type","hello");r=pairing.hello(q.getJSONObject("hello"),System.currentTimeMillis());}else if("confirm".equals(type)){RelayPairing.exact(q,"type","transcript","confirmation");r=pairing.remoteConfirmation(q.getString("transcript"),q.getJSONObject("confirmation"),System.currentTimeMillis());}else throw new SecurityException("Unsupported operation");changed();return r;}
  JSONObject b=q.getJSONObject("body");RelayCrypto.Peer p=trust.known(b.getString("from"));if(p==null)throw new SecurityException("Unverified peer");
  return new NearbyFileExchange(NearbyTrust.restored(local,p),outgoing(),replay,publication::get).process(q,System.currentTimeMillis());
 }
 private void probe(NearbyLan.Device d,RelayCrypto.Peer peer){String ep=endpoint(d);try(NearbySocket.Client c=client(d)){
   receiving=c;NearbyTrust.Pair pair=NearbyTrust.restored(local,peer);
   List<RelayIncoming.Item> items=NearbyFileExchange.list(pair,c);state(d).success(d.id,ep,SystemClock.elapsedRealtime());status="Connected to "+peer.name+(vpn(d)?" via Tailscale":" via Wi-Fi");changed();exchangeRoute(d,pair);
   if(!autoReceive.paused()&&!items.isEmpty())receive(pair,items.subList(0,Math.min(items.size(),NearbyAutoReceive.MAX_BATCH)),c);
  }catch(Exception e){state(d).failure(d.id,ep,SystemClock.elapsedRealtime());status=autoReceive.paused()?"Receiving paused":"Connection interrupted; retrying";changed();}
  finally{receiving=null;}
 }
 private void requireReceive(NearbyTrust.Pair pair)throws Exception{
  if(!active()||autoReceive.paused())throw new IOException("Receiving paused");
  RelayCrypto.Peer pin=trust.known(pair.remote.id);if(pin==null||!NearbyTrust.same(pin,pair.remote))throw new SecurityException("Trust revoked");
 }
 private void receive(NearbyTrust.Pair pair,List<RelayIncoming.Item> items,NearbySocket.Client c)throws Exception{
  ArrayList<RelayIncoming.Item> remaining=new ArrayList<>(items);NearbyProgress retained=null;if(pendingBatch!=null&&pendingPeer.equals(pair.remote.id)){Map<String,RelayIncoming.Item> byId=new LinkedHashMap<>();for(RelayIncoming.Item i:items)byId.put(i.id()+"/"+i.hash,i);ArrayList<RelayIncoming.Item> exact=new ArrayList<>();for(String id:pendingItems)if(byId.containsKey(id))exact.add(byId.get(id));if(exact.size()==pendingItems.size()&&!exact.isEmpty()){remaining=exact;retained=pendingBatch;}pendingBatch=null;pendingItems=Collections.emptyList();pendingPeer="";}
  ArrayList<NearbyProgress.FileSize> sizes=new ArrayList<>();for(RelayIncoming.Item i:remaining){RelayIncoming.Meta m=RelayIncoming.metadata(i,pair.local);sizes.add(new NearbyProgress.FileSize(m.name,m.length));}
  NearbyProgress batch=retained==null?new NearbyProgress(sizes,System.nanoTime()):retained;if(retained!=null)batch.resume(System.nanoTime());progress=batch;status="Receiving from "+pair.remote.name;changed();int count=0;
  try{for(RelayIncoming.Item item:remaining){requireReceive(pair);RelayIncoming.Meta meta=RelayIncoming.metadata(item,pair.local);long need=NearbyAutoReceive.requiredSpace(meta.length);if(app.getFilesDir().getUsableSpace()<need||new StatFs(Environment.getExternalStorageDirectory().getPath()).getAvailableBytes()<need){paused(true);throw new IOException("Not enough free space");}
   batch.begin(System.nanoTime());final long[] prior={0};RelayDownloadsDestination dst=new RelayDownloadsDestination(app);
   NearbyFileExchange.receive(pair,item,new File(app.getFilesDir(),"nearby-file-receipts"),dst,q->{requireReceive(pair);return c.call(q);},n->{try{requireReceive(pair);}catch(Exception e){throw new IllegalStateException(e);}batch.verified(n,System.nanoTime());if(n==meta.length)batch.verifying(System.nanoTime());if(SystemClock.elapsedRealtime()-notifyAt>500){notifyAt=SystemClock.elapsedRealtime();changed();}},new File(app.getFilesDir(),"nearby-file-cache"),n->{long delta=n-prior[0];prior[0]=n;batch.networkDelta(delta,System.nanoTime());});
   if(batch.view(System.nanoTime()).phase==NearbyProgress.Phase.TRANSFERRING){batch.verified(meta.length,System.nanoTime());batch.verifying(System.nanoTime());}batch.confirmed(System.nanoTime());count++;
   RelayDownloadsDestination.SavedFile saved=dst.savedFile(meta);if(saved!=null)lastSaved=saved;
  }}catch(Exception e){batch.pause(System.nanoTime());pendingBatch=batch;pendingPeer=pair.remote.id;ArrayList<String> ids=new ArrayList<>();for(int i=count;i<remaining.size();i++){RelayIncoming.Item item=remaining.get(i);ids.add(item.id()+"/"+item.hash);}pendingItems=ids;throw e;}finally{progress=null;if(count>0){status=count+" file(s) saved · receipts confirmed";notifySaved(count);}changed();}
 }
 private void notifySaved(int n){try{NotificationManager manager=app.getSystemService(NotificationManager.class);NotificationChannel channel=new NotificationChannel("observatory_nearby","Nearby files",NotificationManager.IMPORTANCE_DEFAULT);manager.createNotificationChannel(channel);PendingIntent open=PendingIntent.getActivity(app,43,new Intent(app,NearbyTransferActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);manager.notify(749,new Notification.Builder(app,"observatory_nearby").setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(n+" file(s) received").setContentText("Saved to Downloads / Observatory-saves").setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build());}catch(Exception ignored){}}
}
