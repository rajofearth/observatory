package dev.observatory.probe;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.util.concurrent.*;

/** Side-by-side, synthetic-only physical smoke harness. No production telemetry or private media. */
public final class RelayQaActivity extends Activity {
    static final String PACKAGE="dev.observatory.probe.unified.physicalqa";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean alive=true,busy=false;private DeviceUi ui;private TextView state;
    static void requireQa(Context c){if(!PACKAGE.equals(c.getPackageName()))throw new SecurityException("Synthetic QA package only");}
    static boolean ready(Context c){try{requireQa(c);return RelayLocal.registry(c)!=null&&RelayLocal.identity(c)!=null;}catch(Exception e){return false;}}
    @Override public void onCreate(Bundle b){super.onCreate(b);requireQa(this);ui=new DeviceUi(this);ui.bars();
        ScrollView sc=new ScrollView(this);LinearLayout root=ui.col();root.setPadding(ui.dp(20),ui.dp(20),ui.dp(20),ui.dp(20));root.setBackgroundColor(ui.bg);sc.addView(root);setContentView(sc);
        ui.add(root,ui.text("Observatory Relay QA",28,ui.ink,true),0);
        ui.add(root,ui.text("Synthetic test identities and files only. USB localhost relay. No access to production Observatory, mic, location, notifications, or phone data.",14,ui.muted,false),10);
        state=ui.text("Initialize to begin.",14,ui.ink,false);ui.add(root,state,16);
        ui.add(root,ui.button("Initialize synthetic fixture",true,()->run("Creating fixture…",this::seed)),16);
        ui.add(root,ui.button("Send synthetic text",false,()->{if(!ready(this)){state.setText("Initialize fixture first.");return;}startActivity(new Intent(this,DeviceShareActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"Observatory synthetic Android QA — no user data."));}),10);
        ui.add(root,ui.button("Queue 1 MiB synthetic file",false,()->run("Encrypting synthetic bytes…",this::stage)),10);
        ui.add(root,ui.button("Open transfers",false,()->startActivity(new Intent(this,RelayTransferActivity.class))),10);
    }
    interface Work{String doWork()throws Exception;}
    private void run(String title,Work task){if(busy)return;busy=true;state.setText(title);worker.submit(()->{String msg;try{msg=task.doWork();}catch(Exception e){msg="Synthetic QA failed: "+e.getClass().getSimpleName();}final String result=msg;runOnUiThread(()->{if(alive){busy=false;state.setText(result);}});});}
    private RelayCrypto.Identity fixtureIdentity(JSONObject f,JSONObject r)throws Exception{
        JSONObject d=f.getJSONObject("sender");return new RelayCrypto.Identity(r.getString("owner_id"),d.getString("id"),"Synthetic phone",
            new KeyPair(RelayCrypto.publicKey(d.getString("sign_spki")),RelayCrypto.privateKey(d.getString("sign_private_pkcs8_b64"))),
            new KeyPair(RelayCrypto.publicKey(d.getString("enc_spki")),RelayCrypto.privateKey(d.getString("enc_private_pkcs8_b64"))));
    }
    private String seed()throws Exception{
        requireQa(this);JSONObject f=new JSONObject(new String(RelayHttp.bounded(getAssets().open("relay-v1-synthetic.json"),65536),java.nio.charset.StandardCharsets.UTF_8));
        if(!f.getString("warning").startsWith("SYNTHETIC TEST KEYS ONLY"))throw new SecurityException("Not synthetic");
        JSONObject signed=f.getJSONObject("registry"),r=signed.getJSONObject("registry");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);RelayCrypto.Identity identity=fixtureIdentity(f,r);registry.own(identity);
        RelayCrypto.Identity current=RelayLocal.identity(this);if(current!=null&&!identity.peer.id.equals(current.peer.id))throw new SecurityException("Unexpected QA identity");
        if(!RelayLocal.pref(this).edit().putString("identity",Store.get(this).seal(RelayCrypto.identityJson(identity).toString())).putString("registry",Store.get(this).seal(signed.toString())).putString("owner_fp",registry.fingerprint).putLong("registry_version",registry.version).commit())throw new IOException("Could not persist fixture");
        return "Synthetic fixture ready. Open Transfers or send a synthetic file.";
    }
    private String stage()throws Exception{
        requireQa(this);RelayCrypto.Identity identity=RelayLocal.identity(this);RelayRegistry registry=RelayLocal.registry(this);if(identity==null||registry==null)throw new SecurityException("Initialize fixture");
        RelayRegistry.Device peer=null;for(RelayRegistry.Device d:registry.destinations(identity))if("desktop".equals(d.kind)){peer=d;break;}if(peer==null)throw new SecurityException("Fixture desktop missing");
        byte[] data=new byte[RelayCrypto.CHUNK+97];for(int i=0;i<data.length;i++)data[i]=(byte)(i*17+31);
        RelayFileQueue.Transfer t=RelayFileQueue.stage(new File(getFilesDir(),"device-transfers"),new ByteArrayInputStream(data),"android-synthetic-1m.bin","application/octet-stream","file",identity,peer.peer,null);
        return "Synthetic file queued. Open Transfers and press Retry transfer.\nSHA256 "+RelayCrypto.hash(data)+"\nID "+t.id();
    }
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
}
