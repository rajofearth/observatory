package dev.observatory.probe;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import android.telecom.TelecomManager;
import android.telephony.*;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single manual mic capture; never started from boot, collector jobs, or notifications. */
public final class AudioJournalService extends Service {
    static final String START="dev.observatory.journal.START",STOP="dev.observatory.journal.STOP",QUEUE="queue";
    static final String CHANNEL="observatory_audio_journal";
    private static final int NOTIFICATION=4937;
    static volatile boolean busy=false,recording=false;
    static volatile String activeId="",status="Microphone off.";
    static volatile long startedElapsed=0,lastSessionElapsed=0;
    static volatile boolean streamingActive=false;
    static volatile long acknowledgedBytes=0,queuedBytes=0;
    static final long SPOOL_LIMIT=24L*1024*1024;
    private int segmentMs=60000; // private deployment configuration, clamped below
    private long segmentStarted;private String sessionId="";private int segmentIndex=0;
    private static final long GUARD_INTERVAL=5000;
    private HandlerThread thread;private Handler work,main;
    private MediaRecorder recorder;private PhoneStateListener phoneListener;
    private TelephonyManager telephony;private AudioManager audio;private boolean started=false,consentedQueue=false;
    private long createdAt,lastSpaceCheck,lastChannelCheck,cachedFree;private boolean cachedVisible;private File source;
    private final AtomicBoolean finishing=new AtomicBoolean(false);
    private volatile boolean stopRequested=false;
    private AudioManager.AudioRecordingCallback callback;
    private BroadcastReceiver battery;
    static boolean permission(Context c,String p){return c.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    static NotificationManager notificationManager(Context c){return c.getSystemService(NotificationManager.class);}
    static void ensureChannel(Context c){
        NotificationChannel ch=new NotificationChannel(CHANNEL,"Manual audio journal",NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Visible microphone recording and stop action");ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        notificationManager(c).createNotificationChannel(ch);
    }
    static boolean visibleNotification(Context c){
        NotificationManager n=notificationManager(c);NotificationChannel ch=n.getNotificationChannel(CHANNEL);if(ch==null){ensureChannel(c);ch=n.getNotificationChannel(CHANNEL);}
        return n.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static boolean inCall(Context c){
        try{
            AudioManager audio=c.getSystemService(AudioManager.class);if(audio==null||audio.getMode()!=AudioManager.MODE_NORMAL)return true;
            TelecomManager telecom=c.getSystemService(TelecomManager.class);
            return telecom!=null&&telecom.isInCall();
        }catch(Exception exception){return true;}
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();main=new Handler(Looper.getMainLooper());thread=new HandlerThread("journal-recorder",android.os.Process.THREAD_PRIORITY_BACKGROUND);thread.start();work=new Handler(thread.getLooper());
        audio=getSystemService(AudioManager.class);telephony=getSystemService(TelephonyManager.class);ensureChannel(this);
    }
    private Notification note(String title,String desc,boolean chronometer){
        Intent open=new Intent(this,AudioJournalActivity.class);open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content=PendingIntent.getActivity(this,4937,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,4938,new Intent(this,AudioJournalService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(getResources().getIdentifier("ic_observatory_status","drawable",getPackageName()))
            .setContentTitle(title).setContentText(desc).setContentIntent(content).setColor(0xffb54d40)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE).setOngoing(true)
            .setOnlyAlertOnce(true).setShowWhen(chronometer).setUsesChronometer(chronometer)
            .setWhen(chronometer?createdAt:System.currentTimeMillis());
        if(!finishing.get())b.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop recording",stop).build());
        return b.build();
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||!START.equals(i.getAction())&&!STOP.equals(i.getAction())){if(!busy)stopSelf();return START_NOT_STICKY;}
        if(STOP.equals(i.getAction())){if(busy)requestStop("Recording stopped.");else stopSelf();return START_NOT_STICKY;}
        if(busy||finishing.get())return START_NOT_STICKY; // duplicate or late taps cannot start a second microphone
        createdAt=System.currentTimeMillis();acknowledgedBytes=0;lastSessionElapsed=0;busy=true;status="Starting microphone…";consentedQueue=i.getBooleanExtra(QUEUE,false);streamingActive=consentedQueue;
        if(consentedQueue&&!AudioSyncJob.configured(this)){status="Private audio connection is not paired.";busy=false;stopSelf();return START_NOT_STICKY;}
        if(!permission(this,Manifest.permission.RECORD_AUDIO)||!permission(this,Manifest.permission.READ_PHONE_STATE)||!visibleNotification(this)||inCall(this)){
            status="Recording unavailable: check mic, phone-state permission, notification or call.";busy=false;stopSelf();return START_NOT_STICKY;
        }
        try{startForeground(NOTIFICATION,note("Audio recording starting","Microphone requested · Tap to stop",false),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);}
        catch(Exception e){status="Could not start the visible recording service.";busy=false;stopSelf();return START_NOT_STICKY;}
        work.post(this::begin);return START_NOT_STICKY;
    }
    private void begin(){
        try{
            if(stopRequested||!JournalPolicy.mayStart(true,permission(this,Manifest.permission.RECORD_AUDIO),permission(this,Manifest.permission.READ_PHONE_STATE),visibleNotification(this),inCall(this),AudioJournalStore.free(this),AudioJournalStore.used(this)))throw new IllegalStateException("Unavailable");
            // Check local keystore before acquiring mic. No audio or plaintext key leaves app storage.
            AudioJournalStore.checkKey();AudioJournalStore.cleanupReceipts(this);
            sessionId=AudioJournalStore.newId(createdAt);segmentIndex=0;segmentMs=JournalPolicy.segmentMs(getSharedPreferences("audio_journal_sync",MODE_PRIVATE).getInt("segment_seconds",60));
            if(consentedQueue&&AudioJournalStore.streamSpoolBytes(this)>=SPOOL_LIMIT-1024*1024)throw new IllegalStateException("Spool full");
            phoneListener=new PhoneStateListener(){@Override public void onCallStateChanged(int state,String ignoredNumber){if(state!=TelephonyManager.CALL_STATE_IDLE)requestStop("Stopped when a phone call arrived.");}};
            if(telephony!=null)telephony.listen(phoneListener,PhoneStateListener.LISTEN_CALL_STATE);
            battery=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){requestStop("Stopped to protect low battery.");}};
            registerReceiver(battery,new IntentFilter(Intent.ACTION_BATTERY_LOW),null,work);
            openSegment();
            work.postDelayed(guard,GUARD_INTERVAL);
        }catch(Exception e){requestStop("Couldn't start recording safely. Check call state, free space and microphone access.");}
    }
    private void openSegment()throws Exception{
        activeId=AudioJournalStore.newId(System.currentTimeMillis());source=AudioJournalStore.file(this,activeId,".capture");
        if(source.exists())throw new IOException("Duplicate id");if(consentedQueue)AudioJournalStore.markTransientCapture(this,activeId,sessionId,segmentIndex);
            recorder=new MediaRecorder();recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            if(Build.VERSION.SDK_INT>=30)recorder.setPrivacySensitive(true);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1);recorder.setAudioSamplingRate(JournalPolicy.SAMPLE_RATE);recorder.setAudioEncodingBitRate(JournalPolicy.BITRATE);
            recorder.setOutputFile(source.getAbsolutePath());recorder.setMaxDuration(consentedQueue?segmentMs+15000:JournalPolicy.MAX_DURATION_MS);recorder.setMaxFileSize(consentedQueue?1024*1024:JournalCipher.MAX_AUDIO-1024*1024);
            recorder.setOnInfoListener((r,what,extra)->{
                if(r!=recorder)return;
                if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED||what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED||what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING)requestStop("Session limit reached.");
            });
            recorder.setOnErrorListener((r,what,extra)->{if(r==recorder)requestStop("Microphone interrupted; attempting to preserve the recording.");});
            final MediaRecorder ownRecorder=recorder;callback=new AudioManager.AudioRecordingCallback(){@Override public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs){
                // Callback is scoped to this recorder. Never inspect or store other clients.
                if(started&&recorder==ownRecorder)for(AudioRecordingConfiguration conf:configs)if(conf.isClientSilenced()){requestStop("Microphone became unavailable.");break;}
            }};
            recorder.registerAudioRecordingCallback(command->work.post(command),callback);
            recorder.prepare();
            if(stopRequested||inCall(this))throw new IllegalStateException("Cancelled");
            recorder.start();started=true;segmentStarted=SystemClock.elapsedRealtime();if(startedElapsed==0)startedElapsed=segmentStarted;recording=true;status=consentedQueue?"Recording · private sync":"Recording locally";
            notificationManager(this).notify(NOTIFICATION,note("Audio recording active","Microphone on · Tap to stop",true));
        if(consentedQueue)work.postDelayed(roll,segmentMs);
    }
    private final Runnable roll=()->{
        if(stopRequested||finishing.get()||!started)return;
        try{
            closeSegment();
            if(stopRequested)return;
            if(AudioJournalStore.streamSpoolBytes(this)>=SPOOL_LIMIT-1024*1024){requestStop("Offline buffer full. Reconnect before recording again.");return;}
            openSegment();
        }catch(Exception e){requestStop("Recording paused: segment could not be saved safely.");}
    };
    private void closeSegment()throws Exception{
        MediaRecorder r=recorder;recorder=null;boolean hadStarted=started;started=false;
        if(r!=null){try{if(callback!=null)r.unregisterAudioRecordingCallback(callback);}catch(Exception ignored){}try{if(hadStarted)r.stop();}catch(RuntimeException ignored){}finally{r.release();}}
        if(source!=null&&source.exists()){
            long duration=AudioJournalStore.validDuration(source);
            if(duration>0&&hadStarted){AudioJournalStore.protect(this,activeId,duration,consentedQueue,consentedQueue,sessionId,segmentIndex++);source=null;activeId="";if(consentedQueue){AudioSyncJob.schedule(this);AudioSyncJob.tryImmediate(this);}}
            else if(source.length()==0){source.delete();AudioJournalStore.file(this,activeId,".json").delete();source=null;activeId="";}
            else throw new IOException("Interrupted segment retained privately");
        }
    }
    private final Runnable guard=new Runnable(){@Override public void run(){
        if(finishing.get()||stopRequested||!started)return;
        try{
            AudioRecordingConfiguration own=recorder.getActiveRecordingConfiguration();
            boolean silent=own!=null&&own.isClientSilenced();long now=SystemClock.elapsedRealtime();
            if(lastSpaceCheck==0||now-lastSpaceCheck>=60000){cachedFree=AudioJournalStore.free(AudioJournalService.this);lastSpaceCheck=now;}
            if(lastChannelCheck==0||now-lastChannelCheck>=15000){cachedVisible=visibleNotification(AudioJournalService.this);lastChannelCheck=now;}
            if(!cachedVisible||JournalPolicy.shouldStop(permission(AudioJournalService.this,Manifest.permission.RECORD_AUDIO),permission(AudioJournalService.this,Manifest.permission.READ_PHONE_STATE),inCall(AudioJournalService.this),silent,now-startedElapsed,cachedFree)){
                requestStop("Recording stopped: limit reached or microphone access changed.");return;
            }
        }catch(Exception e){requestStop("Recording interrupted.");return;}
        work.postDelayed(this,GUARD_INTERVAL);
    }};
    private void requestStop(String reason){
        stopRequested=true;
        if(finishing.compareAndSet(false,true))work.post(()->finish(reason));
    }
    private void finish(String reason){
        work.removeCallbacks(guard);work.removeCallbacks(roll);recording=false;status="Protecting recording…";
        try{notificationManager(this).notify(NOTIFICATION,note("Audio recording stopping","Saving privately on device",false));}catch(Exception ignored){}
        if(telephony!=null&&phoneListener!=null)try{telephony.listen(phoneListener,PhoneStateListener.LISTEN_NONE);}catch(Exception ignored){}
        if(battery!=null)try{unregisterReceiver(battery);}catch(Exception ignored){}
        try{closeSegment();status=reason+(consentedQueue?" Pending segments will sync automatically.":" Recording saved privately.");}
        catch(Exception e){status="Recording retained privately. Protection failed; review before exporting.";}
        activeId="";lastSessionElapsed=startedElapsed==0?0:Math.max(0,SystemClock.elapsedRealtime()-startedElapsed);startedElapsed=0;consentedQueue=false;source=null;streamingActive=false;
        main.post(()->{stopForeground(STOP_FOREGROUND_REMOVE);busy=false;stopSelf();});
    }
    @Override public void onTaskRemoved(Intent root){if(busy)requestStop("Stopped when Observatory was dismissed.");}
    @Override public void onDestroy(){
        if(busy&&!finishing.get())requestStop("Service stopped.");
        if(thread!=null)thread.quitSafely(); // queued stop runs before looper exits
        super.onDestroy();
    }
}
