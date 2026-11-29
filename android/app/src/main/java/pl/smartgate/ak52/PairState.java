package pl.smartgate.ak52;

import android.os.SystemClock;
import android.content.Context;
import android.app.*;
import android.content.Intent;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;

final class PairState {
    enum State { UNKNOWN, ACTIVE, BLOCKED, INVALID, OFFLINE, UPDATE_REQUIRED }
    static volatile State state=State.UNKNOWN;
    static volatile long checkedAt=-1;
    static volatile String invalidNotice="";
    static volatile JSONObject snapshot=new JSONObject();
    static volatile long snapshotAt=-1, snapshotWall=0;
    static volatile String localGps="—",localBt="—",localDistance="—",localSpeed="—";
    static volatile long lastReport=0;
    static volatile String localZones="—";
    static volatile long localSampleAt=-1,localMaxAgeMs=15000;
    static boolean telemetryRecent(){return TrackingService.running&&localSampleAt>=0&&SystemClock.elapsedRealtime()-localSampleAt<=localMaxAgeMs;}
    static void clearTelemetry(){localSampleAt=-1;localGps=localBt=localDistance=localSpeed=localZones="—";}
    static synchronized void reset(){state=State.UNKNOWN;checkedAt=-1;invalidNotice="";snapshot=new JSONObject();snapshotAt=-1;snapshotWall=0;lastReport=0;clearTelemetry();}
    static synchronized void paired(){state=State.ACTIVE;checkedAt=SystemClock.elapsedRealtime();invalidNotice="";}
    static String label(State s){
        return switch(s){
            case ACTIVE -> "Telefon sparowany — dostęp aktywny";
            case BLOCKED -> "Telefon zablokowany przez administratora";
            case OFFLINE -> "Parowanie zapisane — brak potwierdzenia serwera";
            case UPDATE_REQUIRED -> "Zaktualizuj integrację HA do 0.5.6";
            case INVALID -> "Parowanie unieważnione";
            default -> "Sprawdzanie parowania…";
        };
    }
    static State classify(int code,String error,String pairing){
        if(code==403&&"pairing_invalid".equals(error))return State.INVALID;
        if(code==200&&"active".equals(pairing))return State.ACTIVE;
        if(code==200&&"blocked".equals(pairing))return State.BLOCKED;
        if(code==404)return State.UPDATE_REQUIRED;
        return State.OFFLINE;
    }
    static State check(Context context,Vault v,Vault.Credentials c){
        JSONObject payload=null;
        State result;
        try{
            Api.Reply r=Api.post(c.base,"status",c,null);
            result=classify(r.status,r.error(),r.json.optString("pairing",""));
            if(result==State.ACTIVE){if(r.json.optInt("api_version",0)<3)result=State.UPDATE_REQUIRED;else payload=r.json;}
        }catch(Exception e){result=State.OFFLINE;}
        synchronized(PairState.class){
            try{
                if(!v.matches(c))return State.UNKNOWN;
                if(result==State.INVALID){
                    if(!v.invalidate(c))return State.UNKNOWN;
                    new Options(context).forget();
                    invalidNotice="Administrator usunął telefon lub klucz jest już nieważny. Sparuj ponownie.";
                }
                State previous=state;
                JSONObject old=snapshot;
                boolean had=previous==State.ACTIVE&&snapshotAt>=0&&payload!=null;
                state=result;checkedAt=SystemClock.elapsedRealtime();
                if(payload!=null&&result==State.ACTIVE){
                    snapshot=payload;snapshotAt=checkedAt;snapshotWall=System.currentTimeMillis();
                    if(had){
                        String oldGate=old.optString("gate_status"),newGate=payload.optString("gate_status");
                        if(!oldGate.equals(newGate)&&(newGate.equals("open")||newGate.equals("closed")))notifyEvent(context,"Stan bramy",gateLabel(newGate),56);
                        double before=old.optDouble("last_simulated_open",0),after=payload.optDouble("last_simulated_open",0);
                        if(after>before&&after>0)notifyEvent(context,"Smart Gate — test","Integracja zasymulowała otwarcie bramy.",57);
                    }
                }else{snapshot=new JSONObject();snapshotAt=-1;snapshotWall=0;}
                if(previous!=result){Diagnostics.add(label(result));if(previous==State.ACTIVE&&result==State.OFFLINE)notifyEvent(context,"Smart Gate","Utracono połączenie z serwerem.",58);}
                try{GateWidget.refresh(context);}catch(Exception ignored){}
                return result;
            }catch(Exception e){state=State.OFFLINE;checkedAt=SystemClock.elapsedRealtime();return State.OFFLINE;}
        }
    }
    static boolean recent(){return state==State.ACTIVE&&snapshotAt>=0&&SystemClock.elapsedRealtime()-snapshotAt<=15000;}
    static String gate(){return recent()?snapshot.optString("gate_status","unknown"):"offline";}
    static String gateLabel(String s){return switch(s){case "closed"->"Brama zamknięta";case "open"->"Brama otwarta";case "opening"->"Prawdopodobnie otwiera się";case "closing"->"Prawdopodobnie zamyka się";case "unavailable"->"Czujniki niedostępne";case "offline"->"Brak aktualnych danych";default->"Stan bramy nieznany";};}
    static String lastSeenLabel(){return snapshotWall>0?"Odczyt: "+DateFormat.getTimeInstance().format(new Date(snapshotWall))+" (nie na żywo)":"Otwórz aplikację, aby odświeżyć";}
    static void notifyEvent(Context c,String title,String message,int id){
        if(!new Options(c).get("events",false))return;
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("smart_gate_events","Zdarzenia Smart Gate",NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open=PendingIntent.getActivity(c,id,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(id,new Notification.Builder(c,"smart_gate_events").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(message).setContentIntent(open).setAutoCancel(true).build());
        }catch(Exception ignored){}
    }
    private PairState(){}
}
