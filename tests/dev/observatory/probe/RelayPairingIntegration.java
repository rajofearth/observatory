package dev.observatory.probe;
import org.json.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Cross-language short-lived owner invitation and exact approval. Synthetic only. */
public final class RelayPairingIntegration {
    static JSONObject read(String path)throws Exception{return new JSONObject(new String(Files.readAllBytes(Paths.get(path)),StandardCharsets.UTF_8));}
    static void write(String path,JSONObject data)throws Exception{Files.write(Paths.get(path),RelayCrypto.bytes(RelayCrypto.canonical(data)));}
    static void reject(Test step)throws Exception{try{step.run();throw new AssertionError("Invalid input accepted");}catch(SecurityException expected){}}
    interface Test {void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        String dir=args[1];long now=System.currentTimeMillis();
        RelayPairing.Offer offer=RelayPairing.offer(read(dir+"/offer.json"),now);
        if("candidate".equals(args[0])){
            RelayCrypto.Identity phone=RelayCrypto.identity(RelayCrypto.newId(),"Synthetic mobile");reject(()->RelayPairing.candidate(offer,phone,"incorrect",now));reject(()->RelayPairing.offer(offer.signed,offer.expires+1));
            RelayPairing.Candidate c=RelayPairing.candidate(offer,phone,offer.fingerprint,now);write(dir+"/identity.json",RelayCrypto.identityJson(phone));write(dir+"/candidate.json",c.request);write(dir+"/fingerprint.json",new JSONObject().put("fingerprint",c.fingerprint));
        }else{
            RelayCrypto.Identity phone=RelayCrypto.identity(read(dir+"/identity.json"));RelayRegistry registry=RelayPairing.approval(offer,phone,read(dir+"/approval.json"),now);
            if(!registry.ownerId.equals(offer.owner)||!registry.own(phone).send)throw new AssertionError("Approval");
            RelayEndpoint ep=RelayEndpoint.parse(read(dir+"/endpoint.json"),registry,now);
            if(!"/api/v1/relay".equals(ep.path)||!ep.origin.equals("https://synthetic-fixture.vercel.app"))throw new AssertionError("Endpoint");
            reject(()->RelayEndpoint.parse(read(dir+"/bad-endpoint.json"),registry,now));
            reject(()->RelayEndpoint.parse(read(dir+"/expired.json"),registry,now));
            JSONObject tamper=read(dir+"/endpoint.json");tamper.getJSONObject("endpoint").put("origin","https://another-fixture.vercel.app");reject(()->RelayEndpoint.parse(tamper,registry,now));
            System.out.println("Actual Node owner invitation, Java ECDSA+ECDH candidate proof, approved signed registry, endpoint signature and rejection: PASS");
        }
    }
}
