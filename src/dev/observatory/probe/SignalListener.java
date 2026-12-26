package dev.observatory.probe;
import android.service.notification.*;
import android.content.*;
import android.media.session.*;
import android.os.*;
import java.util.*;
/** Receives only metadata; never notification title/body/extras. */
public final class SignalListener extends NotificationListenerService {
 static volatile boolean connected=false,mediaAvailable=false;
 private static volatile SignalListener instance;
 static void activate(){SignalListener i=instance;if(i!=null)i.handler.post(()->{if(i.manager==null)i.startMedia();});}
 static void deactivate(){SignalListener i=instance;if(i!=null)i.handler.post(i::endMedia);}
 static void checkpoint(){SignalListener i=instance;if(i==null)return;java.util.concurrent.CountDownLatch latch=new java.util.concurrent.CountDownLatch(1);i.handler.post(()->{try{for(Track t:i.sessions.values()){if(t.start>0){t.finish(true);if(Store.active(i)){t.start=System.currentTimeMillis();t.gen=Store.generation(i);}}}}finally{latch.countDown();}});try{latch.await(2,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}}
 private MediaSessionManager manager;
 private final Map<MediaSession.Token,Track> sessions=new HashMap<>();
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final MediaSessionManager.OnActiveSessionsChangedListener change=controllers->syncSessions(controllers);
 @Override public void onListenerConnected(){connected=true;instance=this;Store.get(this).diagnostic("notification_listener_connected",true);if(Store.active(this))startMedia();}
 @Override public void onListenerDisconnected(){connected=false;instance=null;endMedia();Store.get(this).diagnostic("notification_listener_disconnected",true);}
 @Override public void onDestroy(){endMedia();connected=false;instance=null;super.onDestroy();}
 @Override public void onNotificationPosted(StatusBarNotification n){if(n==null||!Store.active(this))return;String pkg=n.getPackageName();if(!Privacy.allowed(this,pkg))return;long now=System.currentTimeMillis();if(n.isOngoing()||n.getPostTime()<Store.resumeFloor(this))return;String id="notif-"+Store.hash(pkg+"/"+n.getKey()+"/"+n.getPostTime());Store.get(this).addAsync("notification",now,id,Store.obj("package",pkg,"label",Privacy.label(this,pkg),"posted_ms",n.getPostTime()));if("com.whatsapp".equals(pkg))CollectorJob.signal(this,now);if(manager==null)startMedia();}
 private void startMedia(){try{manager=getSystemService(MediaSessionManager.class);ComponentName cn=new ComponentName(this,SignalListener.class);manager.addOnActiveSessionsChangedListener(change,cn,handler);syncSessions(manager.getActiveSessions(cn));mediaAvailable=true;}catch(Exception e){endMedia();Store.get(this).diagnostic("media_unavailable",e.getClass().getSimpleName());}}
 private void syncSessions(List<MediaController> controllers){if(!Store.active(this)){endMedia();return;}Set<MediaSession.Token> alive=new HashSet<>();if(controllers!=null)for(MediaController controller:controllers){MediaSession.Token token=controller.getSessionToken();alive.add(token);if(!sessions.containsKey(token)){Track t=new Track(controller);sessions.put(token,t);controller.registerCallback(t,handler);t.onPlaybackStateChanged(controller.getPlaybackState());}}for(MediaSession.Token k:new ArrayList<>(sessions.keySet()))if(!alive.contains(k)){Track t=sessions.remove(k);t.finish();t.controller.unregisterCallback(t);}}
 private void endMedia(){mediaAvailable=false;if(manager!=null){try{manager.removeOnActiveSessionsChangedListener(change);}catch(Exception ignored){}manager=null;}for(Track t:sessions.values()){t.finish();try{t.controller.unregisterCallback(t);}catch(Exception ignored){}}sessions.clear();}
 private final class Track extends MediaController.Callback {final MediaController controller;long start=0,gen;Track(MediaController c){controller=c;}@Override public void onPlaybackStateChanged(PlaybackState p){boolean playing=p!=null&&p.getState()==PlaybackState.STATE_PLAYING&&Store.active(SignalListener.this);if(start>0&&!Store.capturing(SignalListener.this,gen))finish();if(playing&&start==0){start=System.currentTimeMillis();gen=Store.generation(SignalListener.this);}else if(!playing)finish();}void finish(){finish(false);}void finish(boolean checkpoint){if(start>0){long end=Store.captureCutoff(SignalListener.this,gen,System.currentTimeMillis());if(end>start)Store.get(SignalListener.this).addAsyncCaptured("playback",end,gen,Store.obj("package",controller.getPackageName(),"label",Privacy.label(SignalListener.this,controller.getPackageName()),"start_ms",start,"end_ms",end,"ongoing_at_checkpoint",checkpoint&&Store.capturing(SignalListener.this,gen)));start=0;}}}
}
