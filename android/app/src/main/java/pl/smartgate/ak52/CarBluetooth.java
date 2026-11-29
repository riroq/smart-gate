package pl.smartgate.ak52;
import android.bluetooth.*;
import android.content.*;
import android.os.Build;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

final class CarBluetooth implements AutoCloseable {
    private final Context context;private final Set<String> macs=new HashSet<>();
    private final BluetoothAdapter adapter;
    private volatile BluetoothProfile a2dp,headset;
    private final ConcurrentHashMap<String,Boolean> acl=new ConcurrentHashMap<>();
    private volatile boolean closed;
    private boolean registered;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())){acl.clear();return;}
            BluetoothDevice d=Build.VERSION.SDK_INT>=33?i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice.class):i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            try{if(d!=null&&macs.contains(d.getAddress().toUpperCase(Locale.ROOT))){
                if(BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction()))acl.put(d.getAddress().toUpperCase(Locale.ROOT),true);
                if(BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(i.getAction()))acl.put(d.getAddress().toUpperCase(Locale.ROOT),false);
            }}catch(SecurityException ignored){}
        }
    };
    private final BluetoothProfile.ServiceListener listener=new BluetoothProfile.ServiceListener(){
        public void onServiceConnected(int p,BluetoothProfile proxy){
            if(closed){try{adapter.closeProfileProxy(p,proxy);}catch(Exception ignored){}return;}
            if(p==BluetoothProfile.A2DP)a2dp=proxy;
            if(p==BluetoothProfile.HEADSET)headset=proxy;
        }
        public void onServiceDisconnected(int p){if(p==BluetoothProfile.A2DP)a2dp=null;if(p==BluetoothProfile.HEADSET)headset=null;}
    };
    CarBluetooth(Context c,String selected){
        context=c;for(String address:selected.split(","))if(address.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}"))macs.add(address.toUpperCase(Locale.ROOT));BluetoothManager m=c.getSystemService(BluetoothManager.class);adapter=m==null?null:m.getAdapter();
        if(adapter==null)return;
        IntentFilter f=new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED);f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,f,Context.RECEIVER_EXPORTED);else c.registerReceiver(receiver,f);registered=true;
        try{adapter.getProfileProxy(c,listener,BluetoothProfile.A2DP);adapter.getProfileProxy(c,listener,BluetoothProfile.HEADSET);}catch(SecurityException ignored){}
    }
    private volatile String connectedName="";
    String connectedName(){return connectedName;}
    private String name(BluetoothDevice d){try{String n=d.getName();return n==null||n.isEmpty()?"Wybrany samochód":n;}catch(Exception e){return "Wybrany samochód";}}
    private Boolean profile(BluetoothProfile p){
        if(p==null)return null;
        try{List<BluetoothDevice> list=p.getConnectedDevices();if(list==null)return null;
            for(BluetoothDevice d:list)if(macs.contains(d.getAddress().toUpperCase(Locale.ROOT))){connectedName=name(d);return true;}
            return false;
        }catch(Exception e){return null;}
    }
    Boolean connected(){
        if(closed||adapter==null)return null;
        try{
            connectedName="";if(!adapter.isEnabled())return null;
            Boolean a=profile(a2dp),h=profile(headset);
            if(Boolean.TRUE.equals(a)||Boolean.TRUE.equals(h))return true;
            if(acl.containsValue(Boolean.TRUE))return null; // ACL alone may be stale; require a connected car profile
            return Boolean.FALSE.equals(a)&&Boolean.FALSE.equals(h)?Boolean.FALSE:null;
        }catch(SecurityException e){return null;}
    }
    public void close(){
        closed=true;
        if(registered){try{context.unregisterReceiver(receiver);}catch(Exception ignored){}registered=false;}
        if(adapter!=null){try{if(a2dp!=null)adapter.closeProfileProxy(BluetoothProfile.A2DP,a2dp);if(headset!=null)adapter.closeProfileProxy(BluetoothProfile.HEADSET,headset);}catch(Exception ignored){}}
        a2dp=null;headset=null;acl.clear();
    }
}
