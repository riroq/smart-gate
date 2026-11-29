package pl.smartgate.ak52;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

public final class HealthWorker extends Worker {
    public HealthWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();
        if(!new Options(c).wanted()){ServiceHealth.clear(c);return Result.success();}
        if(!Permissions.ready(c)||!Permissions.background(c))ServiceHealth.alert(c,"Brak wymaganych uprawnień. Otwórz aplikację i uzupełnij konfigurację.");
        else if(!TrackingService.running)ServiceHealth.alert(c,"Udostępnianie nie działa. Otwórz aplikację.");
        else if(!Permissions.locationOn(c)||!Permissions.bluetoothOn(c))ServiceHealth.alert(c,"Lokalizacja lub Bluetooth są wyłączone. Automatyka nie otrzymuje kompletnych danych.");
        else ServiceHealth.clear(c);
        return Result.success();
    }
}
