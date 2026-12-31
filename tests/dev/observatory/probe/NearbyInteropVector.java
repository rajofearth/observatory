package dev.observatory.probe;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
final class NearbyInteropVector{
 static RelayCrypto.Identity id(JSONObject f,String n,String owner)throws Exception{return new RelayCrypto.Identity(owner,f.getString("id"),n,new KeyPair(RelayCrypto.publicKey(f.getString("sign_spki")),RelayCrypto.privateKey(f.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(f.getString("enc_spki")),RelayCrypto.privateKey(f.getString("enc_private_pkcs8_b64"))));}
 public static void main(String[] args)throws Exception{JSONObject f=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),"UTF-8"));String owner=f.getJSONObject("registry").getJSONObject("registry").getString("owner_id");RelayCrypto.Identity a=id(f.getJSONObject("sender"),"Phone",owner),b=id(f.getJSONObject("receiver"),"Computer",owner);long now=System.currentTimeMillis();
 NearbyTrust.Hello first=NearbyTrust.verifyHello(NearbyTrust.createHello(a,"",now),now),second=NearbyTrust.verifyHello(NearbyTrust.createHello(b,first.nonce(),now),now);NearbyTrust.Pair pa=NearbyTrust.session(a,first,second,now),pb=NearbyTrust.session(b,first,second,now);
 File root=Files.createTempDirectory("nearby-vector-owned-").toFile();try{NearbyFileExchange tx=new NearbyFileExchange(pa,root,new NearbyTrust.Replay());byte[] bytes=RelayCrypto.bytes("Exact synthetic native interoperability\n");RelayFileQueue.Transfer file=tx.queue(new ByteArrayInputStream(bytes),"interop.txt","text/plain",null);JSONObject req=NearbyTrust.request(pb,"read",new JSONObject().put("id",file.id()).put("index",0),now),resp=tx.process(req,now);System.out.println(new JSONObject().put("warning","SYNTHETIC TEST KEYS ONLY").put("at",now).put("sender",f.getJSONObject("sender")).put("receiver",f.getJSONObject("receiver")).put("first",first.signed).put("second",second.signed).put("sas",pa.sas).put("transcript",pa.transcript).put("confirm",NearbyTrust.confirm(pa,true)).put("request",req).put("response",resp).put("manifest",file.manifest).put("manifest_sig",file.signature).put("manifest_sha256",RelayHttp.hash(file.manifest)).put("expected",RelayCrypto.b64(bytes)));}finally{for(File d:root.listFiles()){for(File child:d.listFiles())child.delete();d.delete();}root.delete();}
 }
}
