package pl.smartgate.ak52;

import android.os.SystemClock;
import org.json.JSONObject;
import java.io.*;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class Api {
    static String base(String input) throws Exception {
        URI u=new URI(input.trim());
        if(!"https".equalsIgnoreCase(u.getScheme()) || u.getHost()==null || u.getRawUserInfo()!=null ||
           u.getRawQuery()!=null || u.getRawFragment()!=null ||
           !(u.getRawPath().isEmpty() || "/".equals(u.getRawPath())) ||
           u.getPort()==0 || u.getPort()>65535) throw new IllegalArgumentException("Podaj adres HTTPS serwera bez ścieżki.");
        return new URI("https",null,u.getHost(),u.getPort(),null,null,null).toASCIIString();
    }
    static final class Reply {
        final int status; final JSONObject json;
        Reply(int s,JSONObject j){status=s;json=j;}
        String error(){return json.optString("error","");}
        boolean ok(){return status>=200 && status<300;}
    }
    static Reply post(String host,String path,Vault.Credentials auth,JSONObject body) throws Exception {
        String root=base(host);
        HttpsURLConnection c=(HttpsURLConnection)new URL(root+"/api/smart_gate/"+path).openConnection();
        try {
            c.setInstanceFollowRedirects(false); c.setUseCaches(false);
            c.setConnectTimeout(6000); c.setReadTimeout(6000);
            c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Content-Type","application/json");
            c.setRequestProperty("Cache-Control","no-store");
            if(auth!=null){c.setRequestProperty("X-Smart-Gate-Id",auth.id);c.setRequestProperty("X-Smart-Gate-Key",auth.token);}
            byte[] bytes=body==null?new byte[0]:body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(bytes.length);
            try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            int code=c.getResponseCode();
            InputStream stream=code>=400?c.getErrorStream():c.getInputStream();
            String response="";
            if(stream!=null)try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[2048];int n;
                while((n=in.read(buf))!=-1){if(out.size()+n>32768)throw new IOException("Response too large");out.write(buf,0,n);}
                response=out.toString("UTF-8");
            }
            JSONObject obj;
            try{obj=new JSONObject(response);}catch(Exception e){if(code>=200&&code<300)throw new IOException("Invalid API response");obj=new JSONObject();}
            return new Reply(code,obj);
        } finally {c.disconnect();}
    }
    static final class Config {
        final String session,revision,gateStatus;final int interval;final double minSpeed,maxAge,maxAccuracy,serverTime;
        final long anchor;final boolean testMode;
        final double[][] zones=new double[3][3];
        Config(JSONObject j) throws Exception{
            if(j.getInt("protocol")!=2)throw new IOException("Unsupported protocol");
            session=j.getString("session");revision=j.getString("config_revision");
            if(session.isEmpty()||session.length()>100||!revision.matches("[a-f0-9]{64}"))throw new IOException("Invalid session");
            interval=j.getInt("interval");if(interval!=1&&interval!=2&&interval!=5)throw new IOException("Invalid interval");
            JSONObject t=j.getJSONObject("thresholds");
            minSpeed=t.getDouble("min_speed");maxAge=t.getDouble("max_age");maxAccuracy=t.getDouble("max_accuracy");
            if(!(minSpeed>0&&minSpeed<=50&&maxAge>=1&&maxAge<=60&&maxAccuracy>=1&&maxAccuracy<=100))throw new IOException("Invalid thresholds");
            serverTime=j.getDouble("server_time");if(!Double.isFinite(serverTime)||serverTime<0||serverTime>1e12)throw new IOException("Invalid clock");
            anchor=SystemClock.elapsedRealtime();testMode=j.getBoolean("test_mode");gateStatus=j.optString("gate_status","unknown");
            JSONObject z=j.getJSONObject("geofences");String[] names={"gate","reset","home"};
            for(int i=0;i<3;i++){
                JSONObject p=z.optJSONObject(names[i]);
                if(p==null){zones[i]=null;continue;}
                double lat=p.getDouble("latitude"),lon=p.getDouble("longitude"),r=p.getDouble("radius");
                zones[i]=Geo.valid(lat,lon)&&Double.isFinite(r)&&r>0?new double[]{lat,lon,r}:null;
            }
        }
        boolean ready(){return zones[0]!=null&&zones[1]!=null&&zones[2]!=null;}
        boolean near(int n,double lat,double lon){double[] z=zones[n];return z!=null&&Geo.inside(lat,lon,z[0],z[1],z[2]);}
        double now(){return serverTime+(SystemClock.elapsedRealtime()-anchor)/1000.0;}
    }
    private Api(){}
}
