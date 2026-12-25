package dev.observatory.probe;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.*;
public final class BackupFormatTest {
 static final char[] PASSWORD="correct horse backup".toCharArray();
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static byte[] pack(String[][] rows,char[] password)throws Exception{
   ByteArrayOutputStream stream=new ByteArrayOutputStream();
   try(BackupFormat.Writer w=new BackupFormat.Writer(stream,password)){
     long count=0;for(String[] row:rows){BackupFormat.Record r=new BackupFormat.Record(row[0],row[1],1798000000000L+count++,row[2].getBytes(StandardCharsets.UTF_8));w.write(r);r.clear();}check(w.finish()==count,"writer count");
   }
   return stream.toByteArray();
 }
 static List<String> read(byte[] bytes,char[] password)throws Exception{
   List<String> out=new ArrayList<>();
   try(BackupFormat.Reader r=new BackupFormat.Reader(new ByteArrayInputStream(bytes),password)){
     BackupFormat.Record row;while((row=r.next())!=null){out.add(row.id+"|"+row.kind+"|"+new String(row.payload,StandardCharsets.UTF_8));row.clear();}
     check(r.complete()&&r.count()==out.size(),"authenticated footer");
   }return out;
 }
 static void fail(byte[] bytes,char[] password,String why)throws Exception{
    try{read(bytes,password);throw new AssertionError("accepted "+why);}catch(IOException expected){}
 }
 static byte[] change(byte[] in,int position){byte[] out=in.clone();out[position]^=1;return out;}
 public static void main(String[] args)throws Exception{
   String[][] rows={{"usage-1","usage","{\"app\":\"private-example\"}"},{"call-1","call","{\"number\":\"TEST-SENSITIVE-PAYLOAD\"}"},{"usage-1","usage","{\"other\":true}"}};
   byte[] backup=pack(rows,PASSWORD),backup2=pack(rows,PASSWORD);
   check(!Arrays.equals(backup,backup2),"fresh salt and nonce");
   check(!new String(backup,StandardCharsets.ISO_8859_1).contains("TEST-SENSITIVE-PAYLOAD"),"ciphertext hides raw payload");
   List<String> result=read(backup,PASSWORD);check(result.size()==3&&result.get(1).contains("TEST-SENSITIVE-PAYLOAD")&&result.get(0).equals("usage-1|usage|{\"app\":\"private-example\"}"),"roundtrip");
   check(result.get(2).startsWith("usage-1|"),"duplicate IDs preserved by codec for merge");
   check(read(pack(new String[0][],PASSWORD),PASSWORD).isEmpty(),"empty archive authenticated");
   fail(backup,"wrong password".toCharArray(),"wrong password");
   fail(change(backup,20),PASSWORD,"salt tamper");
   fail(change(backup,BackupFormat.HEADER_BYTES+10),PASSWORD,"ciphertext tamper");
   fail(change(backup,backup.length-1),PASSWORD,"footer tamper");
   fail(Arrays.copyOf(backup,backup.length-1),PASSWORD,"truncated footer");
   fail(Arrays.copyOf(backup,12),PASSWORD,"truncated header");
   fail(Arrays.copyOf(backup,backup.length+1),PASSWORD,"trailing data");
   byte[] badLength=backup.clone();ByteBuffer.wrap(badLength,BackupFormat.HEADER_BYTES,4).putInt(Integer.MAX_VALUE);
   fail(badLength,PASSWORD,"oversized malicious frame");
   int firstLen=4+ByteBuffer.wrap(backup,BackupFormat.HEADER_BYTES,4).getInt();
   int next=BackupFormat.HEADER_BYTES+firstLen,secondLen=4+ByteBuffer.wrap(backup,next,4).getInt();
   ByteArrayOutputStream reorder=new ByteArrayOutputStream();reorder.write(backup,0,BackupFormat.HEADER_BYTES);reorder.write(backup,next,secondLen);reorder.write(backup,BackupFormat.HEADER_BYTES,firstLen);reorder.write(backup,next+secondLen,backup.length-next-secondLen);
   fail(reorder.toByteArray(),PASSWORD,"reordered frames");
   fail(change(backup,8),PASSWORD,"unknown format version");
   System.out.println("15 portable-backup format checks passed (including wrong password, authenticated footer, tamper, reorder and truncation)");
 }
}
