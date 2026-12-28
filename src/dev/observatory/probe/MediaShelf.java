package dev.observatory.probe;
import android.content.*;
import android.net.Uri;
import android.provider.*;
import android.database.Cursor;
import org.json.*;
import java.util.*;

/** Explicit SAF-granted media only. No filesystem traversal or broad media index. */
final class MediaShelf {
    static final class Item{final Uri uri;final String name,mime;final Long bytes;Item(Uri u,String n,String m,Long b){uri=u;name=n;mime=m;bytes=b;}}
    private static SharedPreferences pref(Context c){return c.getSharedPreferences("observatory_media_shelf",Context.MODE_PRIVATE);}
    static List<Uri> uris(Context c)throws Exception{
        String saved=pref(c).getString("handles",null);List<Uri> out=new ArrayList<>();if(saved==null)return out;
        JSONArray a=new JSONArray(Store.get(c).open(saved));for(int i=0;i<a.length();i++){Uri u=Uri.parse(a.getString(i));if("content".equals(u.getScheme()))out.add(u);}return out;
    }
    private static void save(Context c,List<Uri> list)throws Exception{JSONArray a=new JSONArray();for(Uri u:list)a.put(u.toString());if(!pref(c).edit().putString("handles",Store.get(c).seal(a.toString())).commit())throw new java.io.IOException("Could not save media handles");}
    static Intent picker(){return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);}
    static synchronized int add(Context c,Intent result)throws Exception{
        List<Uri> current=uris(c),selected=new ArrayList<>();if(result.getData()!=null)selected.add(result.getData());if(result.getClipData()!=null)for(int i=0;i<result.getClipData().getItemCount()&&i<100;i++)selected.add(result.getClipData().getItemAt(i).getUri());
        int count=0;for(Uri u:selected){if(u==null||!"content".equals(u.getScheme())||current.contains(u)||current.size()>=500)continue;
            String mime=c.getContentResolver().getType(u);if(mime==null||!mime.startsWith("image/")&&!mime.startsWith("video/"))continue;
            // Persist only the read grant actually returned by the system.
            if((result.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)continue;
            try{c.getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);current.add(u);count++;}catch(SecurityException ignored){}
        }save(c,current);return count;
    }
    static List<Item> items(Context c)throws Exception{
        List<Item> list=new ArrayList<>();for(Uri u:uris(c)){String name="Unavailable item",mime=null;Long size=null;try{
            mime=c.getContentResolver().getType(u);try(Cursor cursor=c.getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){if(cursor!=null&&cursor.moveToFirst()){name=RelayFileQueue.name(cursor.getString(0));if(!cursor.isNull(1))size=cursor.getLong(1);}}
        }catch(Exception ignored){}list.add(new Item(u,name,mime,size));}return list;
    }
    static synchronized void remove(Context c,Uri u)throws Exception{List<Uri> all=uris(c);all.remove(u);save(c,all);try{c.getContentResolver().releasePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}}
    static Uri mediaUri(Context c,Uri u){try{Uri m=MediaStore.getMediaUri(c,u);return m!=null&&"media".equals(m.getAuthority())?m:null;}catch(Exception e){return null;}}
}
