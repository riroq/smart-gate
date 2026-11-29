package pl.smartgate.ak52;

import java.util.ArrayDeque;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Bounded in-memory event log. Only caller-supplied fixed, non-secret messages. */
final class Diagnostics {
    private static final ArrayDeque<String> lines=new ArrayDeque<>();
    static synchronized void add(String message){
        if(lines.size()>=150)lines.removeFirst();
        lines.addLast(new SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date())+" "+message);
    }
    static synchronized String export(){return String.join("\n",lines);}
    private Diagnostics(){}
}
