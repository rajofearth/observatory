package dev.observatory.probe;

import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.security.KeyPair;
import java.time.*;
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
public class ReciprocalStatsNativeTest {
    static JSONObject obj(Object... a)throws Exception{JSONObject j=new JSONObject();for(int n=0;n<a.length;n+=2)j.put((String)a[n],a[n+1]==null?JSONObject.NULL:a[n+1]);return j;}
    static JSONObject doc(RelayCrypto.Identity desktop,String source,String day,long rev,long used)throws Exception{
        ZoneId z=ZoneId.systemDefault();LocalDate d=LocalDate.parse(day);long start=d.atStartOfDay(z).toInstant().toEpochMilli(),end=d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
        return obj("v",2,"identity_id",desktop.peer.identity,"device_id",desktop.peer.id,"source_id",source,"day",day,"timezone",z.getId(),"day_start_ms",start,"day_end_ms",end,"revision",rev,"source_kind","aggregate","coverage",obj("observed_ms",14400000,"unknown_ms",end-start-14400000),"report",obj("metric","windows_foreground","used_ms",used,"idle_ms",null,"locked_ms",null),"intervals",new JSONArray(),"details",obj("apps",new JSONArray().put(obj("app","Synthetic Editor","used_ms",3600000)),"apps_truncated",false,"movement",null,"health",null));
    }
    static RelayCrypto.Identity identity(JSONObject j,String owner,String name)throws Exception{return new RelayCrypto.Identity(owner,j.getString("id"),name,new KeyPair(RelayCrypto.publicKey(j.getString("sign_spki")),RelayCrypto.privateKey(j.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(j.getString("enc_spki")),RelayCrypto.privateKey(j.getString("enc_private_pkcs8_b64"))));}
    @Test public void actualEncryptedCacheRevisionAndSelectedDeviceUi()throws Exception{
        Context c=RuntimeEnvironment.getApplication();Store store=Store.get(c);java.lang.reflect.Field key=Store.class.getDeclaredField("dataKey");key.setAccessible(true);key.set(store,new SecretKeySpec(new byte[32],"AES"));
        JSONObject f=new JSONObject(new String(RelayHttp.bounded(getClass().getResourceAsStream("/synthetic-relay.json"),65536),java.nio.charset.StandardCharsets.UTF_8));
        JSONObject signed=f.getJSONObject("registry");String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
        RelayCrypto.Identity phone=identity(f.getJSONObject("sender"),owner,"Synthetic phone"),desktop=identity(f.getJSONObject("receiver"),owner,"Synthetic desktop");
        RelayLocal.pref(c).edit().putString("identity",store.seal(RelayCrypto.identityJson(phone).toString())).putString("registry",store.seal(signed.toString())).putString("owner_fp",registry.fingerprint).putLong("registry_version",registry.version).commit();
        RelayRegistry.Device peer=registry.devices.get(desktop.peer.id);String day=LocalDate.now().toString(),src=RelayCrypto.newId();
        SignedStats first=SignedStats.parse(StatsExportProtocol.signed(doc(desktop,src,day,1,7200000),desktop),owner,desktop.peer,"desktop");
        SignedStats second=SignedStats.parse(StatsExportProtocol.signed(doc(desktop,src,day,2,10800000),desktop),owner,desktop.peer,"desktop");
        RelayStatsCache.accept(c,registry,phone,peer,first);
        RelayStatsCache.accept(c,registry,phone,peer,second);
        RelayStatsCache.accept(c,registry,phone,peer,first); // stale replay never rolls backward
        assertEquals(2,RelayStatsCache.read(c,registry,phone,peer,day).base.revision);
        assertEquals(Long.valueOf(10800000),RelayStatsCache.read(c,registry,phone,peer,day).base.used);
        File[] rows=new File(c.getFilesDir(),"paired-stats-v2").listFiles();assertNotNull(rows);assertEquals(1,rows.length);
        String sealed=new String(Files.readAllBytes(rows[0].toPath()),java.nio.charset.StandardCharsets.UTF_8);assertTrue(sealed.startsWith("v2."));assertFalse(sealed.contains("Synthetic Editor"));
        DeviceHubActivity activity=Robolectric.buildActivity(DeviceHubActivity.class).setup().get();View root=activity.getWindow().getDecorView();
        StatsExportNativeTest.waitView(root,peer.peer.name+" · desktop").performClick();
        StatsExportNativeTest.waitView(root,"3h 0m");StatsExportNativeTest.waitView(root,"Synthetic Editor");StatsExportNativeTest.waitView(root,"Check and receive selected day");
        assertNull(StatsExportNativeTest.find(root,"Unique"));
        // A changed/unavailable owner registry immediately hides data and disallows writes; original encrypted report stays.
        RelayLocal.pref(c).edit().remove("registry").commit();
        assertNull(RelayStatsCache.read(c,registry,phone,peer,day));
        try{RelayStatsCache.accept(c,registry,phone,peer,second);fail("Absent current registry accepted");}catch(SecurityException expected){}
        assertEquals(sealed,new String(Files.readAllBytes(rows[0].toPath()),java.nio.charset.StandardCharsets.UTF_8));
        activity.finish();
    }
}
