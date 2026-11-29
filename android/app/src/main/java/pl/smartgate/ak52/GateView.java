package pl.smartgate.ak52;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

final class GateView extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private String state="unknown";
    GateView(Context c){super(c);setContentDescription("Stan bramy");}
    void state(String value){if(!state.equals(value)){state=value;setContentDescription(PairState.gateLabel(value));invalidate();}}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float w=getWidth(),h=getHeight(),s=Math.min(w/320f,h/150f);
        canvas.save();canvas.translate((w-320*s)/2,(h-150*s)/2);canvas.scale(s,s);
        p.setColor(0xff8299a7);canvas.drawRoundRect(12,12,30,134,3,3,p);canvas.drawRoundRect(290,12,308,134,3,3,p);
        canvas.drawRect(30,130,290,134,p);
        boolean motion=state.equals("opening")||state.equals("closing");
        float open=state.equals("open")?1:motion?.5f:0;
        int color=state.equals("closed")||state.equals("open")?0xff35b878:motion?0xffffb300:0xff87949f;
        float right=34+252*(1-open);
        if(right>34){
            p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.5f);canvas.drawRect(34,36,right,127,p);
            for(float x=43;x<right-2;x+=18)canvas.drawLine(x,37,x,126,p);
            p.setStyle(Paint.Style.FILL);
        }
        if(motion){
            float a=(SystemClock.uptimeMillis()%1000)/1000f;
            float x=state.equals("opening")?165+35*a:220-35*a;
            p.setColor(color);p.setStrokeWidth(4);canvas.drawLine(x-15,80,x+15,80,p);
            float end=state.equals("opening")?x+15:x-15,dir=state.equals("opening")?-1:1;
            canvas.drawLine(end,80,end+dir*9,71,p);canvas.drawLine(end,80,end+dir*9,89,p);
            postInvalidateDelayed(80);
        }
        if(!motion&&!state.equals("open")&&!state.equals("closed")){p.setColor(color);p.setTextSize(32);canvas.drawText("?",145,89,p);}
        canvas.restore();
    }
}
