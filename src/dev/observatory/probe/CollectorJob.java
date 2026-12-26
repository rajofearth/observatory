package dev.observatory.probe;
import android.app.job.*;
import android.content.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class CollectorJob extends JobService {
 static final int PERIODIC=711, SEND=712, SIGNAL=713, RETRY=714;
 private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
 private static final java.util.concurrent.atomic.AtomicBoolean RUNNING=new java.util.concurrent.atomic.AtomicBoolean(false);
 private static final Object SIGNAL_LOCK=new Object();
 private static final Object RUN_LOCK=new Object();
 private static final List<Runnable> pendingManual=new ArrayList<>();private static long pendingGen=-1;
 static final long QUIET=180000, MAX_HOLD=900000, COOLDOWN=1800000;
 static void schedule(Context c){JobScheduler js=c.getSystemService(JobScheduler.class);try{if(js.getPendingJob(PERIODIC)!=null)return;js.schedule(new JobInfo.Builder(PERIODIC,new ComponentName(c,CollectorJob.class)).setPeriodic(15*60000L).setPersisted(true).build());}catch(Exception ex){Store.get(c).diagnostic("periodic_schedule",ex.getClass().getSimpleName());}}
 static void now(Context c){try{c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(SEND,new ComponentName(c,CollectorJob.class)).setMinimumLatency(0).setOverrideDeadline(10000).setPersisted(true).build());}catch(Exception e){Store.get(c).diagnostic("sync_schedule",e.getClass().getSimpleName());}}
 static synchronized void pauseTracking(Context c){
   SharedPreferences p=Store.pref(c);if(!Store.active(c))return;
   long now=System.currentTimeMillis();Store.endCapture(Store.generation(c),now);
   p.edit().putBoolean("active",false).putLong("capture_generation",Store.generation(c)+1)
       .putLong("last_pause_ms",now).remove("step_counter_last").remove("step_elapsed_last").remove("signal_first_ms").remove("signal_last_ms").remove("signal_count").remove("signal_generation").remove("signal_target_ms").commit();
   Store.get(c).addAsync("collection_state",now,Store.obj("enabled",false));
 }
 static synchronized void resumeTracking(Context c){
   SharedPreferences p=Store.pref(c);if(Store.active(c))return;
   long now=System.currentTimeMillis();SharedPreferences.Editor edit=p.edit().putBoolean("active",true).putLong("capture_generation",Store.generation(c)+1);
   if(p.contains("last_pause_ms"))edit.putLong("resume_floor_ms",now);
   if(!p.contains("collection_start_day_ms"))edit.putLong("collection_start_day_ms",Store.startOfDay(now));
   edit.commit();Store.get(c).addAsync("collection_state",now,Store.obj("enabled",true));
 }
 static void scheduleRetry(Context c,long gen){
   if(!Store.capturing(c,gen))return;
   try{JobScheduler js=c.getSystemService(JobScheduler.class);if(js.getPendingJob(RETRY)!=null)return;
       JobInfo retry=new JobInfo.Builder(RETRY,new ComponentName(c,CollectorJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
           .setMinimumLatency(SyncRetryPolicy.INITIAL_BACKOFF_MS).setBackoffCriteria(SyncRetryPolicy.INITIAL_BACKOFF_MS,JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build();
       if(Store.capturing(c,gen)&&js.schedule(retry)!=JobScheduler.RESULT_SUCCESS)Store.get(c).addAsync("diagnostic",System.currentTimeMillis(),Store.obj("event","retry_schedule_rejected"));
   }catch(Exception e){Store.get(c).addAsync("diagnostic",System.currentTimeMillis(),Store.obj("event","retry_schedule","value",e.getClass().getSimpleName()));}
 }
 static void stop(Context c){JobScheduler s=c.getSystemService(JobScheduler.class);s.cancel(PERIODIC);s.cancel(SEND);s.cancel(SIGNAL);s.cancel(RETRY);}
 static long due(long first,long last,long prior){return BatchPolicy.due(first,last,prior);}
 static void signal(Context c,long now){
   long gen=Store.generation(c);
   synchronized(SIGNAL_LOCK){
      if(!Store.capturing(c,gen)||now<Store.resumeFloor(c))return;
      SharedPreferences p=Store.pref(c);boolean same=p.getLong("signal_generation",Long.MIN_VALUE)==gen;
      long first=same?p.getLong("signal_first_ms",0):0,count=same?p.getLong("signal_count",0):0;
      p.edit().putLong("signal_generation",gen).putLong("signal_first_ms",first==0?now:first).putLong("signal_last_ms",now).putLong("signal_count",count+1).commit();
      if(Store.capturing(c,gen))scheduleSignal(c,gen,false);
   }
 }
 static void scheduleSignal(Context c,long gen,boolean force){
   SharedPreferences p=Store.pref(c);long first=p.getLong("signal_first_ms",0);
   if(!Store.capturing(c,gen)||first==0||p.getLong("signal_generation",gen)!=gen)return;
   long target=due(first,p.getLong("signal_last_ms",first),p.getLong("last_signal_queued_ms",0));
   try{JobScheduler js=c.getSystemService(JobScheduler.class);long prior=p.getLong("signal_target_ms",0);
       if(!force&&Math.abs(target-prior)<=30000L&&js.getPendingJob(SIGNAL)!=null)return;
       if(Store.capturing(c,gen)&&js.schedule(new JobInfo.Builder(SIGNAL,new ComponentName(c,CollectorJob.class)).setMinimumLatency(Math.max(0,target-System.currentTimeMillis())).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())==JobScheduler.RESULT_SUCCESS)p.edit().putLong("signal_target_ms",target).apply();
   }catch(Exception ignored){}
 }
 static void queueSignal(Context c,long gen){
   synchronized(SIGNAL_LOCK){
      if(!Store.capturing(c,gen))return;
      SharedPreferences p=Store.pref(c);
      // A legacy pending burst without a generation remains valid only before any
      // deliberate pause; never resurrect a stale burst after pause/resume.
      long signalGen=p.getLong("signal_generation",p.contains("last_pause_ms")?Long.MIN_VALUE:gen);
      long first=p.getLong("signal_first_ms",0),last=p.getLong("signal_last_ms",0),now=System.currentTimeMillis(),prior=p.getLong("last_signal_queued_ms",0);
      if(first==0)return;
      if(signalGen!=gen||first<Store.resumeFloor(c)){if(Store.capturing(c,gen))p.edit().remove("signal_first_ms").remove("signal_last_ms").remove("signal_count").remove("signal_generation").remove("signal_target_ms").apply();return;}
      if(now<due(first,last,prior)){scheduleSignal(c,gen,true);return;}
      String id="signal-"+first;Store s=Store.get(c);s.enqueue("signal",Store.day(now),id,Store.obj("first_callback_ms",first,"last_callback_ms",last,"callback_count",p.getLong("signal_count",0),"signal_type","whatsapp_activity"),gen);
      if(Store.capturing(c,gen)&&s.queued(id))p.edit().remove("signal_first_ms").remove("signal_last_ms").remove("signal_count").remove("signal_generation").remove("signal_target_ms").putLong("last_signal_queued_ms",now).commit();
   }
 }
 // Snapshot reports used to be manual-only: a working background job could collect locally
 // without updating the cloud status at all. Two-hour automatic updates are small enough
 // for the personal backend, while daily/weekly and WhatsApp signals keep their own cadences.
 static final long SNAPSHOT_INTERVAL=2*60*60*1000L,DASHBOARD_INTERVAL=45*60000L;
 static void reports(Context c,boolean snapshot,long gen){
   Store s=Store.get(c);SharedPreferences p=Store.pref(c);long now=System.currentTimeMillis(),today=Store.startOfDay(now);
   long day=p.getLong("next_daily_start_ms",p.getLong("collection_start_day_ms",today));int n=0;
   while(Store.capturing(c,gen)&&day<today&&n<3&&now>=today+900000L){
     long end=Store.plusDays(day,1);String date=Store.day(day),id="daily-"+date;
     JSONObject finalReport=Daily.report(c,day,end);Store.put(finalReport,"partial",false);
     if(!Store.capturing(c,gen))return;s.cacheDashboard(day,finalReport,gen);s.enqueue("daily",date,id,finalReport,gen);
     if(!s.queued(id))break;
     Calendar cal=Calendar.getInstance();cal.setTimeInMillis(day);
     if(cal.get(Calendar.DAY_OF_WEEK)==Calendar.SUNDAY){
       String wid="weekly-"+date;s.enqueue("weekly",date,wid,Daily.weekly(c,Store.plusDays(day,-6),end),gen);if(!s.queued(wid))break;
     }
     day=end;p.edit().putLong("next_daily_start_ms",day).commit();n++;
   }
   Calendar clock=Calendar.getInstance();clock.setTimeInMillis(now);String currentDate=Store.day(now);
   boolean snapshotDue=snapshot||(s.token()!=null&&now-p.getLong("last_snapshot_queued_ms",0)>=SNAPSHOT_INTERVAL);
   boolean previewDue=clock.get(Calendar.HOUR_OF_DAY)>=21&&(!s.queued("daily-preview-"+currentDate)||(clock.get(Calendar.DAY_OF_WEEK)==Calendar.SUNDAY&&!s.queued("weekly-preview-"+currentDate)));
   long lastDashboard=p.getLong("dashboard_updated_ms",0);
   if(!snapshotDue&&!previewDue&&currentDate.equals(p.getString("dashboard_updated_day",""))&&lastDashboard>=today&&now>=lastDashboard&&now-lastDashboard<DASHBOARD_INTERVAL)return;
   JSONObject current=Daily.report(c,today,now);Store.put(current,"partial",true);if(!Store.capturing(c,gen))return;
   s.cacheDashboard(today,current,gen);
   if(clock.get(Calendar.HOUR_OF_DAY)>=21){
     String preview="daily-preview-"+currentDate;if(!s.queued(preview))s.enqueue("daily",currentDate,preview,current,gen);
     if(clock.get(Calendar.DAY_OF_WEEK)==Calendar.SUNDAY){
       String weeklyPreview="weekly-preview-"+currentDate;
       if(!s.queued(weeklyPreview)){JSONObject wk=Daily.weekly(c,Store.plusDays(today,-6),now);Store.put(wk,"partial",true);s.enqueue("weekly",currentDate,weeklyPreview,wk,gen);}
     }
   }
   if(snapshotDue){
     String id="snapshot-"+now;s.enqueue("snapshot",currentDate,id,current,gen);
     if(s.queued(id))p.edit().putLong("last_snapshot_queued_ms",now).apply();
   }
 }
 static void runNow(Context c,boolean snapshot,Runnable completed){
  final long gen=Store.generation(c);
  synchronized(RUN_LOCK){if(RUNNING.get()){if(snapshot){if(pendingGen!=gen){for(Runnable done:pendingManual)done.run();pendingManual.clear();pendingGen=gen;}if(completed!=null)pendingManual.add(completed);else pendingManual.add(()->{});}else if(completed!=null)completed.run();return;}RUNNING.set(true);}
  WORK.submit(()->{Store s=Store.get(c);try{if(Store.capturing(c,gen)){
   SharedPreferences p=Store.pref(c);Collector.progress(c,"Starting collection");
   // A first authenticated receipt is independent of historical import.
   if(p.getLong("last_sync_ms",0)==0&&s.token()!=null){long now=System.currentTimeMillis();String id="handshake-"+Store.day(now);Collector.progress(c,"Confirming private connection");s.enqueue("snapshot",Store.day(now),id,Store.obj("stage","connection_confirmed","device_model",android.os.Build.MODEL,"sdk",android.os.Build.VERSION.SDK_INT,"app_version",UpdateManager.installedName(c)),gen);Sync.flush(c,gen);}
   if(!Store.capturing(c,gen))return;Collector.run(c,gen);if(!Store.capturing(c,gen))return;p.edit().putLong("local_count_cache",s.count()).apply();queueSignal(c,gen);Collector.progress(c,"Preparing aggregate report");reports(c,snapshot,gen);p.edit().putLong("pending_cache",s.pending()).apply();Collector.progress(c,"Sending queued reports");Sync.flush(c,gen);Collector.progress(c,"Local collection complete");
   // Old hardware-key encrypted records are fully compatible. Migrate only a few away from the initial critical path.
   if(!snapshot)s.migrateOldRows(24);
  }}catch(Exception e){s.diagnostic("collector_failure",e.getClass().getSimpleName());Collector.progress(c,"Collector error: "+e.getClass().getSimpleName());}finally{Store.pref(c).edit().putLong("local_count_cache",s.count()).putLong("pending_cache",s.pending()).putLong("failed_cache",s.failed()).apply();List<Runnable> next;long queuedGen;synchronized(RUN_LOCK){RUNNING.set(false);next=new ArrayList<>(pendingManual);pendingManual.clear();queuedGen=pendingGen;pendingGen=-1;}if(completed!=null)completed.run();if(!next.isEmpty()){Runnable finish=()->{for(Runnable done:next)done.run();};if(Store.capturing(c,queuedGen))runNow(c,true,finish);else finish.run();}}});
 }
 @Override public boolean onStartJob(JobParameters p){if(!Store.active(this))return false;Context c=getApplicationContext();if(p.getJobId()==RETRY){final long gen=Store.generation(c);WORK.submit(()->{boolean retry=false;try{retry=Sync.flushPending(c,gen,p.getNetwork());}finally{Store s=Store.get(c);Store.pref(c).edit().putLong("pending_cache",s.pending()).putLong("failed_cache",s.failed()).apply();jobFinished(p,retry&&Store.capturing(c,gen));}});}else if(p.getJobId()==SIGNAL){final long gen=Store.generation(c);WORK.submit(()->{try{if(Store.capturing(c,gen))queueSignal(c,gen);Sync.flush(c,gen);}finally{jobFinished(p,false);}});}else runNow(c,p.getJobId()==SEND,()->jobFinished(p,false));return true;}
 @Override public boolean onStopJob(JobParameters p){return Store.active(this);}
}
