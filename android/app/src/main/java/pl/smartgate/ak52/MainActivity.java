package pl.smartgate.ak52;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG=0xff071723,CARD=0xff102633,INK=0xffeff8fb,MUTED=0xffa2c1cc,CYAN=0xff00d9ef;
    private static final int PERMS=52, CAMERA_PERMISSION=53, SCAN_QR=54;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Vault vault;
    private LinearLayout body,pairCard,trackingCard;
    private EditText server,code;
    private Spinner cars;
    private TextView connection,permissionStatus,trackingStatus,batteryStatus,pairStatus;
    private Button pairButton,scanButton,startButton,stopButton,forgetButton,refreshCars,permissionButton,batteryButton;
    private CheckBox consent;
    private final ArrayList<Car> carList=new ArrayList<>();
    private boolean pairing,starting,checking,resumed;
    private long nextStatusCheck=0;
    private String shownInvalidNotice="";
    private final Runnable ticker=new Runnable(){public void run(){renderStatus();pollPairing(false);handler.postDelayed(this,1000);}};
    private static final class Car{
        final String name,mac;Car(String n,String m){name=n;mac=m;}
        public String toString(){return name+" — "+mac;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);vault=new Vault(this);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(18),dp(22),dp(18),dp(26));scroll.addView(body);setContentView(scroll);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.smart_gate);logo.setContentDescription("Smart Gate AK 52");logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoParams=new LinearLayout.LayoutParams(dp(136),dp(136));logoParams.gravity=Gravity.CENTER_HORIZONTAL;body.addView(logo,logoParams);
        TextView heading=text("Smart Gate",30,INK,true);heading.setGravity(Gravity.CENTER);body.addView(heading);
        TextView address=text("Armii Krajowej 52 • 0.1.2 TEST",14,CYAN,false);address.setGravity(Gravity.CENTER);body.addView(address);
        addNote(body,"Aplikacja testowa. Nie wysyła poleceń fizycznego otwierania bramy.");
        pairCard=card("Parowanie z serwerem");
        connection=text("",16,INK,true);pairCard.addView(connection);
        server=input("https://adres-serwera",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        code=input("Kod parowania (12 cyfr)",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pairCard.addView(server);pairCard.addView(code);
        pairButton=button("Sparuj telefon",()->pair());pairCard.addView(pairButton);
        scanButton=button("Skanuj kod QR",this::scanQr);pairCard.addView(scanButton);
        pairStatus=text("",14,MUTED,false);pairCard.addView(pairStatus);
        forgetButton=button("Usuń parowanie z telefonu",this::forget);pairCard.addView(forgetButton);

        trackingCard=card("Samochód i uprawnienia");
        addNote(trackingCard,"Najpierw sparuj Bluetooth telefonu z samochodem w ustawieniach Androida. Smart Gate sprawdza połączenie z wybranym urządzeniem.");
        permissionStatus=text("",14,MUTED,false);trackingCard.addView(permissionStatus);
        permissionButton=button("Nadaj wymagane uprawnienia",this::requestMissing);trackingCard.addView(permissionButton);
        cars=new Spinner(this);trackingCard.addView(cars,new LinearLayout.LayoutParams(-1,dp(56)));
        refreshCars=button("Odśwież urządzenia Bluetooth",this::loadCars);trackingCard.addView(refreshCars);
        batteryStatus=text("",14,MUTED,false);trackingCard.addView(batteryStatus);
        batteryButton=button("Ustawienia baterii Androida",()->{
            try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(Exception e){openAppSettings();}
        });trackingCard.addView(batteryButton);
        trackingCard.addView(button("Ustawienia aplikacji",this::openAppSettings));

        LinearLayout service=card("Automatyka — test");
        addNote(service,"Po uruchomieniu usługi telefon będzie raportował do Twojego serwera obecność w trzech strefach, połączenie z samochodem, prędkość oraz jakość GPS, także przy wygaszonym ekranie. Dokładne współrzędne nie są wysyłane w tej wersji. Możesz zatrzymać usługę w aplikacji lub powiadomieniu.");
        consent=new CheckBox(this);consent.setTextColor(INK);consent.setText("Zgadzam się na udostępnianie tych danych administratorowi Smart Gate");service.addView(consent);
        consent.setOnCheckedChangeListener((b1,checked)->renderStatus());
        trackingStatus=text("",15,INK,true);service.addView(trackingStatus);
        startButton=button("Uruchom udostępnianie",this::startTracking);service.addView(startButton);
        stopButton=button("Zatrzymaj udostępnianie",()->{stopService(new Intent(this,TrackingService.class));starting=false;renderStatus();});service.addView(stopButton);
        addNote(service,"Po restarcie telefonu uruchom udostępnianie ponownie. Android może ograniczać pracę w tle; sprawdzimy to na Twoim urządzeniu.");
        if(TrackingService.running)consent.setChecked(true);
        loadCars();renderStatus();
    }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String s,int sp,int c,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(c);t.setPadding(0,dp(5),0,dp(5));if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private GradientDrawable background(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout card(String title){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(16),dp(14),dp(16),dp(16));box.setBackground(background(CARD,16));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(16);body.addView(box,p);box.addView(text(title,19,CYAN,true));return box;
    }
    private void addNote(LinearLayout parent,String s){parent.addView(text(s,14,MUTED,false));}
    private EditText input(String hint,int type){EditText e=new EditText(this);e.setTextColor(INK);e.setHintTextColor(MUTED);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setSaveEnabled(false);return e;}
    private Button button(String title,Runnable action){Button b=new Button(this);b.setText(title);b.setTextColor(INK);b.setAllCaps(false);b.setOnClickListener(v->action.run());return b;}
    private void openAppSettings(){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    @Override protected void onResume(){super.onResume();resumed=true;if(vault!=null){loadCars();renderStatus();pollPairing(true);}handler.removeCallbacks(ticker);handler.post(ticker);}
    @Override protected void onPause(){resumed=false;handler.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);io.shutdown();super.onDestroy();}
    private void requestMissing(){String[] missing=Permissions.missing(this);if(missing.length>0)requestPermissions(missing,PERMS);else loadCars();}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==PERMS){loadCars();renderStatus();}else if(r==CAMERA_PERMISSION){if(Permissions.granted(this,Manifest.permission.CAMERA))scanQr();else pairStatus.setText("Brak zgody na aparat. Nadaj ją w ustawieniach aplikacji lub wpisz kod ręcznie.");}}
    private void loadCars(){
        String current=vault.car();
        Object selected=cars.getSelectedItem();if(selected instanceof Car&&!((Car)selected).mac.isEmpty())current=((Car)selected).mac;
        carList.clear();carList.add(new Car("Wybierz samochód",""));
        boolean allowed=Build.VERSION.SDK_INT<31||Permissions.granted(this,Manifest.permission.BLUETOOTH_CONNECT);
        if(allowed)try{
            BluetoothManager m=getSystemService(BluetoothManager.class);BluetoothAdapter a=m==null?null:m.getAdapter();
            if(a!=null){
                ArrayList<Car> found=new ArrayList<>();
                for(BluetoothDevice d:a.getBondedDevices()){String n=d.getName();found.add(new Car(n==null||n.trim().isEmpty()?"Urządzenie Bluetooth":n,d.getAddress()));}
                found.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));carList.addAll(found);
            }
        }catch(Exception ignored){}
        ArrayAdapter<Car> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new ArrayList<>(carList));adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);cars.setAdapter(adapter);
        for(int i=1;i<carList.size();i++)if(carList.get(i).mac.equalsIgnoreCase(current)){cars.setSelection(i);break;}
        cars.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> a,View v,int p,long id){renderStatus();}public void onNothingSelected(AdapterView<?> a){renderStatus();}});
    }
    private void renderStatus(){
        if(startButton==null)return;
        boolean paired=vault.has(),active=TrackingService.running;
        if(active)starting=false;
        connection.setText(paired?PairState.label(PairState.state):"Brak parowania");
        if(!paired&&!PairState.invalidNotice.isEmpty()&&!PairState.invalidNotice.equals(shownInvalidNotice)){shownInvalidNotice=PairState.invalidNotice;pairStatus.setText(shownInvalidNotice);if(consent.isChecked())consent.setChecked(false);}
        if(paired)shownInvalidNotice="";
        server.setVisibility(paired?View.GONE:View.VISIBLE);code.setVisibility(paired?View.GONE:View.VISIBLE);pairButton.setVisibility(paired?View.GONE:View.VISIBLE);scanButton.setVisibility(paired?View.GONE:View.VISIBLE);forgetButton.setVisibility(paired?View.VISIBLE:View.GONE);
        pairButton.setEnabled(!pairing&&!active&&!starting);scanButton.setEnabled(!pairing&&!active&&!starting);forgetButton.setEnabled(!pairing&&!active&&!starting&&!checking);
        boolean ready=Permissions.ready(this);permissionStatus.setText(ready?"Uprawnienia: przyznane":"Wymagane: dokładna lokalizacja, Bluetooth i powiadomienia (Android 13+)");
        permissionButton.setEnabled(!ready&&!active&&!starting);refreshCars.setEnabled(!active&&!starting);cars.setEnabled(!active&&!starting);
        PowerManager pm=getSystemService(PowerManager.class);boolean exempt=pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());batteryStatus.setText(exempt?"Optymalizacja baterii: wyłączona":"Zalecane: wyłącz optymalizację baterii Smart Gate, jeśli telefon ogranicza działanie w tle.");
        Object s=cars.getSelectedItem();boolean car=s instanceof Car&&!((Car)s).mac.isEmpty();
        trackingStatus.setText(starting?"Uruchamianie…":TrackingService.status);
        consent.setEnabled(!active&&!starting);
        startButton.setEnabled(paired&&PairState.state==PairState.State.ACTIVE&&!checking&&ready&&car&&consent.isChecked()&&!active&&!starting&&!pairing);stopButton.setEnabled(active||starting);
    }
    private void pollPairing(boolean immediate){
        if(!resumed||!vault.has()||pairing||checking||starting||TrackingService.running)return;
        long now=SystemClock.elapsedRealtime();
        if(!immediate&&now<nextStatusCheck)return;
        checking=true;nextStatusCheck=now+10000;
        io.execute(()->{
            try{Vault.Credentials c=vault.load();if(c!=null)PairState.check(vault,c);}
            catch(Exception e){PairState.state=PairState.State.OFFLINE;}
            runOnUiThread(()->{if(isDestroyed())return;checking=false;renderStatus();});
        });
    }
    private void pair(){
        if(vault.has()||pairing||TrackingService.running)return;
        String root;
        try{root=Api.base(server.getText().toString());}catch(Exception e){pairStatus.setText("Wpisz poprawny adres HTTPS bez ścieżki.");return;}
        String c=code.getText().toString().replaceAll("[ -]","");
        if(!c.matches("[0-9]{12}")){pairStatus.setText("Kod musi zawierać 12 cyfr.");return;}
        pairing=true;pairStatus.setText("Łączenie z serwerem…");renderStatus();
        io.execute(()->{
            String message;
            try{
                Api.Reply r=Api.post(root,"pair",null,new JSONObject().put("code",c));
                if(r.ok()){
                    new Api.Config(r.json);
                    vault.save(new Vault.Credentials(root,r.json.getString("id"),r.json.getString("token")));
                    PairState.paired();
                    message="Sparowano telefon. Wybierz samochód i uruchom tryb testowy.";
                }else if(r.status==403||r.status==400)message="Kod nieprawidłowy, wykorzystany lub wygasł. Poproś o nowy kod.";
                else if(r.status==429)message="Za dużo prób. Odczekaj minutę.";
                else message="Serwer odrzucił parowanie (HTTP "+r.status+").";
            }catch(Exception e){message="Nie udało się potwierdzić parowania. Sprawdź adres, sieć i certyfikat HTTPS. Jeśli kod został zużyty, poproś o nowy.";}
            String result=message;runOnUiThread(()->{if(isDestroyed())return;pairing=false;pairStatus.setText(result);code.setText("");renderStatus();});
        });
    }
    private void scanQr(){
        if(vault.has()||pairing)return;
        if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)){pairStatus.setText("Telefon nie ma aparatu. Wpisz kod ręcznie.");return;}
        if(!Permissions.granted(this,Manifest.permission.CAMERA)){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;}
        try{startActivityForResult(new Intent(this,QrActivity.class),SCAN_QR);}
        catch(Exception e){pairStatus.setText("Nie można otworzyć skanera. Wpisz kod ręcznie.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SCAN_QR)return;
        if(result!=RESULT_OK||data==null){
            if(data!=null&&data.hasExtra("error"))pairStatus.setText(data.getStringExtra("error"));
            return;
        }
        try{
            JSONObject obj=new JSONObject(data.getStringExtra("qr"));
            if(obj.getInt("v")!=1)throw new IllegalArgumentException();
            String host=Api.base(obj.getString("url")),c=obj.getString("code").replaceAll("[ -]","");
            if(!c.matches("[0-9]{12}"))throw new IllegalArgumentException();
            server.setText(host);code.setText(c);pairStatus.setText("Sprawdź adres serwera i kliknij Sparuj telefon.");
        }catch(Exception e){pairStatus.setText("Nieprawidłowy kod QR Smart Gate.");}
    }
    private void forget(){
        if(TrackingService.running||starting||pairing)return;
        new AlertDialog.Builder(this).setTitle("Usunąć parowanie?").setMessage("Usunie dane z tego telefonu. Administrator musi osobno usunąć stary telefon z panelu Smart Gate, aby unieważnić jego dostęp.").setNegativeButton("Anuluj",null).setPositiveButton("Usuń",(d,w)->{
            try{vault.clear();PairState.reset();server.setText("");code.setText("");pairStatus.setText("Parowanie usunięte z telefonu.");consent.setChecked(false);loadCars();renderStatus();}
            catch(Exception e){pairStatus.setText("Nie udało się usunąć danych.");}
        }).show();
    }
    private void startTracking(){
        if(!Permissions.ready(this)||!vault.has()||PairState.state!=PairState.State.ACTIVE||checking||!consent.isChecked()||starting||TrackingService.running)return;
        Object s=cars.getSelectedItem();if(!(s instanceof Car)||((Car)s).mac.isEmpty())return;
        try{vault.car(((Car)s).mac);starting=true;startForegroundService(new Intent(this,TrackingService.class));renderStatus();
            handler.postDelayed(()->{starting=false;renderStatus();},5000);
        }catch(Exception e){starting=false;trackingStatus.setText("Nie można uruchomić usługi. Sprawdź uprawnienia.");}
    }
}
