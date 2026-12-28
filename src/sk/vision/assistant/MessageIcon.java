package sk.vision.assistant;
import android.graphics.*;
import android.view.View;
final class MessageIcon extends View {
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 final String kind;
 MessageIcon(MainActivity a,String kind,String label,boolean primary){
  super(a);this.kind=kind;setContentDescription(label);setFocusable(true);
  setLayoutParams(new android.widget.LinearLayout.LayoutParams(a.dp(48),a.dp(48)));
  p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
  if(primary){android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
    bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);bg.setColor(a.accent());setBackground(bg);}
 }
 protected void onDraw(Canvas c){
  c.scale(getWidth()/48f,getHeight()/48f);c.translate(12,12);
  p.setColor(isPressed()?0xff8ccfff:Color.WHITE);
  switch(kind){
   case "mic":c.drawRoundRect(9,2,15,15,3,3,p);c.drawArc(5,5,19,19,0,180,false,p);c.drawLine(12,19,12,22,p);break;
   case "camera":c.drawRoundRect(2,6,22,20,3,3,p);c.drawCircle(12,13,4,p);c.drawLines(new float[]{7,6,9,3,9,3,15,3,15,3,17,6},p);break;
   case "send":c.drawLines(new float[]{12,21,12,3,5,10,12,3,12,3,19,10},p);break;
   case "stop":c.drawRoundRect(5,5,19,19,3,3,p);break;
   case "chat":Path path=new Path();path.moveTo(3,3);path.lineTo(21,3);path.lineTo(21,17);path.lineTo(8,17);path.lineTo(3,21);path.close();c.drawPath(path,p);c.drawLines(new float[]{7,8,17,8,7,12,13,12},p);break;
   case "settings":c.drawLines(new float[]{2,7,5,7,11,7,22,7,2,17,13,17,19,17,22,17},p);c.drawCircle(8,7,3,p);c.drawCircle(16,17,3,p);break;
  }
 }
}
