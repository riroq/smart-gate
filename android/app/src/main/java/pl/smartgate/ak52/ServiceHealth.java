package pl.smartgate.ak52;

import android.app.*;
import android.content.*;
import androidx.work.*;
import java.util.concurrent.TimeUnit;

final class ServiceHealth {
    private static final int ID=61;
    static void schedule(Context c){
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("sg-service-health",ExistingPeriodicWorkPolicy.KEEP,
            new PeriodicWorkRequest.Builder(HealthWorker.class,15,TimeUnit.MINUTES).build());
    }
    static void alert(Context c,String message){
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("sg_service_health","Problemy z udostępnianiem",NotificationManager.IMPORTANCE_HIGH));
            PendingIntent open=PendingIntent.getActivity(c,ID,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(ID,new Notification.Builder(c,"sg_service_health").setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle("Smart Gate — sprawdź automatykę").setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message)).setContentIntent(open).setOnlyAlertOnce(true).setAutoCancel(true).build());
        }catch(Exception ignored){}
    }
    static void clear(Context c){try{c.getSystemService(NotificationManager.class).cancel(ID);}catch(Exception ignored){}}
}
