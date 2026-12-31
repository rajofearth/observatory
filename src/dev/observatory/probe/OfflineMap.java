package dev.observatory.probe;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;

/** Local-only basemap packs. Import explicitly selected files, never resolve route coordinates online. */
final class OfflineMap {
    static final int REQUEST_IMPORT=7421;
    private static final String FILE_NAME="offline-public-map.json.gz";
    private static OfflineMapData london,city,imported;
    private static boolean loaded=false;
    private OfflineMap(){}
    static Intent importIntent(){return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}
    static synchronized void preload(Context c){
        if(loaded)return;
        int id=c.getResources().getIdentifier("london_map","raw",c.getPackageName());
        if(id!=0)try(InputStream in=c.getResources().openRawResource(id)){london=OfflineMapData.read(in);}catch(Exception ignored){}
        int cityId=c.getResources().getIdentifier("sambhajinagar_map","raw",c.getPackageName());
        if(cityId!=0)try(InputStream in=c.getResources().openRawResource(cityId)){city=OfflineMapData.read(in);}catch(Exception ignored){}
        File file=new File(c.getFilesDir(),FILE_NAME);
        AtomicFile local=new AtomicFile(file);
        try(InputStream in=local.openRead()){imported=OfflineMapData.read(in);}catch(Exception ignored){}
        loaded=true;
    }
    static synchronized String installedName(){return imported==null?"Bundled city + London":imported.name;}
    static synchronized OfflineMapData select(double s,double w,double n,double e){
        if(imported!=null&&imported.covers(s,w,n,e))return imported;
        if(city!=null&&city.covers(s,w,n,e))return city;
        return london!=null&&london.covers(s,w,n,e)?london:null;
    }
    static synchronized OfflineMapData overview(){return city!=null?city:london;}
    static String importPack(Context c,Uri uri)throws IOException{
        if(uri==null||!"content".equals(uri.getScheme())||!DocumentsContract.isDocumentUri(c,uri))throw new IOException("Choose a local offline map pack.");
        String authority=uri.getAuthority();
        if(!"com.android.externalstorage.documents".equals(authority)&&!"com.android.providers.downloads.documents".equals(authority)&&!"com.android.providers.media.documents".equals(authority))
            throw new IOException("Choose a pack from local storage or Downloads.");
        byte[] raw;
        try(InputStream in=c.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)throw new IOException("Could not open map pack.");
            byte[] b=new byte[16384];int n,total=0;while((n=in.read(b))!=-1){if(n==0)continue;total+=n;if(total>OfflineMapData.MAX_BYTES)throw new IOException("Offline map pack is too large.");out.write(b,0,n);}raw=out.toByteArray();
        }
        OfflineMapData map=OfflineMapData.read(new ByteArrayInputStream(raw));
        // Validate before replacing the prior public map; AtomicFile recovers interruption.
        AtomicFile local=new AtomicFile(new File(c.getFilesDir(),FILE_NAME));FileOutputStream out=null;
        try{out=local.startWrite();out.write(raw);local.finishWrite(out);out=null;}catch(IOException e){if(out!=null)local.failWrite(out);throw e;}
        synchronized(OfflineMap.class){imported=map;}
        return map.name;
    }
    static final class Projection {
        final double centerLat,centerLon,cos,scale,centerMerc;final float cx,cy;final boolean web;
        Projection(double centerLat,double centerLon,double cos,double scale,float cx,float cy){
            this(centerLat,centerLon,cos,scale,cx,cy,false);
        }
        Projection(double centerLat,double centerLon,double cos,double scale,float cx,float cy,boolean web){
            this.centerLat=centerLat;this.centerLon=centerLon;this.cos=cos;this.scale=scale;this.cx=cx;this.cy=cy;this.web=web;centerMerc=MapTiles.merc(centerLat);
        }
        float x(double lon){return (float)(cx+(lon-centerLon)*cos*scale);}
        float y(double lat){return (float)(cy-(web?(MapTiles.merc(lat)-centerMerc)*cos:(lat-centerLat))*scale);}
        double latitudeAt(float py){return web?MapTiles.lat(centerMerc+(cy-py)/(cos*scale)):centerLat+(cy-py)/scale;}
    }
    /** Cached native paths; no allocations per pan or zoom frame. */
    static final class Layer {
        final OfflineMapData data;final Projection projection;final RectF coverage;final Rect labelClip=new Rect();final ArrayList<Shape> shapes=new ArrayList<>(),labels=new ArrayList<>();final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final class Shape {
            final int kind;final Path path;final String label;final float lx,ly;final RectF bounds=new RectF();
            Shape(int k,Path p,String l,float x,float y){kind=k;path=p;label=l;lx=x;ly=y;p.computeBounds(bounds,true);}
            boolean visible(Rect clip,float padding){return bounds.right+padding>=clip.left&&bounds.left-padding<=clip.right&&bounds.bottom+padding>=clip.top&&bounds.top-padding<=clip.bottom;}
        }
        Layer(OfflineMapData data,Projection projection,int width,int height){
            this.data=data;this.projection=projection;coverage=new RectF(projection.x(data.west),projection.y(data.north),projection.x(data.east),projection.y(data.south));
            double s=projection.latitudeAt(height+100),n=projection.latitudeAt(-100);
            double w=projection.centerLon-(width+100)/(projection.cos*projection.scale),e=projection.centerLon+(width+100)/(projection.cos*projection.scale);
            for(OfflineMapData.Feature f:data.features){
                if(!f.intersects(s,w,n,e))continue;
                double[] coords=f.coordinates;Path path=new Path();path.moveTo(projection.x(coords[1]),projection.y(coords[0]));
                for(int i=2;i<coords.length;i+=2)path.lineTo(projection.x(coords[i+1]),projection.y(coords[i]));if(f.kind<=1)path.close();
                int mid=((coords.length/2)/2)*2;shapes.add(new Shape(f.kind,path,f.name,projection.x(coords[mid+1]),projection.y(coords[mid])));
            }
            HashSet<String> used=new HashSet<>();
            for(Shape candidate:shapes){
                if(candidate.label.isEmpty()||(candidate.kind>1&&candidate.kind<6)||used.contains(candidate.label)||!coverage.contains(candidate.lx,candidate.ly)||candidate.lx<0||candidate.lx>width||candidate.ly<0||candidate.ly>height)continue;
                boolean near=false;for(Shape prior:labels)if(Math.abs(prior.lx-candidate.lx)<width/5f&&Math.abs(prior.ly-candidate.ly)<height/10f){near=true;break;}
                if(near)continue;used.add(candidate.label);labels.add(candidate);if(labels.size()>=12)break;
            }
        }
        void draw(Canvas c,float density,float zoom,boolean dark){
            c.save();c.clipRect(coverage);paint.setStyle(Paint.Style.FILL);paint.setColor(dark?0xff262d2b:0xffedf0eb);c.drawRect(coverage,paint);
            if(!c.getClipBounds(labelClip)){c.restore();return;}
            final float overscan=8f*density; // exceeds half-width of all strokes at every supported zoom
            // Vegetation/water areas before waterways and road hierarchy.
            for(int kind=1;kind>=0;kind--)for(Shape s:shapes)if(s.kind==kind&&s.visible(labelClip,overscan)){paint.setColor(kind==0?(dark?0xff344b56:0xffc2dfe6):(dark?0xff394a36:0xffd8e7cf));c.drawPath(s.path,paint);}
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStyle(Paint.Style.STROKE);
            float strokeScale=density/(float)Math.sqrt(Math.max(1,zoom));
            for(Shape s:shapes){
                if(s.kind<2||!s.visible(labelClip,overscan))continue;float width=(s.kind==2?1.3f:s.kind==3?.65f:s.kind==4?1.5f:s.kind==5?2.0f:s.kind==6?3f:4f)*strokeScale;
                if(s.kind>=4){paint.setStrokeWidth(width+1.25f*strokeScale);paint.setColor(dark?0xff3f4945:0xffc8ceca);c.drawPath(s.path,paint);}
                paint.setStrokeWidth(width);
                paint.setColor(s.kind==2?(dark?0xff567888:0xffa6cdd9):s.kind==3?(dark?0xff6c796e:0xffa7b3a2):s.kind>=6?(dark?0xff79705a:0xfffbefd5):(dark?0xff56635d:0xffffffff));
                c.drawPath(s.path,paint);
            }
            // A few named public landmarks/major roads, deduplicated and spatially separated.
            paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(9.5f*density/zoom);
            paint.setColor(dark?0xffc0cac0:0xff5f6c60);
            for(Shape label:labels){float half=paint.measureText(label.label)/2f;if(label.lx-half<labelClip.left||label.lx+half>labelClip.right||label.ly-paint.getTextSize()<labelClip.top||label.ly+paint.getTextSize()/3>labelClip.bottom)continue;c.drawText(label.label,label.lx,label.ly,paint);}
            paint.setTextAlign(Paint.Align.LEFT);c.restore();
        }
    }
}
