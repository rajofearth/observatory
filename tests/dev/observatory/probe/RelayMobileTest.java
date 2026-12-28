package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

final class RelayMobileTest {
    static void require(boolean b,String s){if(!b)throw new AssertionError(s);}
    static RelayCrypto.Identity identity(JSONObject fixture,String name,String owner)throws Exception{
        return new RelayCrypto.Identity(owner,fixture.getString("id"),name,
            new KeyPair(RelayCrypto.publicKey(fixture.getString("sign_spki")),RelayCrypto.privateKey(fixture.getString("sign_private_pkcs8_b64"))),
            new KeyPair(RelayCrypto.publicKey(fixture.getString("enc_spki")),RelayCrypto.privateKey(fixture.getString("enc_private_pkcs8_b64"))));
    }
    static void reject(Throwing task)throws Exception{try{task.run();throw new AssertionError("invalid input accepted");}catch(SecurityException|IOException|GeneralSecurityException expected){}}
    interface Throwing{void run()throws Exception;}
    static final class Mock implements RelayFileQueue.Transport {
        Set<Integer> present=new HashSet<>();boolean fail=true,commit=false;int sends;
        public void reserve(JSONObject m,String s){require(m.has("id"),"reserve");}
        public Set<Integer> present(String id){return new HashSet<>(present);}
        public void chunk(String id,int index,byte[] data)throws Exception{if(fail&&index==1)throw new IOException("fixture interruption");present.add(index);sends++;}
        public void commit(String id){commit=true;}
    }
    public static void main(String[] args)throws Exception{
        String text=new String(Files.readAllBytes(Paths.get("tests/fixtures/relay-v1-synthetic.json")),java.nio.charset.StandardCharsets.UTF_8);JSONObject f=new JSONObject(text);
        JSONObject signed=f.getJSONObject("registry"),r=signed.getJSONObject("registry");String owner=r.getString("owner_id"),fp=f.getString("owner_fingerprint");
        RelayRegistry registry=RelayRegistry.parse(signed,fp,0);
        RelayCrypto.Identity sender=identity(f.getJSONObject("sender"),"Synthetic phone",owner),receiver=identity(f.getJSONObject("receiver"),"Synthetic desktop",owner);
        require(registry.own(sender)!=null&&registry.own(receiver)!=null,"signed registry");require(registry.destinations(sender).size()>0,"approved destination");
        reject(()->RelayRegistry.parse(signed,"00",0));reject(()->RelayRegistry.parse(signed,fp,registry.version+1));
        JSONObject request=f.getJSONObject("request"),headers=request.getJSONObject("headers");
        byte[] body=RelayCrypto.unb64(request.getString("body_b64"));long requestTime=Long.parseLong(headers.getString("x-obs-time"));String nonce=headers.getString("x-obs-nonce");
        Signature req=Signature.getInstance("SHA256withECDSA");req.initVerify(sender.peer.signing);req.update(RelayCrypto.requestBytes(request.getString("method"),request.getString("path"),requestTime,nonce,body));require(req.verify(RelayCrypto.unb64(headers.getString("x-obs-signature"))),"Node request signature");
        Map<String,String> generated=RelayCrypto.requestHeaders(sender,requestTime,nonce,body);req.initVerify(sender.peer.signing);req.update(RelayCrypto.requestBytes("POST","/api/relay",requestTime,nonce,body));require(req.verify(RelayCrypto.unb64(generated.get("X-Obs-Signature"))),"Java request signature");
        reject(()->RelayCrypto.requestBytes("POST","/unknown",requestTime,nonce,body));
        JSONObject manifest=f.getJSONObject("manifest");require(RelayCrypto.b64(RelayCrypto.bytes(RelayCrypto.canonical(manifest))).equals(f.getString("manifest_canonical_utf8_b64")),"Node canonical JSON");
        require(RelayCrypto.hash(RelayCrypto.bytes(RelayCrypto.canonical(manifest))).equals(f.getString("manifest_sha256")),"Node manifest hash");
        require(RelayCrypto.verify(sender.peer.signing,"OBS1-MANIFEST",manifest,f.getString("manifest_sig")),"Node manifest signature");
        String id=manifest.getString("id");byte[] key=RelayCrypto.key(receiver.exchange.getPrivate(),RelayCrypto.publicKey(manifest.getString("ephemeral_spki")),id),prefix=RelayCrypto.unb64(manifest.getString("nonce_prefix"));
        JSONObject meta=new JSONObject(new String(RelayCrypto.decrypt(key,prefix,id,RelayCrypto.META_INDEX,RelayCrypto.unb64(manifest.getString("meta"))),java.nio.charset.StandardCharsets.UTF_8));
        ByteArrayOutputStream output=new ByteArrayOutputStream();JSONArray c=f.getJSONArray("ciphertext_b64");for(int i=0;i<c.length();i++)output.write(RelayCrypto.decrypt(key,prefix,id,i,RelayCrypto.unb64(c.getString(i))));
        require(Arrays.equals(output.toByteArray(),RelayCrypto.unb64(f.getString("expected_plaintext_b64"))),"Node ciphertext interoperability");
        require(RelayCrypto.hash(output.toByteArray()).equals(meta.getString("plaintext_sha256")),"metadata digest");Arrays.fill(key,(byte)0);
        require(RelayCrypto.verify(receiver.peer.signing,"OBS1-RECEIPT",f.getJSONObject("receipt"),f.getString("receipt_sig")),"Node receipt signature");
        require(RelayFileQueue.name("CON.txt").equals("_CON.txt")&&RelayFileQueue.name("unsafe:a|b.png").equals("unsafe_a_b.png")&&RelayCrypto.bytes(RelayFileQueue.name(String.join("",Collections.nCopies(200,"Δ")))).length<=240,"portable bounded names");
        File root=Files.createTempDirectory("relay-mobile-test").toFile();byte[] data=new byte[RelayCrypto.CHUNK+97];new Random(42).nextBytes(data);
        RelayFileQueue.Transfer transfer=RelayFileQueue.stage(root,new ByteArrayInputStream(data),"fixture/one.bin","application/octet-stream","file",sender,receiver.peer,null);
        require(transfer.chunks()==2&&RelayFileQueue.list(root).size()==1,"durable staged chunks");require(!RelayCrypto.canonical(transfer.manifest).contains("fixture/one"),"name encrypted");
        Mock transport=new Mock();reject(()->RelayFileQueue.send(transfer,transport,null));require(transport.present.size()==1&&!transfer.committed(),"interruption retained");
        transport.fail=false;RelayFileQueue.send(transfer,transport,null);require(transport.sends==2&&transport.commit&&transfer.committed()&&!transfer.accepted(),"resume no duplicate and not delivered");
        File destination=new File(root,"synthetic-output.bin");JSONObject receipt=RelayFileQueue.receiveSynthetic(transfer,sender.peer,receiver,destination);
        require(Arrays.equals(data,Files.readAllBytes(destination.toPath())),"exact receive bytes");
        reject(()->RelayFileQueue.receiveSynthetic(transfer,sender.peer,receiver,destination));
        reject(()->RelayFileQueue.acceptReceipt(transfer,sender.peer,receipt.getJSONObject("receipt"),receipt.getString("receipt_sig")));
        RelayFileQueue.acceptReceipt(transfer,receiver.peer,receipt.getJSONObject("receipt"),receipt.getString("receipt_sig"));require(transfer.accepted(),"durable receipt");
        require(new File(transfer.dir,"0.bin").exists(),"no silent payload deletion");
        byte[] bad=transfer.chunk(0);bad[0]^=1;Files.write(new File(transfer.dir,"0.bin").toPath(),bad);reject(()->RelayFileQueue.receiveSynthetic(transfer,sender.peer,receiver,new File(root,"corrupt.bin")));require(!new File(root,"corrupt.bin").exists(),"tamper destination not written");
        String day="2026-12-28",zone="Asia/Kolkata";long start=java.time.LocalDate.parse(day).atStartOfDay(java.time.ZoneId.of(zone)).toInstant().toEpochMilli();
        JSONObject stats=new JSONObject().put("v",1).put("identity_id",owner).put("device_id",sender.peer.id).put("source_id",RelayCrypto.newId()).put("day",day).put("timezone",zone).put("day_start_ms",start).put("day_end_ms",start+86400000).put("revision",1).put("source_kind","aggregate").put("coverage",new JSONObject().put("observed_ms",3600000).put("unknown_ms",JSONObject.NULL)).put("report",new JSONObject().put("used_ms",100000).put("metric","android_screen").put("idle_ms",JSONObject.NULL).put("locked_ms",JSONObject.NULL)).put("intervals",new JSONArray());
        require(UnifiedStats.parse(stats,owner,sender.peer.id).unknown==null,"unknown not zero");
        reject(()->UnifiedStats.parse(stats,owner,receiver.peer.id));
        stats.getJSONObject("report").put("used_ms",5000000);reject(()->UnifiedStats.parse(stats,owner,sender.peer.id));
        Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(path->{try{Files.delete(path);}catch(Exception ignored){}});
        System.out.println("Relay mobile synthetic cross-language registry/cipher/receipt, resumable queue, tamper, stats coverage checks passed");
    }
}
