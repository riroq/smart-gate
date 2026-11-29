package pl.smartgate.ak52;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.ArrayList;

final class Permissions {
    static boolean granted(Context c,String p){return c.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    static String[] missing(Context c){
        ArrayList<String> list=new ArrayList<>();
        if(!granted(c,Manifest.permission.ACCESS_FINE_LOCATION)){list.add(Manifest.permission.ACCESS_FINE_LOCATION);list.add(Manifest.permission.ACCESS_COARSE_LOCATION);}
        if(Build.VERSION.SDK_INT>=31&&!granted(c,Manifest.permission.BLUETOOTH_CONNECT))list.add(Manifest.permission.BLUETOOTH_CONNECT);
        if(Build.VERSION.SDK_INT>=33&&!granted(c,Manifest.permission.POST_NOTIFICATIONS))list.add(Manifest.permission.POST_NOTIFICATIONS);
        return list.toArray(new String[0]);
    }
    static boolean ready(Context c){return missing(c).length==0;}
    static boolean background(Context c){return Build.VERSION.SDK_INT<29||granted(c,Manifest.permission.ACCESS_BACKGROUND_LOCATION);}
    static boolean locationOn(Context c){try{android.location.LocationManager m=c.getSystemService(android.location.LocationManager.class);return m!=null&&(Build.VERSION.SDK_INT>=28?m.isLocationEnabled():m.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)||m.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER));}catch(Exception e){return false;}}
    static boolean bluetoothOn(Context c){try{android.bluetooth.BluetoothManager m=c.getSystemService(android.bluetooth.BluetoothManager.class);return m!=null&&m.getAdapter()!=null&&m.getAdapter().isEnabled();}catch(Exception e){return false;}}
    private Permissions(){}
}
