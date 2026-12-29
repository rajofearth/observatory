package dev.observatory.probe;
import java.util.*;
/** Pure Web Mercator visible viewport geometry. */
final class MapTiles {
 static final double MAX_LAT=85.0511287798066; static final int MAX_VISIBLE=24;
 static double merc(double lat){lat=Math.max(-MAX_LAT,Math.min(MAX_LAT,lat));return Math.toDegrees(Math.log(Math.tan(Math.PI/4+Math.toRadians(lat)/2)));}
 static double lat(double merc){return Math.toDegrees(Math.atan(Math.sinh(Math.toRadians(merc))));}
 static final class Tile {
  final int z,x,y;final float left,top,right,bottom ;
  Tile(int z,int x,int y,float l,float t,float r,float b){this.z=z;this.x=x;this.y=y;left=l;top=t;right=r;bottom=b;}
  String key(){return z+"-"+x+"-"+y;}
  String url(){return "https://tile.openstreetmap.org/"+z+"/"+x+"/"+y+".png";}
 }
 static List<Tile> plan(double centerLat,double centerLon,double pxPerDeg,float cx,float cy,float l,float t,float r,float b,float zoom){
  if(!Double.isFinite(centerLat)||!Double.isFinite(centerLon)||!Double.isFinite(pxPerDeg)||pxPerDeg<=0||zoom<=0||r<=l||b<=t)return Collections.emptyList();
  double cm=merc(centerLat),west=centerLon+(l-cx)/pxPerDeg,east=centerLon+(r-cx)/pxPerDeg,north=Math.min(180,cm+(cy-t)/pxPerDeg),south=Math.max(-180,cm+(cy-b)/pxPerDeg);
  if(north<=south||!Double.isFinite(west)||!Double.isFinite(east)||east-west>360*MAX_VISIBLE)return Collections.emptyList();
  int z=Math.max(0,Math.min(19,(int)Math.floor(Math.log(pxPerDeg*zoom*360/256)/Math.log(2))));
  for(;z>=0;--z){int n=1<<z;double step=360.0/n;long x0=(long)Math.floor((west+180)/step),x1=(long)Math.ceil((east+180)/step)-1;
   int y0=Math.max(0,(int)Math.floor((180-north)/step)),y1=Math.min(n-1,(int)Math.ceil((180-south)/step)-1);
   if(x1<x0||y1<y0)return Collections.emptyList();
   if(x1-x0+1>MAX_VISIBLE||((x1-x0+1)*(y1-y0+1))>MAX_VISIBLE)continue;
   ArrayList<Tile> out=new ArrayList<>();
   for(int y=y0;y<=y1;y++)for(long x=x0;x<=x1;x++){double left=-180+x*step,top=180-y*step;
    float dx=(float)(cx+(left-centerLon)*pxPerDeg),dy=(float)(cy-(top-cm)*pxPerDeg),size=(float)(step*pxPerDeg);
    if(dx+size>l&&dx<r&&dy+size>t&&dy<b)out.add(new Tile(z,(int)Math.floorMod(x,(long)n),y,dx,dy,dx+size,dy+size));}
   return Collections.unmodifiableList(out);
  }return Collections.emptyList();
 }
}
