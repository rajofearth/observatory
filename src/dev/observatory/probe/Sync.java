package dev.observatory.probe;
import android.content.*;
import android.net.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
final class Sync {
    // Empty in a local-only source build; build.sh binds an owner-controlled HTTPS origin.
    static final String BASE="";
    static void flush(Context c){flush(c,Store.generation(c));}
    static void flush(Context c,long gen){if(flushPending(c,gen,null))CollectorJob.scheduleRetry(c,gen);}
    // True asks the existing network-constrained retry job to use OS backoff.
    // It performs no historical import or report creation.
    static boolean flushPending(Context c,long gen,Network requested){
      Store s=Store.get(c);String token=s.token();
      if(!SyncRetryPolicy.shouldSchedule(Store.capturing(c,gen),token!=null,s.pending()))return false;
      if(BASE.isEmpty()){Store.pref(c).edit().putString("last_sync_status","Sync origin not configured; reports retained locally").apply();return false;}
      Network network=requested;
      try{ConnectivityManager manager=c.getSystemService(ConnectivityManager.class);if(network==null)network=manager.getActiveNetwork();NetworkCapabilities caps=network==null?null:manager.getNetworkCapabilities(network);
          if(caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)){Store.pref(c).edit().putString("last_sync_status","Waiting for network; reports retained locally").apply();return true;}}
      catch(Exception e){return true;}
      for(Store.Pending p:s.next()){
      if(!Store.capturing(c,gen)||!token.equals(s.token()))break;HttpURLConnection connection=null;
      try{connection=(HttpURLConnection)network.openConnection(new URL(BASE+"sync"));connection.setRequestMethod("POST");connection.setConnectTimeout(12000);connection.setReadTimeout(15000);connection.setInstanceFollowRedirects(false);connection.setRequestProperty("Authorization","Bearer "+token);connection.setRequestProperty("Content-Type","application/json");connection.setDoOutput(true);String transport=ReportProjection.forTransport(p.payload);if(transport==null){s.reject(p.id);Store.pref(c).edit().putString("last_sync_status","Report too large; preserved locally").apply();continue;}byte[] bytes=transport.getBytes(StandardCharsets.UTF_8);connection.setFixedLengthStreamingMode(bytes.length);if(!Store.capturing(c,gen)||!token.equals(s.token()))break;try(OutputStream o=connection.getOutputStream()){o.write(bytes);}int code=connection.getResponseCode();if(SyncRetryPolicy.rejectReport(code)){s.reject(p.id);Store.pref(c).edit().putString("last_sync_status","Report rejected; retained locally (HTTP "+code+")").apply();continue;}if(code!=200){s.attempt(p.id);Store.pref(c).edit().putString("last_sync_status","HTTP "+code).apply();if(!SyncRetryPolicy.shouldRetry(code))return false;break;}String body;try(InputStream in=connection.getInputStream()){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int n;while((n=in.read(buf))!=-1){b.write(buf,0,n);if(b.size()>16384)throw new IOException("large_response");}body=b.toString("UTF-8");}JSONObject ack=new JSONObject(body);if(!ack.optBoolean("ok")||!p.id.equals(ack.optString("id")))throw new IOException("ack_mismatch");s.ack(p.id);Store.pref(c).edit().putLong("last_sync_ms",System.currentTimeMillis()).putString("last_sync_status","confirmed "+p.kind+(transport.equals(p.payload)?"":" · limited detail")).apply();s.diagnostic("sync_ack",p.kind);
      }catch(Exception e){s.attempt(p.id);Store.pref(c).edit().putString("last_sync_status",e.getClass().getSimpleName()).apply();break;}finally{if(connection!=null)connection.disconnect();}
    }return Store.capturing(c,gen)&&token.equals(s.token())&&s.pending()>0;}
}
