package dev.observatory.probe;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
/** Interactive visible viewport only; no prefetch, route upload or background job. */
final class OnlineMap {
 static final String PREF="route_online_map",ATTRIBUTION="© OpenStreetMap contributors";
 static final int MAX_BYTES=512*1024,MAX_FILES=384;static final long CACHE_BYTES=32L*1024*1024;
 static final String AGENT="Observatory/0.5.1 (+https://github.com/rajofearth/observatory)";
 static volatile long backoffUntil;
 static boolean enabled(Context c){return Store.pref(c).getBoolean(PREF,false);}
 static void setEnabled(Context c,boolean b){Store.pref(c).edit().putBoolean(PREF,b).apply();}
 static final class Entry {
  final byte[] bytes;final long expiry,lifetime;final String etag,lastModified;
  Entry(byte[] b,long e,long life,String et,String lm){bytes=b;expiry=e;lifetime=life;etag=et;lastModified=lm;}
 }
 static String limited(String s){return s==null?"":s.length()<=1024?s:"";}
 static final class Cache {
  final File dir;Cache(Context c){dir=new File(c.getCacheDir(),"osm-visible-v1");}
  File file(MapTiles.Tile t){return new File(dir,t.key()+".tile");}
  synchronized Entry read(MapTiles.Tile t){File f=file(t);if(!f.isFile())return null;
   try(DataInputStream in=new DataInputStream(new BufferedInputStream(new AtomicFile(f).openRead()))){if(in.readInt()!=0x4f534d32)throw new IOException();long exp=in.readLong(),life=in.readLong();String et=in.readUTF(),lm=in.readUTF();int n=in.readInt();if(n<8||n>MAX_BYTES||life<0||life>MapTileCachePolicy.MAX_TTL||et.length()>1024||lm.length()>1024)throw new IOException();byte[] b=new byte[n];in.readFully(b);if(in.read()!=-1)throw new IOException();f.setLastModified(System.currentTimeMillis());return new Entry(b,exp,life,et,lm);}catch(Exception ex){new AtomicFile(f).delete();return null;}
  }
  synchronized void put(MapTiles.Tile t,Entry e){if(!dir.isDirectory()&&!dir.mkdirs())return;AtomicFile f=new AtomicFile(file(t));FileOutputStream raw=null;
   try{raw=f.startWrite();DataOutputStream out=new DataOutputStream(raw);out.writeInt(0x4f534d32);out.writeLong(e.expiry);out.writeLong(e.lifetime);out.writeUTF(e.etag);out.writeUTF(e.lastModified);out.writeInt(e.bytes.length);out.write(e.bytes);out.flush();f.finishWrite(raw);raw=null;trim();}catch(Exception ex){if(raw!=null)f.failWrite(raw);}
  }
  synchronized void remove(MapTiles.Tile t){new AtomicFile(file(t)).delete();}
  void trim(){File[] fs=dir.listFiles((d,n)->n.endsWith(".tile"));if(fs==null)return;Arrays.sort(fs,Comparator.comparingLong(File::lastModified));long total=0;for(File f:fs)total+=f.length();int count=fs.length;for(File f:fs){if(count<=MAX_FILES&&total<=CACHE_BYTES)break;long n=f.length();if(f.delete()){total-=n;count--;}}}
 }
 static boolean valid(byte[] b){try{BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(b,0,b.length,o);return o.outWidth==256&&o.outHeight==256&&"image/png".equals(o.outMimeType);}catch(RuntimeException e){return false;}}
 static Bitmap decode(byte[] b){if(!valid(b))return null;try{BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=Bitmap.Config.ARGB_8888;return BitmapFactory.decodeByteArray(b,0,b.length,o);}catch(RuntimeException e){return null;}}
 static final class Layer {
  final View view;final Cache cache;final ExecutorService executor=Executors.newSingleThreadExecutor();final Paint p=new Paint(Paint.FILTER_BITMAP_FLAG);final RectF rect=new RectF();
  final HashMap<String,Bitmap> bitmaps=new HashMap<>();List<MapTiles.Tile> visible=Collections.emptyList();
  volatile long generation=0;volatile boolean active=true,closed=false;volatile HttpURLConnection connection;Future<?> future;Runnable pending;int loaded=0;boolean failed=false;
  Layer(View v){view=v;cache=new Cache(v.getContext().getApplicationContext());}
  void update(List<MapTiles.Tile> tiles){if(closed||!active)return;Set<String> keys=new HashSet<>();for(MapTiles.Tile t:tiles)keys.add(t.key());bitmaps.keySet().retainAll(keys);visible=tiles;loaded=0;for(MapTiles.Tile t:tiles)if(bitmaps.containsKey(t.key()))loaded++;failed=tiles.isEmpty();
   final long ticket=++generation;if(pending!=null)view.removeCallbacks(pending);if(future!=null)future.cancel(true);HttpURLConnection c=connection;if(c!=null)c.disconnect();
   final Set<String> loadedKeys=new HashSet<>(bitmaps.keySet());
   pending=()->{if(closed||!active||ticket!=generation||!view.isShown()||!view.getGlobalVisibleRect(new Rect()))return;future=executor.submit(()->load(tiles,loadedKeys,ticket));};view.postDelayed(pending,300);view.invalidate();
  }
  boolean current(long t){return !closed&&active&&generation==t&&!Thread.currentThread().isInterrupted();}
  void load(List<MapTiles.Tile> tiles,Set<String> already,long ticket){HashSet<String> seen=new HashSet<>(already);boolean unavailable=false;for(MapTiles.Tile t:tiles){if(!current(ticket))return;if(!seen.add(t.key()))continue;try{Entry e=cache.read(t);long now=System.currentTimeMillis();Bitmap b=null;if(e!=null&&e.expiry>now){b=decode(e.bytes);if(b==null){cache.remove(t);e=null;}}if(b==null){if(now<backoffUntil){unavailable=true;continue;}e=request(t,e,ticket);if(e==null){unavailable=true;continue;}b=decode(e.bytes);if(b==null){cache.remove(t);unavailable=true;continue;}}
    final Bitmap image=b;view.post(()->{if(!closed&&active&&ticket==generation){bitmaps.put(t.key(),image);loaded=0;for(MapTiles.Tile v:visible)if(bitmaps.containsKey(v.key()))loaded++;view.invalidate();}});
   }catch(Exception ex){if(!current(ticket))return;backoffUntil=Math.max(backoffUntil,System.currentTimeMillis()+30000);unavailable=true;}}
   final boolean bad=unavailable||tiles.isEmpty();view.post(()->{if(!closed&&active&&ticket==generation){failed=bad;view.invalidate();}});
  }
  Entry request(MapTiles.Tile t,Entry old,long ticket)throws IOException,InterruptedException {
   if(!current(ticket))return null;HttpURLConnection c=(HttpURLConnection)new URL(t.url()).openConnection();connection=c;
   try{if(!current(ticket))return null;c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(7000);c.setRequestProperty("User-Agent",AGENT);c.setRequestProperty("Accept","image/png");if(old!=null){if(!old.etag.isEmpty())c.setRequestProperty("If-None-Match",old.etag);if(!old.lastModified.isEmpty())c.setRequestProperty("If-Modified-Since",old.lastModified);}
    int status=c.getResponseCode();if(!current(ticket))return null;long now=System.currentTimeMillis();
    if(status==429||status==403||status==503){long wait=status==403?3600000:300000;try{wait=Math.max(wait,Math.min(86400000,Long.parseLong(c.getHeaderField("Retry-After"))*1000));}catch(Exception ignored){long date=c.getHeaderFieldDate("Retry-After",-1);if(date>now)wait=Math.max(wait,Math.min(86400000,date-now));}backoffUntil=Math.max(backoffUntil,now+wait);return null;}
    if(status!=200&&status!=304){backoffUntil=Math.max(backoffUntil,now+30000);return null;}
    String control=c.getHeaderField("Cache-Control");long expiry=c.getHeaderFieldDate("Expires",-1);MapTileCachePolicy.Policy policy=status==304&&old!=null&&control==null&&expiry<0?new MapTileCachePolicy.Policy(now+old.lifetime,true):MapTileCachePolicy.parse(now,control,expiry,c.getHeaderFieldInt("Age",0));
    byte[] data;if(status==304){if(old==null)return null;data=old.bytes;}else {if(c.getContentLength()>MAX_BYTES)return null;try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))!=-1){if(!current(ticket))return null;if(n==0)continue;total+=n;if(total>MAX_BYTES)return null;out.write(buf,0,n);}data=out.toByteArray();}}
    if(!current(ticket)||!valid(data))return null;String et=limited(c.getHeaderField("ETag")),lm=limited(c.getHeaderField("Last-Modified"));
    Entry e=new Entry(data,policy.expires,policy.expires-now,et.isEmpty()&&old!=null?old.etag:et,lm.isEmpty()&&old!=null?old.lastModified:lm);if(policy.store)cache.put(t,e);else cache.remove(t);
    Thread.sleep(180);return current(ticket)?e:null;
   }finally{connection=null;c.disconnect();}
  }
  void draw(Canvas c){for(MapTiles.Tile t:visible){Bitmap b=bitmaps.get(t.key());if(b!=null){rect.set(t.left,t.top,t.right,t.bottom);c.drawBitmap(b,null,rect,p);}}}
  String label(boolean fallback){if(loaded>0&&loaded==visible.size())return "Online street map";if(loaded>0)return "Online map · partial";if(failed)return fallback?"Offline map · network unavailable":"GPS route · map unavailable";return fallback?"Offline map · loading online":"Loading street map…";}
  void suspend(){active=false;generation++;if(pending!=null)view.removeCallbacks(pending);if(future!=null)future.cancel(true);HttpURLConnection c=connection;if(c!=null)c.disconnect();}
  void resume(){if(!closed)active=true;}
  void close(){suspend();closed=true;executor.shutdownNow();bitmaps.clear();visible=Collections.emptyList();}
 }
}
