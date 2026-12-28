package sk.vision.assistant;

import android.graphics.*;
import java.util.Random;

/** Offline animated blue cores. Canvas coordinates are normalized to the view radius. */
public final class VisionBlueCore {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x=new float[1800],y=new float[1800],z=new float[1800];
    private final Path path=new Path();
    public VisionBlueCore(){
        Random rng=new Random(42);
        for(int i=0;i<x.length;i++){
            double a=rng.nextDouble()*Math.PI*2;
            double r=Math.sqrt(rng.nextDouble());
            x[i]=(float)(r*Math.cos(a));y[i]=(float)(r*Math.sin(a));z[i]=rng.nextFloat();
        }
    }
    private void color(int a,int red,int green,int blue){
        p.setColor(Color.argb(Math.max(0,Math.min(255,a)),red,green,blue));
    }
    public void draw(Canvas c,float cx,float cy,float radius,float t,int style){
        c.save();c.translate(cx,cy);c.scale(radius,radius);
        if(style==1)energy(c,t);
        else if(style==2)network(c,t);
        else particles(c,t);
        c.restore();
    }
    private void ticks(Canvas c,float t){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.003f);
        for(int i=0;i<120;i++){
            double a=i*Math.PI/60;
            color(65+(int)(25*Math.sin(a+t*.3)),40,125,255);
            c.drawLine((float)Math.cos(a)*.95f,(float)Math.sin(a)*.95f,
                (float)Math.cos(a)*.975f,(float)Math.sin(a)*.975f,p);
        }
    }
    private void particles(Canvas c,float t){
        ticks(c,t);
        p.setStyle(Paint.Style.FILL);
        for(int i=0;i<x.length;i++){
            float a=x[i],b=y[i];
            float warp=1+.14f*(float)Math.sin(4*a+3*b+t*.7f)+.10f*(float)Math.cos(5*b-t*.5f);
            float xx=a*.43f*warp, yy=b*.48f*warp;
            color(60+(int)(170*z[i]),20+(int)(50*z[i]),85+(int)(95*z[i]),255);
            c.drawCircle(xx,yy,.0025f+.004f*z[i],p);
        }
    }
    private void energy(Canvas c,float t){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.0035f);
        for(int j=0;j<90;j++){
            path.reset();
            for(int i=0;i<=120;i++){
                double a=i*Math.PI/60;
                float r=.63f+.08f*(float)Math.sin(3*a+j*.035+t*.5);
                float xx=r*(float)Math.cos(a+j*.026);
                float yy=r*(float)Math.sin(a)*(.65f+j*.004f)+.10f*(float)Math.sin(2*a+j*.06);
                if(i==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);
            }
            color(65+j,30,125+j/2,255);c.drawPath(path,p);
        }
    }
    private void network(Canvas c,float t){
        ticks(c,t);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.004f);
        color(120,25,110,255);
        c.drawCircle(0,0,.83f,p);c.drawCircle(0,0,.77f,p);
        float[] xx=new float[48],yy=new float[48];
        for(int i=0;i<48;i++){
            double a=i*2.39996323+t*.12;
            float r=.62f*(float)Math.sqrt((i+.5)/48);
            xx[i]=r*(float)Math.cos(a);yy[i]=r*(float)Math.sin(a);
        }
        for(int i=0;i<48;i++)for(int j=i+1;j<48;j++){
            float dx=xx[i]-xx[j],dy=yy[i]-yy[j];
            if(dx*dx+dy*dy<.052f){color(105,35,135,255);c.drawLine(xx[i],yy[i],xx[j],yy[j],p);}
        }
        p.setStyle(Paint.Style.FILL);color(240,110,205,255);
        for(int i=0;i<48;i++)c.drawCircle(xx[i],yy[i],.008f,p);
    }
}
