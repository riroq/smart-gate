package pl.smartgate.ak52;

import android.os.SystemClock;

final class PairState {
    enum State { UNKNOWN, ACTIVE, BLOCKED, INVALID, OFFLINE, UPDATE_REQUIRED }
    static volatile State state=State.UNKNOWN;
    static volatile long checkedAt=-1;
    static volatile String invalidNotice="";
    static synchronized void reset(){state=State.UNKNOWN;checkedAt=-1;invalidNotice="";}
    static synchronized void paired(){state=State.ACTIVE;checkedAt=SystemClock.elapsedRealtime();invalidNotice="";}
    static String label(State s){
        return switch(s){
            case ACTIVE -> "Telefon sparowany — dostęp aktywny";
            case BLOCKED -> "Telefon zablokowany przez administratora";
            case OFFLINE -> "Parowanie zapisane — brak potwierdzenia serwera";
            case UPDATE_REQUIRED -> "Zaktualizuj integrację HA do 0.5.5";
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
    static State check(Vault v,Vault.Credentials c){
        State result;
        try{
            Api.Reply r=Api.post(c.base,"status",c,null);
            result=classify(r.status,r.error(),r.json.optString("pairing",""));
        }catch(Exception e){result=State.OFFLINE;}
        synchronized(PairState.class){
            try{
                if(!v.matches(c))return State.UNKNOWN;
                if(result==State.INVALID){
                    if(!v.invalidate(c))return State.UNKNOWN;
                    invalidNotice="Administrator usunął telefon lub klucz jest już nieważny. Sparuj ponownie.";
                }
                state=result;checkedAt=SystemClock.elapsedRealtime();return result;
            }catch(Exception e){state=State.OFFLINE;checkedAt=SystemClock.elapsedRealtime();return State.OFFLINE;}
        }
    }
    private PairState(){}
}
