package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.os.*;
import android.content.pm.ServiceInfo;

/** Independent opt-in owner for trusted background file receiving.
 * Only a visible Nearby activity starts it; never boot, telemetry, or peer traffic. */
public final class NearbySharingService extends Service {
 private static final int NOTIFICATION=750;
 private static final String CHANNEL="observatory_nearby_active";
 private static final String START="dev.observatory.probe.NEARBY_START";
 private static final String STOP="dev.observatory.probe.NEARBY_STOP";
 private NearbyRuntime runtime;
 static void start(Activity activity){
  // Keep previous foreground UI available if OS denies the service.
  try{activity.startForegroundService(new Intent(activity,NearbySharingService.class).setAction(START));}
  catch(RuntimeException e){NearbyRuntime r=NearbyRuntime.get(activity);r.enabled(false);r.sharingForeground(false);android.widget.Toast.makeText(activity,"Background sharing unavailable",android.widget.Toast.LENGTH_SHORT).show();}
 }
 static void stop(Context context){
  NearbyRuntime r=NearbyRuntime.get(context);r.enabled(false);r.sharingForeground(false);
  context.stopService(new Intent(context,NearbySharingService.class));
 }
 @Override public IBinder onBind(Intent i){return null;}
 @Override public int onStartCommand(Intent i,int flags,int startId){
  if(i==null||!START.equals(i.getAction())){
   if(i!=null&&STOP.equals(i.getAction()))stop(this);
   stopSelf();return START_NOT_STICKY;
  }
  try{
   NotificationManager manager=getSystemService(NotificationManager.class);
   NotificationChannel ch=new NotificationChannel(CHANNEL,"Nearby sharing",NotificationManager.IMPORTANCE_LOW);
   ch.setDescription("Shows when trusted file receiving is available in the background");manager.createNotificationChannel(ch);
   PendingIntent open=PendingIntent.getActivity(this,44,new Intent(this,NearbyTransferActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
   PendingIntent stop=PendingIntent.getService(this,45,new Intent(this,NearbySharingService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
   Notification note=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
    .setContentTitle("Nearby sharing active").setContentText("Trusted devices can send files · Tap to open")
    .setContentIntent(open).setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE)
    .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
    .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop background sharing",stop).build()).build();
   startForeground(NOTIFICATION,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
   runtime=NearbyRuntime.get(this);runtime.enabled(true);runtime.sharingForeground(true);
  }catch(RuntimeException e){
   if(runtime==null)runtime=NearbyRuntime.get(this);runtime.enabled(false);runtime.sharingForeground(false);stopSelf();
  }
  return START_NOT_STICKY;
 }
 @Override public void onDestroy(){
  if(runtime!=null)runtime.sharingForeground(false);
  stopForeground(true);super.onDestroy();
 }
}
