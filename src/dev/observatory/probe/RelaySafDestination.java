package dev.observatory.probe;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;

/** Android system folder picker grants only this user-selected local tree; never overwrites a document. */
final class RelaySafDestination implements RelayIncoming.Destination {
    private final Uri tree;private final ContentResolver resolver;private Uri created;private boolean durable;
    RelaySafDestination(Context c,Intent approved)throws Exception{
        resolver=c.getApplicationContext().getContentResolver();
        if(approved==null||(approved.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0||(approved.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0)throw new SecurityException("Read/write grants required");
        tree=approved.getData();if(tree==null||!"content".equals(tree.getScheme())||!DocumentsContract.isTreeUri(tree)||!"com.android.externalstorage.documents".equals(tree.getAuthority()))throw new SecurityException("Choose a local document folder");
        if(!"primary:Documents/ObservatoryRelayQA".equals(DocumentsContract.getTreeDocumentId(tree)))throw new SecurityException("QA can only write to Documents/ObservatoryRelayQA");
    }
    static Intent picker(){return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION).putExtra(Intent.EXTRA_LOCAL_ONLY,true).putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Documents/ObservatoryRelayQA"));}
    @Override public OutputStream openNew(RelayIncoming.Meta m,String id)throws Exception{
        if(created!=null)throw new IOException("Destination reused");String root=DocumentsContract.getTreeDocumentId(tree),name=m.uniqueName(id);
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,root),children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);Set<String> oldIds=new HashSet<>();
        try(Cursor cur=resolver.query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_DOCUMENT_ID},null,null,null)){
            if(cur==null)throw new IOException("Cannot safely inspect destination");int n=0;while(cur.moveToNext()){if(++n>20000)throw new IOException("Destination too large");if(name.equals(cur.getString(0)))throw new IOException("Destination already exists; nothing overwritten");oldIds.add(cur.getString(1));}
        }
        Uri newDoc=DocumentsContract.createDocument(resolver,parent,m.mime,name);
        if(newDoc==null||!tree.getAuthority().equals(newDoc.getAuthority())||oldIds.contains(DocumentsContract.getDocumentId(newDoc)))throw new IOException("Provider did not create a new document");
        created=newDoc;ParcelFileDescriptor fd=resolver.openFileDescriptor(created,"w");if(fd==null)throw new IOException("No new output descriptor");
        return new ParcelFileDescriptor.AutoCloseOutputStream(fd){@Override public void close()throws IOException{try{flush();getFD().sync();}finally{super.close();}}};
    }
    @Override public void finish(RelayIncoming.Meta meta)throws Exception{if(created==null)throw new IOException("No document");RelayIncoming.verifyReadback(resolver.openInputStream(created),meta);durable=true;}
    @Override public void abort(){if(created!=null&&!durable){try{DocumentsContract.deleteDocument(resolver,created);}catch(Exception ignored){/* Retained partial if provider refuses deletion. No receipt. */}}}
}
