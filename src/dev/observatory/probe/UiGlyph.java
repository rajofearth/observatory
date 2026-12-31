package dev.observatory.probe;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Small, original 24-unit line icons. No font glyphs or bitmap decoding. */
final class UiGlyph extends Drawable {
 static final int LEFT=0,RIGHT=1,DOWN=2,DOWNLOAD=3,UPLOAD=4,
  CALL_IN=5,CALL_OUT=6,CALL_MISSED=7,CALL_REJECTED=8,CALL_BLOCKED=9,
  CALL_VOICEMAIL=10,CALL_EXTERNAL=11,CALL_OTHER=12,UP=13;
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path path=new Path();
 private final int size;
 UiGlyph(int kind,int color,int sizePx){
  this.size=sizePx;paint.setColor(color);paint.setStyle(Paint.Style.STROKE);
  paint.setStrokeWidth(1.8f);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);
  switch(kind){
   case LEFT: poly(14.5f,6,8.5f,12,14.5f,18);break;
   case RIGHT: poly(9.5f,6,15.5f,12,9.5f,18);break;
   case DOWN: poly(6,9,12,15,18,9);break;
   case UP: poly(6,15,12,9,18,15);break;
   case DOWNLOAD: poly(12,3,12,15);poly(7,10,12,15,17,10);poly(4,16,4,21,20,21,20,16);break;
   case UPLOAD: poly(12,15,12,3);poly(7,8,12,3,17,8);poly(4,16,4,21,20,21,20,16);break;
   case CALL_IN: handset();poly(21,3,14,10);poly(14,4,14,10,20,10);break;
   case CALL_OUT: handset();poly(14,10,21,3);poly(15,3,21,3,21,9);break;
   case CALL_MISSED: handset();poly(12,5,17,10,22,5);poly(18,5,22,5,22,9);break;
   case CALL_REJECTED: decline();poly(14,3,21,10);poly(21,3,14,10);break;
   case CALL_BLOCKED: handset();poly(3,3,21,21);break;
   case CALL_VOICEMAIL: path.addCircle(6.5f,12,4,Path.Direction.CW);path.addCircle(17.5f,12,4,Path.Direction.CW);poly(6.5f,16,17.5f,16);break;
   case CALL_EXTERNAL: handset();poly(14,3,21,3,21,10,16,10);poly(15,8,17,6,19,8);break;
   default: handset();
  }
 }
 private void poly(float... coordinates){path.moveTo(coordinates[0],coordinates[1]);for(int i=2;i<coordinates.length;i+=2)path.lineTo(coordinates[i],coordinates[i+1]);}
 private void handset(){
  path.moveTo(4.6f,4.3f);path.cubicTo(2.1f,5.7f,2.8f,10.8f,7.3f,15.3f);
  path.cubicTo(11.8f,19.8f,17.7f,22.2f,19.8f,18.7f);path.lineTo(20.5f,17.7f);
  path.lineTo(15.6f,14.4f);path.lineTo(13.6f,16.4f);
  path.cubicTo(10.7f,15.1f,8.9f,13,7.6f,10.4f);path.lineTo(9.7f,8.3f);
  path.lineTo(6.4f,3.5f);path.close();
 }
 private void decline(){
  path.moveTo(3,17);path.cubicTo(5,11,19,11,21,17);
  path.lineTo(21,20);path.lineTo(16.5f,20);path.lineTo(16.5f,17);
  path.cubicTo(13.7f,15.5f,10.3f,15.5f,7.5f,17);path.lineTo(7.5f,20);path.lineTo(3,20);path.close();
 }
 @Override public void draw(Canvas canvas){Rect r=getBounds();int save=canvas.save();canvas.translate(r.left,r.top);canvas.scale(r.width()/24f,r.height()/24f);canvas.drawPath(path,paint);canvas.restoreToCount(save);}
 @Override public int getIntrinsicWidth(){return size;}
 @Override public int getIntrinsicHeight(){return size;}
 @Override public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
 @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
