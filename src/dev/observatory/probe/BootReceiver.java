package dev.observatory.probe;
import android.content.*;
public final class BootReceiver extends BroadcastReceiver { @Override public void onReceive(Context c,Intent i){if(!Store.active(c))return;Store.get(c).diagnostic("boot_or_update",i.getAction());CollectorJob.schedule(c);CollectorJob.now(c);if(Store.pref(c).getBoolean("motion_enabled",true))try{c.startForegroundService(new Intent(c,MotionService.class));}catch(Exception e){Store.get(c).diagnostic("motion_restart",e.getClass().getSimpleName());}} }
