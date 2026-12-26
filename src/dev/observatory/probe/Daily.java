package dev.observatory.probe;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.location.Location;
import android.net.ConnectivityManager;
import android.provider.CallLog;
import org.json.*;
import java.util.*;

final class Daily {
 private static long duration(long a,long b,long lo,long hi){return Math.max(0,Math.min(b,hi)-Math.max(a,lo));}
 private static class App {String pkg;long ms;int opens;App(String p){pkg=p;}}
 private static App app(Map<String,App> m,String pkg){App a=m.get(pkg);if(a==null){a=new App(pkg);m.put(pkg,a);}return a;}
 private static JSONArray arr(long[] n){JSONArray a=new JSONArray();for(long x:n)a.put(x);return a;}

 private static final class UsageTrace{
  JSONObject json;List<long[]> screenOn=new ArrayList<>();long knownStart=Long.MAX_VALUE,knownEnd;
 }
 static JSONObject usage(Context c,long lo,long hi){return usageTrace(c,lo,hi,new HourBuckets()).json;}
 private static UsageTrace usageTrace(Context c,long lo,long hi,HourBuckets clock){
  List<JSONObject> events=Store.get(c).read("usage",lo-86400000L,hi);
  for(JSONObject state:Store.get(c).read("collection_state",lo-86400000L,hi)){if(!state.optBoolean("enabled"))events.add(Store.obj("ts",state.optLong("ts"),"type",UsageEvents.Event.DEVICE_SHUTDOWN,"boundary",true));}
  events.sort(Comparator.comparingLong(e->e.optLong("ts")));
  UsageTrace trace=new UsageTrace();Map<String,App> apps=new HashMap<>();
  String current=null,lastApp=null;long cur=0,screenStart=-1,screenMs=0,minSession=Long.MAX_VALUE,maxSession=0;
  long[] bins=new long[24],unlockBins=new long[24];
  int unlocks=0,screenOns=0,sessions=0,transitions=0,total=0;long first=0,last=0;
  for(JSONObject e:events){
   long ts=e.optLong("ts");int t=e.optInt("type");String p=e.optString("package");
   boolean day=ts>=lo&&ts<hi;if(day&&!e.optBoolean("boundary")){total++;if(first==0)first=ts;last=ts;}
   if(t==UsageEvents.Event.ACTIVITY_RESUMED&&!p.isEmpty()){
    if(current!=null&&!current.equals(p))app(apps,current).ms+=duration(cur,ts,lo,hi);
    if(current==null||!current.equals(p)){
     if(day){app(apps,p).opens++;if(lastApp!=null&&!lastApp.equals(p))transitions++;}
     current=p;cur=ts;lastApp=p;
    }
   }else if((t==UsageEvents.Event.ACTIVITY_PAUSED||t==UsageEvents.Event.ACTIVITY_STOPPED)&&current!=null&&current.equals(p)){
    app(apps,current).ms+=duration(cur,ts,lo,hi);current=null;
   }else if(t==UsageEvents.Event.SCREEN_INTERACTIVE){
    trace.knownStart=Math.min(trace.knownStart,ts);
    if(screenStart<0){screenStart=ts;if(day)screenOns++;}
   }else if(t==UsageEvents.Event.SCREEN_NON_INTERACTIVE||t==UsageEvents.Event.DEVICE_SHUTDOWN){
    trace.knownStart=Math.min(trace.knownStart,ts);
    if(screenStart>=0){
      long ms=duration(screenStart,ts,lo,hi);screenMs+=ms;clock.add(bins,Math.max(screenStart,lo),Math.min(ts,hi));
      trace.screenOn.add(new long[]{screenStart,ts});
      // Only fully observed screen sessions contribute to burst extrema.
      if(screenStart>=lo&&ts<=hi&&ms>0&&!e.optBoolean("boundary")){sessions++;minSession=Math.min(minSession,ms);maxSession=Math.max(maxSession,ms);}
      screenStart=-1;
    }
    if(current!=null){app(apps,current).ms+=duration(cur,ts,lo,hi);current=null;}
    lastApp=null;
   }else if(t==UsageEvents.Event.KEYGUARD_HIDDEN&&day){unlocks++;unlockBins[clock.hour(ts)]++;}
  }
  // Never extend an unfinished interval into uncollected time; opening the dashboard alone
  // does not imply that the collector has imported the latest Android UsageEvents.
  long cursor=Store.pref(c).getLong("usage_cursor_ms",0);
  long cutoff=Math.max(lo,Math.min(hi,Math.max(last,cursor)));if(!Store.active(c)&&Store.pref(c).contains("last_pause_ms"))cutoff=Math.max(lo,Math.min(cutoff,Store.pref(c).getLong("last_pause_ms",cutoff)));
  if(current!=null)app(apps,current).ms+=duration(cur,cutoff,lo,hi);
  if(screenStart>=0){screenMs+=duration(screenStart,cutoff,lo,hi);clock.add(bins,Math.max(screenStart,lo),Math.min(cutoff,hi));trace.screenOn.add(new long[]{screenStart,cutoff});}
  trace.knownStart=Math.min(cutoff,Math.max(lo,trace.knownStart));trace.knownEnd=cutoff;
  trace.screenOn=IntervalMath.merge(trace.screenOn,lo,cutoff);
  List<App> sorted=new ArrayList<>(apps.values());sorted.sort((a,b)->Long.compare(b.ms,a.ms));
  JSONArray per=new JSONArray();for(App a:sorted)if(a.ms>0||a.opens>0)per.put(Store.obj("package",a.pkg,"label",Privacy.label(c,a.pkg),"foreground_ms_estimate",a.ms,"opens_estimate",a.opens));
  trace.json=Store.obj("usage_access",Collector.usage(c),"observed_events",total,"first_observed_event_ms",first==0?null:first,"last_observed_event_ms",last==0?null:last,"query_through_ms",cursor==0?null:Math.min(hi,cursor),"screen_state_known_ms_estimate",captureWindows(c,lo,hi).duration(trace.knownStart,trace.knownEnd),"screen_on_ms_estimate",screenMs,"screen_ons",screenOns,"unlocks",unlocks,"completed_screen_sessions",sessions,"shortest_completed_session_ms",minSession==Long.MAX_VALUE?null:minSession,"longest_completed_session_ms",sessions==0?null:maxSession,"app_switches_estimate",transitions,"hourly_screen_ms",arr(bins),"hourly_unlocks",arr(unlockBins),"apps",per);
  return trace;
 }
 private static CaptureWindows captureWindows(Context c,long lo,long hi){
  Store store=Store.get(c);List<JSONObject> prior=store.latest("collection_state",0,lo,1);
  List<CaptureWindows.Marker> markers=new ArrayList<>();for(JSONObject state:store.read("collection_state",lo,hi))markers.add(new CaptureWindows.Marker(state.optLong("ts"),state.optBoolean("enabled")));
  // The persisted timestamps remain authoritative if asynchronous marker storage failed.
  long pause=Store.pref(c).getLong("last_pause_ms",0),resume=Store.resumeFloor(c);
  boolean initial=prior.isEmpty()||prior.get(0).optBoolean("enabled");
  if(pause>0&&pause<lo&&(resume<=pause||resume>=lo))initial=false;
  if(pause>=lo&&pause<hi)markers.add(new CaptureWindows.Marker(pause,false));
  if(resume>pause&&resume>=lo&&resume<hi)markers.add(new CaptureWindows.Marker(resume,true));
  markers.sort(Comparator.comparingLong(m->m.time));
  return new CaptureWindows(lo,hi,initial,markers);
 }
 private static boolean pausedWindow(Context c,long lo,long hi){return hi>lo&&!captureWindows(c,lo,hi).continuous(lo,hi);}
 private static JSONObject network(Context c,int type,long lo,long hi){if(pausedWindow(c,lo,hi))return Store.obj("available",false,"reason","tracking_paused_during_period");if(!Collector.usage(c))return Store.obj("available",false);try{NetworkStatsManager n=c.getSystemService(NetworkStatsManager.class);NetworkStats ns=n.querySummary(type,null,lo,hi);if(ns==null)return Store.obj("available",false);Map<Integer,long[]> m=new HashMap<>();long rx=0,tx=0;try{NetworkStats.Bucket b=new NetworkStats.Bucket();while(ns.hasNextBucket()){ns.getNextBucket(b);rx+=b.getRxBytes();tx+=b.getTxBytes();long[] count=m.computeIfAbsent(b.getUid(),k->new long[2]);count[0]+=b.getRxBytes();count[1]+=b.getTxBytes();}}finally{ns.close();}List<Map.Entry<Integer,long[]>> pairs=new ArrayList<>(m.entrySet());pairs.sort((a,b)->Long.compare(b.getValue()[0]+b.getValue()[1],a.getValue()[0]+a.getValue()[1]));JSONArray values=new JSONArray();for(Map.Entry<Integer,long[]> e:pairs){String[] pkgs=c.getPackageManager().getPackagesForUid(e.getKey());JSONArray labels=new JSONArray();if(pkgs!=null)for(String pkg:pkgs)labels.put(Privacy.label(c,pkg));values.put(Store.obj("uid",e.getKey(),"apps",labels,"rx_bytes",e.getValue()[0],"tx_bytes",e.getValue()[1]));}return Store.obj("available",true,"rx_bytes",rx,"tx_bytes",tx,"uid_buckets",values);}catch(Exception e){return Store.obj("available",false,"reason",e.getClass().getSimpleName());}}
 private static JSONObject notificationSummary(Context c,long lo,long hi,HourBuckets clock){Map<String,long[]> count=new HashMap<>();Map<String,String> labels=new HashMap<>();long[] hours=new long[24];int total=0;for(JSONObject e:Store.get(c).read("notification",lo,hi)){String p=e.optString("package");if(!Privacy.allowed(c,p))continue;count.computeIfAbsent(p,k->new long[1])[0]++;labels.put(p,e.optString("label",p));hours[clock.hour(e.optLong("ts"))]++;total++;}JSONArray list=new JSONArray();List<String> keys=new ArrayList<>(count.keySet());keys.sort((a,b)->Long.compare(count.get(b)[0],count.get(a)[0]));for(String p:keys)list.put(Store.obj("package",p,"label",labels.get(p),"callbacks",count.get(p)[0]));return Store.obj("access",Collector.notifications(c),"callbacks",total,"hourly",arr(hours),"apps",list,"note","Notification callbacks are not individual message counts; contents were not read.");}
 private static JSONObject callSummary(Context c,long lo,long hi){Map<String,long[]> counts=new HashMap<>();Map<String,String> labels=new HashMap<>();int incoming=0,outgoing=0,missed=0,other=0;long duration=0;List<JSONObject> calls=Store.get(c).read("call",lo,hi);for(JSONObject x:calls){int t=x.optInt("direction");if(t==CallLog.Calls.INCOMING_TYPE)incoming++;else if(t==CallLog.Calls.OUTGOING_TYPE)outgoing++;else if(t==CallLog.Calls.MISSED_TYPE)missed++;else other++;long d=x.optLong("duration_seconds");duration+=d;String number=x.optString("number"),name=x.optString("cached_name");String salt=Store.pref(c).getString("caller_salt",null);if(salt==null){salt=UUID.randomUUID().toString();Store.pref(c).edit().putString("caller_salt",salt).commit();}String id=Store.hash(salt+number).substring(0,12);long[] n=counts.computeIfAbsent(id,k->new long[3]);n[0]++;n[1]+=d;if(t==CallLog.Calls.INCOMING_TYPE)n[2]++;labels.put(id,name.isEmpty()||name.matches(".*[0-9][0-9+ ()-]{7,}.*")?"Caller "+id.substring(0,5):name.substring(0,Math.min(name.length(),100)));}JSONArray frequent=new JSONArray();List<String> keys=new ArrayList<>(counts.keySet());keys.sort((a,b)->Long.compare(counts.get(b)[0],counts.get(a)[0]));for(String k:keys){long[] n=counts.get(k);frequent.put(Store.obj("caller_id",k,"caller_label",labels.get(k),"calls",n[0],"duration_seconds",n[1],"incoming",n[2]));}return Store.obj("access",Collector.grant(c,android.Manifest.permission.READ_CALL_LOG),"incoming",incoming,"outgoing",outgoing,"missed",missed,"other",other,"duration_seconds",duration,"frequent_callers",frequent);}
 private static JSONObject media(Context c,long lo,long hi,UsageTrace usage){
  Map<String,List<long[]>> byApp=new HashMap<>();List<long[]> all=new ArrayList<>();
  Map<String,JSONObject> last=new HashMap<>();int intervals=0;
  for(JSONObject x:Store.get(c).read("playback",lo,hi+86400000L)){
   long a=Math.max(lo,x.optLong("start_ms")),b=Math.min(hi,x.optLong("end_ms"));
   if(b<=a)continue;
   String p=x.optString("package");if(p.isEmpty())continue;long[] interval={a,b};all.add(interval);
   byApp.computeIfAbsent(p,k->new ArrayList<>()).add(interval);last.put(p,x);intervals++;
  }
  List<long[]> merged=IntervalMath.merge(all,lo,hi);
  long total=IntervalMath.length(merged);
  long known=IntervalMath.length(IntervalMath.merge(merged,usage.knownStart,usage.knownEnd));
  long screenOn=IntervalMath.intersect(merged,usage.screenOn);
  long screenOff=Math.max(0,known-screenOn);
  List<String> apps=new ArrayList<>(byApp.keySet());Map<String,Long> played=new HashMap<>();for(String p:apps)played.put(p,IntervalMath.length(IntervalMath.merge(byApp.get(p),lo,hi)));
  apps.sort((a,b)->Long.compare(played.get(b),played.get(a)));JSONArray out=new JSONArray();long active=0;
  for(String p:apps){
    JSONObject recent=last.get(p);boolean ongoing=recent.optBoolean("ongoing_at_checkpoint")&&recent.optLong("end_ms")<=hi&&hi-recent.optLong("end_ms")<180000L;
    if(ongoing)active+=duration(recent.optLong("start_ms"),recent.optLong("end_ms"),lo,hi);
    out.put(Store.obj("package",p,"label",Privacy.label(c,p),"playback_ms",played.get(p),"playing_at_last_sample",ongoing));
  }
  return Store.obj("available",intervals>0||SignalListener.mediaAvailable,"observed_intervals",intervals,"completed_playback_interval_ms",total,"observed_playback_ms",total,"active_interval_ms",Math.min(total,active),"screen_off_playback_ms_estimate",screenOff,"screen_on_playback_ms_estimate",screenOn,"unclassified_playback_ms",Math.max(0,total-known),"apps",out,"note","Estimated from visible media-session intervals. Concurrent playback is counted once; screen-off time uses observed screen state. Sessions lost before a checkpoint are not inferred.");
 }
 private static JSONObject battery(Context c,long lo,long hi){List<JSONObject> data=Store.get(c).read("battery",lo,hi);CaptureWindows tracking=captureWindows(c,lo,hi);JSONArray curve=new JSONArray();double charged=0,discharged=0;int plugs=0,unplugs=0;long pluggedMs=0;JSONObject prev=null,prevSample=null;for(JSONObject x:data){if(!x.has("pct")||x.isNull("pct"))continue;long ts=x.optLong("ts");JSONObject sample=Store.obj("ts",ts,"pct",x.optDouble("pct"),"plugged",x.optInt("plugged"),"temp_tenths_c",x.optInt("temp_tenths_c"));curve.put(sample);if(prevSample!=null){long gap=ts-prev.optLong("ts");Store.put(prevSample,"continuous_to_next",gap>0&&gap<=1800000L&&tracking.continuous(prev.optLong("ts"),ts));}if(prev!=null&&tracking.continuous(prev.optLong("ts"),ts)){double delta=x.optDouble("pct")-prev.optDouble("pct");if(delta>0)charged+=delta;else discharged-=delta;if(prev.optInt("plugged")==0&&x.optInt("plugged")!=0)plugs++;if(prev.optInt("plugged")!=0&&x.optInt("plugged")==0)unplugs++;if(prev.optInt("plugged")!=0)pluggedMs+=Math.min(1800000L,Math.max(0,ts-prev.optLong("ts")));}prev=x;prevSample=sample;}return Store.obj("available",curve.length()>0,"sample_count",curve.length(),"samples",curve,"observed_plug_ins",plugs,"observed_unplugs",unplugs,"plugged_ms_estimate",pluggedMs,"pct_charged_observed",charged,"pct_discharged_observed",discharged,"equivalent_full_discharge_cycles_estimate",discharged/100.0);}
 private static JSONObject motion(Context c,long lo,long hi,HourBuckets clock){Store s=Store.get(c);CaptureWindows tracking=captureWindows(c,lo,hi);long steps=0;long[] hourSteps=new long[24];List<JSONObject> step=s.read("steps",lo,hi);for(JSONObject e:step){long d=e.optLong("delta");steps+=d;hourSteps[clock.hour(e.optLong("ts"))]+=d;}List<JSONObject> points=s.read("gps",lo,hi);double walk=0,vehicle=0,unknown=0,elevMin=Double.POSITIVE_INFINITY,elevMax=Double.NEGATIVE_INFINITY;long walkTime=0,vehicleTime=0,unknownTime=0;int good=0;JSONObject prev=null;int stepIndex=0;for(JSONObject p:points){if(p.optDouble("accuracy_m",1e6)>100)continue;good++;if(p.has("alt_m")&&!p.isNull("alt_m")&&p.optDouble("vertical_accuracy_m",1e6)<=50){double a=p.optDouble("alt_m");if(Double.isFinite(a)){elevMin=Math.min(elevMin,a);elevMax=Math.max(elevMax,a);}}if(prev!=null){long start=prev.optLong("ts"),end=p.optLong("ts"),dt=end-start;if(dt>0&&dt<=1800000&&tracking.continuous(start,end)&&prev.optString("route_segment").equals(p.optString("route_segment"))){float[] d=new float[1];Location.distanceBetween(prev.optDouble("latitude"),prev.optDouble("longitude"),p.optDouble("latitude"),p.optDouble("longitude"),d);double speed=d[0]/(dt/1000.0);long st=0;while(stepIndex<step.size()&&step.get(stepIndex).optLong("ts")<=end){if(step.get(stepIndex).optLong("ts")>start)st+=step.get(stepIndex).optLong("delta");stepIndex++;}double uncertainty=prev.optDouble("accuracy_m",100)+p.optDouble("accuracy_m",100);if(d[0]>=Math.max(15,uncertainty*0.5)&&speed<50){if(st>2&&speed<=3){walk+=d[0];walkTime+=dt;}else if(st<=2&&speed>=3.5){vehicle+=d[0];vehicleTime+=dt;}else{unknown+=d[0];unknownTime+=dt;}}}}prev=p;}
  List<JSONObject> windows=s.read("motion_window",lo,hi);long accelSamples=0,gyroSamples=0;double accelEnergy=0,gyroEnergy=0;int accelWindows=0,gyroWindows=0;
  for(JSONObject w:windows){int an=w.optInt("accelerometer_samples"),gn=w.optInt("gyro_samples");double av=w.optDouble("accel_rms",Double.NaN),gv=w.optDouble("gyro_rms",Double.NaN);
    if(an>0&&Double.isFinite(av)){accelSamples+=an;accelEnergy+=av*av*an;accelWindows++;}
    if(gn>0&&Double.isFinite(gv)){gyroSamples+=gn;gyroEnergy+=gv*gv*gn;gyroWindows++;}}
  return Store.obj("steps_observed",steps,"hourly_steps",arr(hourSteps),"step_distance_m_estimate",Math.round(steps*0.72),"gps_fixes",points.size(),"usable_fixes",good,"gps_walking_m_estimate",Math.round(walk),"gps_vehicle_or_cycle_m_estimate",Math.round(vehicle),"gps_uncertain_m_estimate",Math.round(unknown),"walking_interval_ms_estimate",walkTime,"walking_speed_kmh_estimate",walkTime>0?walk*3600.0/walkTime:null,"vehicle_or_cycle_interval_ms_estimate",vehicleTime,"uncertain_interval_ms",unknownTime,"elevation_min_m",Double.isFinite(elevMin)?elevMin:null,"elevation_max_m",Double.isFinite(elevMax)?elevMax:null,"motion_sample_windows",windows.size(),"accelerometer_sample_windows",accelWindows,"accelerometer_samples",accelSamples,"accelerometer_rms_estimate",accelSamples>0?Math.sqrt(accelEnergy/accelSamples):null,"gyro_sample_windows",gyroWindows,"gyro_samples",gyroSamples,"gyro_rms_estimate",gyroSamples>0?Math.sqrt(gyroEnergy/gyroSamples):null,"first_gps_sample_ms",points.isEmpty()?null:points.get(0).optLong("ts"),"last_gps_sample_ms",points.isEmpty()?null:points.get(points.size()-1).optLong("ts"),"note","Estimates derived from sparse fixes and counter deltas within observed service sessions; exact routes remain local, not exported.");}
 private static String inventoryMemoKey;
 private static JSONObject inventoryMemo;
 private static synchronized JSONObject inventory(Context c,long hi){
  Store store=Store.get(c);long lo=hi-8*86400000L;
  String key=store.latestInventoryKey(lo,hi);
  if(key!=null&&key.equals(inventoryMemoKey)&&inventoryMemo!=null)return inventoryMemo;
  JSONObject result=buildInventory(c,hi);
  // Recheck key so a concurrent inventory import cannot cache the wrong pair.
  if(key!=null&&key.equals(store.latestInventoryKey(lo,hi))&&result.optBoolean("available")){
      inventoryMemoKey=key;inventoryMemo=result;
  }
  return result;
 }
 private static JSONObject buildInventory(Context c,long hi){List<JSONObject> records=Store.get(c).latest("inventory",hi-8*86400000L,hi,2);if(records.isEmpty())return Store.obj("available",false);JSONObject latest=records.get(records.size()-1);JSONArray pkgs=latest.optJSONArray("apps"),items=new JSONArray();int count=0,systemCount=0;Map<String,Integer> permissionCounts=new HashMap<>();Set<String> latestPackages=new HashSet<>();for(int i=0;pkgs!=null&&i<pkgs.length();i++){JSONObject p=pkgs.optJSONObject(i);if(p==null)continue;count++;if(p.optBoolean("system"))systemCount++;String pkg=p.optString("package");latestPackages.add(pkg);JSONArray grants=p.optJSONArray("permissions");int granted=0;for(int k=0;grants!=null&&k<grants.length();k++)if(grants.optJSONObject(k)!=null&&grants.optJSONObject(k).optBoolean("granted")){granted++;String permission=grants.optJSONObject(k).optString("permission");if(!permission.isEmpty())permissionCounts.put(permission,permissionCounts.getOrDefault(permission,0)+1);}items.put(Store.obj("package",pkg,"label",p.optString("label"),"system",p.optBoolean("system"),"first_install_ms",p.optLong("first_install_ms"),"last_update_ms",p.optLong("last_update_ms"),"granted_permission_count",granted));}JSONArray added=new JSONArray(),removed=new JSONArray();if(records.size()>=2){Set<String> old=new HashSet<>();JSONArray prev=records.get(records.size()-2).optJSONArray("apps");for(int i=0;prev!=null&&i<prev.length();i++){JSONObject p=prev.optJSONObject(i);if(p!=null)old.add(p.optString("package"));}for(String p:latestPackages)if(!old.contains(p))added.put(p);for(String p:old)if(!latestPackages.contains(p))removed.put(p);}List<String> permissions=new ArrayList<>(permissionCounts.keySet());permissions.sort((a,b)->Integer.compare(permissionCounts.get(b),permissionCounts.get(a)));JSONArray grants=new JSONArray();for(String name:permissions)grants.put(Store.obj("permission",name,"apps_granted",permissionCounts.get(name)));return Store.obj("available",true,"visible_count",count,"system_count",systemCount,"non_system_count",count-systemCount,"last_inventory_ms",latest.optLong("ts"),"permission_grants_by_name",grants,"apps",items,"added_since_previous_inventory",added,"removed_since_previous_inventory",removed);}
 /** Uses encrypted daily caches rather than replaying seven days of raw usage on every job.
  *  Never classify an app as inactive when historical coverage is incomplete. */
 private static JSONObject appHabits(Context c,long lo,long hi,JSONObject todayUsage,JSONObject inventory){
  Store store=Store.get(c);Map<String,long[]> totals=new HashMap<>();Map<String,String> labels=new HashMap<>();
  int observed=0,completed=0;long earliest=lo;
  for(int offset=-6;offset<=0;offset++){
    long day=Store.plusDays(lo,offset);JSONObject report=offset==0?null:store.dashboard(day);
    JSONObject usage=offset==0?todayUsage:report==null?null:report.optJSONObject("usage");
    if(usage==null||usage.optInt("observed_events")<=0)continue;
    observed++;earliest=Math.min(day,earliest);
    if(offset<0&&report.optLong("period_end_ms")>=Store.plusDays(day,1)&&!report.optBoolean("partial")&&usage.optLong("query_through_ms")>=Store.plusDays(day,1)&&!pausedWindow(c,day,Store.plusDays(day,1)))completed++;
    JSONArray apps=usage.optJSONArray("apps");
    for(int i=0;apps!=null&&i<apps.length();i++){
      JSONObject a=apps.optJSONObject(i);if(a==null)continue;String pkg=a.optString("package");if(pkg.isEmpty())continue;
      long[] t=totals.computeIfAbsent(pkg,k->new long[3]);t[0]+=Math.max(0,a.optLong("foreground_ms_estimate"));t[1]+=Math.max(0,a.optLong("opens_estimate"));t[2]++;labels.put(pkg,a.optString("label",pkg));
    }
  }
  List<String> keys=new ArrayList<>(totals.keySet());keys.sort((a,b)->Long.compare(totals.get(b)[0],totals.get(a)[0]));
  JSONArray top=new JSONArray();for(int i=0;i<Math.min(10,keys.size());i++){String p=keys.get(i);long[] t=totals.get(p);top.put(Store.obj("package",p,"label",labels.get(p),"foreground_ms_estimate",t[0],"opens_estimate",t[1],"observed_active_days",t[2]));}
  // The rolling window includes today-to-now; only offer candidates after 6 complete
  // historical days and positive evidence of current-day usage collection.
  boolean enough=completed==6&&observed==7&&inventory!=null&&inventory.optBoolean("available")&&Store.pref(c).getLong("usage_access_floor_ms",0)<=Store.plusDays(lo,-6);
  int inactive=0;JSONArray candidates=new JSONArray();JSONArray installed=inventory==null?null:inventory.optJSONArray("apps");long lower=Store.plusDays(lo,-6);
  if(enough)for(int i=0;installed!=null&&i<installed.length();i++){
    JSONObject app=installed.optJSONObject(i);if(app==null||app.optBoolean("system"))continue;String pkg=app.optString("package");
    if(app.optLong("first_install_ms",Long.MAX_VALUE)>lower||totals.containsKey(pkg))continue;
    inactive++;if(candidates.length()<20)candidates.put(Store.obj("package",pkg,"label",app.optString("label",pkg)));
  }
  return Store.obj("window_days",7,"window_start_ms",lower,"window_end_ms",hi,"observed_days",observed,"completed_previous_days",completed,"first_observed_day_ms",observed==0?null:earliest,"top_apps",top,"inactive_candidates_available",enough,"inactive_candidates_count",enough?inactive:null,"inactive_candidates",candidates,"note","Seven-day usage is based on observed daily reports, not background app activity. Candidate absence is not proof an app is unused; app inventory must predate the window.");
 }
 static JSONObject report(Context c,long lo,long hi){try(Store.ReadAudit audit=Store.auditReads()){JSONObject out=buildReport(c,lo,hi);audit.annotate(out);return out;}}
 static JSONObject buildReport(Context c,long lo,long hi){Store s=Store.get(c);HourBuckets clock=new HourBuckets();UsageTrace trace=usageTrace(c,lo,hi,clock);JSONObject out=Store.obj("period_start_ms",lo,"period_end_ms",hi,"timezone",clock.zone().getId(),"device_model",android.os.Build.MODEL,"sdk",android.os.Build.VERSION.SDK_INT,"app_version",UpdateManager.installedName(c),"permission_snapshot",Store.obj("usage",Collector.usage(c),"notifications",Collector.notifications(c),"call_log",Collector.grant(c,android.Manifest.permission.READ_CALL_LOG),"activity",Collector.grant(c,android.Manifest.permission.ACTIVITY_RECOGNITION),"fine_location",Collector.grant(c,android.Manifest.permission.ACCESS_FINE_LOCATION),"background_location",Collector.grant(c,android.Manifest.permission.ACCESS_BACKGROUND_LOCATION),"media",Collector.grant(c,android.Manifest.permission.READ_EXTERNAL_STORAGE)),"usage",trace.json,"wifi_network",network(c,ConnectivityManager.TYPE_WIFI,lo,hi),"mobile_network",network(c,ConnectivityManager.TYPE_MOBILE,lo,hi),"notification_statistics",notificationSummary(c,lo,hi,clock),"calls",callSummary(c,lo,hi),"media_counts",pausedWindow(c,lo,hi)?Store.obj("available",false,"reason","tracking_paused_during_period"):Collector.mediaCounts(c,lo,hi),"playback",media(c,lo,hi,trace),"battery",battery(c,lo,hi),"motion",motion(c,lo,hi,clock),"inventory",inventory(c,hi));JSONArray aud=new JSONArray();for(JSONObject sample:s.latest("audio",lo,hi,120))aud.put(sample);Store.put(out,"audio_volume_samples",aud);Store.put(out,"app_habits",appHabits(c,lo,hi,trace.json,out.optJSONObject("inventory")));Store.RangeStats healthStats=s.stats("health",lo,hi);JSONArray health=new JSONArray();for(JSONObject sample:s.latest("health",lo,hi,120))health.put(sample);Store.put(out,"collector_health_samples",health);long firstHealth=healthStats.first,lastHealth=healthStats.last;Store.put(out,"coverage",Store.obj("live_sample_count",healthStats.count,"live_first_sample_ms",firstHealth==0?null:firstHealth,"live_last_sample_ms",lastHealth==0?null:lastHealth,"usage_query_through_ms",trace.json.opt("query_through_ms"),"usage_observed_events",trace.json.optInt("observed_events"),"screen_state_known_ms_estimate",trace.json.optLong("screen_state_known_ms_estimate"),"media_session_available_at_build",SignalListener.mediaAvailable,"motion_service_running_at_build",MotionService.running,"note","Live telemetry coverage begins at the first observed sample. Usage and call history may predate installation. Missing observations do not mean zero activity."));JSONArray changes=new JSONArray();for(JSONObject x:s.read("package_change",lo,hi))changes.put(x);Store.put(out,"package_changes",changes);Store.RangeStats diag=s.stats("diagnostic",lo,hi);JSONObject d=Store.obj("events",diag.count,"history_record_count",s.count(),"last_collect_ms",Store.pref(c).getLong("last_collect_ms",0),"local_outbox_pending",s.pending(),"last_error",Store.pref(c).getString("last_error",""));Store.put(out,"diagnostics",d);return out;}
 static JSONObject weekly(Context c,long lo,long hi){try(Store.ReadAudit audit=Store.auditReads()){JSONObject out=buildWeekly(c,lo,hi);audit.annotate(out);return out;}}
 private static JSONObject buildWeekly(Context c,long lo,long hi){HourBuckets clock=new HourBuckets();return Store.obj("period_start_ms",lo,"period_end_ms",hi,"notification_statistics",notificationSummary(c,lo,hi,clock),"usage",usageTrace(c,lo,hi,clock).json,"calls",callSummary(c,lo,hi),"motion",motion(c,lo,hi,clock),"note","Daily reports preserve more detailed device metrics.");}
}
