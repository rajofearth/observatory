package dev.observatory.probe;
import java.io.*;
import java.net.*;
import java.util.function.BooleanSupplier;
/** Single bounded, cancel-aware tile exchange. Only XYZ, no route or device identifier. */
final class MapTileHttp {
 static final int MAX_BYTES=512*1024;
 static final String AGENT="Observatory/0.5.1 (+https://github.com/rajofearth/observatory)";
 interface Open {HttpURLConnection open(String url)throws IOException;}
 static final class Entry {
  final byte[] bytes;final long expiry,lifetime;final String etag,lastModified;
  Entry(byte[] b,long e,long life,String et,String lm){bytes=b;expiry=e;lifetime=life;etag=et;lastModified=lm;}
 }
 static final class Result {final Entry entry;final boolean store;final long backoffMs;Result(Entry e,boolean s,long b){entry=e;store=s;backoffMs=b;}}
 static String limited(String s){return s==null?"":s.length()<=1024?s:"";}
 static Result missed(long wait){return new Result(null,false,wait);}
 static Result get(MapTiles.Tile tile,Entry old,Open open,BooleanSupplier active,long now)throws IOException{
  if(!active.getAsBoolean())return missed(0);
  HttpURLConnection c=open.open(tile.url());try{
   if(!active.getAsBoolean())return missed(0);
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(7000);c.setRequestMethod("GET");c.setRequestProperty("User-Agent",AGENT);c.setRequestProperty("Accept","image/png");
   if(old!=null){if(!old.etag.isEmpty())c.setRequestProperty("If-None-Match",old.etag);if(!old.lastModified.isEmpty())c.setRequestProperty("If-Modified-Since",old.lastModified);}
   int status=c.getResponseCode();if(!active.getAsBoolean())return missed(0);
   if(status==403||status==429||status==503){long wait=status==403?3600000:300000;try{long seconds=Long.parseLong(c.getHeaderField("Retry-After"));wait=Math.max(wait,Math.min(86400,Math.max(0,seconds))*1000);}catch(Exception ignored){long d=c.getHeaderFieldDate("Retry-After",-1);if(d>now)wait=Math.max(wait,Math.min(86400000,d-now));}return missed(wait);}
   if(status!=200&&status!=304)return missed(30000);
   String control=c.getHeaderField("Cache-Control");long expiry=c.getHeaderFieldDate("Expires",-1);MapTileCachePolicy.Policy policy=status==304&&old!=null&&control==null&&expiry<0?new MapTileCachePolicy.Policy(now+old.lifetime,true):MapTileCachePolicy.parse(now,control,expiry,c.getHeaderFieldInt("Age",0));
   byte[] data;if(status==304){if(old==null)return missed(30000);data=old.bytes;}else{
    if(c.getContentLength()>MAX_BYTES)return missed(30000);
    try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))!=-1){if(!active.getAsBoolean())return missed(0);if(n==0)continue;total+=n;if(total>MAX_BYTES)return missed(30000);out.write(buf,0,n);}data=out.toByteArray();}
    if(!pngHeader(data))return missed(30000);
   }
   if(!active.getAsBoolean())return missed(0);
   String et=limited(c.getHeaderField("ETag")),lm=limited(c.getHeaderField("Last-Modified"));
   return new Result(new Entry(data,policy.expires,policy.expires-now,status==304&&et.isEmpty()?old.etag:et,status==304&&lm.isEmpty()?old.lastModified:lm),policy.store,0);
  }finally{c.disconnect();}
 }
 // Strict signature + IHDR size check before Android's bounded native PNG decoder.
 static boolean pngHeader(byte[] b){return b.length>=33&&b.length<=MAX_BYTES&&(b[0]&255)==137&&b[1]==80&&b[2]==78&&b[3]==71&&b[4]==13&&b[5]==10&&b[6]==26&&b[7]==10&&b[8]==0&&b[9]==0&&b[10]==0&&b[11]==13&&b[12]==73&&b[13]==72&&b[14]==68&&b[15]==82&&b[16]==0&&b[17]==0&&b[18]==1&&b[19]==0&&b[20]==0&&b[21]==0&&b[22]==1&&b[23]==0;}
}
