package pl.smartgate.ak52;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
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
    private int BG,CARD,INK,MUTED,CYAN;
    private static final int PERMS=52,CAMERA_PERMISSION=53,SCAN_QR=54,BACKGROUND_PERMISSION=55;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Vault vault;private Options options;
    private LinearLayout body,home,settings,diagnostic,tabBar;
    private EditText server,code;
    private TextView connection,pairStatus,gateStatus,details,carStatus,checklist,localData,batteryStatus,updateStatus;
    private GateView gate;
    private LinearLayout setupCard,homeUpdate;private TextView setupText,setupAdvice,automationStatus,homeUpdateStatus;private Button nextSetup,homeInstall;
    private String startError="";private String[] setupIssues=new String[0];private Runnable[] setupActions=new Runnable[0];
    private Button pairButton,scanButton,forgetButton,selectCars,startButton,stopButton,permissionButton,backgroundButton,checkUpdates,installUpdate;
    private CheckBox consent,boot,events,autoUpdates,autoDownload,wifiOnly,light;
    private boolean pairing,starting,checking,resumed,refreshingControls;
    private long nextStatusCheck=0;
    private String noticeSeen="";
    private int tab=0;
    private final Runnable ticker=new Runnable(){public void run(){render();poll(false);handler.postDelayed(this,1000);}};
    private static final class Car{
        final String name,mac;Car(String n,String m){name=n;mac=m;}
        public String toString(){return name+" — "+mac;}
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        vault=new Vault(this);options=new Options(this);
        boolean day=options.get("light",false);
        BG=day?0xfff0f5f8:0xff071723;CARD=day?0xffffffff:0xff102633;INK=day?0xff122733:0xffeff8fb;MUTED=day?0xff4e6777:0xffa2c1cc;CYAN=day?0xff00788a:0xff00d9ef;
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(day?View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR:0);
        LinearLayout outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);outer.setBackgroundColor(BG);setContentView(outer);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);outer.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(16),dp(16),dp(16),dp(24));scroll.addView(body);
        LinearLayout header=new LinearLayout(this);header.setOrientation(LinearLayout.VERTICAL);header.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView banner=new ImageView(this);banner.setImageResource(day?R.drawable.smart_gate_banner_light:R.drawable.smart_gate_banner_dark);banner.setContentDescription("Smart Gate AK 52");banner.setAdjustViewBounds(true);banner.setMaxHeight(dp(160));banner.setScaleType(ImageView.ScaleType.FIT_CENTER);header.addView(banner,new LinearLayout.LayoutParams(-1,-2));
        TextView version=text("Wersja aplikacji: "+appVersion(),12,MUTED,false);version.setGravity(Gravity.CENTER);header.addView(version,new LinearLayout.LayoutParams(-1,-2));body.addView(header);
        home=page();settings=page();diagnostic=page();
        homeUpdate=card(home,"Dostępna aktualizacja");
        homeUpdateStatus=text("",14,INK,false);homeUpdate.addView(homeUpdateStatus);
        homeInstall=button("Pobierz / zainstaluj",()->Updates.install(this));homeUpdate.addView(homeInstall);
        setupCard=card(home,"Konfiguracja telefonu");
        setupText=text("",15,INK,false);setupCard.addView(setupText);
        setupAdvice=text("",13,MUTED,false);setupCard.addView(setupAdvice);
        nextSetup=button("Uzupełnij konfigurację",this::nextSetup);setupCard.addView(nextSetup);
        LinearLayout state=card(home,"Stan bramy");
        gate=new GateView(this);state.addView(gate,new LinearLayout.LayoutParams(-1,dp(150)));
        gateStatus=text("Brak aktualnych danych",21,INK,true);gateStatus.setGravity(Gravity.CENTER);state.addView(gateStatus);
        connection=text("",15,MUTED,false);connection.setGravity(Gravity.CENTER);state.addView(connection);
        details=text("",15,INK,false);state.addView(details);
        LinearLayout automatic=card(home,"Automatyka — tryb testowy");
        note(automatic,"Aplikacja nie może fizycznie otworzyć bramy. Możesz sprawdzać raporty i symulacje.");
        automationStatus=text("",16,INK,true);automatic.addView(automationStatus);
        consent=new CheckBox(this);consent.setTextColor(INK);consent.setText("Zgadzam się na raportowanie stref, Bluetooth, prędkości i jakości GPS do administratora. Dokładne współrzędne pozostają w telefonie.");consent.setChecked(options.get("consent",false));automatic.addView(consent);
        consent.setOnCheckedChangeListener((v,yes)->{if(!refreshingControls){if(!yes){options.forget();stopTracking();}else options.set("consent",true);render();}});
        startButton=button("Włącz automatykę testową",this::startTracking);automatic.addView(startButton);
        stopButton=button("Wyłącz udostępnianie",this::stopTracking);automatic.addView(stopButton);
        automatic.addView(button("Konfiguracja telefonu",()->showTab(1)));

        LinearLayout pairCard=card(settings,"Parowanie");
        server=input("https://adres-serwera",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        code=input("Kod parowania (12 cyfr)",android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pairCard.addView(server);pairCard.addView(code);
        pairButton=button("Sparuj telefon",this::pair);pairCard.addView(pairButton);
        scanButton=button("Skanuj kod QR",this::scanQr);pairCard.addView(scanButton);
        pairStatus=text("",14,MUTED,false);pairCard.addView(pairStatus);
        forgetButton=button("Rozparuj telefon i serwer",this::forget);pairCard.addView(forgetButton);
        LinearLayout permissions=card(settings,"Samochody i uprawnienia");
        carStatus=text("",15,INK,false);permissions.addView(carStatus);
        selectCars=button("Wybierz samochody Bluetooth",this::chooseCars);permissions.addView(selectCars);
        permissionButton=button("Nadaj wymagane uprawnienia",this::requestMissing);permissions.addView(permissionButton);
        backgroundButton=button("Zezwól na lokalizację w tle",this::backgroundPermission);permissions.addView(backgroundButton);
        batteryStatus=text("",14,MUTED,false);permissions.addView(batteryStatus);
        permissions.addView(button("Ustawienia baterii Androida",()->{try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(Exception e){openAppSettings();}}));
        permissions.addView(button("Ustawienia aplikacji",this::openAppSettings));
        if(isXiaomi()){
            permissions.addView(button("Autostart w tle — Xiaomi / HyperOS",this::openXiaomiAutostart));
            note(permissions,"Włącz Smart Gate AK 52 na liście autostartu w tle. Jeśli ekran nie otworzy się bezpośrednio: Ustawienia → Aplikacje → Autostart w tle (lub Aplikacje → Uprawnienia → Autostart w tle). Ustaw baterię na Bez ograniczeń. System nie udostępnia wiarygodnego odczytu przełącznika HyperOS.");
        }
        boot=option(permissions,"Uruchamiaj po restarcie telefonu","boot",false,()->{if(options.get("boot",false)&&!Permissions.background(this))backgroundPermission();});
        light=option(permissions,"Jasny motyw","light",false,this::recreate);
        LinearLayout notifications=card(settings,"Powiadomienia");
        events=option(notifications,"Powiadomienia o stanie bramy, symulacji i utracie połączenia","events",false,()->{});
        note(notifications,"Android wymaga powiadomienia usługi działającej w tle. Jeśli przeszkadza Ci jego stała obecność, w ustawieniach systemowych wyłącz tylko kategorię „Smart Gate — udostępnianie”. Nie zatrzymuje to udostępniania. Nie wyłączaj wszystkich powiadomień aplikacji, jeśli chcesz otrzymywać ostrzeżenia o awariach i aktualizacjach. System może nadal pokazywać informację o działających usługach.");
        notifications.addView(button("Ustawienia stałego powiadomienia",this::openTrackingNotificationSettings));
        LinearLayout updates=card(settings,"Aktualizacje aplikacji");
        autoUpdates=option(updates,"Sprawdzaj automatycznie (około raz dziennie)","auto_updates",true,()->Updates.schedule(this));
        autoDownload=option(updates,"Pobieraj automatycznie","auto_download",false,()->Updates.schedule(this));
        wifiOnly=option(updates,"Pobieraj tylko przez Wi-Fi","wifi_only",true,()->Updates.schedule(this));
        updateStatus=text("",14,MUTED,false);updates.addView(updateStatus);
        checkUpdates=button("Sprawdź aktualizacje teraz",()->Updates.checkNow(this));updates.addView(checkUpdates);
        installUpdate=button("Pobierz / zainstaluj aktualizację",()->Updates.install(this));updates.addView(installUpdate);
        note(updates,"Instalacja wymaga potwierdzenia Androida i identycznego podpisu cyfrowego. Wersje debug mogą wymagać ponownej instalacji.");

        LinearLayout checks=card(diagnostic,"Diagnostyka urządzenia");
        checklist=text("",15,INK,false);checks.addView(checklist);
        LinearLayout telemetry=card(diagnostic,"GPS, Bluetooth i serwer");
        localData=text("",15,INK,false);telemetry.addView(localData);
        telemetry.addView(button("Odśwież stan",()->poll(true)));
        telemetry.addView(button("Udostępnij log diagnostyczny",this::exportLogs));
        note(telemetry,"Log obejmuje ostatnie zdarzenia w pamięci procesu, bez dokładnych współrzędnych, kluczy i kodów parowania.");

        tabBar=new LinearLayout(this);tabBar.setPadding(dp(4),dp(4),dp(4),dp(8));tabBar.setGravity(Gravity.CENTER);
        for(int i=0;i<3;i++){final int index=i;Button b=button(new String[]{"Główna","Ustawienia","Diagnostyka"}[i],()->showTab(index));tabBar.addView(b,new LinearLayout.LayoutParams(0,dp(52),1));}
        outer.addView(tabBar,new LinearLayout.LayoutParams(-1,-2));
        showTab(vault.has()?0:1);render();
        Updates.schedule(this);ServiceHealth.schedule(this);
        if(options.get("auto_updates",true))Updates.checkOnOpen(this);
    }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private LinearLayout page(){LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);body.addView(p,new LinearLayout.LayoutParams(-1,-2));return p;}
    private void showTab(int index){tab=index;home.setVisibility(index==0?View.VISIBLE:View.GONE);settings.setVisibility(index==1?View.VISIBLE:View.GONE);diagnostic.setVisibility(index==2?View.VISIBLE:View.GONE);for(int i=0;i<tabBar.getChildCount();i++)((Button)tabBar.getChildAt(i)).setTextColor(i==index?CYAN:INK);}
    private TextView text(String s,int sp,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private GradientDrawable background(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout card(LinearLayout parent,String title){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(14),dp(14),dp(14),dp(14));box.setBackground(background(CARD,16));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(14);parent.addView(box,p);box.addView(text(title,19,CYAN,true));return box;}
    private void note(LinearLayout p,String s){p.addView(text(s,13,MUTED,false));}
    private EditText input(String hint,int type){EditText e=new EditText(this);e.setTextColor(INK);e.setHintTextColor(MUTED);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setSaveEnabled(false);return e;}
    private Button button(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setTextColor(INK);b.setAllCaps(false);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(BG));b.setOnClickListener(v->action.run());return b;}
    private CheckBox option(LinearLayout p,String title,String key,boolean def,Runnable changed){CheckBox b=new CheckBox(this);b.setText(title);b.setTextColor(INK);b.setChecked(options.get(key,def));p.addView(b);b.setOnCheckedChangeListener((v,yes)->{options.set(key,yes);changed.run();});return b;}
    private String appVersion(){try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception e){return "0.2.3";}}
    private boolean isXiaomi(){String vendor=(Build.MANUFACTURER+" "+Build.BRAND).toLowerCase(Locale.ROOT);return vendor.contains("xiaomi")||vendor.contains("redmi")||vendor.contains("poco")||vendor.contains("blackshark");}
    private boolean tryOpen(Intent i){try{startActivity(i);return true;}catch(ActivityNotFoundException|SecurityException e){return false;}}
    private void openXiaomiAutostart(){
        Intent direct=new Intent().setComponent(new ComponentName("com.miui.securitycenter","com.miui.permcenter.autostart.AutoStartManagementActivity"));
        if(tryOpen(direct))return;
        if(tryOpen(new Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter")))return;
        new AlertDialog.Builder(this).setTitle("Autostart w tle — HyperOS").setMessage("Ten telefon nie udostępnia bezpośredniego skrótu. W ustawieniach wybierz Aplikacje → Autostart w tle (lub Uprawnienia → Autostart w tle) i włącz Smart Gate AK 52.").setPositiveButton("Otwórz ustawienia aplikacji systemu",(d,w)->{if(!tryOpen(new Intent(Settings.ACTION_APPLICATION_SETTINGS)))tryOpen(new Intent(Settings.ACTION_SETTINGS));}).setNegativeButton("Anuluj",null).show();
    }
    private void openTrackingNotificationSettings(){
        try{
            TrackingService.ensureNotificationChannel(this);
            Intent channel=new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,TrackingService.CHANNEL);
            if(tryOpen(channel))return;
        }catch(Exception ignored){}
        new AlertDialog.Builder(this).setTitle("Stałe powiadomienie")
            .setMessage("System nie otworzył ustawień tej kategorii bezpośrednio. W ustawieniach powiadomień Smart Gate wybierz kategorię „Smart Gate — udostępnianie” i wyłącz tylko ją. Jeśli system nie pokazuje kategorii, przytrzymaj stałe powiadomienie i przejdź do jego ustawień.")
            .setPositiveButton("Ustawienia powiadomień",(d,w)->{
                if(!tryOpen(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())))openAppSettings();
            }).setNegativeButton("Anuluj",null).show();
    }
    private void openAppSettings(){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    @Override protected void onResume(){super.onResume();resumed=true;render();poll(true);handler.removeCallbacks(ticker);handler.post(ticker);if(options.wanted()&&!TrackingService.running&&vault.has()&&Permissions.ready(this)&&Permissions.background(this)&&!vault.car().isEmpty()&&Permissions.locationOn(this)&&Permissions.bluetoothOn(this))launchService();}
    @Override protected void onPause(){resumed=false;handler.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);io.shutdown();super.onDestroy();}
    private void requestMissing(){String[] missing=Permissions.missing(this);if(missing.length>0)requestPermissions(missing,PERMS);else if(!Permissions.background(this))backgroundPermission();}
    private void backgroundPermission(){
        if(!Permissions.granted(this,Manifest.permission.ACCESS_FINE_LOCATION)){requestMissing();return;}
        if(Permissions.background(this)){Toast.makeText(this,"Lokalizacja w tle jest dozwolona",Toast.LENGTH_SHORT).show();return;}
        if(Build.VERSION.SDK_INT==29){requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},BACKGROUND_PERMISSION);return;}
        new AlertDialog.Builder(this).setTitle("Lokalizacja w tle").setMessage("W ustawieniach aplikacji wybierz Uprawnienia → Lokalizacja → Zawsze zezwalaj. Jest to potrzebne do pracy po restarcie telefonu. Dokładne współrzędne nie są wysyłane.").setPositiveButton("Otwórz ustawienia",(d,w)->openAppSettings()).setNegativeButton("Później",null).show();
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==CAMERA_PERMISSION){if(Permissions.granted(this,Manifest.permission.CAMERA))scanQr();else pairStatus.setText("Brak zgody na aparat — wpisz kod ręcznie.");}render();}
    private ArrayList<Car> bonded(){
        ArrayList<Car> found=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31&&!Permissions.granted(this,Manifest.permission.BLUETOOTH_CONNECT))return found;
        try{BluetoothManager m=getSystemService(BluetoothManager.class);BluetoothAdapter a=m==null?null:m.getAdapter();if(a!=null)for(BluetoothDevice d:a.getBondedDevices()){String n=d.getName();found.add(new Car(n==null||n.trim().isEmpty()?"Urządzenie Bluetooth":n,d.getAddress()));}}catch(Exception ignored){}
        found.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));return found;
    }
    private void chooseCars(){
        if(starting)return;
        if(Build.VERSION.SDK_INT>=31&&!Permissions.granted(this,Manifest.permission.BLUETOOTH_CONNECT)){requestMissing();return;}
        ArrayList<Car> list=bonded();
        if(list.isEmpty()){new AlertDialog.Builder(this).setMessage("Brak sparowanych urządzeń. Sparuj samochód w ustawieniach Bluetooth Androida.").setPositiveButton("Bluetooth",(d,w)->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))).setNegativeButton("Anuluj",null).show();return;}
        Set<String> selected=new HashSet<>(Arrays.asList(vault.car().split(",")));String[] labels=new String[list.size()];boolean[] checked=new boolean[list.size()];
        for(int i=0;i<list.size();i++){labels[i]=list.get(i).toString();checked[i]=selected.contains(list.get(i).mac);}
        new AlertDialog.Builder(this).setTitle("Wybierz jeden lub kilka samochodów").setMultiChoiceItems(labels,checked,(d,i,yes)->checked[i]=yes).setPositiveButton("Zapisz",(d,w)->{ArrayList<String> macs=new ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])macs.add(list.get(i).mac);if(macs.isEmpty()){new AlertDialog.Builder(this).setTitle("Wybierz samochód").setMessage("Wybierz co najmniej jeden samochód. Dotychczasowy wybór pozostaje bez zmian.").setPositiveButton("OK",null).show();return;}try{vault.car(String.join(",",macs));startError="";render();}catch(Exception e){new AlertDialog.Builder(this).setMessage("Nie udało się zapisać samochodów.").setPositiveButton("OK",null).show();}}).setNegativeButton("Anuluj",null).show();
    }
    private String selectedCars(){String selected=vault.car();if(selected.isEmpty())return "Nie wybrano samochodu";Set<String> macs=new HashSet<>(Arrays.asList(selected.split(",")));ArrayList<String> names=new ArrayList<>();for(Car c:bonded())if(macs.remove(c.mac))names.add(c.name);return (names.size()+macs.size())+" • "+String.join(", ",names)+(macs.isEmpty()?"":" • "+macs.size()+" niedostępne w liście");}
    private String yes(boolean b){return b?"✓":"✗";}
    private String diag(JSONObject checks,String k,String label){return (checks!=null&&checks.has(k)?yes(checks.optBoolean(k)):"—")+" "+label+"\n";}
    private void render(){
        if(gate==null)return;boolean paired=vault.has(),active=TrackingService.running;
        if(active)starting=false;
        if(!paired&&!PairState.invalidNotice.isEmpty()&&!PairState.invalidNotice.equals(noticeSeen)){noticeSeen=PairState.invalidNotice;pairStatus.setText(noticeSeen);refreshingControls=true;consent.setChecked(false);refreshingControls=false;showTab(1);}
        if(paired)noticeSeen="";
        boolean recent=PairState.recent();JSONObject snap=recent?PairState.snapshot:new JSONObject();String g=PairState.gate();
        gate.state(g);gateStatus.setText(PairState.gateLabel(g));gateStatus.setTextColor(g.equals("open")||g.equals("closed")?0xff35b878:g.equals("opening")||g.equals("closing")?0xffffa000:MUTED);
        connection.setText(paired?PairState.label(PairState.state):"Brak parowania");
        details.setText("Użytkownik: "+snap.optString("name","—")+(snap.optString("car").isEmpty()?"":" • "+snap.optString("car"))+"\n"+
            "HA: "+(recent?(snap.optBoolean("automation_enabled")?"automatyka włączona":"automatyka wyłączona"):"brak aktualnego stanu")+"\n"+
            "Udostępnianie: "+(active?(PairState.state==PairState.State.BLOCKED?"wstrzymane przez administratora":"usługa działa"):starting?"uruchamianie":options.wanted()?"oczekuje na wznowienie":"wyłączone")+"\n"+
            "Samochód: "+(PairState.telemetryRecent()?PairState.localBt:"Brak aktualnych danych")+"\nOdległość od bramy: "+(PairState.telemetryRecent()?PairState.localDistance:"—")+"\nBlokada indywidualna: "+(recent?(snap.optBoolean("locked")?"aktywna":"nieaktywna"):"—")+"\nBlokada globalna: "+(recent?(snap.optBoolean("global_blocked")?"aktywna":"nieaktywna"):"—")+"\n"+lockExplanation(snap)+PairState.lastSeenLabel());
        server.setVisibility(paired?View.GONE:View.VISIBLE);code.setVisibility(paired?View.GONE:View.VISIBLE);pairButton.setVisibility(paired?View.GONE:View.VISIBLE);scanButton.setVisibility(paired?View.GONE:View.VISIBLE);forgetButton.setVisibility(paired?View.VISIBLE:View.GONE);
        pairButton.setEnabled(!pairing&&!active&&!starting);scanButton.setEnabled(!pairing&&!active&&!starting);forgetButton.setEnabled(!pairing&&!checking&&!starting);
        selectCars.setEnabled(!starting&&!pairing);carStatus.setText(selectedCars());
        boolean ready=Permissions.ready(this),bg=Permissions.background(this);
        permissionButton.setEnabled(!ready);backgroundButton.setEnabled(!bg);
        PowerManager pm=getSystemService(PowerManager.class);boolean exempt=pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());
        batteryStatus.setText(exempt?"Optymalizacja baterii: wyłączona":"Optymalizacja baterii: aktywna — zalecane Bez ograniczeń");
        updateSetup(paired,recent,snap,exempt,active);
        startButton.setEnabled(!active&&!starting&&!pairing);
        automationStatus.setText(automationLabel(active,recent,snap));
        homeUpdate.setVisibility(Updates.hasDownload(this)?View.VISIBLE:View.GONE);
        homeUpdateStatus.setText(Updates.message(this));
        stopButton.setEnabled(active||starting||options.wanted());
        consent.setEnabled(!pairing);
        android.location.LocationManager lm=getSystemService(android.location.LocationManager.class);
        boolean locationOn=lm!=null&&(Build.VERSION.SDK_INT>=28?lm.isLocationEnabled():lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)||lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER));
        checklist.setText(yes(paired)+" Zapisane parowanie\n"+yes(recent)+" Serwer odpowiada\n"+yes(locationOn)+" Lokalizacja systemowa\n"+yes(Permissions.granted(this,Manifest.permission.ACCESS_FINE_LOCATION))+" Dokładna lokalizacja\n"+yes(bg)+" Lokalizacja w tle\n"+yes(Build.VERSION.SDK_INT<31||Permissions.granted(this,Manifest.permission.BLUETOOTH_CONNECT))+" Bluetooth\n"+yes(Build.VERSION.SDK_INT<33||Permissions.granted(this,Manifest.permission.POST_NOTIFICATIONS))+" Powiadomienia\n"+yes(exempt)+" Bez optymalizacji baterii\n"+yes(options.get("boot",false))+" Autostart po restarcie (ustawienie aplikacji)\n— Autostart HyperOS: sprawdź ręcznie\n"+yes(active)+" Usługa działa\n"+yes(!vault.car().isEmpty())+" Wybrane samochody");
        JSONObject c=snap.optJSONObject("checks");
        boolean live=PairState.telemetryRecent();
        localData.setText("Status: "+TrackingService.status+"\nGPS: "+(live?PairState.localGps:"Brak aktualnych danych")+"\nPrędkość: "+(live?PairState.localSpeed:"—")+"\n"+(live?PairState.localZones:"Strefy: brak aktualnych danych")+"\nOstatni raport: "+(PairState.lastReport>0?java.text.DateFormat.getTimeInstance().format(new Date(PairState.lastReport)):"—")+"\n\n"+diag(c,"gps_fresh","Świeży GPS")+diag(c,"gps_accurate","Dokładny GPS")+diag(c,"bluetooth","Połączony samochód")+diag(c,"moving","Wymagana prędkość")+diag(c,"near_gate","W strefie bramy")+diag(c,"gate_closed","Brama zamknięta")+diag(c,"unlocked","Brak blokady")+diag(c,"zones_valid","Strefy poprawne")+"\nDecyzja HA: "+snap.optString("reason","Brak aktualnych danych"));
        updateStatus.setText(Updates.message(this));installUpdate.setEnabled(Updates.hasDownload(this));
    }
    private void poll(boolean force){
        if(!resumed||!vault.has()||pairing||checking||starting)return;
        if(TrackingService.running){if(force)TrackingService.requestRefresh();return;}
        long now=SystemClock.elapsedRealtime();if(!force&&now<nextStatusCheck)return;checking=true;nextStatusCheck=now+5000;
        io.execute(()->{try{Vault.Credentials c=vault.load();if(c!=null)PairState.check(this,vault,c);}catch(Exception e){PairState.state=PairState.State.OFFLINE;}runOnUiThread(()->{if(isDestroyed())return;checking=false;render();});});
    }
    private void pair(){
        if(vault.has()||pairing||TrackingService.running)return;
        String root;try{root=Api.base(server.getText().toString());}catch(Exception e){pairStatus.setText("Wpisz poprawny adres HTTPS bez ścieżki.");return;}
        String c=code.getText().toString().replaceAll("[ -]","");if(!c.matches("[0-9]{12}")){pairStatus.setText("Kod musi zawierać 12 cyfr.");return;}
        pairing=true;pairStatus.setText("Łączenie z serwerem…");render();
        io.execute(()->{String message;
            try{Api.Reply r=Api.post(root,"pair",null,new JSONObject().put("code",c));
                if(r.ok()){new Api.Config(r.json);Vault.Credentials auth=new Vault.Credentials(root,r.json.getString("id"),r.json.getString("token"));vault.save(auth);PairState.paired();PairState.check(this,vault,auth);message="Sparowano telefon. Wybierz samochody i skonfiguruj uprawnienia.";}
                else if(r.status==403||r.status==400)message="Kod nieprawidłowy, wykorzystany lub wygasł.";
                else if(r.status==429)message="Za dużo prób. Odczekaj minutę.";
                else message="Serwer odrzucił parowanie (HTTP "+r.status+").";
            }catch(Exception e){message="Nie udało się potwierdzić parowania. Sprawdź HTTPS i sieć.";}
            String result=message;runOnUiThread(()->{if(isDestroyed())return;pairing=false;pairStatus.setText(result);code.setText("");if(vault.has())showTab(0);render();});});
    }
    private void scanQr(){if(vault.has()||pairing)return;if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)){pairStatus.setText("Brak aparatu. Wpisz kod ręcznie.");return;}if(!Permissions.granted(this,Manifest.permission.CAMERA)){requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;}try{startActivityForResult(new Intent(this,QrActivity.class),SCAN_QR);}catch(Exception e){pairStatus.setText("Nie można uruchomić skanera.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=SCAN_QR)return;if(result!=RESULT_OK||data==null){if(data!=null&&data.hasExtra("error"))pairStatus.setText(data.getStringExtra("error"));return;}try{JSONObject obj=new JSONObject(data.getStringExtra("qr"));if(obj.getInt("v")!=1)throw new IllegalArgumentException();String host=Api.base(obj.getString("url")),c=obj.getString("code").replaceAll("[ -]","");if(!c.matches("[0-9]{12}"))throw new IllegalArgumentException();server.setText(host);code.setText(c);pairStatus.setText("Sprawdź adres i kliknij Sparuj telefon.");}catch(Exception e){pairStatus.setText("Nieprawidłowy kod QR.");}}
    private void forget(){
        if(pairing||checking||starting)return;
        new AlertDialog.Builder(this).setTitle("Rozparować telefon?").setMessage("Wyłączymy udostępnianie i usuniemy rejestrację w HA po potwierdzeniu przez serwer.").setNegativeButton("Anuluj",null).setPositiveButton("Rozparuj",(d,w)->{
            stopTracking();pairing=true;render();io.execute(()->{boolean done=false;
                try{Vault.Credentials c=vault.load();if(c==null)done=true;else{Api.Reply r=Api.post(c.base,"unpair",c,null);done=r.status==200&&"removed".equals(r.json.optString("pairing"))||r.status==403&&"pairing_invalid".equals(r.error());}if(done){vault.clear();options.forget();PairState.reset();GateWidget.refresh(this);}}catch(Exception ignored){done=false;}
                boolean result=done;runOnUiThread(()->{if(isDestroyed())return;pairing=false;if(result){refreshingControls=true;consent.setChecked(false);refreshingControls=false;pairStatus.setText("Telefon rozparowany.");}else pairStatus.setText("Nie potwierdzono rozparowania przez HA. Spróbuj ponownie po odzyskaniu połączenia lub usuń telefon w panelu HA.");render();});
            });
        }).show();
    }
    private boolean carsValid(){
        if(vault.car().isEmpty()||!Permissions.bluetoothOn(this))return false;
        Set<String> remaining=new HashSet<>(Arrays.asList(vault.car().split(",")));
        for(Car car:bonded())remaining.remove(car.mac);
        return remaining.isEmpty();
    }
    private void nextSetup(){if(setupActions.length>0)setupActions[0].run();}
    private void updateSetup(boolean paired,boolean recent,JSONObject snap,boolean exempt,boolean active){
        ArrayList<String> missing=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();StringBuilder summary=new StringBuilder();
        setupStep(summary,missing,actions,paired,"Parowanie",()->showTab(1));
        setupStep(summary,missing,actions,recent,"Potwierdzenie dostępu przez HA",()->{if(PairState.state==PairState.State.BLOCKED||PairState.state==PairState.State.UPDATE_REQUIRED)new AlertDialog.Builder(this).setMessage(PairState.label(PairState.state)).setPositiveButton("OK",null).show();else poll(true);});
        setupStep(summary,missing,actions,Permissions.locationOn(this),"Lokalizacja systemowa",()->tryOpen(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
        setupStep(summary,missing,actions,Permissions.granted(this,Manifest.permission.ACCESS_FINE_LOCATION),"Dokładna lokalizacja",this::requestMissing);
        setupStep(summary,missing,actions,Permissions.background(this),"Lokalizacja w tle",this::backgroundPermission);
        setupStep(summary,missing,actions,Build.VERSION.SDK_INT<31||Permissions.granted(this,Manifest.permission.BLUETOOTH_CONNECT),"Uprawnienia Bluetooth",this::requestMissing);
        setupStep(summary,missing,actions,Permissions.bluetoothOn(this),"Bluetooth włączony",()->tryOpen(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        setupStep(summary,missing,actions,Build.VERSION.SDK_INT<33||Permissions.granted(this,Manifest.permission.POST_NOTIFICATIONS),"Powiadomienia",this::requestMissing);
        setupStep(summary,missing,actions,carsValid(),"Wybrane i nadal sparowane samochody",this::chooseCars);
        setupStep(summary,missing,actions,consent.isChecked(),"Zgoda na udostępnianie",()->{showTab(0);new AlertDialog.Builder(this).setTitle("Zgoda na udostępnianie").setMessage(consent.getText()).setPositiveButton("Wyrażam zgodę",(d,w)->consent.setChecked(true)).setNegativeButton("Anuluj",null).show();});
        if(recent&&snap.has("zones_configured"))setupStep(summary,missing,actions,snap.optBoolean("zones_configured"),"Trzy poprawne strefy w HA",()->new AlertDialog.Builder(this).setMessage("Administrator musi skonfigurować strefy bramy, bezpieczeństwa i domu w integracji HA.").setPositiveButton("OK",null).show());
        setupIssues=missing.toArray(new String[0]);setupActions=actions.toArray(new Runnable[0]);
        boolean advice=!exempt||!options.get("boot",false)||isXiaomi();
        int total=summary.toString().split("\n").length;
        setupText.setText((total-missing.size())+" z "+total+" wymagań spełnionych\n\n"+summary.toString().trim());
        setupAdvice.setText((!exempt?"Zalecenie: ustaw baterię na Bez ograniczeń.\n":"")+(!options.get("boot",false)?"Zalecenie: włącz uruchamianie po restarcie.\n":"")+(isXiaomi()?"HyperOS: sprawdź ręcznie autostart w tle.\n":"")+(recent&&!snap.has("zones_configured")?"Starsza integracja: strefy zostaną sprawdzone przez usługę po uruchomieniu.":""));
        setupAdvice.setVisibility(advice||recent&&!snap.has("zones_configured")?View.VISIBLE:View.GONE);
        nextSetup.setText(missing.isEmpty()?"Zalecane ustawienia telefonu":"Uzupełnij: "+missing.get(0));
        nextSetup.setVisibility(missing.isEmpty()&&!advice?View.GONE:View.VISIBLE);
        nextSetup.setOnClickListener(v->{if(setupActions.length>0)nextSetup();else showTab(1);});
        setupCard.setVisibility(!active||!missing.isEmpty()?View.VISIBLE:View.GONE);
    }
    private void setupStep(StringBuilder summary,ArrayList<String> missing,ArrayList<Runnable> actions,boolean ok,String label,Runnable action){
        summary.append(ok?"✓ ":"✗ ").append(label).append("\n");
        if(!ok){missing.add(label);actions.add(action);}
    }
    private String lockExplanation(JSONObject snap){
        if(!snap.optBoolean("locked"))return "";
        if(snap.has("lock_reset_remaining_s")&&!snap.isNull("lock_reset_remaining_s")){
            int seconds=snap.optInt("lock_reset_remaining_s",-1);
            if(seconds>=0){long age=Math.max(0,(SystemClock.elapsedRealtime()-PairState.snapshotAt)/1000);
                int left=Math.max(0,seconds-(int)age);
                return left==0?"Reset: oczekiwanie na potwierdzenie HA\n":String.format(Locale.ROOT,"Reset w domu: %02d:%02d (szacowany)\n",left/60,left%60);}
        }
        return "Reset blokady: poza strefą bezpieczeństwa lub po rozłączeniu w domu.\n";
    }
    private String automationLabel(boolean active,boolean recent,JSONObject snap){
        if(starting)return "Uruchamianie usługi…";
        if(!startError.isEmpty()&&!active)return startError;
        if(!active)return setupIssues.length>0?"Uzupełnij konfigurację: "+setupIssues.length+" brakujących wymagań":options.wanted()?"Usługa nie działa — uruchom ponownie":"Konfiguracja gotowa — włącz udostępnianie";
        if(PairState.state==PairState.State.BLOCKED)return "Wstrzymane przez administratora";
        if(!recent)return "Brak aktualnego połączenia z HA";
        if(!snap.optBoolean("automation_enabled"))return "Automatyka wyłączona w HA • "+TrackingService.status;
        return (snap.optBoolean("test_mode")?"Tryb testowy • ":"Sterowanie z aplikacji niedostępne • ")+TrackingService.status+"\n"+snap.optString("reason","");
    }
    private void startTracking(){
        render();
        if(setupIssues.length>0){
            final String[] labels=setupIssues.clone();final Runnable[] actions=setupActions.clone();
            new AlertDialog.Builder(this).setTitle("Nie można uruchomić automatyki").setItems(labels,(d,i)->{if(i<actions.length)actions[i].run();}).setNegativeButton("Anuluj",null).show();return;
        }
        if(checking){Toast.makeText(this,"Trwa sprawdzanie dostępu do HA. Spróbuj za chwilę.",Toast.LENGTH_SHORT).show();return;}
        startError="";options.enable();launchService();
    }
    private void launchService(){if(starting||TrackingService.running||!options.wanted())return;try{starting=true;startError="";startForegroundService(new Intent(this,TrackingService.class));render();handler.postDelayed(()->{starting=false;if(options.wanted()&&!TrackingService.running){startError="Nie udało się uruchomić usługi. "+TrackingService.status;ServiceHealth.alert(this,startError);}render();},5000);}catch(Exception e){starting=false;startError="System odmówił uruchomienia usługi. Sprawdź uprawnienia i ustawienia baterii.";Diagnostics.add(startError);ServiceHealth.alert(this,startError);render();}}
    private void stopTracking(){options.disable();startError="";ServiceHealth.clear(this);starting=false;stopService(new Intent(this,TrackingService.class));render();}
    private void exportLogs(){String log="Smart Gate "+appVersion()+"\nStan: "+PairState.label(PairState.state)+"\n"+Diagnostics.export();Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,log);startActivity(Intent.createChooser(share,"Udostępnij diagnostykę"));}
}
