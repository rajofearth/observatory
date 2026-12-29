package dev.observatory.probe;
import android.app.*;
import android.content.*;
import android.content.pm.ProviderInfo;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=30,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MediaBrowserNativeTest {
    private static final String AUTH="com.android.externalstorage.documents", ROOT="primary:SyntheticQA";
    private static final Uri TREE=DocumentsContract.buildTreeDocumentUri(AUTH,ROOT);
    private View find(View v,String text){if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View found=find(g.getChildAt(n),text);if(found!=null)return found;}}return null;}
    private View waitView(View v,String label)throws Exception{long end=System.nanoTime()+20_000_000_000L;while(System.nanoTime()<end){Shadows.shadowOf(Looper.getMainLooper()).idle();View found=find(v,label);if(found!=null)return found;Thread.sleep(25);}throw new AssertionError("Missing UI: "+label);}
    @Test public void pickerReadOnlyLocalAndUnpairedUi()throws Exception{
        Intent i=MediaBrowseStore.picker();assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE,i.getAction());assertTrue(i.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false));assertTrue((i.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0);assertTrue((i.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0);assertEquals(0,i.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertTrue(MediaBrowseStore.allowedTree(TREE));assertFalse(MediaBrowseStore.allowedTree(Uri.parse("file:///sdcard/SyntheticQA")));assertFalse(MediaBrowseStore.allowedTree(DocumentsContract.buildTreeDocumentUri("fake.cloud",ROOT)));assertFalse(MediaBrowseStore.allowedTree(DocumentsContract.buildDocumentUri(AUTH,ROOT)));
        MediaShareActivity a=Robolectric.buildActivity(MediaShareActivity.class).setup().get();View root=a.getWindow().getDecorView();waitView(root,"Nothing shared");waitView(root,"Pair a desktop");assertNull(find(root,"Choose read-only"));a.finish();
        try{MediaBrowseStore.create(RuntimeEnvironment.getApplication(),new Intent().setData(TREE),"00000000-0000-0000-0000-000000000000",true,true);fail("Missing read grant accepted");}catch(SecurityException expected){}
    }
    @Test public void visibleSessionIsExplicitAndNonSticky()throws Exception{
        MediaBrowseService s=Robolectric.buildService(MediaBrowseService.class).create().get();
        assertEquals(Service.START_NOT_STICKY,s.onStartCommand(null,0,1));
        assertFalse(MediaBrowseService.running);
        assertNull(Shadows.shadowOf(s).getLastForegroundNotification());
        s.onDestroy();
        MediaBrowseService foreground=Robolectric.buildService(MediaBrowseService.class).create().get();
        assertEquals(Service.START_NOT_STICKY,foreground.onStartCommand(new Intent().setAction("START"),0,2));
        Notification n=Shadows.shadowOf(foreground).getLastForegroundNotification();
        assertNotNull(n);assertEquals("Gallery sharing active",String.valueOf(n.extras.getCharSequence(Notification.EXTRA_TITLE)));
        assertTrue((n.flags&Notification.FLAG_ONGOING_EVENT)!=0);assertEquals("Stop sharing session",String.valueOf(n.actions[0].title));
        assertEquals(Service.START_NOT_STICKY,foreground.onStartCommand(new Intent().setAction("STOP"),0,3));
        foreground.onDestroy();assertFalse(MediaBrowseService.running);
    }
    static class FakeDocuments extends android.provider.DocumentsProvider {
        File payload,thumbnailPayload;int queries,reads,thumbnails;long modified=1700000000000L;
        @Override public boolean onCreate(){return true;}
        @Override public Cursor queryRoots(String[] projection){return new MatrixCursor(projection==null?new String[]{DocumentsContract.Root.COLUMN_ROOT_ID}:projection);}
        static final String[] COL={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        @Override public Cursor queryDocument(String id,String[] projection)throws FileNotFoundException{
            MatrixCursor c=new MatrixCursor(COL);if(ROOT.equals(id))c.addRow(new Object[]{ROOT,"SyntheticQA",DocumentsContract.Document.MIME_TYPE_DIR,null,null});
            else if(id.equals(ROOT+"/subfolder")||id.equals(ROOT+"/subfolder/deep"))c.addRow(new Object[]{id,id.substring(id.lastIndexOf('/')+1),DocumentsContract.Document.MIME_TYPE_DIR,null,null});
            else if(id.startsWith(ROOT+"/"))c.addRow(new Object[]{id,id.substring(id.lastIndexOf('/')+1),"image/jpeg",payload.length(),modified});
            else throw new FileNotFoundException("Out of scope");return c;
        }
        @Override public Cursor queryChildDocuments(String parent,String[] projection,String sortOrder)throws FileNotFoundException{
            queries++;MatrixCursor c=new MatrixCursor(COL);
            if(parent.equals(ROOT+"/subfolder")){c.addRow(new Object[]{parent+"/nested.jpg","nested.jpg","image/jpeg",payload.length(),modified});c.addRow(new Object[]{parent+"/deep","deep",DocumentsContract.Document.MIME_TYPE_DIR,null,null});return c;}
            if(parent.equals(ROOT+"/subfolder/deep")){c.addRow(new Object[]{parent+"/deep.jpg","deep.jpg","image/jpeg",payload.length(),modified});return c;}
            if(!ROOT.equals(parent))throw new FileNotFoundException("Out of scope");
            for(int n=0;n<60;n++){String name=String.format(Locale.ROOT,"fixture-%02d.jpg",n);c.addRow(new Object[]{ROOT+"/"+name,name,"image/jpeg",payload.length(),modified});}
            c.addRow(new Object[]{ROOT+"/subfolder","subfolder",DocumentsContract.Document.MIME_TYPE_DIR,null,null});
            c.addRow(new Object[]{ROOT+"/not-media.txt","not-media.txt","text/plain",4L,modified});return c;
        }
        @Override public boolean isChildDocument(String parent,String child){return (parent.equals(ROOT)||parent.startsWith(ROOT+"/"))&&child.startsWith(parent+"/");}
        @Override public android.content.res.AssetFileDescriptor openDocumentThumbnail(String id,android.graphics.Point size,CancellationSignal signal)throws FileNotFoundException{
            if(!isChildDocument(ROOT,id)||thumbnailPayload==null)throw new FileNotFoundException("Thumbnail denied");thumbnails++;return new android.content.res.AssetFileDescriptor(ParcelFileDescriptor.open(thumbnailPayload,ParcelFileDescriptor.MODE_READ_ONLY),0,thumbnailPayload.length());
        }
        @Override public ParcelFileDescriptor openDocument(String id,String mode,CancellationSignal signal)throws FileNotFoundException{
            if(!"r".equals(mode)||!isChildDocument(ROOT,id))throw new FileNotFoundException("Read only");reads++;return ParcelFileDescriptor.open(payload,ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }
    @Test public void syntheticGrantPagingRangeAndRevocation()throws Exception{
        Context c=RuntimeEnvironment.getApplication();
        Store store=Store.get(c);java.lang.reflect.Field key=Store.class.getDeclaredField("dataKey");key.setAccessible(true);key.set(store,new SecretKeySpec(new byte[32],"AES")); // test only; Android Keystore hardware not simulated
        JSONObject f=new JSONObject(new String(RelayHttp.bounded(getClass().getResourceAsStream("/synthetic-relay.json"),65536),java.nio.charset.StandardCharsets.UTF_8));JSONObject signed=f.getJSONObject("registry");String owner=signed.getJSONObject("registry").getString("owner_id");RelayRegistry registry=RelayRegistry.parse(signed,f.getString("owner_fingerprint"),0);JSONObject sender=f.getJSONObject("sender");
        RelayCrypto.Identity identity=new RelayCrypto.Identity(owner,sender.getString("id"),"Synthetic phone",new KeyPair(RelayCrypto.publicKey(sender.getString("sign_spki")),RelayCrypto.privateKey(sender.getString("sign_private_pkcs8_b64"))),new KeyPair(RelayCrypto.publicKey(sender.getString("enc_spki")),RelayCrypto.privateKey(sender.getString("enc_private_pkcs8_b64"))));
        RelayLocal.pref(c).edit().putString("identity",store.seal(RelayCrypto.identityJson(identity).toString())).putString("registry",store.seal(signed.toString())).putString("owner_fp",registry.fingerprint).putLong("registry_version",registry.version).commit();
        FakeDocuments provider=new FakeDocuments();ProviderInfo info=new ProviderInfo();info.authority=AUTH;info.exported=true;info.grantUriPermissions=true;info.readPermission="android.permission.MANAGE_DOCUMENTS";info.writePermission="android.permission.MANAGE_DOCUMENTS";provider.attachInfo(c,info);ShadowContentResolver.registerProviderInternal(AUTH,provider);
        byte[] data=new byte[4096];new Random(18).nextBytes(data);provider.payload=File.createTempFile("synthetic-android-media-",".bin",c.getCacheDir());try(FileOutputStream out=new FileOutputStream(provider.payload)){out.write(data);}
        Intent approved=new Intent().setData(TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        MediaBrowseStore.Scope scope=MediaBrowseStore.create(c,approved,f.getJSONObject("receiver").getString("id"),false,true);
        assertTrue(scope.grant.ops.contains("range"));assertFalse(scope.grant.ops.contains("thumbnail"));assertNotNull(MediaBrowseStore.load(c));
        MediaBrowseStore.Snapshot s=MediaBrowseStore.snapshot(c,scope,true);assertEquals(60,s.catalog.entries.size());assertEquals(1,provider.queries);assertEquals(0,provider.reads);
        JSONObject first=s.catalog.page(null,50),next=s.catalog.page(first.getString("next_cursor"),50);assertEquals(50,first.getJSONArray("entries").length());assertEquals(10,next.getJSONArray("entries").length());assertSame(s,MediaBrowseStore.snapshot(c,scope,false));assertEquals(1,provider.queries);
        MediaBrowseProtocol.Entry item=s.catalog.entries.get(0);JSONObject range=MediaBrowseStore.range(c,scope,s,item.id,item.revision,17,100);assertArrayEquals(Arrays.copyOfRange(data,17,117),RelayCrypto.unb64(range.getString("payload_b64")));assertEquals(1,provider.reads);
        try{MediaBrowseStore.thumbnail(c,scope,s,item.id,item.revision);fail("Thumbnail permission bypass");}catch(SecurityException expected){}
        MediaBrowseStore.revoke(c);assertNull(MediaBrowseStore.load(c));
        try{MediaBrowseStore.range(c,scope,s,item.id,item.revision,0,1);fail("Revoked scope opened content");}catch(SecurityException expected){}
        assertEquals(1,provider.reads);
        // New independent scope permits thumbnails, not full content. JPEG is generated test art, never user media.
        provider.thumbnailPayload=File.createTempFile("synthetic-thumbnail-",".jpg",c.getCacheDir());
        java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(512,384,java.awt.image.BufferedImage.TYPE_INT_RGB);java.awt.Graphics2D g=image.createGraphics();g.setColor(java.awt.Color.GREEN);g.fillRect(0,0,512,384);g.dispose();javax.imageio.ImageIO.write(image,"jpg",provider.thumbnailPayload);
        MediaBrowseStore.Scope thumbScope=MediaBrowseStore.create(c,approved,f.getJSONObject("receiver").getString("id"),true,false);
        MediaBrowseStore.Snapshot ts=MediaBrowseStore.snapshot(c,thumbScope,true);MediaBrowseProtocol.Entry te=ts.catalog.entries.get(0);
        try{MediaBrowseStore.range(c,thumbScope,ts,te.id,te.revision,0,1);fail("Range permission bypass");}catch(SecurityException expected){}
        JSONObject thumbnail=MediaBrowseStore.thumbnail(c,thumbScope,ts,te.id,te.revision);
        byte[] jpg=RelayCrypto.unb64(thumbnail.getString("payload_b64"));assertTrue(jpg.length>0&&jpg.length<=MediaBrowseProtocol.MAX_THUMB);assertEquals(RelayCrypto.hash(jpg),thumbnail.getString("sha256"));
        assertEquals(1,provider.thumbnails);assertEquals(1,provider.reads);
        MediaBrowseStore.revoke(c);
        MediaBrowseStore.Scope nav=MediaBrowseStore.create(c,approved,f.getJSONObject("receiver").getString("id"),false,true,true);
        int scans=provider.queries,reads=provider.reads;
        MediaBrowseStore.Snapshot root=MediaBrowseStore.snapshot(c,nav,null,true);assertEquals(61,root.catalog.entries.size());assertTrue(root.catalog.page(null,50).isNull("folder_id"));
        MediaBrowseProtocol.Entry folder=root.catalog.entries.stream().filter(x->"folder".equals(x.kind)).findFirst().get();
        assertEquals("inode/directory",folder.mime);assertNull(folder.bytes);assertFalse(folder.thumbnail);
        try{MediaBrowseStore.snapshot(c,nav,RelayCrypto.newId(),false);fail("Undiscovered handle");}catch(FileNotFoundException expected){}
        assertEquals(scans+1,provider.queries);
        MediaBrowseStore.Snapshot nested=MediaBrowseStore.snapshot(c,nav,folder.id,true);assertEquals(2,nested.catalog.entries.size());
        assertEquals(folder.id,nested.catalog.page(null,50).getString("folder_id"));assertSame(nested,MediaBrowseStore.snapshot(c,nav,folder.id,false));assertEquals(scans+2,provider.queries);
        String rootCursor=root.catalog.page(null,50).getString("next_cursor");try{nested.catalog.page(rootCursor,50);fail("Foreign folder cursor");}catch(SecurityException expected){}
        MediaBrowseProtocol.Entry nestedMedia=nested.catalog.entries.stream().filter(x->"media".equals(x.kind)).findFirst().get();
        assertSame(nested,MediaBrowseStore.snapshotForItem(c,nav,nestedMedia.id));assertEquals(reads,provider.reads);
        JSONObject nestedRange=MediaBrowseStore.range(c,nav,nested,nestedMedia.id,nestedMedia.revision,17,100);assertArrayEquals(Arrays.copyOfRange(data,17,117),RelayCrypto.unb64(nestedRange.getString("payload_b64")));
        assertEquals(reads+1,provider.reads);
        try{MediaBrowseStore.range(c,nav,root,folder.id,folder.revision,0,1);fail("Folder bytes");}catch(FileNotFoundException expected){}
        MediaBrowseStore.revoke(c);assertNull(MediaBrowseStore.load(c));
        try{MediaBrowseStore.snapshot(c,nav,folder.id,false);fail("Revoked folder");}catch(SecurityException expected){}
        assertEquals(reads+1,provider.reads);
        provider.thumbnailPayload.delete();provider.payload.delete();
    }
}
