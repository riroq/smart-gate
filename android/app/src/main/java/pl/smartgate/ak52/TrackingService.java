package pl.smartgate.ak52;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.os.*;
import org.json.JSONObject;
import java.util.concurrent.*;

public final class TrackingService extends Service implements LocationListener {
    static final String STOP="pl.smartgate.ak52.STOP";
    static final String CHANNEL="smart_gate_tracking";
    static void ensureNotificationChannel(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Smart Gate — udostępnianie",NotificationManager.IMPORTANCE_LOW));
    }
    private static final int NOTIFICATION=52;
    static volatile boolean running=false;
    static volatile String status="Udostępnianie zatrzymane";
    private volatile Location gps,network;
    private volatile boolean active;
    private LocationManager locations;
    private CarBluetooth bluetooth;
    private String selectedMacs="";private static volatile boolean refreshRequested;
    static void requestRefresh(){refreshRequested=true;}
    private ScheduledExecutorService executor;
    private Vault.Credentials credentials;
    private Api.Config config;
    private long sequence;
    private long nextPairCheck=0;
    private volatile boolean terminal;
    private volatile long requestedGpsMs=-1;
    private Options options;
    private boolean locationActive;
    private final Handler main=new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        options=new Options(this);
        if(intent!=null&&STOP.equals(intent.getAction())){options.disable();finish("Udostępnianie zatrzymane przez użytkownika");return START_NOT_STICKY;}
        if(active)return START_STICKY;
        if(!options.wanted()){stopSelf();return START_NOT_STICKY;}
        if(!Permissions.ready(this)||!Permissions.background(this)){finish("Brak wymaganych uprawnień");return START_NOT_STICKY;}
        try{
            ensureNotificationChannel(this);
            Notification n=notification("Uruchamianie udostępniania");
            if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION|ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(NOTIFICATION,n);
            Vault v=new Vault(this);credentials=v.load();String mac=v.car();
            if(credentials==null||!mac.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}(,[0-9a-f]{2}(:[0-9a-f]{2}){5})*")){finish("Najpierw sparuj telefon i wybierz samochód");return START_NOT_STICKY;}
            active=true;running=true;terminal=false;nextPairCheck=0;status="Oczekiwanie na GPS i Bluetooth";
            locations=getSystemService(LocationManager.class);
            if(locations==null)throw new IllegalStateException("No location manager");
            bluetooth=new CarBluetooth(this,mac);selectedMacs=mac;ServiceHealth.clear(this);
            executor=Executors.newSingleThreadScheduledExecutor();schedule(0);
        }catch(Exception e){finish("Nie można uruchomić usługi. Sprawdź lokalizację i uprawnienia.");return START_NOT_STICKY;}
        return START_STICKY;
    }
    private Notification notification(String message){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,TrackingService.class).setAction(STOP),flags);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Smart Gate AK 52 — tryb testowy").setContentText(message)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(new Notification.Action.Builder(null,"Zatrzymaj",stop).build()).build();
    }
    private void publish(String message){
        if(!active||message.equals(status))return;
        status=message;Diagnostics.add(message.startsWith("Raport OK")?"Raport potwierdzony":message);main.post(()->{if(active)try{getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(message));}catch(Exception ignored){}});
    }
    private void finish(String message){
        terminal=true;active=false;status=message;if(options!=null&&options.wanted())ServiceHealth.alert(this,message);stopSelf();
    }
    private void schedule(long seconds){
        if(active&&executor!=null&&!executor.isShutdown())try{executor.schedule(this::cycle,seconds,TimeUnit.SECONDS);}catch(RejectedExecutionException ignored){}
    }
    private void gpsRate(long ms){
        if(requestedGpsMs==ms)return;
        requestedGpsMs=ms;
        main.post(()->{
            if(!active||locations==null)return;
            try{
                locations.removeUpdates(this);locationActive=false;
                if(ms<=0){gps=null;network=null;PairState.clearTelemetry();return;}
                for(String p:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
                    if(locations.getAllProviders().contains(p)){locations.requestLocationUpdates(p,ms,0f,this,Looper.getMainLooper());locationActive=true;}
                }
            }catch(Exception e){requestedGpsMs=-1;publish("Nie można odczytać lokalizacji");}
        });
    }
    private long ageMillis(Location l){
        if(l==null)return Long.MAX_VALUE;
        long n=SystemClock.elapsedRealtimeNanos()-l.getElapsedRealtimeNanos();
        return n<0?Long.MAX_VALUE:n/1000000L;
    }
    private Location usable(Location l){
        if(l==null||!l.hasAccuracy()||!Float.isFinite(l.getAccuracy())||l.getAccuracy()<0||l.getAccuracy()>100000
           ||!Geo.valid(l.getLatitude(),l.getLongitude())||l.isFromMockProvider()||ageMillis(l)>config.maxAge*1000)return null;
        return l;
    }
    private Location latest(){
        Location g=usable(gps),n=usable(network);
        if(g==null)return n;if(n==null)return g;
        return g.getAccuracy()<=n.getAccuracy()?g:n;
    }
    private void cycle(){
        long delay=5;
        try{
            if(!active)return;
            if(!options.wanted()){finish("Udostępnianie wyłączone");return;}
            if(!Permissions.ready(this)||!Permissions.background(this)){finish("Cofnięto uprawnienia. Udostępnianie zatrzymane.");return;}
            long now=SystemClock.elapsedRealtime();
            if(now>=nextPairCheck||refreshRequested){
                refreshRequested=false;
                nextPairCheck=now+10000;
                PairState.State state=PairState.check(this,new Vault(this),credentials);
                if(!active)return;
                if(state==PairState.State.INVALID){options.forget();finish(PairState.label(state));return;}
                if(state!=PairState.State.ACTIVE){gpsRate(0);config=null;publish(PairState.label(state));delay=5;return;}
            }
            if(PairState.state!=PairState.State.ACTIVE){delay=5;return;}
            if(config==null){
                Api.Reply r=Api.post(credentials.base,"config",credentials,null);
                if(!active)return;
                if(r.status==403){checkDenied();return;}
                if(!r.ok()){publish("Brak konfiguracji z serwera (HTTP "+r.status+")");return;}
                config=new Api.Config(r.json);sequence=0;
            }
            delay=config.interval;
            if(!config.ready()){gpsRate(0);publish("Administrator musi skonfigurować wszystkie trzy strefy");config=null;delay=5;return;}
            if(!(Build.VERSION.SDK_INT>=28?locations.isLocationEnabled():(locations.isProviderEnabled(LocationManager.GPS_PROVIDER)||locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER)))){gpsRate(0);PairState.clearTelemetry();publish("Włącz lokalizację w telefonie");return;}
            if(!Permissions.bluetoothOn(this)){gpsRate(0);PairState.clearTelemetry();publish("Włącz Bluetooth w telefonie");return;}
            String chosen=new Vault(this).car();
            if(!chosen.equals(selectedMacs)){
                if(chosen.isEmpty()){finish("Nie wybrano samochodu");return;}
                bluetooth.close();bluetooth=new CarBluetooth(this,chosen);selectedMacs=chosen;PairState.clearTelemetry();
            }
            Boolean bt=bluetooth.connected();
            PairState.localBt=bt==null?"Nieznany":bt?"Połączony • "+bluetooth.connectedName():"Rozłączony";
            Location l=latest();
            double distance=l==null?Double.NaN:Geo.distance(l.getLatitude(),l.getLongitude(),config.zones[0][0],config.zones[0][1]);
            long relaxed=Math.max(1000,Math.min(10000,(long)(config.maxAge*1000/3)));
            long rate=Boolean.TRUE.equals(bt)?(Double.isFinite(distance)&&distance>Math.max(250,config.zones[1][2]+100)?Math.min(5000,relaxed):1000):relaxed;
            gpsRate(rate);
            PairState.localDistance=Double.isFinite(distance)?Math.round(distance)+" m":"—";
            PairState.localGps=l==null?"Brak świeżego GPS":Math.round(l.getAccuracy())+" m";
            if(l==null){PairState.localSpeed=PairState.localZones="—";PairState.localSampleAt=-1;publish("Oczekiwanie na świeżą lokalizację GPS");return;}
            PairState.localSampleAt=SystemClock.elapsedRealtime()-ageMillis(l);PairState.localMaxAgeMs=(long)(config.maxAge*1000);
            if(bt==null){PairState.localSpeed=PairState.localZones="—";publish("Oczekiwanie na stan połączenia samochodu");return;}
            double speed=l.hasSpeed()?l.getSpeed()*3.6:Double.NaN;
            if(!Double.isFinite(speed)||speed<0||speed>500)speed=Double.NaN;
            double lat=l.getLatitude(),lon=l.getLongitude();
            PairState.localSpeed=Double.isFinite(speed)?String.format(java.util.Locale.ROOT,"%.1f km/h",speed):"—";
            PairState.localZones="Brama: "+(config.near(0,lat,lon)?"tak":"nie")+" • reset: "+(config.near(1,lat,lon)?"tak":"nie")+" • dom: "+(config.near(2,lat,lon)?"tak":"nie");
            JSONObject data=new JSONObject()
                .put("bluetooth_connected",bt.booleanValue())
                .put("near_gate",config.near(0,lat,lon))
                .put("near_reset",config.near(1,lat,lon))
                .put("near_home",config.near(2,lat,lon))
                .put("moving",Double.isFinite(speed)&&speed>=config.minSpeed)
                .put("gps_accuracy",(double)l.getAccuracy())
                .put("gps_age_s",ageMillis(l)/1000.0);
            if(Double.isFinite(speed))data.put("speed_kmh",speed);
            if(!active)return;
            JSONObject envelope=new JSONObject().put("session",config.session).put("sequence",++sequence)
                .put("sent_at",config.now()).put("config_revision",config.revision).put("data",data);
            Api.Reply r=Api.post(credentials.base,"report",credentials,envelope);
            if(!active)return;
            if(r.ok()){
                Api.Config next=new Api.Config(r.json);
                if(!next.session.equals(config.session)){config=null;delay=2;return;}
                config=next;delay=config.interval;PairState.lastReport=System.currentTimeMillis();
                String gate=switch(config.gateStatus){case "closed"->"zamknięta";case "open"->"otwarta";case "opening"->"otwiera się";case "closing"->"zamyka się";default->"nieznana";};
                publish("Raport OK • BT "+(bt?"połączony":"rozłączony")+" • GPS "+Math.round(l.getAccuracy())+" m • Brama "+gate);
            }else if(r.status==403){checkDenied();}
            else if(r.status==409){
                if("config_changed".equals(r.error())){Api.Config next=new Api.Config(r.json);if(next.session.equals(config.session))config=next;else config=null;}
                else if(!"replay".equals(r.error()))config=null;
                publish("Synchronizacja konfiguracji i sesji");delay=2;
            }else if(r.status==429){publish("Serwer ograniczył częstotliwość raportów");delay=5;}
            else if(r.status==400){publish("Serwer odrzucił raport. Sprawdź zgodność wersji.");delay=10;}
            else{publish("Brak potwierdzenia raportu (HTTP "+r.status+")");delay=5;}
        }catch(Exception e){publish("Brak bezpiecznego połączenia lub danych. Ponawianie…");config=null;delay=5;}
        finally{schedule(delay);}
    }
    private void checkDenied(){
        PairState.State s=PairState.check(this,new Vault(this),credentials);
        if(s==PairState.State.INVALID){options.forget();finish(PairState.label(s));}
        else if(s!=PairState.State.ACTIVE){gpsRate(0);config=null;nextPairCheck=0;publish(PairState.label(s));}
        else{config=null;nextPairCheck=0;publish("Dostęp niepotwierdzony — synchronizacja");}
    }
    @Override public void onLocationChanged(Location l){
        if(!active)return;
        Location copy=new Location(l);
        if(LocationManager.GPS_PROVIDER.equals(l.getProvider()))gps=copy;else network=copy;
    }
    @Override public void onProviderDisabled(String p){
        if(LocationManager.GPS_PROVIDER.equals(p))gps=null;
        if(LocationManager.NETWORK_PROVIDER.equals(p))network=null;
    }
    @Override public void onProviderEnabled(String p){}
    @Override public void onStatusChanged(String provider,int status,Bundle extras){}
    @Override public void onDestroy(){
        active=false;running=false;
        if(executor!=null)executor.shutdownNow();
        if(locations!=null)try{locations.removeUpdates(this);}catch(Exception ignored){}
        if(bluetooth!=null)bluetooth.close();
        gps=null;network=null;config=null;credentials=null;PairState.localGps=PairState.localBt=PairState.localDistance=PairState.localSpeed=PairState.localZones="—";
        main.removeCallbacksAndMessages(null);stopForeground(STOP_FOREGROUND_REMOVE);
        PairState.clearTelemetry();
        if(!terminal){status="Udostępnianie zatrzymane";if(options!=null&&options.wanted())ServiceHealth.alert(this,"Usługa Smart Gate została zatrzymana. Otwórz aplikację.");}
        GateWidget.refresh(this);super.onDestroy();
    }
}
