package pl.smartgate.ak52;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction()))return;
        Options o=new Options(c);
        Updates.schedule(c);ServiceHealth.schedule(c);
        if(o.wanted()&&o.get("boot",false)&&new Vault(c).has()&&Permissions.ready(c)&&Permissions.background(c)){
            try{c.startForegroundService(new Intent(c,TrackingService.class));}
            catch(Exception e){Diagnostics.add("Autostart niedostępny — uruchom aplikację ręcznie");ServiceHealth.alert(c,"Autostart niedostępny — uruchom aplikację ręcznie");}
        }
    }
}
