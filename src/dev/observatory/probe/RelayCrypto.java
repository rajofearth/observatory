package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** End-to-end device transfer wire primitives. No transport or Android dependency. */
final class RelayCrypto {
    static final int CHUNK=1024*1024, META_INDEX=-1;
    static final long MAX_FILE=32L*1024*1024;
    private static final SecureRandom RANDOM=new SecureRandom();
    static final class Peer {
        final String identity,id,name;final PublicKey signing,exchange;
        Peer(String identity,String id,String name,PublicKey signing,PublicKey exchange){
            if(!uuid(identity)||!uuid(id)||name==null||name.trim().isEmpty()||name.length()>80||signing==null||exchange==null)throw new IllegalArgumentException("Invalid device");
            this.identity=identity;this.id=id;this.name=name;this.signing=signing;this.exchange=exchange;
        }
    }
    static final class Identity {
        final Peer peer;final KeyPair signing,exchange;
        Identity(String identity,String id,String name,KeyPair s,KeyPair e){peer=new Peer(identity,id,name,s.getPublic(),e.getPublic());signing=s;exchange=e;}
    }
    static boolean uuid(String value){return value!=null&&value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
    static String newId(){return UUID.randomUUID().toString();}
    static KeyPair pair()throws Exception{KeyPairGenerator g=KeyPairGenerator.getInstance("EC");g.initialize(new ECGenParameterSpec("secp256r1"));return g.generateKeyPair();}
    static Identity identity(String id,String label)throws Exception{return new Identity(id,newId(),label,pair(),pair());}
    static String b64(byte[] b){return Base64.getEncoder().encodeToString(b);}
    static byte[] unb64(String b){return Base64.getDecoder().decode(b);}
    static PublicKey publicKey(String encoded)throws Exception{
        if(encoded==null||encoded.length()>512)throw new GeneralSecurityException("Invalid key");
        PublicKey key=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(unb64(encoded)));
        if(!(key instanceof java.security.interfaces.ECPublicKey))throw new GeneralSecurityException("Unsupported key");
        java.security.spec.ECParameterSpec actual=((java.security.interfaces.ECPublicKey)key).getParams();
        AlgorithmParameters params=AlgorithmParameters.getInstance("EC");params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec expected=params.getParameterSpec(ECParameterSpec.class);
        if(!actual.getCurve().equals(expected.getCurve())||!actual.getGenerator().equals(expected.getGenerator())||!actual.getOrder().equals(expected.getOrder())||actual.getCofactor()!=expected.getCofactor())throw new GeneralSecurityException("Unsupported curve");
        return key;
    }
    static PrivateKey privateKey(String encoded)throws Exception{return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(unb64(encoded)));}
    static JSONObject peerJson(Peer p)throws JSONException{return new JSONObject().put("v",1).put("identity_id",p.identity).put("device_id",p.id).put("name",p.name).put("sign_spki",b64(p.signing.getEncoded())).put("ecdh_spki",b64(p.exchange.getEncoded()));}
    static Peer peer(JSONObject o)throws Exception{if(o.getInt("v")!=1)throw new IOException("Unsupported device profile");return new Peer(o.getString("identity_id"),o.getString("device_id"),o.getString("name"),publicKey(o.getString("sign_spki")),publicKey(o.getString("ecdh_spki")));}
    static JSONObject identityJson(Identity i)throws JSONException{return peerJson(i.peer).put("sign_pkcs8",b64(i.signing.getPrivate().getEncoded())).put("ecdh_pkcs8",b64(i.exchange.getPrivate().getEncoded()));}
    static Identity identity(JSONObject j)throws Exception{Peer p=peer(j);return new Identity(p.identity,p.id,p.name,new KeyPair(p.signing,privateKey(j.getString("sign_pkcs8"))),new KeyPair(p.exchange,privateKey(j.getString("ecdh_pkcs8"))));}
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static String hex(byte[] b){StringBuilder x=new StringBuilder(b.length*2);for(byte a:b){x.append(Character.forDigit((a>>>4)&15,16));x.append(Character.forDigit(a&15,16));}return x.toString();}
    static String hash(byte[] b)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(b));}
    static byte[] random(int n){byte[] b=new byte[n];RANDOM.nextBytes(b);return b;}
    static byte[] key(PrivateKey ours,PublicKey theirs,String id)throws Exception{
        KeyAgreement agreement=KeyAgreement.getInstance("ECDH");agreement.init(ours);agreement.doPhase(theirs,true);byte[] secret=agreement.generateSecret();
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(bytes(id),"HmacSHA256"));byte[] prk=mac.doFinal(secret);Arrays.fill(secret,(byte)0);
        mac.init(new SecretKeySpec(prk,"HmacSHA256"));mac.update(bytes("Observatory-relay-v1"));mac.update((byte)1);byte[] result=mac.doFinal();Arrays.fill(prk,(byte)0);return result;
    }
    private static byte[] crypt(int mode,byte[] key,byte[] prefix,String id,int index,byte[] input)throws Exception{
        if(prefix.length!=8||!uuid(id))throw new GeneralSecurityException("Invalid transfer nonce");
        byte[] nonce=java.nio.ByteBuffer.allocate(12).put(prefix).putInt(index).array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        c.updateAAD(bytes("OBS1\n"+id+"\n"+Integer.toUnsignedLong(index)));return c.doFinal(input);
    }
    static byte[] encrypt(byte[] key,byte[] prefix,String id,int index,byte[] data)throws Exception{return crypt(Cipher.ENCRYPT_MODE,key,prefix,id,index,data);}
    static byte[] decrypt(byte[] key,byte[] prefix,String id,int index,byte[] data)throws Exception{return crypt(Cipher.DECRYPT_MODE,key,prefix,id,index,data);}
    static String sign(PrivateKey k,String domain,JSONObject o)throws Exception{Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(k);sig.update(bytes(domain+"\n"+canonical(o)));return b64(sig.sign());}
    static boolean verify(PublicKey k,String domain,JSONObject o,String signature)throws Exception{Signature sig=Signature.getInstance("SHA256withECDSA");sig.initVerify(k);sig.update(bytes(domain+"\n"+canonical(o)));return sig.verify(unb64(signature));}
    static byte[] requestBytes(String method,String path,long time,String nonce,byte[] body)throws Exception{
        if(!"POST".equals(method)||!"/api/relay".equals(path)||time<=0||nonce==null||!nonce.matches("[0-9a-f]{32}"))throw new GeneralSecurityException("Invalid relay request");
        return bytes("OBS1\n"+method+"\n"+path+"\n"+time+"\n"+nonce+"\n"+hash(body));
    }
    static Map<String,String> requestHeaders(Identity id,long time,String nonce,byte[] body)throws Exception{
        Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(id.signing.getPrivate());s.update(requestBytes("POST","/api/relay",time,nonce,body));
        Map<String,String> h=new LinkedHashMap<>();h.put("X-Obs-Device",id.peer.id);h.put("X-Obs-Time",Long.toString(time));h.put("X-Obs-Nonce",nonce);h.put("X-Obs-Signature",b64(s.sign()));return h;
    }
    static String canonical(Object value)throws JSONException{
        if(value==null||value==JSONObject.NULL)return "null";
        if(value instanceof JSONObject){JSONObject j=(JSONObject)value;List<String> keys=new ArrayList<>();Iterator<String> it=j.keys();while(it.hasNext())keys.add(it.next());Collections.sort(keys);StringBuilder out=new StringBuilder("{");for(String k:keys){if(out.length()>1)out.append(',');out.append(quote(k)).append(':').append(canonical(j.get(k)));}return out.append('}').toString();}
        if(value instanceof JSONArray){JSONArray a=(JSONArray)value;StringBuilder out=new StringBuilder("[");for(int i=0;i<a.length();i++){if(i>0)out.append(',');out.append(canonical(a.get(i)));}return out.append(']').toString();}
        if(value instanceof String)return quote((String)value);
        if(value instanceof Boolean)return value.toString();
        if(value instanceof Number){Number n=(Number)value;long l=n.longValue();if(n.doubleValue()!=l||Math.abs(n.doubleValue())>9007199254740991d)throw new JSONException("Non-canonical number");return Long.toString(l);}
        throw new JSONException("Unsupported value");
    }
    private static String quote(String s){StringBuilder o=new StringBuilder("\"");for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){case '"':o.append("\\\"");break;case '\\':o.append("\\\\");break;case '\b':o.append("\\b");break;case '\f':o.append("\\f");break;case '\n':o.append("\\n");break;case '\r':o.append("\\r");break;case '\t':o.append("\\t");break;default:if(c<32||Character.isSurrogate(c)&&!(Character.isHighSurrogate(c)&&i+1<s.length()&&Character.isLowSurrogate(s.charAt(i+1)))&&!(Character.isLowSurrogate(c)&&i>0&&Character.isHighSurrogate(s.charAt(i-1))))o.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else o.append(c);}}return o.append('"').toString();}
    static JSONObject manifest(String id,Peer from,Peer to,String kind,long now,PublicKey ephemeral,byte[] prefix,byte[] meta,JSONArray chunks)throws Exception{
        if(!from.identity.equals(to.identity)||from.id.equals(to.id)||!uuid(id)||!Arrays.asList("file","audio","stats").contains(kind))throw new GeneralSecurityException("Wrong transfer destination");
        return new JSONObject().put("v",1).put("id",id).put("from",from.id).put("to",to.id).put("kind",kind).put("created_ms",now).put("expires_ms",0)
                .put("ephemeral_spki",b64(ephemeral.getEncoded())).put("nonce_prefix",b64(prefix)).put("meta",b64(meta)).put("chunks",chunks);
    }
}
