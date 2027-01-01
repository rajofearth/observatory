package dev.observatory.probe;
import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.hardware.*;
import android.location.*;
import android.os.*;
import android.provider.Settings;
import org.json.*;
import java.util.*;

public final class MotionService extends Service implements SensorEventListener {
 static volatile boolean running=false;
 private SensorManager sm;private LocationManager lm;private Handler h;private TriggerEventListener motion;private Sensor motionSensor;private CancellationSignal locationCancel;private long lastMove=0,lastMotionSample=0;private boolean sampling=false;private double accelSq=0,gyroSq=0;private int accelN=0,gyroN=0;private static final int NOTIFY=748;private long volumeGeneration;private String lastVolumeState;private long lastSpaceCheck;private boolean enoughSpaceCached=true;
 private final BroadcastReceiver battery=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(Store.active(c))Store.get(c).addAsync("battery",System.currentTimeMillis(),Collector.battery(c));}};
 private ContentObserver vol;
 private long routeGeneration;private String routeSegment=UUID.randomUUID().toString();private boolean routeWasAvailable;private long stepBaseline=-1,stepElapsed,stepGeneration=Long.MIN_VALUE;
 private final SharedPreferences.OnSharedPreferenceChangeListener routeSetting=(prefs,key)->{
     if(!"route_enabled".equals(key))return;
     routeGeneration++;routeSegment=UUID.randomUUID().toString();routeWasAvailable=false;
     if(locationCancel!=null){locationCancel.cancel();locationCancel=null;}
     if(running&&h!=null&&prefs.getBoolean("route_enabled",true)){h.removeCallbacks(this.nextFix);h.post(this.nextFix);}
 };

 private final Runnable volumeSample=()->{
     if(!Store.capturing(this,volumeGeneration))return;
     try{
        JSONObject audio=Collector.audio(this);String state=audio.toString();
        if(!state.equals(lastVolumeState)){lastVolumeState=state;Store.get(this).addAsyncCaptured("audio",System.currentTimeMillis(),volumeGeneration,audio);}
     }catch(Exception e){Store.get(this).addAsync("diagnostic",System.currentTimeMillis(),Store.obj("event","volume_sample","value",e.getClass().getSimpleName()));}
 };

 private final BroadcastReceiver packageEvents=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(!Store.active(c)||i.getData()==null)return;String p=i.getData().getSchemeSpecificPart();if(p==null)return;String action=i.getAction();if(Intent.ACTION_PACKAGE_REMOVED.equals(action)&&i.getBooleanExtra(Intent.EXTRA_REPLACING,false))return;Store.get(c).addAsync("package_change",System.currentTimeMillis(),Store.obj("package",p,"event",action,"replacing",i.getBooleanExtra(Intent.EXTRA_REPLACING,false)));Store.pref(c).edit().remove("inventory_day").apply();}};
 private final Runnable nextFix=()->requestFix();
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();h=new Handler(Looper.getMainLooper());sm=getSystemService(SensorManager.class);lm=getSystemService(LocationManager.class);NotificationManager n=getSystemService(NotificationManager.class);NotificationChannel ch=new NotificationChannel("observatory_active","Observatory collection",NotificationManager.IMPORTANCE_LOW);ch.setDescription("Visible status for movement and optional route logging");n.createNotificationChannel(ch);
   Intent stop=new Intent(this,MotionService.class).setAction("STOP");PendingIntent ps=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);PendingIntent open=PendingIntent.getActivity(this,2,new Intent(this,ProbeActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);Notification note=new Notification.Builder(this,"observatory_active")
     .setSmallIcon(statusIcon())
     .setContentTitle("Tracking active")
     .setContentText("Activity and movement · Tap to view")
     .setContentIntent(open)
     .setCategory(Notification.CATEGORY_SERVICE)
     .setVisibility(Notification.VISIBILITY_PRIVATE)
     .setColor(0xff12624f)
     .setShowWhen(false).setOnlyAlertOnce(true).setOngoing(true)
     .setStyle(new Notification.BigTextStyle().bigText("Collecting activity and movement metrics. Tap to view your day."))
     .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Pause tracking",ps).build()).build();
   try{startForeground(NOTIFY,note);}catch(Exception e){Store.get(this).diagnostic("foreground_unavailable",e.getClass().getSimpleName());stopSelf();return;}running=true;NearbyRuntime.collectorState(this,Store.active(this));Store.pref(this).registerOnSharedPreferenceChangeListener(routeSetting);Store.get(this).diagnostic("motion_service_started",true);
   try{IntentFilter f=new IntentFilter();f.addAction(Intent.ACTION_POWER_CONNECTED);f.addAction(Intent.ACTION_POWER_DISCONNECTED);f.addAction(Intent.ACTION_BATTERY_LOW);f.addAction(Intent.ACTION_BATTERY_OKAY);registerReceiver(battery,f);}catch(Exception ignored){}
   try{IntentFilter pf=new IntentFilter();pf.addAction(Intent.ACTION_PACKAGE_ADDED);pf.addAction(Intent.ACTION_PACKAGE_REMOVED);pf.addAction(Intent.ACTION_PACKAGE_REPLACED);pf.addDataScheme("package");registerReceiver(packageEvents,pf);}catch(Exception ignored){}
   try{vol=new ContentObserver(h){@Override public void onChange(boolean selfChange){if(Store.active(MotionService.this)){volumeGeneration=Store.generation(MotionService.this);h.removeCallbacks(volumeSample);h.postDelayed(volumeSample,350);}}};getContentResolver().registerContentObserver(Settings.System.CONTENT_URI,true,vol);}catch(Exception e){Store.get(this).diagnostic("volume_observer",e.getClass().getSimpleName());}
   if(Collector.grant(this,android.Manifest.permission.ACTIVITY_RECOGNITION)){Sensor step=sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);if(step!=null)try{sm.registerListener(this,step,SensorManager.SENSOR_DELAY_NORMAL,60000000);}catch(Exception e){Store.get(this).diagnostic("step_sensor",e.getClass().getSimpleName());}}
   motionSensor=sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);motion=new TriggerEventListener(){@Override public void onTrigger(TriggerEvent e){if(!Store.active(MotionService.this))return;lastMove=System.currentTimeMillis();Store.get(MotionService.this).addAsync("significant_motion",lastMove,Store.obj("detected",true));sampleMotion();h.removeCallbacks(nextFix);h.post(nextFix);registerMotion();}};registerMotion();h.post(nextFix);
 }
 private int statusIcon(){int icon=getResources().getIdentifier("ic_observatory_status","drawable",getPackageName());return icon!=0?icon:android.R.drawable.ic_menu_compass;}
 private boolean enoughSpace(){long now=SystemClock.elapsedRealtime();if(lastSpaceCheck==0||now-lastSpaceCheck>=60000){enoughSpaceCached=new StatFs(getFilesDir().getAbsolutePath()).getAvailableBytes()>536870912L;lastSpaceCheck=now;}return enoughSpaceCached;}
 private void registerMotion(){if(motionSensor!=null&&running)try{sm.requestTriggerSensor(motion,motionSensor);}catch(Exception e){Store.get(this).diagnostic("motion_trigger",e.getClass().getSimpleName());}}
 @Override public int onStartCommand(Intent i,int flags,int id){if(i!=null&&"STOP".equals(i.getAction())){CollectorJob.pauseTracking(this);CollectorJob.stop(this);SignalListener.deactivate();stopSelf();return START_NOT_STICKY;}if(!Store.active(this)){stopSelf();return START_NOT_STICKY;}return START_STICKY;}
 @Override public void onAccuracyChanged(Sensor sensor,int accuracy){}
 @Override public void onSensorChanged(SensorEvent e){if(!Store.active(this)||!running)return;int t=e.sensor.getType();long now=System.currentTimeMillis();if(t==Sensor.TYPE_STEP_COUNTER){if(e.values.length==0||!Float.isFinite(e.values[0])||e.values[0]<0||!Collector.grant(this,android.Manifest.permission.ACTIVITY_RECOGNITION)){stepBaseline=-1;return;}long clock=SystemClock.elapsedRealtimeNanos();if(e.timestamp<=0||e.timestamp>clock)return;long sampleMs=now-(clock-e.timestamp)/1000000L;if(sampleMs<Store.resumeFloor(this))return;long value=(long)e.values[0],elapsed=e.timestamp/1000000L;
    // Never infer missed steps across a service restart, reboot, or out-of-order callback.
    long gen=Store.generation(this);if(stepGeneration!=gen){stepBaseline=-1;stepGeneration=gen;}if(stepBaseline>=0&&elapsed<=stepElapsed)return;
    long delta=StepDelta.delta(stepBaseline,stepElapsed,value,elapsed);stepBaseline=value;stepElapsed=elapsed;
    if(delta>0&&delta<100000&&enoughSpace()){Store.get(this).addAsync("steps",sampleMs,Store.obj("delta",delta,"counter",value));boolean wasIdle=now-lastMove>=600000;lastMove=now;if(wasIdle){h.removeCallbacks(nextFix);h.post(nextFix);}if(now-lastMotionSample>600000)sampleMotion();}}else if(sampling&&e.values.length>=3){double sq=e.values[0]*e.values[0]+e.values[1]*e.values[1]+e.values[2]*e.values[2];if(t==Sensor.TYPE_ACCELEROMETER){accelSq+=sq;accelN++;}else if(t==Sensor.TYPE_GYROSCOPE){gyroSq+=sq;gyroN++;}}}
 private void sampleMotion(){if(sampling||System.currentTimeMillis()-lastMotionSample<600000||!enoughSpace())return;long gen=Store.generation(this);sampling=true;lastMotionSample=System.currentTimeMillis();accelSq=gyroSq=0;accelN=gyroN=0;Sensor a=sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),g=sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);if(a!=null)sm.registerListener(this,a,SensorManager.SENSOR_DELAY_NORMAL);if(g!=null)sm.registerListener(this,g,SensorManager.SENSOR_DELAY_NORMAL);h.postDelayed(()->{if(!sampling)return;sampling=false;if(a!=null)sm.unregisterListener(this,a);if(g!=null)sm.unregisterListener(this,g);if(Store.capturing(this,gen))Store.get(this).addAsync("motion_window",System.currentTimeMillis(),Store.obj("accelerometer_samples",accelN,"accel_rms",accelN==0?null:Math.sqrt(accelSq/accelN),"gyro_samples",gyroN,"gyro_rms",gyroN==0?null:Math.sqrt(gyroSq/gyroN)));},3000);}
 private void requestFix(){if(!running||!Store.active(this))return;long now=System.currentTimeMillis();boolean moving=now-lastMove<600000;h.removeCallbacks(nextFix);h.postDelayed(nextFix,moving?120000:1200000);boolean available=Store.pref(this).getBoolean("route_enabled",true)&&Collector.grant(this,android.Manifest.permission.ACCESS_FINE_LOCATION)&&lm.isLocationEnabled()&&enoughSpace()&&Build.VERSION.SDK_INT>=30;
    if(!available){routeWasAvailable=false;return;}if(!routeWasAvailable){routeSegment=UUID.randomUUID().toString();routeWasAvailable=true;}if(locationCancel!=null)return;String provider=lm.isProviderEnabled(LocationManager.GPS_PROVIDER)?LocationManager.GPS_PROVIDER:lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)?LocationManager.NETWORK_PROVIDER:null;if(provider==null){routeWasAvailable=false;return;}long gen=Store.generation(this),routeGen=routeGeneration;String segment=routeSegment;CancellationSignal signal=new CancellationSignal();locationCancel=signal;try{lm.getCurrentLocation(provider,signal,getMainExecutor(),loc->{if(locationCancel!=signal)return;locationCancel=null;if(routeGen!=routeGeneration||!Store.capturing(this,gen)||!Store.pref(this).getBoolean("route_enabled",true)||!Collector.grant(this,android.Manifest.permission.ACCESS_FINE_LOCATION)||!lm.isLocationEnabled())return;if(loc==null){Store.get(this).addAsync("diagnostic",System.currentTimeMillis(),Store.obj("event","gps_fix_unavailable","value",provider));return;}long age=SystemClock.elapsedRealtimeNanos()-loc.getElapsedRealtimeNanos();
    if(loc.getTime()<Store.resumeFloor(this)||age<0||age>120000000000L||!Double.isFinite(loc.getLatitude())||!Double.isFinite(loc.getLongitude())||Math.abs(loc.getLatitude())>90||Math.abs(loc.getLongitude())>180)return;JSONObject point=Store.obj("latitude",loc.getLatitude(),"longitude",loc.getLongitude(),"accuracy_m",loc.hasAccuracy()?loc.getAccuracy():null,"alt_m",loc.hasAltitude()?loc.getAltitude():null,"vertical_accuracy_m",loc.hasVerticalAccuracy()?loc.getVerticalAccuracyMeters():null,"speed_m_s",loc.hasSpeed()?loc.getSpeed():null,"provider",loc.getProvider(),"route_segment",segment);long ts=loc.getTime();Store.get(this).addAsync("gps",ts,"gps-"+Store.hash(ts+"|"+loc.getProvider()),point);if(loc.hasSpeed()&&loc.getSpeed()>0.8f){lastMove=System.currentTimeMillis();h.removeCallbacks(nextFix);h.postDelayed(nextFix,120000);}});h.postDelayed(()->{if(locationCancel==signal){signal.cancel();locationCancel=null;if(Store.active(this))Store.get(this).addAsync("diagnostic",System.currentTimeMillis(),Store.obj("event","gps_fix_timeout","value",provider));}},30000);}catch(Exception e){locationCancel=null;Store.get(this).diagnostic("location_fix",e.getClass().getSimpleName());}}
 @Override public void onDestroy(){running=false;NearbyRuntime.collectorState(this,false);Store.pref(this).unregisterOnSharedPreferenceChangeListener(routeSetting);if(sm!=null){sm.unregisterListener(this);if(motion!=null&&motionSensor!=null)sm.cancelTriggerSensor(motion,motionSensor);}if(locationCancel!=null)locationCancel.cancel();if(h!=null)h.removeCallbacksAndMessages(null);try{unregisterReceiver(battery);}catch(Exception ignored){}try{unregisterReceiver(packageEvents);}catch(Exception ignored){}if(vol!=null)try{getContentResolver().unregisterContentObserver(vol);}catch(Exception ignored){}Store.get(this).diagnostic("motion_service_stopped",true);super.onDestroy();}
}
