package dev.observatory.probe;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.net.*;
import java.util.*;
final class AutomaticMapTest {
 static int checks=0;
 static void check(boolean x,String why){checks++;if(!x)throw new AssertionError(why);}
 static final class Mock extends HttpURLConnection {
  final Map<String,String> headers=new HashMap<>(),sent=new HashMap<>();final byte[] bytes;final int code;boolean closed,read;int declared=-1;
  Mock(int code,byte[] data)throws Exception{super(new URL("https://tile.openstreetmap.org/1/0/0.png"));this.code=code;bytes=data;}
  public void connect(){}public void disconnect(){closed=true;}public boolean usingProxy(){return false;}
  public int getResponseCode(){return code;}public String getHeaderField(String n){return headers.get(n);}
  public void setRequestProperty(String n,String v){sent.put(n,v);}public InputStream getInputStream(){read=true;return new ByteArrayInputStream(bytes);}
  public int getContentLength(){return declared;}
 }
 static MapTileHttp.Result call(MapTiles.Tile t,MapTileHttp.Entry old,Mock m,long now)throws Exception{return MapTileHttp.get(t,old,url->{check(url.equals(t.url())&&!url.contains("?"),"only XYZ HTTPS URL");return m;},()->true,now);}
 static byte[] png(int w,int h)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB),"png",b);return b.toByteArray();}
 public static void main(String[] args)throws Exception{
  double lat=19.87,lon=75.32;List<MapTiles.Tile> tiles=MapTiles.plan(lat,lon,19000,180,130,0,24,360,240,1);
  check(!tiles.isEmpty()&&tiles.size()<=24,"bounded active viewport");boolean center=false;for(MapTiles.Tile t:tiles){check(t.z>=0&&t.z<=19&&t.x>=0&&t.x<(1<<t.z)&&t.y>=0&&t.y<(1<<t.z),"valid tile");check(t.left<360&&t.right>0&&t.top<240&&t.bottom>24,"intersects visible viewport");center|=t.left<=180&&t.right>=180&&t.top<=130&&t.bottom>=130;}
  check(center,"exact projection covers center");check(Math.abs(MapTiles.lat(MapTiles.merc(lat))-lat)<1e-9,"Mercator inverse");
  List<MapTiles.Tile> dateline=MapTiles.plan(0,179.99,2000,180,120,0,0,360,240,1);boolean wraps=false;for(MapTiles.Tile t:dateline)wraps|=t.x==0;check(wraps,"dateline wrapping");
  check(MapTiles.plan(0,0,0,0,0,0,0,100,100,1).isEmpty(),"invalid projection");check(MapTiles.plan(0,0,1,150,150,0,0,300,300,1).size()<=24,"world cap");
  long now=1000000000L;check(MapTileCachePolicy.parse(now,null,-1,0).expires==now+MapTileCachePolicy.FALLBACK,"7d fallback");check(MapTileCachePolicy.parse(now,"max-age=20",-1,5).expires==now+15000,"cache age");check(!MapTileCachePolicy.parse(now,"no-store",-1,0).store,"no-store");check(MapTileCachePolicy.parse(now,"no-cache,max-age=99",-1,0).expires==now,"revalidate");
  byte[] fixture=png(256,256);MapTiles.Tile target=tiles.get(0);Mock ok=new Mock(200,fixture);ok.headers.put("Cache-Control","max-age=600");ok.headers.put("ETag","\"synthetic\"");ok.headers.put("Last-Modified","Wed, 01 Jan 2025 00:00:00 GMT");
  MapTileHttp.Result res=call(target,null,ok,now);check(res.entry!=null&&res.store&&res.entry.expiry==now+600000&&Arrays.equals(fixture,res.entry.bytes),"actual HTTP handler success");check(ok.closed&&!ok.getInstanceFollowRedirects()&&"GET".equals(ok.getRequestMethod())&&MapTileHttp.AGENT.equals(ok.sent.get("User-Agent"))&&!ok.sent.containsKey("Referer")&&!ok.sent.containsKey("Cache-Control"),"provider headers, close, no redirect");
  Mock unchanged=new Mock(304,new byte[0]);MapTileHttp.Result res304=call(target,res.entry,unchanged,now+700000);check(res304.entry!=null&&!unchanged.read&&Arrays.equals(res304.entry.bytes,fixture)&&res304.entry.lifetime==600000&&res304.entry.expiry==now+1300000,"conditional 304 lifetime + same bytes");check("\"synthetic\"".equals(unchanged.sent.get("If-None-Match"))&&unchanged.sent.containsKey("If-Modified-Since"),"conditional headers");
  Mock blocked=new Mock(429,new byte[0]);blocked.headers.put("Retry-After","900");check(call(target,null,blocked,now).backoffMs==900000&&!blocked.read,"429 backoff");
  check(call(target,null,new Mock(403,new byte[0]),now).backoffMs>=3600000,"403 suppression");Mock redirected=new Mock(302,fixture);check(call(target,null,redirected,now).entry==null&&!redirected.read,"reject redirection");
  Mock oversized=new Mock(200,new byte[0]);oversized.declared=MapTileHttp.MAX_BYTES+1;check(call(target,null,oversized,now).entry==null&&!oversized.read,"declared oversize");
  check(call(target,null,new Mock(200,new byte[MapTileHttp.MAX_BYTES+1]),now).entry==null,"stream size cap");check(call(target,null,new Mock(200,png(512,512)),now).entry==null,"invalid image dimensions");
  Mock noStore=new Mock(200,fixture);noStore.headers.put("Cache-Control","no-store");check(!call(target,null,noStore,now).store,"no-store honoured");
  check(MapTileHttp.get(target,null,url->{throw new AssertionError("cancelled network");},()->false,now).entry==null,"cancel before network");
  OfflineMapData city=OfflineMapData.read(new FileInputStream("res/raw/sambhajinagar_map.gz"));check(city.features.size()==5143&&city.covers(19.855,75.31,19.865,75.33),"actual embedded public city data");check(!city.covers(0,0,1,1),"outside coverage fallback");
  System.out.println("PASS "+checks+" automatic map checks: genuine public city, world/dateline/viewport, mock HTTPS response, cache, rate-limit, redirect/size/cancel");
 }
}
