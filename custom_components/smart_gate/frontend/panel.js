// Invitation exports stay in the administrator's browser. GitHub receives
// only a public metadata request, never the invitation or HA address.
const SG_RELEASES='https://github.com/riroq/smart-gate/releases';
const SG_APK_PREFIX=SG_RELEASES+'/download/android-v';
const SG_FALLBACK_APK=SG_APK_PREFIX+'1.0.0/Smart-Gate-AK52-1.0.0.apk';
function sgLatestApk(releases){
  if(!Array.isArray(releases))return null;
  let best=null;
  for(const release of releases){
    if(!release||release.draft)continue;
    const match=/^android-v(\d{1,4})\.(\d{1,4})\.(\d{1,4})$/.exec(release.tag_name||'');
    if(!match)continue;
    const version=match[0].slice(9),parts=match.slice(1).map(Number);
    const url=SG_APK_PREFIX+version+'/Smart-Gate-AK52-'+version+'.apk';
    if(!Array.isArray(release.assets)||!release.assets.some(a=>a?.name==='Smart-Gate-AK52-'+version+'.apk'&&a.browser_download_url===url&&a.size>0))continue;
    if(!best||parts[0]>best.parts[0]||(parts[0]===best.parts[0]&&(parts[1]>best.parts[1]||(parts[1]===best.parts[1]&&parts[2]>best.parts[2]))))best={url,parts};
  }
  return best?.url||null;
}
async function sgLookupApk(){
  const controller=new AbortController();
  const timer=setTimeout(()=>controller.abort(),5000);
  try{
    const response=await fetch('https://api.github.com/repos/riroq/smart-gate/releases?per_page=100',{credentials:'omit',referrerPolicy:'no-referrer',signal:controller.signal,cache:'no-store'});
    if(!response.ok)throw Error('release metadata unavailable');
    const url=sgLatestApk(await response.json());
    if(!url)throw Error('no APK found');
    return {url,verified:true};
  }catch(e){return {url:SG_FALLBACK_APK,verified:false};}
  finally{clearTimeout(timer);}
}
function sgInviteExpiry(x){
  return new Date(x.expires_at*1000).toLocaleString('pl-PL',{dateStyle:'medium',timeStyle:'short',timeZoneName:undefined})+' (czas lokalny nadawcy)';
}
function sgBrowserLink(base){
  const url=new URL(base);
  if(url.protocol!=='https:'||url.username||url.password||url.search||url.hash||url.pathname!=='/')throw Error('Nieprawidłowy adres HTTPS serwera.');
  const page=url.origin+'/smart-gate';
  return {page,intent:'intent://'+url.host+'/smart-gate#Intent;scheme=https;action=android.intent.action.VIEW;package=com.android.chrome;end'};
}
function sgInvitationText(x,apk){
  return ['🚘 SMART GATE AK 52','Zaproszenie do automatycznego otwierania bramy','Dla: '+x.name,'',
    '📲 Pobierz aplikację na Androida:',apk,'',
    'Kod parowania: '+x.code,'Adres serwera: '+x.url,'Ważny do: '+sgInviteExpiry(x),'',
    '1. Zainstaluj aplikację.','2. Zeskanuj załączony kod QR lub wpisz adres i kod ręcznie.',
    '3. Wybierz samochód i nadaj wymagane uprawnienia.','4. Włącz automatykę w aplikacji.',
    'Zaproszenie jest jednorazowe. Nie przekazuj go innym osobom.'].join('\n');
}
function sgWrap(ctx,value,width){
  // Split long URLs/names as well as regular prose; never crop secrets.
  const lines=[];let line='';
  for(const ch of String(value).replace(/[\r\n\t]/g,' ')){
    if(line&&ctx.measureText(line+ch).width>width){lines.push(line);line=ch;}else line+=ch;
  }
  if(line)lines.push(line);
  return lines;
}
async function sgInvitationPng(x,apk){
  const qr= x.qr?await new Promise(resolve=>{
    const im=new Image();
    const timer=setTimeout(()=>resolve(null),3000);
    im.onload=()=>{clearTimeout(timer);resolve(im);};
    im.onerror=()=>{clearTimeout(timer);resolve(null);};
    im.src='data:image/svg+xml;base64,'+x.qr;
  }):null;
  const canvas=document.createElement('canvas');canvas.width=1000;canvas.height=100;
  let ctx=canvas.getContext('2d');if(!ctx)throw Error('Brak obsługi obrazu PNG.');
  const w=canvas.width, left=76, max=w-2*left;
  const groups=[
    {text:'SMART GATE AK 52',font:'bold 55px sans-serif',color:'#70e1ef',line:68,space:6},
    {text:'Zaproszenie do automatycznego otwierania bramy',font:'30px sans-serif',color:'#c5d9e5',line:42,space:24},
    {text:'Dla: '+x.name,font:'bold 36px sans-serif',color:'#ffffff',line:47,space:24},
    {qr:true},
    {text:'Jednorazowy kod parowania',font:'27px sans-serif',color:'#a9c5d8',line:38,space:4},
    {text:String(x.code),font:'bold 52px monospace',color:'#70e1ef',line:64,space:24},
    {text:'Adres serwera: '+x.url,font:'29px sans-serif',color:'#ffffff',line:39,space:16},
    {text:'Ważny do: '+sgInviteExpiry(x),font:'27px sans-serif',color:'#f8cf84',line:38,space:30},
    {text:'JAK ROZPOCZĄĆ?',font:'bold 31px sans-serif',color:'#70e1ef',line:42,space:12},
    {text:'1. Pobierz i zainstaluj aplikację Android.',font:'28px sans-serif',color:'#e1edf4',line:37,space:8},
    {text:'2. Zeskanuj QR lub wpisz adres i kod ręcznie.',font:'28px sans-serif',color:'#e1edf4',line:37,space:8},
    {text:'3. Wybierz samochód i nadaj uprawnienia.',font:'28px sans-serif',color:'#e1edf4',line:37,space:8},
    {text:'4. Włącz automatykę w aplikacji.',font:'28px sans-serif',color:'#e1edf4',line:37,space:24},
    {text:'Pobierz APK (klikalny link w wiadomości):',font:'bold 26px sans-serif',color:'#70e1ef',line:36,space:4},
    {text:apk,font:'23px sans-serif',color:'#c5d9e5',line:32,space:24},
    {text:'Nie przekazuj zaproszenia innym osobom.',font:'26px sans-serif',color:'#f8cf84',line:36,space:4}
  ];
  let height=72;
  for(const group of groups){
    if(group.qr){height+=qr?470:65;continue;}
    ctx.font=group.font;group.lines=sgWrap(ctx,group.text,max);height+=group.lines.length*group.line+group.space;
  }
  canvas.height=height+52;ctx=canvas.getContext('2d');
  ctx.fillStyle='#0c1d2b';ctx.fillRect(0,0,w,canvas.height);
  ctx.fillStyle='#70e1ef';ctx.fillRect(0,0,w,12);
  ctx.textBaseline='top';let y=72;
  for(const group of groups){
    if(group.qr){
      if(qr){const size=440,x0=(w-size)/2;ctx.fillStyle='#ffffff';ctx.fillRect(x0-12,y-12,size+24,size+24);ctx.imageSmoothingEnabled=false;ctx.drawImage(qr,x0,y,size,size);y+=470;}
      else{ctx.font='26px sans-serif';ctx.fillStyle='#f8cf84';ctx.fillText('QR niedostępny — użyj kodu ręcznego.',left,y);y+=65;}
      continue;
    }
    ctx.font=group.font;ctx.fillStyle=group.color;
    for(const line of group.lines){ctx.fillText(line,left,y);y+=group.line;}
    y+=group.space;
  }
  const blob=await new Promise((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(Error('Nie udało się utworzyć PNG.')),'image/png'));
  return new File([blob],'Smart-Gate-AK52-zaproszenie.png',{type:'image/png'});
}

