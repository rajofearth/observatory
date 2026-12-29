package dev.observatory.probe;

import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.security.KeyPair;
import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=30,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class StatsExportNativeTest {
    static JSONObject obj(Object... a)throws Exception{JSONObject j=new JSONObject();for(int n=0;n<a.length;n+=2)j.put((String)a[n],a[n+1]==null?JSONObject.NULL:a[n+1]);return j;}
    static View find(View v,String text){if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View found=find(g.getChildAt(n),text);if(found!=null)return found;}}return null;}
    static View waitView(View v,String text)throws Exception{long end=System.nanoTime()+20_000_000_000L;while(System.nanoTime()<end){Shadows.shadowOf(Looper.getMainLooper()).idle();View found=find(v,text);if(found!=null)return found;Thread.sleep(25);}throw new AssertionError("Missing UI: "+text);}
    @Test public void unpairedCannotSend()throws Exception{
        StatsExportActivity a=Robolectric.buildActivity(StatsExportActivity.class).setup().get();View root=a.getWindow().getDecorView();
        waitView(root,"No approved summary recipient");assertFalse(waitView(root,"Send selected summary").isEnabled());
        assertFalse(((CheckBox)waitView(root,"Include app names")).isChecked());assertTrue(RelayFileQueue.list(new File(a.getFilesDir(),"device-transfers")).isEmpty());a.finish();
    }
    @Test public void actualEncryptedCacheExplicitExportAndRevision()throws Exception{
        Context c=RuntimeEnvironment.getApplication();Store store=Store.get(c);java.lang.reflect.Field key=Store.class.getDeclaredField("dataKey");key.setAccessible(true);key.set(store,new SecretKeySpec(new byte[32],"AES"));
        JSONObject f=new JSONObject(new String(RelayHttp.bounded(getClass().getResourceAsStream("/synthetic-relay.json"),65536),java.nio.charset.StandardCharsets.UTF_8));
        JSONObject signed=f.getJSONObject("registry");String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
        RelayCrypto.Identity phone=identity(f.getJSONObject("sender"),owner,"Synthetic phone"),desktop=identity(f.getJSONObject("receiver"),owner,"Synthetic desktop");
        RelayLocal.pref(c).edit().putString("identity",store.seal(RelayCrypto.identityJson(phone).toString())).putString("registry",store.seal(signed.toString())).putString("owner_fp",registry.fingerprint).putLong("registry_version",registry.version).commit();
        String day=LocalDate.now().minusDays(1).toString();ZoneId zone=ZoneId.systemDefault();long start=LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli(),end=LocalDate.parse(day).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        JSONObject report=obj("period_start_ms",start,"period_end_ms",end,"timezone",zone.getId(),"coverage",obj("live_sample_count",1),"usage",obj("usage_access",true,"observed_events",20,"screen_state_known_ms_estimate",10800000L,"screen_on_ms_estimate",3600000L,"apps",new JSONArray().put(obj("label","Synthetic Editor","foreground_ms_estimate",1500000))),"motion",obj("steps_observed",1000,"step_distance_m_estimate",720),"calls",obj("name","Do not export"));
        ContentValues cv=new ContentValues();cv.put("id","dashboard-"+day);cv.put("kind","dashboard");cv.put("ts",end);cv.put("payload",store.seal(report.toString()));assertTrue(store.getWritableDatabase().insertWithOnConflict("events",null,cv,android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)>0);
        assertEquals(report.getLong("period_end_ms"),store.dashboardStrict(start).getLong("period_end_ms"));
        File queue=new File(c.getFilesDir(),"device-transfers");assertTrue(RelayFileQueue.list(queue).isEmpty());
        StatsExportActivity a=Robolectric.buildActivity(StatsExportActivity.class).setup().get();View root=a.getWindow().getDecorView();RadioButton radio=(RadioButton)waitView(root,registry.devices.get(desktop.peer.id).peer.name);
        // Opening and selecting the destination/date is not consent to send.
        assertTrue(RelayFileQueue.list(queue).isEmpty());radio.performClick();waitView(root,"Previous day").performClick();assertTrue(RelayFileQueue.list(queue).isEmpty());
        waitView(root,"Send selected summary").performClick();waitView(root,"Encrypted summary queued");assertEquals(1,RelayFileQueue.list(queue).size());
        RelayFileQueue.Transfer t=RelayFileQueue.list(queue).get(0);assertEquals("stats",t.manifest.getString("kind"));
        File out=new File(c.getCacheDir(),"synthetic-summary.json");RelayFileQueue.receiveSynthetic(t,phone.peer,desktop,out);
        JSONObject env=new JSONObject(new String(Files.readAllBytes(out.toPath()),java.nio.charset.StandardCharsets.UTF_8)),doc=env.getJSONObject("doc");
        assertEquals(day,doc.getString("day"));assertEquals(1,doc.getLong("revision"));assertTrue(doc.getJSONObject("details").isNull("apps"));assertTrue(RelayCrypto.verify(phone.peer.signing,"OBS1-STATS",doc,env.getString("signature")));assertFalse(env.toString().contains("Do not export"));a.finish();
        RelayFileQueue.Transfer t2=StatsExport.stage(c,day,desktop.peer.id,true);File out2=new File(c.getCacheDir(),"synthetic-summary2.json");RelayFileQueue.receiveSynthetic(t2,phone.peer,desktop,out2);
        JSONObject doc2=new JSONObject(new String(Files.readAllBytes(out2.toPath()),java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("doc");
        assertEquals(2,doc2.getLong("revision"));assertEquals(doc.getString("source_id"),doc2.getString("source_id"));assertEquals("Synthetic Editor",doc2.getJSONObject("details").getJSONArray("apps").getJSONObject(0).getString("app"));
        try{StatsExport.stage(c,day,phone.peer.id,false);fail("Self destination");}catch(SecurityException expected){}
        assertEquals(2,RelayFileQueue.list(queue).size());assertEquals(report.toString(),store.dashboardStrict(start).toString());
    }
    private static RelayCrypto.Identity identity(JSONObject j,String owner,String name)throws Exception{return new RelayCrypto.Identity(owner,j.getString("id"),name,new KeyPair(RelayCrypto.publicKey(j.getString("sign_spki")),RelayCrypto.privateKey(j.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(j.getString("enc_spki")),RelayCrypto.privateKey(j.getString("enc_private_pkcs8_b64"))));}
}
