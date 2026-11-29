package pl.smartgate.ak52;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

public final class GateWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){refresh(c);}
    static void refresh(Context c){
        AppWidgetManager m=AppWidgetManager.getInstance(c);int[] ids=m.getAppWidgetIds(new ComponentName(c,GateWidget.class));
        if(ids.length==0)return;
        RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.gate_widget);
        v.setTextViewText(R.id.widget_state,PairState.gateLabel(PairState.gate()));
        v.setTextViewText(R.id.widget_time,PairState.lastSeenLabel());
        v.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(c,92,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
        m.updateAppWidget(ids,v);
    }
}
