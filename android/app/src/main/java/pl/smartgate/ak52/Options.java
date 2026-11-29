package pl.smartgate.ak52;

import android.content.Context;
import android.content.SharedPreferences;

final class Options {
    final SharedPreferences p;
    Options(Context c){p=c.getSharedPreferences("smart_gate_options",Context.MODE_PRIVATE);}
    boolean get(String k,boolean fallback){return p.getBoolean(k,fallback);}
    void set(String k,boolean v){p.edit().putBoolean(k,v).apply();}
    boolean wanted(){return get("wanted",false)&&get("consent",false);}
    void enable(){p.edit().putBoolean("wanted",true).putBoolean("consent",true).commit();}
    void disable(){p.edit().putBoolean("wanted",false).commit();}
    void forget(){p.edit().putBoolean("wanted",false).putBoolean("consent",false).commit();}
}
