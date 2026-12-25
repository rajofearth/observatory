package dev.observatory.probe;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * Observatory portable backup version 1.
 * Header: 8-byte magic, big-endian version and PBKDF2 iterations, 16-byte salt,
 * 4-byte random nonce prefix. Each frame has a bounded ciphertext length and a
 * unique 96-bit nonce (prefix + big-endian frame ordinal). Full header, ordinal,
 * and frame length are authenticated as AAD. The authenticated final frame contains
 * the record count, so truncation, reorder, duplication, and concatenation fail.
 * Records are streamed individually. No unencrypted archive exists on disk.
 */
final class BackupFormat {
 static final byte[] MAGIC={'O','B','S','B','A','K','0','1'};
 static final int VERSION=1,ITERATIONS=600000,HEADER_BYTES=36,MAX_PAYLOAD=4*1024*1024;
 static final long MAX_FILE_BYTES=1024L*1024L*1024L,MAX_RECORDS=2000000L;
 private static final int MAX_FRAME=MAX_PAYLOAD+1024;
 private static final byte RECORD=1,FOOTER=2;
 private static final SecureRandom RNG=new SecureRandom();
 private BackupFormat(){}
 static final class Record {
   final String id,kind;final long ts;final byte[] payload;
   Record(String id,String kind,long ts,byte[] payload){this.id=id;this.kind=kind;this.ts=ts;this.payload=payload;}
   void clear(){Arrays.fill(payload,(byte)0);}
 }
 private static SecretKeySpec key(char[] password,byte[] salt) throws GeneralSecurityException {
   PBEKeySpec spec=new PBEKeySpec(password,salt,ITERATIONS,256);byte[] raw=null;
   try{raw=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();return new SecretKeySpec(raw,"AES");}
   finally{spec.clearPassword();if(raw!=null)Arrays.fill(raw,(byte)0);}
 }
 private static byte[] nonce(byte[] header,long index){return ByteBuffer.allocate(12).put(header,HEADER_BYTES-4,4).putLong(index).array();}
 private static byte[] crypt(SecretKeySpec key,byte[] header,long index,int length,int mode,byte[] input)throws IOException{
   try{
     Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(mode,key,new GCMParameterSpec(128,nonce(header,index)));
     c.updateAAD(header);c.updateAAD(ByteBuffer.allocate(12).putLong(index).putInt(length).array());return c.doFinal(input);
   }catch(AEADBadTagException e){throw new IOException("Incorrect password or damaged backup.",e);}
    catch(GeneralSecurityException e){throw new IOException("Backup encryption failed.",e);}
 }
 private static void text(DataOutputStream out,String value,int max)throws IOException{
   byte[] raw=value.getBytes(StandardCharsets.UTF_8);if(raw.length==0||raw.length>max)throw new IOException("Unsupported backup record.");
   out.writeInt(raw.length);out.write(raw);
 }
 private static String text(DataInputStream in,int max)throws IOException{
   int n=in.readInt();if(n<1||n>max)throw new IOException("Invalid backup record.");byte[] raw=new byte[n];in.readFully(raw);
   // Only ASCII identifiers are accepted, avoiding ambiguous malformed UTF-8.
   for(byte b:raw)if(b<32||b>126)throw new IOException("Invalid backup identifier.");
   return new String(raw,StandardCharsets.UTF_8);
 }
 private static void valid(Record r)throws IOException{
   if(r.id==null||!r.id.matches("[A-Za-z0-9_.:-]{1,180}")||r.kind==null||!r.kind.matches("[a-z_]{1,60}")||r.ts<0||r.payload==null||r.payload.length<2||r.payload.length>MAX_PAYLOAD)throw new IOException("Unsupported backup record.");
 }
 static final class Writer implements Closeable{
   private final DataOutputStream out;private final byte[] header;private final SecretKeySpec key;
   private long ordinal,records,bytes;private boolean finished;
   Writer(OutputStream output,char[] password)throws IOException{
     out=new DataOutputStream(new BufferedOutputStream(output,65536));
     byte[] salt=new byte[16],prefix=new byte[4];RNG.nextBytes(salt);RNG.nextBytes(prefix);
     header=ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).putInt(VERSION).putInt(ITERATIONS).put(salt).put(prefix).array();
     try{key=BackupFormat.key(password,salt);}catch(GeneralSecurityException e){throw new IOException("Cannot derive backup encryption key.",e);}
     out.write(header);bytes=HEADER_BYTES;
   }
   private void frame(byte[] plain)throws IOException{
     int length=plain.length+16;if(length>MAX_FRAME||bytes+4L+length>MAX_FILE_BYTES)throw new IOException("Backup exceeds the supported 1 GiB limit.");
     byte[] sealed=crypt(key,header,ordinal,length,Cipher.ENCRYPT_MODE,plain);
     out.writeInt(sealed.length);out.write(sealed);bytes+=4L+sealed.length;ordinal++;
   }
   void write(Record r)throws IOException{
     if(finished||records>=MAX_RECORDS)throw new IOException("Backup record limit reached.");valid(r);
     ByteArrayOutputStream buffer=new ByteArrayOutputStream(Math.min(MAX_PAYLOAD+256,r.payload.length+256));
     DataOutputStream d=new DataOutputStream(buffer);d.writeByte(RECORD);text(d,r.id,180);text(d,r.kind,60);d.writeLong(r.ts);d.writeInt(r.payload.length);d.write(r.payload);d.flush();
     byte[] plain=buffer.toByteArray();try{frame(plain);records++;}finally{Arrays.fill(plain,(byte)0);}
   }
   long finish()throws IOException{
     if(!finished){byte[] trailer=ByteBuffer.allocate(9).put(FOOTER).putLong(records).array();frame(trailer);out.flush();finished=true;}return records;
   }
   @Override public void close()throws IOException{out.close();}
 }
 static final class Reader implements Closeable{
   private final DataInputStream in;private final byte[] header=new byte[HEADER_BYTES];private final SecretKeySpec key;
   private long ordinal,records,bytes=HEADER_BYTES;private boolean finished;
   Reader(InputStream input,char[] password)throws IOException{
     in=new DataInputStream(new BufferedInputStream(input,65536));
     try{in.readFully(header);}catch(EOFException e){throw new IOException("Incomplete backup.",e);}
     ByteBuffer h=ByteBuffer.wrap(header);byte[] magic=new byte[MAGIC.length];h.get(magic);int version=h.getInt(),iterations=h.getInt();byte[] salt=new byte[16];h.get(salt);
     if(!Arrays.equals(magic,MAGIC)||version!=VERSION||iterations!=ITERATIONS)throw new IOException("Not a supported Observatory backup.");
     try{key=BackupFormat.key(password,salt);}catch(GeneralSecurityException e){throw new IOException("Cannot derive backup encryption key.",e);}
   }
   /** Returns null only after authenticating the final trailer and validating exact EOF. */
   Record next()throws IOException{
     if(finished)return null;
     try{
       int length=in.readInt();if(length<17||length>MAX_FRAME||bytes+4L+length>MAX_FILE_BYTES)throw new IOException("Invalid or oversized backup frame.");
       byte[] cipher=new byte[length];in.readFully(cipher);bytes+=4L+length;
       byte[] plain=crypt(key,header,ordinal++,length,Cipher.DECRYPT_MODE,cipher);
       try(DataInputStream d=new DataInputStream(new ByteArrayInputStream(plain))){
         int type=d.readUnsignedByte();
         if(type==FOOTER){
           if(d.readLong()!=records||d.read()!=-1||in.read()!=-1)throw new IOException("Backup is incomplete or has unexpected data.");
           finished=true;return null;
         }
         if(type!=RECORD||records>=MAX_RECORDS)throw new IOException("Unsupported backup record.");
         String id=text(d,180),kind=text(d,60);long ts=d.readLong();int n=d.readInt();
         if(n<2||n>MAX_PAYLOAD||n!=d.available())throw new IOException("Invalid backup record length.");
         byte[] payload=new byte[n];d.readFully(payload);Record r=new Record(id,kind,ts,payload);
         try{valid(r);}catch(IOException ex){r.clear();throw ex;}
         records++;return r;
       }finally{Arrays.fill(plain,(byte)0);}
     }catch(EOFException e){throw new IOException("Backup is incomplete or damaged.",e);}
   }
   long count(){return records;}
   boolean complete(){return finished;}
   @Override public void close()throws IOException{in.close();}
 }
}
