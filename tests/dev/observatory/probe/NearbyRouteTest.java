package dev.observatory.probe;
import org.json.*;
public final class NearbyRouteTest{
 interface Check{void run()throws Exception;}
 static void check(boolean v){if(!v)throw new AssertionError();}
 static void reject(Check r)throws Exception{try{r.run();throw new AssertionError("accepted invalid endpoint");}catch(SecurityException expected){}}
 static JSONObject fixture(RelayCrypto.Identity i)throws Exception{return new JSONObject().put("id",i.peer.id).put("sign_private_pkcs8_b64",RelayCrypto.b64(i.signing.getPrivate().getEncoded())).put("sign_spki",RelayCrypto.b64(i.signing.getPublic().getEncoded())).put("enc_private_pkcs8_b64",RelayCrypto.b64(i.exchange.getPrivate().getEncoded())).put("enc_spki",RelayCrypto.b64(i.exchange.getPublic().getEncoded()));}
 static RelayCrypto.Identity fromFixture(JSONObject j)throws Exception{return new RelayCrypto.Identity(j.getString("id"),j.getString("id"),"synthetic",new java.security.KeyPair(RelayCrypto.publicKey(j.getString("sign_spki")),RelayCrypto.privateKey(j.getString("sign_private_pkcs8_b64"))),new java.security.KeyPair(RelayCrypto.publicKey(j.getString("enc_spki")),RelayCrypto.privateKey(j.getString("enc_private_pkcs8_b64"))));}
 public static void main(String[] args)throws Exception{
  if(args.length==2){JSONObject f=new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0])),java.nio.charset.StandardCharsets.UTF_8));check("SYNTHETIC TEST KEYS ONLY".equals(f.getString("warning")));RelayCrypto.Identity a=fromFixture(f.getJSONObject("a")),b=fromFixture(f.getJSONObject("b"));JSONObject nativeResponse=new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[1])),java.nio.charset.StandardCharsets.UTF_8));JSONObject h=NearbyRoute.verifyAnswer(NearbyTrust.restored(a,b.peer),f.getJSONObject("request"),nativeResponse,f.getLong("time"));check("100.70.1.3".equals(h.getString("ip")));check("100.64.1.2".equals(nativeResponse.getJSONObject("body").getString("confirmed_ip")));System.out.println("PASS native C++ → Java signed route response and auto-selection confirmation");return;}
  long now=System.currentTimeMillis();
  RelayCrypto.Identity a=RelayCrypto.identity(RelayCrypto.newId(),"A"),b=RelayCrypto.identity(RelayCrypto.newId(),"B"),c=RelayCrypto.identity(RelayCrypto.newId(),"C");NearbyTrust.Pair ab=NearbyTrust.restored(a,b.peer),ba=NearbyTrust.restored(b,a.peer),ca=NearbyTrust.restored(c,a.peer);
  JSONObject hint=NearbyRoute.hint("100.64.1.2","a.example.ts.net",now);JSONObject req=NearbyRoute.make(ab,hint,now);NearbyTrust.Replay replay=new NearbyTrust.Replay();
  JSONObject verified=NearbyRoute.verifyRequest(ba,req,replay,now);check("100.64.1.2".equals(verified.getJSONObject("endpoint").getString("ip")));
  reject(()->NearbyRoute.verifyRequest(ba,req,replay,now));reject(()->NearbyRoute.verifyRequest(ca,req,new NearbyTrust.Replay(),now));
  JSONObject answer=NearbyRoute.answer(ba,verified,NearbyRoute.hint("100.70.1.3","",now),"100.64.1.2",now);check("100.70.1.3".equals(NearbyRoute.verifyAnswer(ab,req,answer,now).getString("ip")));
  check("100.64.1.2".equals(answer.getJSONObject("body").getString("confirmed_ip")));JSONObject wrong=NearbyRoute.answer(ba,verified,NearbyRoute.hint("100.70.1.3","",now),"100.64.1.5",now);reject(()->NearbyRoute.verifyAnswer(ab,req,wrong,now));
  JSONObject changed=new JSONObject(answer.toString());changed.getJSONObject("body").getJSONObject("endpoint").put("ip","100.70.1.4");reject(()->NearbyRoute.verifyAnswer(ab,req,changed,now));
  reject(()->NearbyRoute.verifyAnswer(ab,req,answer,now+NearbyRoute.LIFETIME+1));reject(()->NearbyRoute.hint("8.8.8.8","",now));reject(()->NearbyRoute.hint("100.100.100.100","",now));reject(()->NearbyRoute.hint("100.64.1.02","",now));reject(()->NearbyRoute.hint("100.64.1.2","evil.example.com",now));reject(()->NearbyTrust.request(ab,"route",new JSONObject(),now));
  if(args.length==1){JSONObject v=new JSONObject().put("warning","SYNTHETIC TEST KEYS ONLY").put("time",now).put("a",fixture(a)).put("b",fixture(b)).put("request",req).put("response",answer);java.nio.file.Files.write(java.nio.file.Paths.get(args[0]),RelayCrypto.bytes(v.toString()));}
  System.out.println("PASS separate signed tailnet endpoint offer, pinned recipient, replay, expiry, tamper and reserved endpoint rejection");
 }
}