class SmartGatePanel extends HTMLElement {
  constructor(){super();this.attachShadow({mode:'open'});this.ready=false;this._busy=false;}
  set hass(h){this._hass=h;if(this.isConnected&&!this.ready&&h?.user?.is_admin)this.init();if(this.tab==='map'&&this.mapCard&&h?.user?.is_admin)this.mapCard.hass=h;}
  connectedCallback(){if(this._hass?.user?.is_admin&&!this.ready)this.init();}
  disconnectedCallback(){clearInterval(this.timer);clearTimeout(this.qrTimer);this.ready=false;this.activeInvite=null;this.inviteExport=null;this.mapCard=null;this.mapData=null;this.mapConfigKey=null;}
  call(action,extra={}){return this._hass.callWS({type:'smart_gate/manage',action,...extra});}
  el(tag,txt,cls){const n=document.createElement(tag);if(txt!==undefined)n.textContent=txt;if(cls)n.className=cls;return n;}
  button(text,fn){const b=this.el('button',text);b.onclick=()=>this.run(fn);return b;}
  async run(fn){try{this.error.textContent='';await fn();}catch(e){this.error.textContent=e?.message||String(e);}}
  setStatus(node,message,error=false){node.textContent=message;node.className=error?'error':'success';node.setAttribute('role',error?'alert':'status');}
  async init(){this.ready=true;const r=this.shadowRoot;r.replaceChildren();
    const style=this.el('style');style.textContent=':host{display:block;color:var(--primary-text-color);background:var(--primary-background-color);height:100%;overflow:auto;font-family:inherit}main{max-width:900px;margin:auto;padding:20px}main.map-wide{max-width:none}.map-host{width:100%;min-width:0}.map-host map-card{display:block;width:100%}.map-legend{display:flex;gap:14px;flex-wrap:wrap;margin:12px 0}.map-legend span{display:inline-flex;align-items:center;gap:6px}.map-dot{width:12px;height:12px;border-radius:50%;display:inline-block;flex:none}.map-tools{display:flex;flex-wrap:wrap;align-items:center;gap:8px}.map-tools button{margin:0}.map-tools select{width:auto;max-width:100%}.map-users{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(260px,100%),1fr));gap:12px}.map-user{padding:8px 12px;border:1px solid var(--divider-color);border-radius:9px}.map-user p{margin:6px 0}section[hidden]{display:none}section{background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:14px;padding:18px;margin:16px 0}h1{font-size:27px}h2{font-size:18px}label{display:block;margin:12px 0 4px}input,select,button{font:inherit;color:inherit;background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:8px;padding:10px;box-sizing:border-box}input,select{width:100%}button{cursor:pointer;margin:6px 6px 0 0}button:hover{border-color:var(--primary-color)}button:disabled{opacity:.55;cursor:default}.success{color:var(--success-color,#2e9b55)}.muted{color:var(--secondary-text-color)}.phone{border-top:1px solid var(--divider-color);padding:12px 0}.error{color:var(--error-color,#d33)}img{width:min(240px,100%);background:white}.notice{border-left:4px solid var(--primary-color);padding-left:12px}';r.append(style);
    const main=this.el('main');this.main=main;r.append(main);main.append(this.el('h1','Smart Gate 1.0.3'),this.modeNotice=this.el('p','Wczytywanie ustawień…','notice'));
    this.error=this.el('p','','error');main.append(this.error);
    const nav=this.el('div');nav.setAttribute('role','tablist');main.append(nav);
    this.tab='config';this.tabButtons={};this.groups={config:[],phones:[],history:[],map:[]};
    for(const [key,label] of [['config','Konfiguracja'],['phones','Telefony'],['history','Historia'],['map','Mapa']]){
      const b=this.button(label,()=>this.showTab(key));b.setAttribute('role','tab');nav.append(b);this.tabButtons[key]=b;
    }
    const settings=this.el('section');main.append(settings);this.groups.config.push(settings);settings.append(this.el('h2','Konfiguracja'));
    const field=(label,control)=>{settings.append(this.el('label',label),control);return control;};
    this.base=field('Zewnętrzny adres HTTPS Home Assistant',this.el('input'));this.base.placeholder='https://ha.example.pl';
    this.gate=field('Przycisk impulsowy bramy (button)',this.el('select'));
    this.sensor_1=field('Czujnik położenia 1',this.el('select'));
    this.sensor_2=field('Czujnik położenia 2',this.el('select'));
    for(const [k,label] of [['position_closed','Brama zamknięta'],['position_middle','Położenie pośrednie'],['position_open','Brama otwarta']]){
      this[k]=field(label+' — czujnik 1 / czujnik 2',this.el('select'));
      for(const pair of ['off/off','off/on','on/off','on/on'])this[k].add(new Option(pair.toUpperCase().replace('/',' / '),pair));
    }
    this.automation_enabled=field('Automatyka globalna',this.el('select'));
    this.automation_enabled.add(new Option('Wyłączona','false'));this.automation_enabled.add(new Option('Włączona','true'));
    this.gateInfo=this.el('p','','muted');settings.append(this.gateInfo);
    settings.append(this.button('Ręcznie zwolnij blokadę globalną',async()=>{
      if(!confirm('Czy automatyka jest wyłączona i fizycznie sprawdziłeś, że brama jest całkowicie zamknięta i nieruchoma?'))return;
      await this.call('reset_global',{confirmed:true});await this.refresh();
    }));
    this.zone=field('Strefa otwierania bramy',this.el('select'));
    this.zone_reset=field('Strefa bezpieczeństwa / resetu',this.el('select'));
    this.zone_home=field('Strefa domu',this.el('select'));
    settings.append(this.el('p','Strefy definiuje Home Assistant. Kierunek jest szacowany z historii czujników. Przed włączeniem automatyki wyłącz starą automatyzację i sprawdź czujniki, fotokomórki oraz reakcję napędu.','muted'));
    const threshold=(label,min,max)=>{const el=field(label,this.el('input'));el.type='number';el.min=min;el.max=max;el.step='any';return el;};
    this.min_speed=threshold('Minimalna prędkość (km/h)',0.1,50);
    this.max_accuracy=threshold('Maks. błąd GPS (m)',1,100);
    this.max_age=threshold('Maks. wiek danych GPS (s)',1,60);
    this.bt_reset_seconds=threshold('Czas rozłączenia Bluetooth w domu (s)',10,3600);this.bt_reset_seconds.step='1';
    this.history_days=field('Przechowywanie historii',this.el('select'));
    for(const d of [7,14,30,90])this.history_days.add(new Option(d+' dni',String(d)));
    this.interval=field('Interwał aktualizacji GPS aplikacji',this.el('select'));
    for(const i of [1,2,5])this.interval.add(new Option(i+' s',String(i)));
    this.settingsStatus=this.el('p');this.settingsStatus.setAttribute('aria-live','polite');
    this.saveButton=this.button('Zapisz ustawienia',async()=>{
      this.saveButton.disabled=true;this.setStatus(this.settingsStatus,'Zapisywanie…');
      try{
        const automation_enabled=this.automation_enabled.value==='true';
        const confirmed=!automation_enabled||confirm('Potwierdź: brama jest zamknięta, stara automatyzacja jest wyłączona, przycisk, czujniki i zabezpieczenia napędu zostały sprawdzone, a strefy są prawidłowe. Ufasz wszystkim odblokowanym telefonom i ich raportom. Automatyka może fizycznie uruchomić napęd.');
        if(!confirmed){this.setStatus(this.settingsStatus,'Anulowano zmianę.');return;}
        const result=await this.call('settings',{base:this.base.value.trim(),gate:this.gate.value,zone:this.zone.value,zone_reset:this.zone_reset.value,zone_home:this.zone_home.value,interval:Number(this.interval.value),sensor_1:this.sensor_1.value,sensor_2:this.sensor_2.value,position_closed:this.position_closed.value,position_middle:this.position_middle.value,position_open:this.position_open.value,automation_enabled,confirmed,min_speed:Number(this.min_speed.value),max_accuracy:Number(this.max_accuracy.value),max_age:Number(this.max_age.value),bt_reset_seconds:Number(this.bt_reset_seconds.value),history_days:Number(this.history_days.value)});
        this.savedBase=result.settings.base;
        this.setStatus(this.settingsStatus,'Ustawienia zapisane na serwerze Home Assistant.');
        if(!this.activeInvite)this.updatePairHint();
        await this.refresh();
      }catch(e){this.setStatus(this.settingsStatus,e?.message||String(e),true);}
      finally{this.saveButton.disabled=false;}
    });
    settings.append(this.saveButton,this.settingsStatus);
    const pair=this.el('section');main.append(pair);this.groups.phones.push(pair);pair.append(this.el('h2','Dodaj telefon'),this.el('p','Wyślij kod i adres serwera lub pokaż kod QR. Obie metody korzystają z tego samego jednorazowego zaproszenia.','muted'));
    this.name=this.el('input');this.name.placeholder='Nazwa telefonu';pair.append(this.el('label','Nazwa użytkownika / telefonu'),this.name);
    this.duration=this.el('select');for(const [sec,label] of [[300,'5 minut'],[3600,'1 godzina'],[86400,'24 godziny'],[604800,'7 dni']])this.duration.add(new Option(label,String(sec)));this.duration.value='3600';pair.append(this.el('label','Ważność kodu'),this.duration);
    this.qr=this.el('div');this.pendingList=this.el('div');
    this.pairStatus=this.el('p');this.pairStatus.setAttribute('aria-live','polite');
    this.pairButton=this.button('Generuj kod parowania',()=>this.generateInvitation());
    pair.append(this.pairButton,this.pairStatus,this.qr,this.el('h2','Oczekujące zaproszenia'),this.pendingList);
    this.base.addEventListener('input',()=>{if(!this.activeInvite)this.updatePairHint();});
    const companion=this.el('section');main.append(companion);this.groups.phones.push(companion);companion.append(this.el('h2','Dodaj telefon Home Assistant Companion'),this.el('p','Wybierz telefon z integracji Mobile App. Pokażemy tylko jego lokalizatory, sensory Bluetooth i sparowane urządzenia.','muted'));
    const compField=(label,el)=>{companion.append(this.el('label',label),el);return el;};
    this.companionDevice=compField('Telefon Companion',this.el('select'));
    this.compName=compField('Nazwa w Smart Gate (możesz zmienić)',this.el('input'));
    this.tracker=compField('Lokalizator GPS (device_tracker)',this.el('select'));
    this.bluetooth=compField('Sensor połączenia Bluetooth',this.el('select'));
    this.mac=compField('Sparowane urządzenie Bluetooth (samochód)',this.el('select'));
    this.compHint=this.el('p','','muted');companion.append(this.compHint);
    this.companionDevice.onchange=()=>this.selectCompanion(false);
    this.tracker.onchange=()=>this.updateCompanionButton();
    this.bluetooth.onchange=()=>this.selectPaired('');
    this.mac.onchange=()=>this.updateCompanionButton();
    this.compAdd=this.button('Dodaj telefon Companion',async()=>{await this.call('add_companion',{device_id:this.companionDevice.value,name:this.compName.value,tracker:this.tracker.value,bluetooth:this.bluetooth.value,mac:this.mac.value});this.companionDevice.value='';this.selectCompanion(false);await this.refresh();});
    companion.append(this.button('Odśwież listę telefonów i Bluetooth',()=>this.loadCompanions()),this.compAdd);
    const phones=this.el('section');main.append(phones);this.groups.phones.push(phones);phones.append(this.el('h2','Zarejestrowane telefony'));this.list=this.el('div');phones.append(this.list,this.button('Odśwież',()=>this.refresh()));
    const history=this.el('section');main.append(history);this.groups.history.push(history);
    history.append(this.el('h2','Historia zdarzeń'),this.el('p','Zapisujemy zmiany i decyzje, nie każdą aktualizację GPS.','muted'));
    this.historyFilters={};this.historyData=[];
    for(const [k,label,type] of [['person','Użytkownik','select'],['kind','Typ zdarzenia','select'],['from','Od dnia','date'],['to','Do dnia','date'],['query','Szukaj','search']]){
      const el=this.el(type==='select'?'select':'input');if(type!=='select')el.type=type;
      el.oninput=()=>this.renderHistory();this.historyFilters[k]=el;history.append(this.el('label',label),el);
    }
    this.historyFilters.person.add(new Option('Wszyscy',''));
    for(const [k,l] of [['','Wszystkie'],['gate','Brama'],['lock','Blokady'],['bluetooth','Bluetooth'],['decision','Decyzje'],['error','Błędy'],['admin','Administracja']])this.historyFilters.kind.add(new Option(l,k));
    this.historyRows=this.el('div');
    history.append(this.button('Odśwież historię',()=>this.loadHistory()),this.button('Eksportuj CSV',()=>this.exportHistory()),this.button('Wyczyść historię',async()=>{if(confirm('Usunąć zapisaną historię wszystkich użytkowników?')){await this.call('clear_history');await this.loadHistory();}}),this.historyRows);
    const mapSection=this.el('section');this.mapSection=mapSection;main.append(mapSection);this.groups.map.push(mapSection);
    this.mapCard=null;this.mapConfigKey=null;this.mapData=null;this.mapLoad=null;
    mapSection.append(this.el('h2','Mapa stref i użytkowników'),this.el('p','Pozycje telefonów Companion pochodzą z ich lokalizatorów HA. Ostatnie znane położenie nie musi być aktualne.','muted'));
    const tools=this.el('div',undefined,'map-tools');
    this.mapFocus=this.el('select');this.mapFocus.setAttribute('aria-label','Obszar mapy');
    this.mapFocus.add(new Option('Wszystkie strefy i użytkownicy','all'));this.mapFocus.add(new Option('Okolica bramy','gate'));this.mapFocus.value='all';
    this.mapFocus.onchange=()=>this.renderMap(true);
    tools.append(this.mapFocus,this.button('Wyśrodkuj mapę',async()=>{await this.ensureMap();this.renderMap(true);}),this.button('Odśwież dane',async()=>{await this.refresh();await this.ensureMap();this.renderMap();}));
    this.mapLegend=this.el('div',undefined,'map-legend');this.mapStatus=this.el('p','','muted');this.mapStatus.setAttribute('aria-live','polite');this.mapHost=this.el('div',undefined,'map-host');this.mapUsers=this.el('div',undefined,'map-users');
    mapSection.append(tools,this.mapLegend,this.mapStatus,this.mapHost,this.el('h2','Użytkownicy'),this.mapUsers,this.el('p','Mapa tylko dla administratorów Smart Gate. Nie zapisujemy nowych tras ani współrzędnych w historii Smart Gate. Podkład mapy dostarcza OpenStreetMap.','muted'));
    this.showTab('config');
    await this.run(async()=>{const x=await this.refresh();if(!x)return;const states=this._hass.states;this.gate.add(new Option('Nie wybrano',''));for(const s of [this.sensor_1,this.sensor_2])s.add(new Option('Wybierz czujnik',''));for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option('Wybierz strefę',''));for(const k of Object.keys(states).sort()){const label=(states[k].attributes.friendly_name||k)+' — '+k;if(k.startsWith('button.'))this.gate.add(new Option(label,k));if(k.startsWith('zone.'))for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option(label,k));if(k.startsWith('binary_sensor.'))for(const s of [this.sensor_1,this.sensor_2])s.add(new Option(label,k));}this.savedBase=x.settings.base;this.base.value=x.settings.base||(location.protocol==='https:'?location.origin:'');this.updatePairHint();this.gate.value=x.settings.gate;for(const k of ['sensor_1','sensor_2','position_closed','position_middle','position_open','automation_enabled','bt_reset_seconds','history_days','min_speed','max_accuracy','max_age'])this[k].value=String(x.settings[k]);this.zone.value=x.settings.zone;this.zone_reset.value=x.settings.zone_reset||'';this.zone_home.value=x.settings.zone_home;this.interval.value=String(x.settings.interval);});await this.run(()=>this.loadCompanions());this.timer=setInterval(()=>{if(this.isConnected)this.refresh().catch(e=>{this.error.textContent='Nie udało się odświeżyć listy: '+(e?.message||String(e));});},5000);
  }
  async showTab(key){
    this.tab=key;
    this.main.classList.toggle('map-wide',key==='map');
    if(key!=='map'&&this.mapCard){this.mapHost.replaceChildren();this.mapCard=null;this.mapConfigKey=null;}
    for(const [k,sections] of Object.entries(this.groups))for(const s of sections)s.hidden=k!==key;
    for(const [k,b] of Object.entries(this.tabButtons)){b.setAttribute('aria-selected',String(k===key));b.style.borderColor=k===key?'var(--primary-color)':'';b.style.fontWeight=k===key?'bold':'';}
    if(key==='history')await this.loadHistory();
    if(key==='map'){this.renderMap();await this.ensureMap();if(this.tab==='map')this.renderMap();}
  }
  async ensureMap(){
    if(customElements.get('map-card'))return true;
    if(this.mapLoad)return this.mapLoad;
    const section=this.mapSection;
    this.mapStatus.textContent='Wczytywanie Map Card…';
    const task=(async()=>{
      let resources=[];
      try{resources=await this._hass.callWS({type:'lovelace/resources'});}catch(e){}
      const urls=[];
      for(const item of Array.isArray(resources)?resources:[]){
        try{const u=new URL(item.url,location.origin);if(u.origin===location.origin&&/^\/(hacsfiles|local)\/.+\/map-card\.js$|^\/local\/map-card\.js$/.test(u.pathname))urls.push(u.href);}catch(e){}
      }
      urls.push('/hacsfiles/ha-map-card/map-card.js','/hacsfiles/map-card/map-card.js','/local/map-card.js');
      for(const url of [...new Set(urls)]){
        if(customElements.get('map-card'))return true;
        try{await import(url);}catch(e){}
        if(customElements.get('map-card'))return true;
      }
      if(this.mapSection===section)this.mapStatus.textContent='Nie udało się wczytać Map Card. Sprawdź instalację nathan-gs/ha-map-card w HACS i zasoby pulpitu, odśwież przeglądarkę, a następnie kliknij Wyśrodkuj mapę.';
      return false;
    })();
    this.mapLoad=task;
    try{return await task;}finally{if(this.mapLoad===task)this.mapLoad=null;}
  }
  mapSnapshot(data){
    const states=this._hass.states||{},validPoint=s=>s&&!['unknown','unavailable'].includes(s.state)&&Number.isFinite(s.attributes?.latitude)&&Math.abs(s.attributes.latitude)<=90&&Number.isFinite(s.attributes?.longitude)&&Math.abs(s.attributes.longitude)<=180;
    const defs=[['zone_reset','Bezpieczeństwo / reset','#FF5252',0.12],['zone_home','Dom','#2196F3',0.20],['zone','Otwieranie bramy','#00E676',0.25]];
    const zones=defs.map(([key,label,color,opacity])=>{const id=data.settings[key],s=states[id];return {id,label,color,opacity,valid:!!(id&&validPoint(s)&&Number.isFinite(s.attributes.radius)&&s.attributes.radius>0),radius:s?.attributes?.radius};});
    const palette=['#FFB300','#AB81FF','#F06292','#00BCD4','#FF7043','#D4E157'];
    const users=(data.phones||[]).map((p,i)=>{
      const s=p.source==='companion'?states[p.tracker]:null,point=!!(p.enabled&&validPoint(s)),stamp=Date.parse(s?.last_reported||s?.last_updated||''),age=Number.isFinite(stamp)?Math.max(0,(Date.now()-stamp)/1000):null;
      const initials=p.name.trim().split(/\s+/).slice(0,2).map(w=>Array.from(w.replace(/[^\p{L}\p{N}]/gu,''))[0]||'').join('').toUpperCase()||String(i+1);
      return {p,s,point,stamp,age,color:palette[i%palette.length],initials};
    });
    return {zones,users};
  }
  renderMap(force=false){
    if(this.tab!=='map'||!this.mapData||!this._hass?.user?.is_admin)return;
    const data=this.mapData,{zones,users}=this.mapSnapshot(data);
    this.mapLegend.replaceChildren();
    for(const z of zones){const label=this.el('span'),dot=this.el('i',undefined,'map-dot');dot.style.background=z.color;label.append(dot,this.el('span',z.label+(z.valid?' ('+Math.round(z.radius)+' m)':' — brak strefy')));this.mapLegend.append(label);}
    this.mapUsers.replaceChildren();
    const markerIds=new Set(),entities=[];
    for(const z of zones.filter(z=>z.valid)){if(markerIds.has(z.id))continue;markerIds.add(z.id);entities.push({entity:z.id,color:z.color,display:'icon',size:30,position_update_threshold:0,circle:{source:'radius',color:z.color,fill_opacity:z.opacity}});}
    for(const u of users){
      const {p,s,point,stamp,age,color,initials}=u,row=this.el('div',undefined,'map-user'),title=this.el('strong',p.name+(p.car?' · '+p.car:''));
      title.style.color=color;row.append(title);
      let desc=!p.enabled?'Użytkownik zablokowany — pozycja ukryta':p.source!=='companion'?'Smart Gate Android — aplikacja nie przekazuje jeszcze współrzędnych':!point?'Brak dostępnej pozycji GPS':age===null?'Pozycja z HA — czas aktualizacji nieznany':age>data.settings.max_age?'Ostatnie znane położenie — dane nieaktualne':'Ostatnia pozycja z HA';
      row.append(this.el('p',desc,'muted'));
      if(point){if(Number.isFinite(stamp))row.append(this.el('p','Aktualizacja encji: '+new Date(stamp).toLocaleString('pl-PL'),'muted'));const accuracy=s.attributes.gps_accuracy;const speed=s.attributes.speed;const bt=p.report?.bluetooth_connected;row.append(this.el('p','GPS: '+(Number.isFinite(accuracy)&&accuracy>=0?Math.round(accuracy)+' m':'—')+' • Prędkość: '+(Number.isFinite(speed)&&speed>=0?(speed*3.6).toFixed(1)+' km/h':'—')+' • BT: '+(bt===true?'połączony':bt===false?'rozłączony':'brak danych'),'muted'));
        if(!markerIds.has(p.tracker)){markerIds.add(p.tracker);entities.push({entity:p.tracker,color,label:initials,display:'marker',size:38,position_update_threshold:0,tap_action:{action:'none'}});}
      }
      this.mapUsers.append(row);
    }
    if(!users.length)this.mapUsers.append(this.el('p','Nie dodano użytkowników.','muted'));
    if(!customElements.get('map-card'))return;
    if(!entities.length){this.mapHost.replaceChildren();this.mapCard=null;this.mapConfigKey=null;this.mapStatus.textContent='Brak stref i dostępnych lokalizacji. Zapisz ustawienia w zakładce Konfiguracja.';return;}
    const focus=zones.find(z=>z.valid&&z.id===data.settings.zone);
    const config={type:'custom:map-card',theme_mode:'auto',card_size:Math.max(8,Math.min(18,Math.floor((window.innerHeight-200)/50))),zoom:17,cluster_markers:false,entities};
    if(this.mapFocus.value==='gate'&&focus)config.focus_entity=focus.id;
    const key=JSON.stringify(config);
    try{
      if(!this.mapCard||key!==this.mapConfigKey||force){
        this.mapHost.replaceChildren();this.mapCard=null;this.mapConfigKey=null;
        const card=document.createElement('map-card');card.setConfig(config);card.hass=this._hass;this.mapHost.append(card);this.mapCard=card;this.mapConfigKey=key;
      }else this.mapCard.hass=this._hass;
      this.mapStatus.textContent='Strefy: '+zones.filter(z=>z.valid).length+' / 3 • Użytkownicy z pozycją: '+users.filter(u=>u.point).length+' / '+users.length+' • Odświeżanie listy co 5 s';
    }catch(e){this.mapStatus.textContent='Błąd mapy: '+(e?.message||String(e));this.mapCard=null;this.mapConfigKey=null;this.mapHost.replaceChildren();}
  }
  async loadHistory(){
    this.historyData=await this.call('history');
    const sel=this.historyFilters.person,old=sel.value;
    const names=new Map(this.historyData.map(e=>[e.phone_id||'system',(e.name+(e.car?' · '+e.car:''))]));
    sel.replaceChildren(new Option('Wszyscy',''));
    for(const [id,name] of names)sel.add(new Option(name,id));
    if(names.has(old))sel.value=old;
    this.renderHistory();
  }
  filteredHistory(){
    const f=this.historyFilters,q=f.query.value.toLocaleLowerCase('pl');
    const from=f.from.value?new Date(f.from.value+'T00:00:00').getTime()/1000:-Infinity;
    const to=f.to.value?new Date(f.to.value+'T23:59:59.999').getTime()/1000:Infinity;
    return this.historyData.filter(e=>(!f.person.value||(e.phone_id||'system')===f.person.value)&&(!f.kind.value||e.kind===f.kind.value)&&e.time>=from&&e.time<=to&&(!q||[e.name,e.car,e.message,e.actor].join(' ').toLocaleLowerCase('pl').includes(q))).reverse();
  }
  renderHistory(){
    const rows=this.filteredHistory();this.historyRows.replaceChildren(this.el('p','Zdarzenia: '+rows.length,'muted'));
    for(const e of rows.slice(0,500)){
      const row=this.el('div',undefined,'phone');
      row.append(this.el('strong',e.name+(e.car?' · '+e.car:'')),this.el('p',e.message),this.el('p',new Date(e.time*1000).toLocaleString('pl-PL')+' • '+e.kind+(e.actor?' • Administrator: '+e.actor:''),'muted'));this.historyRows.append(row);
    }
    if(rows.length>500)this.historyRows.append(this.el('p','Pokazano najnowsze 500. Zawęź filtr lub wyeksportuj wszystkie wyniki.','muted'));
  }
  exportHistory(){
    const esc=v=>{let s=String(v??'');if(/^[=+@-]/.test(s.trim()))s="'"+s;return '"'+s.replaceAll('"','""')+'"';};
    const rows=[['Czas','Użytkownik','Samochód','Zdarzenie','Typ','Administrator'],...this.filteredHistory().map(e=>[new Date(e.time*1000).toISOString(),e.name,e.car,e.message,e.kind,e.actor])];
    const a=this.el('a');a.href=URL.createObjectURL(new Blob(['\uFEFF'+rows.map(r=>r.map(esc).join(';')).join('\r\n')],{type:'text/csv;charset=utf-8'}));a.download='smart-gate-historia.csv';a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000);
  }
  updatePairHint(){
    if(!this.savedBase)this.setStatus(this.pairStatus,'Najpierw zapisz zewnętrzny adres HTTPS w sekcji Konfiguracja.',true);
    else if(this.base.value.trim().replace(/\/$/,'')!==this.savedBase)this.setStatus(this.pairStatus,'Adres został zmieniony. Zapisz ustawienia przed generowaniem kodu.',true);
    else this.setStatus(this.pairStatus,'Adres serwera zapisany. Wpisz nazwę telefonu i wygeneruj kod.');
  }
  async generateInvitation(){
    const name=this.name.value.trim();
    if(!name||name.length>80){this.setStatus(this.pairStatus,'Wpisz nazwę telefonu (1–80 znaków).',true);this.name.focus();return;}
    if(!this.savedBase||this.base.value.trim().replace(/\/$/,'')!==this.savedBase){this.updatePairHint();return;}
    this.pairButton.disabled=true;this.setStatus(this.pairStatus,'Generowanie kodu…');
    try{
      const x=await this.call('pair',{name,duration:Number(this.duration.value)});
      this.showInvitation(x);
      this.setStatus(this.pairStatus,x.qr?'Kod parowania wygenerowany.':'Kod ręczny wygenerowany. QR niedostępny — możesz użyć kodu liczbowego.');
    }catch(e){this.setStatus(this.pairStatus,'Nie udało się wygenerować kodu: '+(e?.message||String(e)),true);}
    finally{this.pairButton.disabled=false;}
    try{await this.refresh();}catch(e){this.error.textContent='Nie udało się odświeżyć listy: '+(e?.message||String(e));}
  }
  options(select,items,placeholder,previous=''){
    select.replaceChildren(new Option(placeholder,''));
    for(const item of items)select.add(new Option(item.label,item.value));
    select.value=items.some(i=>i.value===previous)?previous:'';
    select.disabled=items.length===0;
  }
  async loadCompanions(){
    const previous=this.companionDevice.value;
    this.companionCatalog=await this.call('companion_devices');
    this.options(this.companionDevice,this.companionCatalog.map(d=>({label:d.name,value:d.id})),'Wybierz telefon',previous);
    this.selectCompanion(true);
  }
  selectCompanion(preserve){
    const d=(this.companionCatalog||[]).find(x=>x.id===this.companionDevice.value);
    const oldTracker=preserve?this.tracker.value:'',oldBt=preserve?this.bluetooth.value:'',oldMac=preserve?this.mac.value:'';
    if(!preserve||!this.compName.value)this.compName.value=d?.name||'';
    const map=x=>({label:x.name+' — '+x.id+(x.available?'':' (niedostępny)'),value:x.id});
    this.options(this.tracker,(d?.trackers||[]).map(map),'Wybierz lokalizator',oldTracker);
    this.options(this.bluetooth,(d?.bluetooth||[]).map(map),'Wybierz sensor Bluetooth',oldBt);
    if(d?.trackers.length===1)this.tracker.value=d.trackers[0].id;
    if(d?.bluetooth.length===1)this.bluetooth.value=d.bluetooth[0].id;
    this.selectPaired(oldMac);
  }
  selectPaired(previous){
    const d=(this.companionCatalog||[]).find(x=>x.id===this.companionDevice.value);
    const bt=d?.bluetooth.find(x=>x.id===this.bluetooth.value);
    const paired=bt?.paired||[];
    this.options(this.mac,paired.map(x=>({label:x.name+' — '+x.mac+(x.connected?' (połączono)':''),value:x.mac})),'Wybierz samochód',previous);
    this.compHint.textContent=!d?'Najpierw wybierz telefon Companion.':!d.trackers.length?'Brak encji lokalizacji telefonu. Włącz śledzenie lokalizacji w Companion.':!d.bluetooth.length?'Brak sensora Bluetooth Connection. Włącz go w Companion → Zarządzaj sensorami.':!bt?'Wybierz sensor Bluetooth.':!paired.length?'Brak dostępnej listy sparowanych urządzeń. Sprawdź uprawnienia Bluetooth, zaktualizuj sensory w telefonie i odśwież listę.':'Możesz wybrać także samochód, który nie jest obecnie połączony.';
    this.updateCompanionButton();
  }
  updateCompanionButton(){this.compAdd.disabled=!(this.companionDevice.value&&this.tracker.value&&this.bluetooth.value&&this.mac.value);}
  async copy(value){
    if(navigator.clipboard?.writeText){try{await navigator.clipboard.writeText(value);return;}catch(e){}}
    const field=document.createElement('textarea');field.value=value;field.readOnly=true;this.qr.append(field);field.select();this.setStatus(this.pairStatus,'Schowek niedostępny. Skopiuj zaznaczony tekst ręcznie.',true);
  }
  clearInvitation(){clearTimeout(this.qrTimer);this.activeInvite=null;this.inviteExport=null;this.qr.replaceChildren();}
  showInvitation(x){
    this.clearInvitation();this.activeInvite=x.invite_id;
    const code=this.el('p',x.code);code.style.cssText='font-size:clamp(22px,5vw,34px);font-weight:700;letter-spacing:1px;overflow-wrap:anywhere;user-select:all';
    const url=this.el('p',x.url);url.style.overflowWrap='anywhere';url.style.userSelect='all';
    const expires=new Date(x.expires_at*1000).toLocaleString('pl-PL');
    const invitation='Smart Gate — zaproszenie do aplikacji\nAdres serwera: '+x.url+'\nKod parowania: '+x.code+'\nWażny do: '+expires;
    this.qr.append(this.el('h2','Kod parowania — '+(x.name||'')),code,this.el('label','Adres serwera'),url,this.el('p','Ważny do: '+expires,'muted'),this.button('Kopiuj kod',()=>this.copy(x.code)),this.button('Kopiuj adres i kod',()=>this.copy(invitation)),this.button('Ukryj kod',async()=>{this.clearInvitation();this.updatePairHint();}));
    if(x.qr){const im=this.el('img');im.src='data:image/svg+xml;base64,'+x.qr;im.alt='Kod QR parowania';im.onerror=()=>{im.remove();this.setStatus(this.pairStatus,'Obraz QR nie został wyświetlony. Kod ręczny pozostaje ważny.');};this.qr.append(this.el('p','Możesz też zeskanować kod QR w aplikacji:'),im);}
    const shareBox=this.el('div');this.qr.append(shareBox);
    const state={id:x.invite_id,x,apk:SG_FALLBACK_APK,file:null,ready:false};
    this.inviteExport=state;
    const status=this.el('p','Przygotowywanie zaproszenia i sprawdzanie wersji aplikacji…','muted');
    const link=this.el('a','Pobierz aplikację Android');link.href=state.apk;link.target='_blank';link.rel='noopener noreferrer';link.referrerPolicy='no-referrer';
    const share=this.button('Udostępnij zaproszenie',()=>this.shareInvitation(state));
    const download=this.button('Pobierz zaproszenie jako PNG',()=>this.downloadInvitation(state));
    const copyText=this.button('Kopiuj zaproszenie jako tekst',()=>{this.requireInvitation(state);return this.copy(sgInvitationText(x,state.apk));});
    const copyImage=this.button('Kopiuj zaproszenie jako obraz',()=>this.copyInvitationImage(state));
    share.disabled=download.disabled=copyImage.disabled=true;
    shareBox.append(this.el('h2','Udostępnianie zaproszenia'),link,status,share,download,copyText,copyImage);
    if(/Android/i.test(navigator.userAgent||'')){
      const browser=sgBrowserLink(x.url);
      const fallback=this.el('div');
      const chrome=this.el('a','Otwórz Smart Gate w Chrome');
      chrome.href=browser.intent;chrome.style.cssText='display:inline-block;padding:10px;border:1px solid var(--divider-color);border-radius:8px;margin:8px 6px 0 0';
      const hint=this.el('p','Jeżeli udostępnianie w aplikacji HA nie działa, otwórz panel w Chrome. W razie potrzeby zaloguj się i wybierz Telefony → Pokaż kod / QR. Nie generuj nowego kodu.','muted');
      const plain=this.el('a',browser.page);plain.href=browser.page;plain.target='_blank';plain.rel='noopener noreferrer';plain.style.overflowWrap='anywhere';
      fallback.append(chrome,this.button('Kopiuj adres panelu do Chrome',()=>this.copy(browser.page)),hint,plain);
      shareBox.append(fallback);
      state.browserFallback=fallback;
    }
    this.prepareInvitation(state,status,link,share,download,copyImage);
    this.qr.append(this.el('p','Wyślij zaproszenie prywatnie do konkretnej osoby. Każdy, kto otrzyma kod, może użyć go jako pierwszy i uzyskać dostęp do automatyki bramy. Nie publikuj indywidualnych kodów w grupie.','muted'));
    this.qr.append(this.el('p','Możesz ponownie wyświetlić ważny kod z listy oczekujących zaproszeń.','muted'));
    this.qrTimer=setTimeout(()=>this.clearInvitation(),Math.max(0,x.expires_at*1000-Date.now()));
  }
  requireInvitation(state){
    if(this.inviteExport!==state||this.activeInvite!==state.id||Date.now()>=state.x.expires_at*1000)throw Error('Zaproszenie wygasło lub nie jest już wyświetlane.');
  }
  async prepareInvitation(state,status,link,share,download,copyImage){
    const result=await sgLookupApk();
    if(this.inviteExport!==state)return;
    state.apk=result.url;link.href=result.url;
    try{state.file=await sgInvitationPng(state.x,state.apk);}catch(e){state.file=null;}
    if(this.inviteExport!==state)return;
    state.ready=true;share.disabled=false;download.disabled=!state.file;copyImage.disabled=!state.file||!navigator.clipboard?.write||typeof ClipboardItem==='undefined';
    status.textContent=(result.verified?'Sprawdzono link do najnowszego APK.':'Nie udało się sprawdzić aktualizacji — użyto znanego linku do wersji 1.0.0. Najnowsze wydania są na GitHubie.')+(state.file?' Zaproszenie gotowe.':' Obraz PNG niedostępny. Użyj zaproszenia tekstowego i widocznego QR.');
    if(!navigator.share)status.textContent+=state.browserFallback?' Systemowe udostępnianie niedostępne — użyj skrótu do Chrome poniżej.':' Systemowe udostępnianie niedostępne — skopiuj tekst i pobierz obraz.';
  }
  downloadInvitation(state){
    this.requireInvitation(state);
    if(!state.file)throw Error('Obraz zaproszenia jest niedostępny.');
    const a=this.el('a');const url=URL.createObjectURL(state.file);a.href=url;a.download=state.file.name;a.click();setTimeout(()=>URL.revokeObjectURL(url),30000);
    this.setStatus(this.pairStatus,'Przygotowano plik PNG do pobrania.');
  }
  async copyInvitationImage(state){
    this.requireInvitation(state);
    if(!state.file||!navigator.clipboard?.write||typeof ClipboardItem==='undefined')throw Error('Schowek obrazów niedostępny. Pobierz PNG.');
    try{await navigator.clipboard.write([new ClipboardItem({'image/png':state.file})]);this.setStatus(this.pairStatus,'Obraz skopiowany. Wklej go do wybranej rozmowy.');}
    catch(e){this.setStatus(this.pairStatus,'Nie udało się skopiować obrazu. Użyj przycisku Pobierz PNG.',true);}
  }
  async shareInvitation(state){
    this.requireInvitation(state);
    const text=sgInvitationText(state.x,state.apk),payload={title:'Smart Gate AK 52 – zaproszenie',text};
    if(!navigator.share){
      if(state.browserFallback){
        this.setStatus(this.pairStatus,'Aplikacja HA nie obsługuje udostępniania. Naciśnij „Otwórz Smart Gate w Chrome” poniżej.',true);
        state.browserFallback.scrollIntoView({block:'nearest'});
      }else this.setStatus(this.pairStatus,'Systemowe udostępnianie niedostępne. Użyj przycisków kopiowania tekstu i pobierania PNG.',true);
      return;
    }
    // Image is prepared before the click to preserve transient activation.
    let withFile=false;
    if(state.file&&navigator.canShare){try{withFile=navigator.canShare({...payload,files:[state.file]});}catch(e){}}
    try{
      await navigator.share(withFile?{...payload,files:[state.file]}:payload);
      this.setStatus(this.pairStatus,withFile?'Zaproszenie przekazane do systemowego udostępniania. Sprawdź, czy odbiorca otrzyma tekst i obraz.':'Udostępniono tekst. Kod QR możesz dołączyć osobno jako PNG.');
    }catch(e){
      if(e?.name==='AbortError')return;
      this.setStatus(this.pairStatus,state.browserFallback?'Udostępnianie niedostępne. Użyj skrótu do Chrome lub skopiuj zaproszenie.':'Udostępnianie niedostępne. Skopiuj tekst i pobierz lub skopiuj PNG.',true);
      state.browserFallback?.scrollIntoView({block:'nearest'});
    }
  }
  async openPending(p,action){
    try{
      const x=await this.call(action,{name:p.id});
      this.showInvitation(x);
      this.setStatus(this.pairStatus,action==='show_pair'?'Kod ponownie wyświetlony.':'Stary kod unieważniony, nowy kod wygenerowany.');
      this.qr.scrollIntoView({block:'nearest'});
      await this.refresh();
    }catch(e){this.setStatus(this.pairStatus,e?.message||String(e),true);this.pairStatus.scrollIntoView({block:'nearest'});}
  }
  renderPending(items,activeAtStart){
    this.pendingList.replaceChildren();
    if(this.activeInvite&&this.activeInvite===activeAtStart&&!items.some(p=>p.id===this.activeInvite))this.clearInvitation();
    if(!items.length)this.pendingList.append(this.el('p','Brak oczekujących zaproszeń.','muted'));
    for(const p of items){
      const row=this.el('div',undefined,'phone');
      row.append(this.el('strong',p.name),this.el('p','Ważne do: '+new Date(p.expires*1000).toLocaleString('pl-PL'),'muted'));
      row.append(this.button(p.recoverable?'Pokaż kod / QR':'Wymień starszy kod',async()=>{
        if(!p.recoverable&&!confirm('Wymienić kod? Stary przestanie działać, termin ważności pozostanie bez zmian.'))return;
        await this.openPending(p,p.recoverable?'show_pair':'replace_pair');
      }));
      if(p.recoverable)row.append(this.button('Wymień kod',async()=>{if(confirm('Unieważnić stary kod i wygenerować nowy z tym samym terminem ważności?'))await this.openPending(p,'replace_pair');}));
      row.append(this.button('Unieważnij kod',async()=>{if(!confirm('Unieważnić to zaproszenie?'))return;try{await this.call('revoke_pair',{name:p.id});if(this.activeInvite===p.id)this.clearInvitation();this.setStatus(this.pairStatus,'Zaproszenie unieważnione.');await this.refresh();}catch(e){this.setStatus(this.pairStatus,e?.message||String(e),true);}}));
      this.pendingList.append(row);
    }
  }
  async refresh(){if(this._busy)return;this._busy=true;try{const activeAtStart=this.activeInvite;const x=await this.call('list');this.mapData=x;if(this.tab==='map')this.renderMap();this.modeNotice.textContent=(x.settings.automation_enabled?'AUTOMATYKA WŁĄCZONA':'AUTOMATYKA WYŁĄCZONA');this.gateInfo.textContent='Stan: '+({closed:'zamknięta',opening:'prawdopodobnie otwiera się',open:'otwarta',closing:'prawdopodobnie zamyka się',unknown:'nieznany',unavailable:'niedostępna'}[x.gate_status]||'nieznany')+' • Blokada globalna: '+(x.guard?.phase||'nieaktywna');this.renderPending(x.pending||[],activeAtStart);this.list.replaceChildren();if(!x.phones.length)this.list.append(this.el('p','Brak telefonów.','muted'));const status=v=>v===true?'tak':v===false?'nie':'brak danych';for(const p of x.phones){const row=this.el('div',undefined,'phone');row.append(this.el('strong',p.name+(p.car?' · '+p.car:'')),this.el('p',!p.enabled?'Zablokowany':p.online?'Dane aktualne':'Brak aktualnych danych','muted'));row.append(this.el('p',(p.source==='companion'?'HA Companion':'Smart Gate Android')+' • '+(p.locked?'Blokada ponownego otwarcia aktywna':'Gotowy do oceny warunków')));
      if(p.diagnostics){row.append(this.el('p',p.diagnostics.reason));const names={gps_fresh:'Świeży GPS',gps_accurate:'Dokładny GPS',bluetooth:'Bluetooth',moving:'Prędkość',near_gate:'Strefa bramy',gate_closed:'Brama zamknięta',unlocked:'Brak blokady',zones_valid:'Strefy skonfigurowane'};row.append(this.el('p',Object.entries(p.diagnostics.checks||{}).map(([k,v])=>(v?'✓ ':'✗ ')+(names[k]||k)).join(' • '),'muted'));}
      if(p.last_open_command)row.append(this.el('p','Ostatni impuls otwierający: '+new Date(p.last_open_command*1000).toLocaleString('pl-PL')));
      if(p.report)row.append(this.el('p','Bluetooth: '+status(p.report.bluetooth_connected)+' • Brama: '+status(p.report.near_gate)+' • Bezpieczeństwo: '+status(p.report.near_reset)+' • Dom: '+status(p.report.near_home)+' • Ruch: '+status(p.report.moving)));row.append(this.button('Edytuj nazwę i samochód',async()=>{const display_name=prompt('Nazwa użytkownika',p.name);if(display_name===null)return;const car=prompt('Nazwa samochodu (opcjonalnie)',p.car||'');if(car===null)return;await this.call('phone_details',{name:p.id,display_name,car});await this.refresh();}),this.button('Resetuj blokadę indywidualną',async()=>{if(confirm('Zresetować blokadę indywidualną tego telefonu?')){await this.call('reset_lock',{name:p.id});await this.refresh();}}),this.button(p.enabled?'Zablokuj':'Odblokuj',async()=>{await this.call('enable',{name:p.id,enabled:!p.enabled});await this.refresh();}),this.button('Usuń',async()=>{if(confirm('Usunąć telefon i unieważnić jego klucz?')){await this.call('remove',{name:p.id});await this.refresh();}}));this.list.append(row);}return x;}finally{this._busy=false;}}
}
if(!customElements.get('smart-gate-panel'))customElements.define('smart-gate-panel',SmartGatePanel);
