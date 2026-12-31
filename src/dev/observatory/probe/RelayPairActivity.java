package dev.observatory.probe;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;

/** Signed files exchanged with the owner's trusted device. No manual key typing or public pairing endpoint. */
public final class RelayPairActivity extends Activity {
    private static final int OFFER=7721,CANDIDATE=7722,APPROVAL=7723,ENDPOINT=7724;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private DeviceUi ui;private LinearLayout body;private TextView message;private boolean alive=true,busy=false;private String notice="";
    private RelayPairing.Candidate pending;private RelayRegistry registry;private RelayEndpoint endpoint;
    @Override public void onCreate(Bundle b){super.onCreate(b);ui=new DeviceUi(this);ui.bars();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(ui.bg);LinearLayout all=ui.col();all.setPadding(ui.dp(18),ui.dp(10),ui.dp(18),ui.dp(20));all.setBackgroundColor(ui.bg);
        ui.add(all,ui.back("‹  Devices",this::finish),0);ui.add(all,ui.text("Connect devices",28,ui.ink,true),8);message=ui.text("Opening pairing…",13,ui.muted,false);ui.add(all,message,8);body=ui.col();ui.add(all,body,10);scroll.addView(all);setContentView(scroll);reload();
    }
    @Override protected void onDestroy(){alive=false;worker.shutdown();super.onDestroy();}
    private void status(String m){notice=m;message.setText(m);}
    private void reload(){if(!alive)return;worker.submit(()->{RelayRegistry r=null;RelayEndpoint e=null;RelayPairing.Candidate c=null;try{r=RelayLocal.registry(this);}catch(Exception ignored){}try{if(r==null)c=RelayLocal.pendingCandidate(this);else e=RelayLocal.endpoint(this);}catch(Exception ignored){}
        final RelayRegistry rg=r;final RelayEndpoint ep=e;final RelayPairing.Candidate p=c;runOnUiThread(()->{if(!alive)return;registry=rg;endpoint=ep;pending=p;busy=false;render();});});}
    private void render(){if(!alive)return;body.removeAllViews();message.setText(notice.isEmpty()?(registry==null?"Pair with a computer you trust.":"Trusted owner verified."):notice);
        if(registry==null){
            LinearLayout step=ui.card(body,0);ui.add(step,ui.badge(pending==null?"Step 1 of 3":"Step 2–3 of 3",true),0);
            if(pending==null){
                ui.add(step,ui.text("Start with an invitation",22,ui.ink,true),12);
                ui.add(step,ui.text("Create an invitation on your trusted computer. It expires after five minutes. Choose that signed file here.",14,ui.muted,false),6);
                Button choose=ui.button("Choose invitation",true,()->pick(OFFER));choose.setEnabled(!busy);ui.add(step,choose,14);
                ui.section(body,"What happens next",16);LinearLayout guide=ui.card(body,8);ui.add(guide,ui.text("2. Export your device request",16,ui.ink,true),0);ui.add(guide,ui.text("Your computer verifies and approves this phone.",13,ui.muted,false),6);ui.divider(guide);ui.add(guide,ui.text("3. Import the signed approval",16,ui.ink,true),0);ui.add(guide,ui.text("Only an approved device can exchange files.",13,ui.muted,false),6);
            }else{
                ui.add(step,ui.text("Approve this phone",22,ui.ink,true),12);
                ui.add(step,ui.text("Save your device request, open it on the trusted computer, and compare this fingerprint on both screens.",14,ui.muted,false),6);
                ui.add(step,fingerprint(pending.fingerprint),12);Button save=ui.button("Save device request",true,()->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"observatory-pair-request.json").putExtra(Intent.EXTRA_LOCAL_ONLY,true),CANDIDATE));save.setEnabled(!busy);ui.add(step,save,14);
                LinearLayout approval=ui.card(body,12);ui.add(approval,ui.text("Already approved?",18,ui.ink,true),0);ui.add(approval,ui.text("Choose the signed approval from your computer before the invitation expires.",13,ui.muted,false),6);Button choose=ui.button("Choose signed approval",true,()->pick(APPROVAL));choose.setEnabled(!busy);ui.add(approval,choose,10);ui.add(body,ui.button("Use another invitation",false,()->pick(OFFER)),10);
            }
        }else{
            LinearLayout owner=ui.card(body,0);ui.add(owner,ui.badge("Trusted owner verified",true),0);ui.add(owner,ui.text("Owner fingerprint",18,ui.ink,true),10);ui.add(owner,fingerprint(registry.fingerprint),8);ui.add(owner,ui.text("Registry version "+registry.version,13,ui.muted,false),6);
            ui.add(owner,ui.button("Refresh signed registry",false,()->pick(APPROVAL)),10);
            LinearLayout channel=ui.card(body,12);ui.add(channel,ui.text("Relay connection",18,ui.ink,true),0);
            ui.add(channel,ui.text(endpoint==null?"No secure connection configured. Files will stay on this device.":"Approved connection: "+endpoint.origin,13,ui.muted,false),7);
            ui.add(channel,ui.button(endpoint==null?"Choose connection file":"Replace connection file",true,()->pick(ENDPOINT)),10);
            if(endpoint!=null)ui.add(channel,ui.button("Open transfers",false,()->startActivity(new Intent(this,RelayTransferActivity.class))),8);
        }
    }
    private TextView fingerprint(String fp){StringBuilder b=new StringBuilder();for(int i=0;i<fp.length();i+=4){if(i>0)b.append(i%32==0?'\n':' ');b.append(fp.substring(i,Math.min(i+4,fp.length())).toUpperCase(java.util.Locale.ROOT));}TextView t=ui.text(b.toString(),14,ui.ink,true);t.setTypeface(android.graphics.Typeface.MONOSPACE);t.setTextIsSelectable(true);return t;}
    private void pick(int code){if(busy)return;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_LOCAL_ONLY,true),code);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||busy)return;Uri uri=data.getData();if(uri==null||!"content".equals(uri.getScheme()))return;
        busy=true;status("Verifying signed data…");worker.submit(()->{String outcome="";
            try{
                if(request==CANDIDATE){RelayPairing.Candidate c=RelayLocal.pendingCandidate(this);if(c==null)throw new SecurityException("Invitation expired");try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();out.write(RelayCrypto.bytes(RelayCrypto.canonical(c.request)));}outcome="Signed device request saved. Approve the exact fingerprint on the owner device.";}
                else{JSONObject signed=new JSONObject(new String(RelayHttp.bounded(getContentResolver().openInputStream(uri),131072),java.nio.charset.StandardCharsets.UTF_8));
                    if(request==OFFER){RelayPairing.Offer o=RelayPairing.offer(signed,System.currentTimeMillis());runOnUiThread(()->confirm(o));return;}
                    if(request==APPROVAL){RelayRegistry current=RelayLocal.registry(this);if(current==null)RelayLocal.finishPair(this,signed);else RelayLocal.importRegistry(this,signed,current.fingerprint);outcome="Signed registry verified.";}
                    else if(request==ENDPOINT){RelayRegistry r=RelayLocal.registry(this);if(r==null)throw new SecurityException("Pair first");RelayEndpoint e=RelayEndpoint.parse(signed,r,System.currentTimeMillis());runOnUiThread(()->confirmEndpoint(e));return;}}
            }catch(Exception e){outcome="Signed file rejected or expired. Existing pairing and local data unchanged.";}
            final String m=outcome;runOnUiThread(()->{if(!alive)return;status(m);reload();});});
    }
    private void confirm(RelayPairing.Offer offer){
        if(!alive)return;LinearLayout panel=ui.col();panel.setPadding(ui.dp(18),ui.dp(4),ui.dp(18),0);ui.add(panel,ui.text("Compare the complete fingerprint with the trusted owner device. Do not trust an invitation alone.",13,ui.muted,false),0);ui.add(panel,fingerprint(offer.fingerprint),12);
        CheckBox agree=new CheckBox(this);agree.setText("The owner fingerprint matches");ui.add(panel,agree,8);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Verify owner identity").setView(panel).setNegativeButton("Cancel",(d,w)->{busy=false;status("Pairing cancelled.");render();}).setPositiveButton("Accept invitation",(d,w)->worker.submit(()->{
            String msg;try{RelayLocal.beginPair(this,offer,offer.fingerprint);msg="Invitation verified. Export your signed candidate request.";}catch(Exception e){msg="Invitation expired or could not be saved.";}final String m=msg;runOnUiThread(()->{if(alive){status(m);reload();}});})).create();
        dialog.setOnCancelListener(d->{busy=false;status("Pairing cancelled.");render();});dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);agree.setOnCheckedChangeListener((b,checked)->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(checked));
    }
    private void confirmEndpoint(RelayEndpoint e){
        if(!alive)return;AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Connect approved relay?").setMessage("Owner-signed endpoint: "+e.origin+"\nOnly encrypted transfers and signed protocol metadata go to this endpoint.")
            .setNegativeButton("Cancel",(d,w)->{busy=false;status("Connection unchanged.");render();})
            .setPositiveButton("Connect",(d,w)->worker.submit(()->{String msg;try{RelayLocal.installEndpoint(this,e.signed);msg="Owner-approved HTTPS relay configured. Open Transfers to check connection.";}catch(Exception ex){msg="Descriptor rejected. Connection unchanged.";}final String m=msg;runOnUiThread(()->{if(alive){status(m);reload();}});})).create();
        dialog.setOnCancelListener(d->{busy=false;render();});dialog.show();
    }
}
