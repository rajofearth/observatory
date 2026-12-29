package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/** Explicit, visible, time-bounded request serving. No boot restart, no hidden scan or upload. */
public final class MediaBrowseService extends Service {
    private static final String CHANNEL="observatory_media_serving";
    private static final int NOTIFICATION=7911;
    static volatile boolean running;
    private static volatile MediaBrowseService session;
    static void stopNow(Context c){MediaBrowseService old=session;if(old!=null)old.active=false;c.stopService(new Intent(c,MediaBrowseService.class));}
    private volatile boolean active;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private long deadline;private int idle;
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||!"START".equals(i.getAction())){halt();return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        NotificationManager manager=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Gallery sharing session",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Visible read-only desktop gallery requests. Stop any time.");manager.createNotificationChannel(channel);
        PendingIntent stop=PendingIntent.getService(this,7911,new Intent(this,MediaBrowseService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open=PendingIntent.getActivity(this,7912,new Intent(this,MediaShareActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        int icon=getResources().getIdentifier("ic_observatory_status","drawable",getPackageName());
        Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(icon==0?android.R.drawable.ic_menu_gallery:icon)
            .setContentTitle("Gallery sharing active").setContentText("Responding to approved desktop requests").setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop sharing session",stop).build()).build();
        try{startForeground(NOTIFICATION,n);}catch(RuntimeException denied){halt();return START_NOT_STICKY;}
        deadline=SystemClock.elapsedRealtime()+60*60*1000L;active=true;session=this;running=true;worker.execute(this::poll);return START_NOT_STICKY;
    }
    private boolean allowed(){return active&&SystemClock.elapsedRealtime()<deadline;}
    private void poll(){
        if(!allowed()){halt();return;}
        int count=0;try{
            if(MediaBrowseStore.load(this)==null){halt();return;}
            android.net.ConnectivityManager net=getSystemService(android.net.ConnectivityManager.class);
            if(net!=null&&net.getActiveNetwork()!=null)count=new MediaBrowseController(this,this::allowed).process();
        }catch(SecurityException denied){halt();return;}catch(Exception ignored){/* bounded backoff without content logs */}
        if(!allowed()){halt();return;}
        idle=count>0?0:Math.min(idle+1,3);
        long next=count>0?5:idle==1?15:idle==2?30:60;
        try{worker.schedule(this::poll,next,TimeUnit.SECONDS);}catch(RejectedExecutionException ignored){}
    }
    private void halt(){active=false;running=false;stopSelf();}
    @Override public void onDestroy(){active=false;if(session==this){session=null;running=false;}worker.shutdownNow();stopForeground(true);super.onDestroy();}
}
