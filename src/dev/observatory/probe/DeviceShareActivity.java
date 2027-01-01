package dev.observatory.probe;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
/** Ordinary Android share target only. No background relay, media, audio or stats interface. */
public final class DeviceShareActivity extends Activity {
 @Override public void onCreate(Bundle state){super.onCreate(state);Intent source=getIntent();String action=source.getAction();if(Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)){Intent nearby=new Intent(source).setClass(this,NearbyTransferActivity.class);nearby.removeExtra("advanced_relay");startActivity(nearby);}finish();}
}
