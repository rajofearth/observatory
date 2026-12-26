package dev.observatory.probe;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Bounded ODbL OpenStreetMap geometry pack; no network API or GPS input. */
final class OfflineMapData {
    static final int MAX_BYTES=5*1024*1024,MAX_FEATURES=10000,MAX_POINTS=200000;
    static final String ATTRIBUTION="© OpenStreetMap contributors",COPYRIGHT="https://www.openstreetmap.org/copyright";
    final String name,timestamp;final double south,west,north,east;final List<Feature> features;
    static final class Feature {
        final int kind;final String name;final double[] coordinates;final double south,west,north,east;
        Feature(int kind,String name,double[] points) {
            this.kind=kind;this.name=name;coordinates=points;
            double s=90,w=180,n=-90,e=-180;
            for(int i=0;i<points.length;i+=2){s=Math.min(s,points[i]);n=Math.max(n,points[i]);w=Math.min(w,points[i+1]);e=Math.max(e,points[i+1]);}
            south=s;west=w;north=n;east=e;
        }
        boolean intersects(double s,double w,double n,double e){return north>=s&&south<=n&&east>=w&&west<=e;}
    }
    private OfflineMapData(String name,String timestamp,double s,double w,double n,double e,List<Feature> features){
        this.name=name;this.timestamp=timestamp;south=s;west=w;north=n;east=e;this.features=Collections.unmodifiableList(features);
    }
    boolean covers(double s,double w,double n,double e){return Double.isFinite(s)&&Double.isFinite(w)&&Double.isFinite(n)&&Double.isFinite(e)&&s<=n&&w<=e&&s>=south&&n<=north&&w>=west&&e<=east;}
    static OfflineMapData read(InputStream source)throws IOException{
        try(InputStream in=new GZIPInputStream(source);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[16384];int len,total=0;while((len=in.read(b))!=-1){if(len==0)continue;total+=len;if(total>MAX_BYTES)throw new IOException("Offline map is larger than 5 MiB decoded.");out.write(b,0,len);}
            return parse(new String(out.toByteArray(),StandardCharsets.UTF_8));
        }
    }
    static OfflineMapData parse(String json)throws IOException{
        try{
            JSONObject root=new JSONObject(json);
            if(root.optInt("schema")!=1||!"OpenStreetMap".equals(root.optString("source"))||!"ODbL-1.0".equals(root.optString("license")))throw new IOException("Unsupported offline map format or license.");
            String name=root.optString("name");String time=root.optString("timestamp","unknown");
            if(name.isEmpty()||name.length()>120||time.length()>80)throw new IOException("Invalid offline map metadata.");
            JSONArray bounds=root.getJSONArray("bounds");if(bounds.length()!=4)throw new IOException("Invalid map bounds.");
            double s=bounds.getDouble(0),w=bounds.getDouble(1),n=bounds.getDouble(2),e=bounds.getDouble(3);
            if(!Double.isFinite(s)||!Double.isFinite(w)||!Double.isFinite(n)||!Double.isFinite(e)||s<-85||n>85||w<-180||e>180||s>=n||w>=e||n-s>3||e-w>3)throw new IOException("Offline map region is invalid or too large.");
            JSONArray entries=root.getJSONArray("features");
            if(entries.length()<1||entries.length()>MAX_FEATURES)throw new IOException("Offline map feature limit exceeded.");
            List<Feature> result=new ArrayList<>(entries.length());int count=0;
            for(int k=0;k<entries.length();k++){
                JSONArray entry=entries.getJSONArray(k);if(entry.length()!=3)throw new IOException("Invalid map feature.");
                int kind=entry.getInt(0);String label=entry.getString(1);JSONArray coords=entry.getJSONArray(2);
                if(kind<0||kind>7||label.length()>120||coords.length()<4||coords.length()%2!=0||coords.length()/2>MAX_POINTS-count)throw new IOException("Invalid map feature geometry.");
                double[] points=new double[coords.length()];
                for(int i=0;i<points.length;i+=2){double lat=coords.getDouble(i),lon=coords.getDouble(i+1);if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IOException("Invalid geographic coordinate.");points[i]=lat;points[i+1]=lon;}
                if(kind<=1&&(points.length<8||points[0]!=points[points.length-2]||points[1]!=points[points.length-1]))throw new IOException("Open polygon in map data.");
                count+=points.length/2;result.add(new Feature(kind,label,points));
            }
            result.sort(Comparator.comparingInt(feature->feature.kind));
            return new OfflineMapData(name,time,s,w,n,e,result);
        }catch(JSONException|IllegalArgumentException e){throw new IOException("Could not read offline map data.");}
    }
}
