package dev.observatory.probe;

import org.json.*;
import java.net.*;
import java.util.*;
/** Separate signed endpoint capability, never a file protocol command. One fixed
 * listener port, explicit peer pin, exact private VPN address. No address scan. */
final class NearbyRoute {
 static final int PORT=53519;
 static final long LIFETIME=7L*24*60*60*1000;
 static final String REQUEST="OBS-NEARBY-ROUTE-REQUEST-1", RESPONSE="OBS-NEARBY-ROUTE-RESPONSE-1";
 static String address(String s){
  if(s==null||!s.matches("100\\.(?:[0-9]{1,3})\\.[0-9]{1,3}\\.[0-9]{1,3}"))throw new SecurityException("Selected Tailscale address required");
  String[] p=s.split("\\.");int[] oct=new int[4];for(int i=0;i<4;i++){oct[i]=Integer.parseInt(p[i]);if(oct[i]>255||!String.valueOf(oct[i]).equals(p[i]))throw new SecurityException("IPv4 address");}
  if(oct[1]<64||oct[1]>127||oct[1]==100&&(oct[2]==0||oct[2]==100)||oct[1]==115&&(oct[2]==92||oct[2]==93))throw new SecurityException("Reserved or non-tailnet address");
  return s;
 }
 static JSONObject hint(String ip,String dns,long now)throws JSONException{
  if(ip==null||ip.isEmpty())return new JSONObject();
  address(ip);if(!dns.isEmpty()&&!dns.matches("(?=.{1,253}$)[a-z0-9][a-z0-9.-]*\\.ts\\.net"))throw new SecurityException("MagicDNS name");
  return new JSONObject().put("ip",ip).put("dns",dns).put("port",PORT).put("expires",now+LIFETIME);
 }
 static JSONObject validateHint(JSONObject hint,long now)throws Exception{
  if(hint.length()==0)return hint;RelayPairing.exact(hint,"ip","dns","port","expires");
  address(hint.getString("ip"));String dns=hint.getString("dns");
  if(!dns.isEmpty()&&!dns.matches("(?=.{1,253}$)[a-z0-9][a-z0-9.-]*\\.ts\\.net"))throw new SecurityException("MagicDNS");
  long expiry=hint.getLong("expires");if(hint.getInt("port")!=PORT||expiry<now||expiry>now+LIFETIME+NearbyTrust.WINDOW)throw new SecurityException("Endpoint expiry or port");
  return hint;
 }
 static JSONObject make(NearbyTrust.Pair p,JSONObject hint,long now)throws Exception{
  validateHint(hint,now);JSONObject body=new JSONObject().put("v",1).put("from",p.local.peer.id).put("to",p.remote.id).put("nonce",RelayCrypto.hex(RelayCrypto.random(16))).put("time",now).put("endpoint",hint);
  return new JSONObject().put("type","route").put("request",NearbyTrust.signed(body,p.local.signing.getPrivate(),REQUEST));
 }
 static JSONObject verifyRequest(NearbyTrust.Pair p,JSONObject q,NearbyTrust.Replay replay,long now)throws Exception{
  RelayPairing.exact(q,"type","request");if(!"route".equals(q.getString("type")))throw new SecurityException("Route request only");
  JSONObject signed=q.getJSONObject("request");RelayPairing.exact(signed,"body","sig");JSONObject b=signed.getJSONObject("body");RelayPairing.exact(b,"v","from","to","nonce","time","endpoint");
  long t=b.getLong("time");String n=b.getString("nonce");if(b.getInt("v")!=1||!p.remote.id.equals(b.getString("from"))||!p.local.peer.id.equals(b.getString("to"))||t<now-NearbyTrust.WINDOW||t>now+NearbyTrust.WINDOW||!n.matches("[a-f0-9]{32}")||!RelayCrypto.verify(p.remote.signing,REQUEST,b,signed.getString("sig")))throw new SecurityException("Unknown route signer");
  replay.accept(p.remote.id,n,t,now);validateHint(b.getJSONObject("endpoint"),now);return b;
 }
 static JSONObject answer(NearbyTrust.Pair p,JSONObject verified,JSONObject hint,long now)throws Exception{
  return answer(p,verified,hint,"",now);
 }
 static JSONObject answer(NearbyTrust.Pair p,JSONObject verified,JSONObject hint,String confirmedIp,long now)throws Exception{
  validateHint(hint,now);if(!confirmedIp.isEmpty())address(confirmedIp);return NearbyTrust.signed(new JSONObject().put("v",1).put("from",p.local.peer.id).put("to",p.remote.id).put("request_sha256",RelayHttp.hash(verified)).put("endpoint",hint).put("confirmed_ip",confirmedIp),p.local.signing.getPrivate(),RESPONSE);
 }
 static JSONObject verifyAnswer(NearbyTrust.Pair p,JSONObject request,JSONObject response,long now)throws Exception{
  RelayPairing.exact(response,"body","sig");JSONObject b=response.getJSONObject("body");RelayPairing.exact(b,"v","from","to","request_sha256","endpoint","confirmed_ip");
  if(b.getInt("v")!=1||!p.remote.id.equals(b.getString("from"))||!p.local.peer.id.equals(b.getString("to"))||!RelayHttp.hash(request.getJSONObject("request").getJSONObject("body")).equals(b.getString("request_sha256"))||!RelayCrypto.verify(p.remote.signing,RESPONSE,b,response.getString("sig")))throw new SecurityException("Unknown route responder");
  String confirmed=b.getString("confirmed_ip");if(!confirmed.isEmpty()){address(confirmed);JSONObject offered=request.getJSONObject("request").getJSONObject("body").getJSONObject("endpoint");if(!confirmed.equals(offered.optString("ip")))throw new SecurityException("Wrong confirmed endpoint");}
  return validateHint(b.getJSONObject("endpoint"),now);
 }
}
