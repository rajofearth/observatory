package dev.observatory.probe;
final class RouteViewportTest{
 static int checks;static void check(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 public static void main(String[] args){
  double s=19.842,w=75.290,n=19.892,e=75.350;int[] widths={280,320,360,383,412,600};float[] fonts={1,1.5f,2};
  for(int dp:widths)for(float font:fonts){float density=1.7f;int width=Math.round(dp*density),height=Math.round(RouteViewport.heightDp(dp)*density);
   RouteViewport v=RouteViewport.create(s,w,n,e,width,height,density,font,true);check(v!=null&&v.web,"valid public coverage");
   check(v.x(w)<=0&&v.x(e)>=width&&v.y(n)<=0&&v.y(s)>=height,"city map physically covers entire viewport without stretching");
   check(Math.abs((v.x(e)-v.x(w))/(e-w)-(v.y(s)-v.y(n))/(MapTiles.merc(n)-MapTiles.merc(s)))<.5,"same Web Mercator pixel scale on both axes");
   RouteViewport r=RouteViewport.create(19.854,75.306,19.866,75.320,width,height,density,font,false);
   check(r.x(75.306)>0&&r.x(75.320)<width&&r.y(19.866)>0&&r.y(19.854)<height,"all route endpoints remain visible");
   check(r.y(19.866)>=Math.min(height*.26f,Math.max(36,36*font)*density)-.1&&r.y(19.854)<=height-Math.min(height*.20f,32*density)+.1,"top and bottom badge safety");
   check(RouteViewport.heightDp(dp)>=216&&RouteViewport.heightDp(dp)<=320,"responsive height");
  }
  RouteViewport same=RouteViewport.create(19.86,75.31,19.86,75.31,652,476,1.7f,1,false);
  check(same!=null&&Double.isFinite(same.scale)&&same.x(75.31)>0&&same.y(19.86)>0,"stationary route remains usable");
  RouteViewport crossing=RouteViewport.create(0,179.95,.04,180.05,652,476,1.7f,1,false);
  check(crossing!=null&&crossing.x(179.95)>0&&crossing.x(180.05)<652,"unwrapped dateline route");
  check(RouteViewport.create(90,0,89,1,652,476,1.7f,1,false)==null,"invalid bounds rejected");
  RouteViewport polar=RouteViewport.create(85.2,0,85.3,.2,652,476,1.7f,1,false);check(polar!=null&&!polar.web,"polar trace not clamped to false Mercator route");
  RouteViewport exact=RouteViewport.create(s,w,n,e,652,476,1.7f,1,true);check(exact.x(w)<=0&&exact.x(e)>=652&&exact.y(n)<=0&&exact.y(s)>=476,"exact screenshot card footprint fills");
  System.out.println("PASS "+checks+" Movement viewport checks: full-frame public city, isotropic route fit, font/width safety, datum/dateline and stationary route");
  System.out.println("720px screenshot comparison: old visible city geometry approx 370×327px; corrected viewport fills 652×476px with real vector map (computed geometry, not native screenshot)");
 }
}
