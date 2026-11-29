package pl.smartgate.ak52;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.*;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.work.*;
import org.json.*;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

final class Updates {
    private static final String API="https://api.github.com/repos/riroq/smart-gate/releases?per_page=50";
    private static final String PREFIX="https://github.com/riroq/smart-gate/releases/download/android-v";
    private static final long MAX=80L*1024*1024;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("smart_gate_updates",Context.MODE_PRIVATE);}
    private static File file(Context c){return new File(new File(c.getCacheDir(),"updates"),"smart-gate.apk");}
    static String message(Context c){return prefs(c).getString("message","Brak informacji o aktualizacjach.");}
    static boolean hasDownload(Context c){try{return compare(prefs(c).getString("available","0.0.0"),installed(c,0).versionName)>0;}catch(Exception e){return false;}}
    private static void message(Context c,String v){prefs(c).edit().putString("message",v).apply();}
    static void schedule(Context c){
        WorkManager wm=WorkManager.getInstance(c);
        if(!new Options(c).get("auto_updates",true)){wm.cancelUniqueWork("sg-daily-update");return;}
        PeriodicWorkRequest req=new PeriodicWorkRequest.Builder(UpdateWorker.class,24,TimeUnit.HOURS).setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        wm.enqueueUniquePeriodicWork("sg-daily-update",ExistingPeriodicWorkPolicy.UPDATE,req);
    }
    static void checkOnOpen(Context c){if(System.currentTimeMillis()-prefs(c).getLong("checked",0)>86400000L)enqueue(c,false,false);}
    static void checkNow(Context c){message(c,"Sprawdzanie wersji…");enqueue(c,true,false);}
    private static void enqueue(Context c,boolean manual,boolean download){
        OneTimeWorkRequest req=new OneTimeWorkRequest.Builder(UpdateWorker.class).setInputData(new Data.Builder().putBoolean("manual",manual).putBoolean("download",download).build()).setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        WorkManager.getInstance(c).enqueueUniqueWork("sg-manual-update",ExistingWorkPolicy.KEEP,req);
    }
    private static boolean wifi(Context c){ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);if(cm==null)return false;Network n=cm.getActiveNetwork();NetworkCapabilities cap=n==null?null:cm.getNetworkCapabilities(n);return cap!=null&&cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);}
    private static HttpsURLConnection connect(String url) throws Exception{
        for(int i=0;i<6;i++){URL u=new URL(url);String h=u.getHost().toLowerCase(Locale.ROOT);
            if(!"https".equals(u.getProtocol())||!(h.equals("github.com")||h.equals("api.github.com")||h.equals("githubusercontent.com")||h.endsWith(".githubusercontent.com")))throw new IOException("Untrusted host");
            HttpsURLConnection c=(HttpsURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent","SmartGate-Android");
            int status=c.getResponseCode();if(status>=300&&status<400){String to=c.getHeaderField("Location");c.disconnect();if(to==null)throw new IOException("Missing redirect");url=new URL(u,to).toString();continue;}
            if(status!=200){c.disconnect();throw new IOException("HTTP "+status);}return c;
        }throw new IOException("Too many redirects");
    }
    private static JSONObject metadata() throws Exception{
        HttpsURLConnection c=connect(API);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>512000)throw new IOException("Metadata too large");out.write(b,0,n);}JSONArray releases=new JSONArray(out.toString("UTF-8"));JSONObject best=null;String highest="0.0.0";for(int i=0;i<releases.length();i++){JSONObject r=releases.getJSONObject(i);String tag=r.optString("tag_name");if(r.optBoolean("draft")||!tag.startsWith("android-v"))continue;try{String v=tag.substring(9);if(compare(v,highest)>0){highest=v;best=r;}}catch(IllegalArgumentException ignored){}}if(best==null)throw new IOException("No Android release");return best;}finally{c.disconnect();}
    }
    static int compare(String a,String b){
        if(!a.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}")||!b.matches("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}"))throw new IllegalArgumentException("Invalid version");
        String[] aa=a.split("\\."),bb=b.split("\\.");for(int i=0;i<3;i++){int v=Integer.compare(Integer.parseInt(aa[i]),Integer.parseInt(bb[i]));if(v!=0)return v;}return 0;
    }
    private static PackageInfo installed(Context c,int flags) throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),flags);}
    private static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    private static List<String> signers(PackageInfo p) throws Exception{
        Signature[] sig=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
        if(sig==null||sig.length==0)throw new IOException("Missing signature");
        ArrayList<String> r=new ArrayList<>();for(Signature s:sig)r.add(hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray())));Collections.sort(r);return r;
    }
    private static void verify(Context c,File f,String version) throws Exception{
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo old=installed(c,flags),next=c.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),flags);
        if(next==null||!c.getPackageName().equals(next.packageName)||code(next)<=code(old)||!version.equals(next.versionName)||!signers(old).equals(signers(next)))throw new SecurityException("Invalid package signature");
    }
    static synchronized void run(Context c,boolean manual,boolean forceDownload){
        Options opt=new Options(c);if(!manual&&!opt.get("auto_updates",true))return;
        prefs(c).edit().putLong("checked",System.currentTimeMillis()).apply();
        try{
            JSONObject release=metadata();String tag=release.getString("tag_name");
            if(!tag.startsWith("android-v")||release.optBoolean("draft"))throw new IOException("No Android release");
            String version=tag.substring("android-v".length());
            if(compare(version,installed(c,0).versionName)<=0){prefs(c).edit().remove("available").remove("download_version").apply();file(c).delete();message(c,"Masz aktualną wersję.");return;}
            JSONArray assets=release.getJSONArray("assets");JSONObject apk=null;String name="Smart-Gate-AK52-"+version+".apk";
            for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);if(name.equals(a.optString("name"))){apk=a;break;}}
            if(apk==null)throw new IOException("No APK asset");
            String url=apk.getString("browser_download_url"),digest=apk.optString("digest","");long size=apk.getLong("size");
            if(!url.equals(PREFIX+version+"/"+name)||size<=0||size>MAX)throw new SecurityException("Invalid asset");
            prefs(c).edit().putString("available",version).apply();File dst=file(c);
            if(dst.isFile()&&version.equals(prefs(c).getString("download_version",""))){try{verify(c,dst,version);message(c,"Aktualizacja "+version+" gotowa do instalacji.");return;}catch(Exception e){dst.delete();}}
            if(!forceDownload&&!opt.get("auto_download",false)){message(c,"Dostępna wersja "+version+". Wybierz Pobierz / zainstaluj.");notify(c,version,"Dostępna aktualizacja "+version);return;}
            if(opt.get("wifi_only",true)&&!wifi(c)){message(c,"Dostępna wersja "+version+" — oczekiwanie na Wi-Fi.");return;}
            message(c,"Pobieranie wersji "+version+"…");File dir=dst.getParentFile();if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cache directory");
            File tmp=new File(dir,"pending.apk");tmp.delete();HttpsURLConnection conn=connect(url);
            try{MessageDigest hash=MessageDigest.getInstance("SHA-256");long count=0;
                try(InputStream in=conn.getInputStream();OutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){
                    if(opt.get("wifi_only",true)&&!wifi(c))throw new IOException("Wi-Fi disconnected");count+=n;if(count>MAX)throw new IOException("APK too large");hash.update(b,0,n);out.write(b,0,n);}}
                if(count!=size||(digest.startsWith("sha256:")&&!digest.substring(7).equalsIgnoreCase(hex(hash.digest()))))throw new SecurityException("APK checksum mismatch");
                verify(c,tmp,version);if(dst.exists())dst.delete();if(!tmp.renameTo(dst))throw new IOException("Cannot store APK");
                prefs(c).edit().putString("download_version",version).apply();message(c,"Aktualizacja "+version+" pobrana i zweryfikowana. Potwierdź instalację.");notify(c,version,"Aktualizacja gotowa do instalacji");
            }finally{conn.disconnect();tmp.delete();}
        }catch(SecurityException e){message(c,"Aktualizacja odrzucona — niezgodny pakiet, podpis lub suma kontrolna. Wersja debug może wymagać pierwszej instalacji podpisanego APK.");}
        catch(Exception e){String reason=e.getMessage();String hint="Błąd połączenia lub pobierania. Spróbuj później.";if("No Android release".equals(reason))hint="Brak opublikowanych wersji Android.";else if("No APK asset".equals(reason))hint="Wydanie nie zawiera pliku APK.";else if(reason!=null&&reason.matches("HTTP [0-9]{3}"))hint="GitHub zwrócił "+reason+". Spróbuj później.";else if("Wi-Fi disconnected".equals(reason))hint="Przerwano pobieranie: utracono Wi-Fi.";message(c,hint);}
    }
    private static void notify(Context c,String version,String body){
        String key=version+"|"+body;if(key.equals(prefs(c).getString("notified","")))return;
        try{NotificationManager nm=c.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("sg_updates","Aktualizacje Smart Gate",NotificationManager.IMPORTANCE_DEFAULT));PendingIntent open=PendingIntent.getActivity(c,59,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);nm.notify(59,new Notification.Builder(c,"sg_updates").setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Smart Gate").setContentText(body).setContentIntent(open).setAutoCancel(true).build());prefs(c).edit().putString("notified",key).apply();}catch(Exception ignored){}
    }
    static void install(Activity a){
        File f=file(a);String version=prefs(a).getString("download_version","");
        if(!f.isFile()||version.isEmpty()){enqueue(a,true,true);message(a,"Sprawdzanie i pobieranie aktualizacji…");return;}
        try{verify(a,f,version);if(!a.getPackageManager().canRequestPackageInstalls()){a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));Toast.makeText(a,"Zezwól na instalację z tego źródła i ponów.",Toast.LENGTH_LONG).show();return;}
            Uri uri=FileProvider.getUriForFile(a,"pl.smartgate.ak52.updates",f);a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){message(a,"Nie można zainstalować APK — sprawdź podpis i wersję.");}
    }
    private Updates(){}
}
