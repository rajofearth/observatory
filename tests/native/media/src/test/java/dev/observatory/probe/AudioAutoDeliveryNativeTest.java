package dev.observatory.probe;
import android.content.*;
import android.app.job.*;
import android.view.*;
import android.widget.*;
import java.security.KeyPair;
import javax.crypto.spec.SecretKeySpec;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Actual Android sealed state/notification stop path, synthetic registry only, no microphone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=30,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AudioAutoDeliveryNativeTest {
    @Test public void defaultOffAndNoAutomaticMicrophone()throws Exception{
        AudioJournalActivity a=Robolectric.buildActivity(AudioJournalActivity.class).setup().get();View v=a.getWindow().getDecorView();
        CheckBox auto=(CheckBox)StatsExportNativeTest.waitView(v,"Automatically deliver");assertFalse(auto.isChecked());
        assertFalse(StatsExportNativeTest.waitView(v,"Start recording").isEnabled());
        assertNull(AudioAutoState.read(a));assertFalse(AudioJournalService.recording);
        JobScheduler jobs=a.getSystemService(JobScheduler.class);assertTrue(jobs.getAllPendingJobs().isEmpty());
        a.finish();
    }
    @Test public void sealedGrantStopSurvivesAndNeverRestartsMic()throws Exception{
        Context c=RuntimeEnvironment.getApplication();Store store=Store.get(c);java.lang.reflect.Field field=Store.class.getDeclaredField("dataKey");field.setAccessible(true);field.set(store,new SecretKeySpec(new byte[32],"AES"));
        JSONObject f=new JSONObject(new String(RelayHttp.bounded(getClass().getResourceAsStream("/synthetic-relay.json"),65536),java.nio.charset.StandardCharsets.UTF_8));JSONObject signed=f.getJSONObject("registry");String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
        JSONObject p=f.getJSONObject("sender");RelayCrypto.Identity phone=new RelayCrypto.Identity(owner,p.getString("id"),"Synthetic phone",new KeyPair(RelayCrypto.publicKey(p.getString("sign_spki")),RelayCrypto.privateKey(p.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(p.getString("enc_spki")),RelayCrypto.privateKey(p.getString("enc_private_pkcs8_b64"))));
        RelayLocal.pref(c).edit().putString("identity",store.seal(RelayCrypto.identityJson(phone).toString())).putString("registry",store.seal(signed.toString())).putString("owner_fp",registry.fingerprint).putLong("registry_version",registry.version).commit();
        String desktop=f.getJSONObject("receiver").getString("id"),session=AudioJournalStore.newId(System.currentTimeMillis());
        AudioAutoGrant g=AudioAutoState.start(c,session,desktop);assertEquals(g.id,AudioAutoState.current(c).id);
        String sealed=c.getSharedPreferences("observatory_audio_delivery_v1",Context.MODE_PRIVATE).getString("grant","");assertTrue(sealed.startsWith("v2."));assertFalse(sealed.contains(desktop));
        AudioAutoState.ended(c,g.id);assertTrue(AudioAutoState.current(c).ended);AudioAutoState.verify(c,g);assertFalse(AudioJournalService.recording);
        new AudioDeliveryStopReceiver().onReceive(c,new Intent().setAction(AudioAutoJob.STOP));
        assertNull(AudioAutoState.current(c));assertTrue(new java.io.File(c.getNoBackupFilesDir(),"audio-delivery-stopped").exists());
        try{AudioAutoState.verify(c,g);fail("Stopped grant reused");}catch(SecurityException expected){}
        assertFalse(AudioJournalService.recording);assertTrue(c.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
    }
}
