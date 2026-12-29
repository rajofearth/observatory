package dev.observatory.probe;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Event-driven staging and network-constrained bounded retry of explicitly approved completed clips. */
public final class AudioAutoJob extends JobService {
    static final String CHANNEL="observatory_audio_delivery",STOP="dev.observatory.journal.STOP_DELIVERY";
    private static final int JOB=4941,NOTE=4942;
    private static final AtomicBoolean staging=new AtomicBoolean(false),dirty=new AtomicBoolean(false),jobActive=new AtomicBoolean(false),followup=new AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicLong finalizedEpoch=new java.util.concurrent.atomic.AtomicLong();
    static volatile String status="Automatic delivery off";
    private static final class Run{final AtomicBoolean cancelled=new AtomicBoolean(false);}
    private volatile Run running;
    static void channel(Context c){NotificationManager manager=c.getSystemService(NotificationManager.class);if(manager.getNotificationChannel(CHANNEL)!=null)return;NotificationChannel n=new NotificationChannel(CHANNEL,"Approved journal delivery",NotificationManager.IMPORTANCE_LOW);n.setDescription("Explicit paired audio delivery status and stop action");n.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);manager.createNotificationChannel(n);}
    static boolean visible(Context c){try{channel(c);NotificationManager n=c.getSystemService(NotificationManager.class);NotificationChannel ch=n.getNotificationChannel(CHANNEL);return n.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;}catch(Exception e){return false;}}
    private static synchronized void show(Context c){
        try{if(AudioAutoState.read(c)==null||!visible(c)){hide(c);return;}}catch(Exception invalid){hide(c);return;}
        Intent open=new Intent(c,AudioJournalActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent body=PendingIntent.getActivity(c,NOTE,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getBroadcast(c,NOTE+1,new Intent(c,AudioDeliveryStopReceiver.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(c.getResources().getIdentifier("ic_observatory_status","drawable",c.getPackageName()))
            .setContentTitle("Approved journal delivery").setContentText(status).setContentIntent(body).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop delivery",stop).build()).build();
        c.getSystemService(NotificationManager.class).notify(NOTE,n);
    }
    private static void hide(Context c){try{c.getSystemService(NotificationManager.class).cancel(NOTE);}catch(Exception ignored){}}
    static AudioAutoGrant approve(Context c,String session,String desktop)throws Exception{
        AudioAutoGrant g=AudioAutoState.start(c,session,desktop);status="Approved · finalized clips only";show(c);return g;
    }
    static synchronized void stop(Context c){
        try{AudioAutoState.stop(c);status="Automatic delivery stopped · local clips retained";}
        catch(Exception fail){status="Delivery blocked now · stop not saved; disable delivery notifications or revoke desktop before restart";}
        try{c.getSystemService(JobScheduler.class).cancel(JOB);}catch(Exception ignored){}hide(c);
    }
    private static void schedule(Context c){
        try{AudioAutoGrant g=AudioAutoState.current(c);if(g==null){hide(c);return;}if(!visible(c)){stop(c);return;}
            if(jobActive.get()){followup.set(true);return;}JobScheduler jobs=c.getSystemService(JobScheduler.class);if(jobs.getPendingJob(JOB)!=null)return;
            int result=jobs.schedule(new JobInfo.Builder(JOB,new ComponentName(c,AudioAutoJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true).setBackoffCriteria(60000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(false).build());
            if(result!=JobScheduler.RESULT_SUCCESS){status="Encrypted clips retained · retry unavailable";show(c);}
        }catch(Exception fail){status="Protected clips retained · delivery unavailable";}
    }
    /** Mark exactly the clip finalized while this scope is still approved. No recovered/late clip can inherit approval. */
    static void finalized(Context c,String scope,String clip){
        if(scope==null||scope.isEmpty())return;
        try{AudioAutoGrant g=AudioAutoState.current(c);if(g==null||g.ended||!scope.equals(g.id))return;AudioAutoState.verify(c,g);
            AudioJournalStore.markAutoFinalized(c,clip,scope);finalizedEpoch.incrementAndGet();segmentReady(c,scope);
        }catch(Exception retained){status="Protected clip kept local · automatic delivery unavailable";}
    }
    /** Called after protected archive commit. This is never the recorder thread's encryption/network operation. */
    static void segmentReady(Context origin,String scope){
        if(scope==null||scope.isEmpty())return;Context c=origin.getApplicationContext();dirty.set(true);
        if(!staging.compareAndSet(false,true))return;
        new Thread(()->{
            try{
                for(int pass=0;pass<2&&dirty.getAndSet(false);pass++){
                    AudioAutoGrant g=AudioAutoState.current(c);if(g==null||!scope.equals(g.id))return;
                    if(!visible(c)){stop(c);return;}
                    RelayHttp.Gate gate=()->AudioAutoState.verify(c,g);
                    AudioJournalRelay.Result r=AudioJournalRelay.automatic(c,g,false,gate);
                    status=r.pending+" encrypted segment(s) pending · "+r.delivered+" receipts verified";show(c);
                }
            }catch(SecurityException denied){status="Automatic delivery stopped · local clips retained";hide(c);}
            catch(Exception fail){status="Protected clips retained · retry when connected";}
            finally{staging.set(false);schedule(c);}
        },"journal-encrypted-stage").start();
    }
    static void captureEnded(Context origin,String scope){
        if(scope==null||scope.isEmpty())return;Context c=origin.getApplicationContext();
        // Local state update is small; all media decryption/staging and networking stay on worker/job.
        try{AudioAutoState.ended(c,scope);}catch(Exception ignored){}segmentReady(c,scope);
    }
    static void recoverOnOpen(Context origin){
        Context c=origin.getApplicationContext();new Thread(()->{try{AudioAutoGrant g=AudioAutoState.current(c);if(g==null){hide(c);return;}if(!visible(c)){stop(c);return;}
            if(!AudioJournalService.busy&&!g.ended)AudioAutoState.ended(c,g.id);status="Approved · checking completed clips";show(c);segmentReady(c,g.id);
        }catch(Exception ignored){}},"journal-delivery-resume").start();
    }
    @Override public boolean onStartJob(JobParameters params){
        if(running!=null||!jobActive.compareAndSet(false,true))return false;Run run=new Run();running=run;followup.set(false);
        new Thread(()->{boolean retry=false;try{
            AudioAutoGrant g=AudioAutoState.current(this);if(g==null){hide(this);return;}
            if(!visible(this)){stop(this);return;}
            if(!AudioJournalService.busy&&!g.ended)AudioAutoState.ended(this,g.id);
            RelayHttp.Gate gate=()->{if(run.cancelled.get())throw new SecurityException("Job stopped");AudioAutoState.verify(this,g);};
            gate.verify();status="Sending approved encrypted clips";show(this);long before=finalizedEpoch.get();
            AudioJournalRelay.Result r=AudioJournalRelay.automatic(this,g,true,gate);
            gate.verify();AudioAutoGrant latest=AudioAutoState.current(this);
            retry=AudioAutoGrant.retryNeeded(r.pending,before,finalizedEpoch.get());
            status=r.delivered+" receipts verified · "+r.pending+" pending"+(r.skipped>0?" · "+r.skipped+" retained locally":"")+(r.cancelled>0?" · "+r.cancelled+" paused":"");
            if(latest!=null&&latest.ended&&!retry){AudioAutoState.finish(this,g.id);hide(this);status+=" · automatic delivery finished";}else show(this);
        }catch(SecurityException denied){try{if(!run.cancelled.get()&&AudioAutoState.current(this)==null)hide(this);else if(!visible(this))stop(this);}catch(Exception ignored){}}
        catch(Exception fail){retry=true;status="Protected clips retained · retry when connected";show(this);}
        finally{
            running=null;if(!run.cancelled.get())jobFinished(params,retry);jobActive.set(false);boolean more=followup.getAndSet(false);
            if(more&&(run.cancelled.get()||!retry))new Handler(Looper.getMainLooper()).postDelayed(()->schedule(this),1500);
        }},"journal-paired-delivery").start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){Run r=running;if(r!=null)r.cancelled.set(true);return true;}
}
