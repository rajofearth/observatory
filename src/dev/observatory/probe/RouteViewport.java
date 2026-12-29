package dev.observatory.probe;
/**
 * Actual map view geometry, independent of Android drawing.
 * A public overview covers the viewport; a recorded route fits inside safe insets.
 * Both use one isotropic projection scale, never stretch the geography.
 */
final class RouteViewport {
 final double lat,lon,cos,scale;final float cx,cy;final boolean web;
 private RouteViewport(double lat,double lon,double cos,double scale,float cx,float cy,boolean web){this.lat=lat;this.lon=lon;this.cos=cos;this.scale=scale;this.cx=cx;this.cy=cy;this.web=web;}
 static int heightDp(float widthDp){return Math.round(Math.max(216,Math.min(320,widthDp*.73f)));}
 static RouteViewport create(double south,double west,double north,double east,int width,int height,float density,float fontScale,boolean overview){
  if(!Double.isFinite(south)||!Double.isFinite(west)||!Double.isFinite(north)||!Double.isFinite(east)||south>north||west>east||width<=0||height<=0||density<=0)return null;
  boolean web=south>=-MapTiles.MAX_LAT&&north<=MapTiles.MAX_LAT;
  double mid=web?MapTiles.lat((MapTiles.merc(south)+MapTiles.merc(north))/2):(south+north)/2,
   cos=Math.max(.0001,Math.cos(Math.toRadians(mid))),dy=web?(MapTiles.merc(north)-MapTiles.merc(south))*cos:north-south,
   dx=(east-west)*cos;
  if(overview){if(dx<=0||dy<=0)return null;double scale=Math.max((width+2.0)/dx,(height+2.0)/dy);return new RouteViewport(mid,(west+east)/2,cos,scale,width/2f,height/2f,web);}
  float side=Math.min(width*.17f,22*density),top=Math.min(height*.26f,Math.max(36,36*fontScale)*density),bottom=Math.min(height*.20f,32*density);
  double scale=Math.min(Math.max(1,width-2*side)/Math.max(.0005,dx),Math.max(1,height-top-bottom)/Math.max(.0005,dy));
  return new RouteViewport(mid,(west+east)/2,cos,scale,width/2f,(top+height-bottom)/2f,web);
 }
 float x(double lon2){return(float)(cx+(lon2-lon)*cos*scale);}
 float y(double lat2){return(float)(cy-(web?(MapTiles.merc(lat2)-MapTiles.merc(lat))*cos:lat2-lat)*scale);}
}
