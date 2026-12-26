package dev.observatory.probe;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

/** Public Android settings only. Every action is initiated by a visible user tap. */
final class BatteryAccess {
    private BatteryAccess(){}
    static Boolean reportValue(Context c){
        try{PowerManager pm=c.getSystemService(PowerManager.class);return pm==null?null:pm.isIgnoringBatteryOptimizations(c.getPackageName());}
        catch(Exception ignored){return null;}
    }
    static BatteryAccessPolicy.Status status(Context c){return BatteryAccessPolicy.status(reportValue(c));}
    static Intent intent(Context c,BatteryAccessPolicy.Route route){
        Uri own=Uri.parse("package:"+c.getPackageName());
        switch(route){
            case DIRECT_REQUEST:return new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,own);
            case APP_DETAILS:return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,own);
            default:return new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        }
    }
    /** Launch only one available system destination; never grant or infer exemption. */
    private static BatteryAccessPolicy.Route launch(Activity a,BatteryAccessPolicy.Route[] order){
        for(BatteryAccessPolicy.Route route:order)try{a.startActivity(intent(a,route));return route;}catch(ActivityNotFoundException|SecurityException ignored){}
        return null;
    }
    static BatteryAccessPolicy.Route request(Activity a){return launch(a,BatteryAccessPolicy.requestOrder(status(a)));}
    static BatteryAccessPolicy.Route appInfo(Activity a){return launch(a,BatteryAccessPolicy.appInfoOrder());}
    static BatteryAccessPolicy.Route list(Activity a){return launch(a,new BatteryAccessPolicy.Route[]{BatteryAccessPolicy.Route.SYSTEM_LIST,BatteryAccessPolicy.Route.APP_DETAILS});}
}
