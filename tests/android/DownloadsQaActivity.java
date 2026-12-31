package dev.observatory.probe;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.net.Uri;
import android.content.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.util.*;

public final class DownloadsQaActivity extends Activity {
  TextView result;
  static void require(boolean x,String msg){if(!x)throw new AssertionError(msg);}
  static RelayCrypto.Identity identity(JSONObject f,String name,String owner)throws Exception{return new RelayCrypto.Identity(owner,f.getString("id"),name,new KeyPair(RelayCrypto.publicKey(f.getString("sign_spki")),RelayCrypto.privateKey(f.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(f.getString("enc_spki")),RelayCrypto.privateKey(f.getString("enc_private_pkcs8_b64"))));}
  @Override public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(20,20,20,20);result=new TextView(this);result.setTextSize(16);result.setText("Synthetic QA only. Saves two synthetic files to Downloads/Observatory-saves. No private files read.");Button start=new Button(this);start.setText("Run synthetic downloads test");start.setOnClickListener(v->{start.setEnabled(false);new Thread(()->{try{runTest();}catch(Throwable e){report("FAIL "+e.getClass().getSimpleName()+": "+e.getMessage());}}).start();});l.addView(start);l.addView(result);setContentView(l);}
  void report(String s){runOnUiThread(()->result.setText(s));try(FileOutputStream f=openFileOutput("qa-report.txt",MODE_PRIVATE)){f.write(s.getBytes("UTF-8"));f.getFD().sync();}catch(Exception ignored){}}
  void runTest()throws Exception {
    JSONObject f=new JSONObject(new String(RelayHttp.bounded(getAssets().open("relay-v1-synthetic.json"),1<<20),"UTF-8"));JSONObject signed=f.getJSONObject("registry");String owner=signed.getJSONObject("registry").getString("owner_id");
    RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);
    RelayCrypto.Identity sender=identity(f.getJSONObject("receiver"),"Synthetic desktop",owner),receiver=identity(f.getJSONObject("sender"),"Synthetic phone",owner);
    File spool=new File(getFilesDir(),"qa-spool"),receipts=new File(getFilesDir(),"qa-receipts");
    // Use unique test-generated filename, never an existing personal filename.
    String name="observatory-qa-"+System.currentTimeMillis()+".bin";byte[] a=new byte[1048699],b=new byte[1048701];new Random(42).nextBytes(a);new Random(43).nextBytes(b);
    RelayFileQueue.Transfer t1=RelayFileQueue.stage(spool,new ByteArrayInputStream(a),name,"application/octet-stream","file",sender,receiver.peer,null);
    RelayFileQueue.Transfer t2=RelayFileQueue.stage(spool,new ByteArrayInputStream(b),name,"application/octet-stream","file",sender,receiver.peer,null);
    RelayIncoming.Item i1=RelayIncoming.verify(t1.manifest,t1.signature,RelayHttp.hash(t1.manifest),receiver,registry);
    RelayIncoming.Item i2=RelayIncoming.verify(t2.manifest,t2.signature,RelayHttp.hash(t2.manifest),receiver,registry);
    RelayIncoming.Meta m1=RelayIncoming.metadata(i1,receiver),m2=RelayIncoming.metadata(i2,receiver);
    // Simulate a process stop after publication before the receipt exists, then retry actual encrypted incoming.
    RelayDownloadsDestination first=new RelayDownloadsDestination(this);
    try(OutputStream out=first.openNew(m1,i1.id())){out.write(a);}
    first.finish(m1);String n1=first.actualName();require(first.committed(),"first publication");
    final int[] acks={0};
    RelayDownloadsDestination retry=new RelayDownloadsDestination(this);
    RelayIncoming.receive(i1,receiver,registry,receipts,retry,(i,n)->t1.chunk(n),(i,r)->{require(retry.committed(),"receipt after verified publication");RelayFileQueue.acceptReceipt(t1,receiver.peer,r.getJSONObject("receipt"),r.getString("receipt_sig"));acks[0]++;},null);
    require(n1.equals(retry.actualName()),"reused committed row");
    RelayIncoming.receive(i1,receiver,registry,receipts,new RelayDownloadsDestination(this),(i,n)->{throw new AssertionError("duplicate payload fetched");},(i,r)->{RelayFileQueue.acceptReceipt(t1,receiver.peer,r.getJSONObject("receipt"),r.getString("receipt_sig"));acks[0]++;},null);
    RelayDownloadsDestination next=new RelayDownloadsDestination(this);
    RelayIncoming.receive(i2,receiver,registry,receipts,next,(i,n)->t2.chunk(n),(i,r)->{require(next.committed(),"collision receipt after publish");RelayFileQueue.acceptReceipt(t2,receiver.peer,r.getJSONObject("receipt"),r.getString("receipt_sig"));acks[0]++;},null);
    require(!n1.equals(next.actualName()),"collision names differ");
    // Read back only the two exact synthetic MediaStore rows using the app's private journal.
    for(RelayIncoming.Item i:Arrays.asList(i1,i2)){
      JSONObject j=new JSONObject(new String(RelayHttp.bounded(new FileInputStream(new File(getFilesDir(),"device-incoming-downloads/"+i.id()+".json")),4096),"UTF-8"));
      RelayIncoming.verifyReadback(getContentResolver().openInputStream(Uri.parse(j.getString("uri"))),RelayIncoming.metadata(i,receiver));
    }
    require(acks[0]==3,"three verified signed acknowledgments");
    report("PASS: actual Android Downloads provider\nNo picker, no storage permission\nCollision preserved both files\nInterrupted receipt reused same row\nReplay skipped payload\n3 signed receipts verified\n"+n1+"\n"+m1.length+" bytes · "+m1.hash+"\n"+next.actualName()+"\n"+m2.length+" bytes · "+m2.hash);
  }
}
