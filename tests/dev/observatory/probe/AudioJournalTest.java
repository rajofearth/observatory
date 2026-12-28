package dev.observatory.probe;
import java.io.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;

public final class AudioJournalTest {
 static int count=0;
 static void yes(boolean b,String what){if(!b)throw new AssertionError(what);count++;}
 interface F{void act()throws Exception;}
 static void reject(F f,String what){try{f.act();throw new AssertionError("accepted "+what);}catch(Exception expected){count++;}}
 static JournalCipher.KeyEnvelope local(){
   byte[] wrapping=new byte[32];new SecureRandom().nextBytes(wrapping);
   return new JournalCipher.KeyEnvelope(){
     public byte[] wrap(byte[] k)throws Exception{
       Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(wrapping,"AES"));
       byte[] out=c.doFinal(k);return java.nio.ByteBuffer.allocate(12+out.length).put(c.getIV()).put(out).array();
     }
     public byte[] unwrap(byte[] w)throws Exception{
       Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(wrapping,"AES"),new GCMParameterSpec(128,w,0,12));
       return c.doFinal(w,12,w.length-12);
     }
   };
 }
 static byte[] encrypt(byte[] in,JournalCipher.KeyEnvelope e)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();JournalCipher.encrypt(new ByteArrayInputStream(in),out,e);return out.toByteArray();}
 static byte[] decrypt(byte[] in,JournalCipher.KeyEnvelope e)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();JournalCipher.decrypt(new ByteArrayInputStream(in),out,e);return out.toByteArray();}
 static byte[] rewrap(byte[] in,JournalCipher.KeyEnvelope a,JournalCipher.KeyEnvelope b)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();JournalCipher.rewrap(new ByteArrayInputStream(in),out,a,b);return out.toByteArray();}
 public static void main(String[] args)throws Exception{
   JournalCipher.KeyEnvelope l=local();
   byte[] sample=new byte[JournalCipher.CHUNK*3+153];new Random(41).nextBytes(sample);
   byte[] a=encrypt(sample,l),b=encrypt(sample,l);
   yes(Arrays.equals(sample,decrypt(a,l)),"authenticated roundtrip");
   yes(!Arrays.equals(a,b),"new nonces and keys");
   yes(a.length-sample.length<1000,"small chunk overhead");
   yes(decrypt(encrypt(new byte[0],l),l).length==0,"empty stream framing");
   yes(Arrays.equals(new byte[]{4},decrypt(encrypt(new byte[]{4},l),l)),"single byte framing");
   reject(()->decrypt(a,local()),"wrong wrapping key");
   byte[] changed=a.clone();changed[changed.length/2]^=1;
   reject(()->decrypt(changed,l),"tampered chunk");
   reject(()->decrypt(Arrays.copyOf(a,a.length-1),l),"truncated tag");
   reject(()->decrypt(Arrays.copyOf(a,a.length-20),l),"missing terminal record");
   reject(()->decrypt(Arrays.copyOf(a,a.length+1),l),"trailing data");
   reject(()->decrypt(Arrays.copyOf(a,9),l),"truncated envelope");
   byte[] badHeader=a.clone();badHeader[0]^=1;reject(()->decrypt(badHeader,l),"bad magic");
   KeyPairGenerator k=KeyPairGenerator.getInstance("RSA");k.initialize(2048);KeyPair reader=k.generateKeyPair();
   JournalCipher.KeyEnvelope remote=new JournalCipher.KeyEnvelope(){
     public byte[] wrap(byte[] x)throws Exception{Cipher c=Cipher.getInstance("RSA/ECB/OAEPPadding");c.init(Cipher.ENCRYPT_MODE,reader.getPublic(),new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));return c.doFinal(x);}
     public byte[] unwrap(byte[] x)throws Exception{Cipher c=Cipher.getInstance("RSA/ECB/OAEPPadding");c.init(Cipher.DECRYPT_MODE,reader.getPrivate(),new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));return c.doFinal(x);}
   };
   byte[] r=rewrap(a,l,remote);yes(Arrays.equals(sample,decrypt(r,remote)),"owner reader envelope");
   reject(()->decrypt(r,l),"local envelope cannot unwrap remote");
   reject(()->rewrap(changed,l,remote),"tampered clip cannot be rewrapped");
   long enough=300L*1024*1024;
   yes(JournalPolicy.mayStart(true,true,true,true,false,enough,0),"explicit consent");
   yes(!JournalPolicy.mayStart(false,true,true,true,false,enough,0),"no consent");
   yes(!JournalPolicy.mayStart(true,false,true,true,false,enough,0),"permission blocked");
   yes(!JournalPolicy.mayStart(true,true,false,true,false,enough,0),"missing call guard");
   yes(!JournalPolicy.mayStart(true,true,true,false,false,enough,0),"hidden notification blocked");
   yes(!JournalPolicy.mayStart(true,true,true,true,true,enough,0),"call blocked");
   yes(!JournalPolicy.mayStart(true,true,true,true,false,123,0),"low free space");
   yes(!JournalPolicy.mayStart(true,true,true,true,false,enough,JournalPolicy.MAX_JOURNAL_SPACE),"journal cap");
   yes(!JournalPolicy.shouldStop(true,true,false,false,1000,enough),"normal session");
   yes(JournalPolicy.shouldStop(true,true,true,false,1000,enough),"stop on call");
   yes(JournalPolicy.shouldStop(true,true,false,true,1000,enough),"stop on silenced mic");
   yes(JournalPolicy.shouldStop(false,true,false,false,1000,enough),"stop on permission removal");
   yes(JournalPolicy.shouldStop(true,false,false,false,1000,enough),"stop on guard removal");
   yes(JournalPolicy.shouldStop(true,true,false,false,JournalPolicy.MAX_DURATION_MS,enough),"stop at duration cap");
   yes(JournalPolicy.shouldStop(true,true,false,false,1000,123),"stop on low free space");
   yes(JournalPolicy.mayUpload(true,true,true,true,true),"allowed queue");
   yes(!JournalPolicy.mayUpload(false,true,true,true,true),"don't upload local only");
   yes(!JournalPolicy.mayUpload(true,false,true,true,true),"don't upload incomplete");
   yes(!JournalPolicy.mayUpload(true,true,false,true,true),"don't upload unconfigured");
   yes(!JournalPolicy.mayUpload(true,true,true,false,true),"metered deferred");
   yes(!JournalPolicy.mayUpload(true,true,true,true,false),"low battery deferred");
   if(args.length==1){
     java.nio.file.Path out=java.nio.file.Paths.get(args[0]);java.nio.file.Files.createDirectories(out);
     java.nio.file.Files.write(out.resolve("synthetic-reader.oaj"),r);
     java.nio.file.Files.write(out.resolve("synthetic-expected.bin"),sample);
     String pem="-----BEGIN PRIVATE KEY-----\n"+Base64.getMimeEncoder(64,new byte[]{10}).encodeToString(reader.getPrivate().getEncoded())+"\n-----END PRIVATE KEY-----\n";
     java.nio.file.Files.write(out.resolve("synthetic-reader.pem"),pem.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
   }
   System.out.println(count+" audio journal contract checks passed (synthetic bytes only)");
 }
}
