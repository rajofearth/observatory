package dev.observatory.probe;
import android.content.*;
/** Explicit notification Stop delivery action. Never starts or stops microphone capture. */
public final class AudioDeliveryStopReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){if(i!=null&&AudioAutoJob.STOP.equals(i.getAction()))AudioAutoJob.stop(c);}
}
