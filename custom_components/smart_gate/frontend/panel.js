class SmartGatePanel extends HTMLElement {
  constructor(){super();this.attachShadow({mode:'open'});this.ready=false;this._busy=false;}
  set hass(h){this._hass=h;if(this.isConnected&&!this.ready&&h?.user?.is_admin)this.init();}
  connectedCallback(){if(this._hass?.user?.is_admin&&!this.ready)this.init();}
  disconnectedCallback(){clearInterval(this.timer);clearTimeout(this.qrTimer);this.ready=false;this.activeInvite=null;}
  call(action,extra={}){return this._hass.callWS({type:'smart_gate/manage',action,...extra});}
  el(tag,txt,cls){const n=document.createElement(tag);if(txt!==undefined)n.textContent=txt;if(cls)n.className=cls;return n;}
  button(text,fn){const b=this.el('button',text);b.onclick=()=>this.run(fn);return b;}
  async run(fn){try{this.error.textContent='';await fn();}catch(e){this.error.textContent=e?.message||String(e);}}
  setStatus(node,message,error=false){node.textContent=message;node.className=error?'error':'success';node.setAttribute('role',error?'alert':'status');}
  async init(){this.ready=true;const r=this.shadowRoot;r.replaceChildren();
    const style=this.el('style');style.textContent=':host{display:block;color:var(--primary-text-color);background:var(--primary-background-color);height:100%;overflow:auto;font-family:inherit}main{max-width:900px;margin:auto;padding:20px}section{background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:14px;padding:18px;margin:16px 0}h1{font-size:27px}h2{font-size:18px}label{display:block;margin:12px 0 4px}input,select,button{font:inherit;color:inherit;background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:8px;padding:10px;box-sizing:border-box}input,select{width:100%}button{cursor:pointer;margin:6px 6px 0 0}button:hover{border-color:var(--primary-color)}button:disabled{opacity:.55;cursor:default}.success{color:var(--success-color,#2e9b55)}.muted{color:var(--secondary-text-color)}.phone{border-top:1px solid var(--divider-color);padding:12px 0}.error{color:var(--error-color,#d33)}img{width:min(240px,100%);background:white}.notice{border-left:4px solid var(--primary-color);padding-left:12px}';r.append(style);
    const main=this.el('main');r.append(main);main.append(this.el('h1','Smart Gate 0.5.0'),this.modeNotice=this.el('p','Wczytywanie ustawień…','notice'));
    this.error=this.el('p','','error');main.append(this.error);
    const nav=this.el('div');nav.setAttribute('role','tablist');main.append(nav);
    this.tab='config';this.tabButtons={};this.groups={config:[],phones:[],history:[]};
    for(const [key,label] of [['config','Konfiguracja'],['phones','Telefony'],['history','Historia']]){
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
    this.test_mode=field('Tryb działania',this.el('select'));
    this.test_mode.add(new Option('Testowy (bez impulsów)','true'));this.test_mode.add(new Option('Rzeczywisty (Companion)','false'));
    this.gateInfo=this.el('p','','muted');settings.append(this.gateInfo,this.button('Wyłącz automatykę natychmiast',async()=>{await this.call('pause');this.automation_enabled.value='false';await this.refresh();}));
    settings.append(this.button('Ręcznie zwolnij blokadę globalną',async()=>{
      if(!confirm('Czy automatyka jest wyłączona i fizycznie sprawdziłeś, że brama jest całkowicie zamknięta i nieruchoma?'))return;
      await this.call('reset_global',{confirmed:true});await this.refresh();
    }));
    this.zone=field('Strefa otwierania bramy',this.el('select'));
    this.zone_reset=field('Strefa bezpieczeństwa / resetu',this.el('select'));
    this.zone_home=field('Strefa domu',this.el('select'));
    settings.append(this.el('p','Strefy definiuje Home Assistant. Kierunek jest szacowany z historii czujników. Przed trybem rzeczywistym wyłącz starą automatyzację i sprawdź czujniki oraz reakcję napędu.','muted'));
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
        const test_mode=this.test_mode.value==='true',automation_enabled=this.automation_enabled.value==='true';
        const confirmed=test_mode||!automation_enabled||confirm('Potwierdź: stara automatyzacja jest wyłączona, przycisk i czujniki zostały sprawdzone, a strefy są prawidłowe. Tryb rzeczywisty może uruchomić napęd.');
        if(!confirmed){this.setStatus(this.settingsStatus,'Anulowano zmianę.');return;}
        const result=await this.call('settings',{base:this.base.value.trim(),gate:this.gate.value,zone:this.zone.value,zone_reset:this.zone_reset.value,zone_home:this.zone_home.value,interval:Number(this.interval.value),sensor_1:this.sensor_1.value,sensor_2:this.sensor_2.value,position_closed:this.position_closed.value,position_middle:this.position_middle.value,position_open:this.position_open.value,automation_enabled,test_mode,confirmed,min_speed:Number(this.min_speed.value),max_accuracy:Number(this.max_accuracy.value),max_age:Number(this.max_age.value),bt_reset_seconds:Number(this.bt_reset_seconds.value),history_days:Number(this.history_days.value)});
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
    this.showTab('config');
    await this.run(async()=>{const x=await this.refresh();if(!x)return;const states=this._hass.states;this.gate.add(new Option('Nie wybrano',''));for(const s of [this.sensor_1,this.sensor_2])s.add(new Option('Wybierz czujnik',''));for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option('Wybierz strefę',''));for(const k of Object.keys(states).sort()){const label=(states[k].attributes.friendly_name||k)+' — '+k;if(k.startsWith('button.'))this.gate.add(new Option(label,k));if(k.startsWith('zone.'))for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option(label,k));if(k.startsWith('binary_sensor.'))for(const s of [this.sensor_1,this.sensor_2])s.add(new Option(label,k));}this.savedBase=x.settings.base;this.base.value=x.settings.base||(location.protocol==='https:'?location.origin:'');this.updatePairHint();this.gate.value=x.settings.gate;for(const k of ['sensor_1','sensor_2','position_closed','position_middle','position_open','automation_enabled','test_mode','bt_reset_seconds','history_days','min_speed','max_accuracy','max_age'])this[k].value=String(x.settings[k]);this.zone.value=x.settings.zone;this.zone_reset.value=x.settings.zone_reset||'';this.zone_home.value=x.settings.zone_home;this.interval.value=String(x.settings.interval);});await this.run(()=>this.loadCompanions());this.timer=setInterval(()=>{if(this.isConnected)this.refresh().catch(e=>{this.error.textContent='Nie udało się odświeżyć listy: '+(e?.message||String(e));});},5000);
  }
  async showTab(key){
    this.tab=key;
    for(const [k,sections] of Object.entries(this.groups))for(const s of sections)s.hidden=k!==key;
    for(const [k,b] of Object.entries(this.tabButtons)){b.setAttribute('aria-selected',String(k===key));b.style.borderColor=k===key?'var(--primary-color)':'';b.style.fontWeight=k===key?'bold':'';}
    if(key==='history')await this.loadHistory();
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
  clearInvitation(){clearTimeout(this.qrTimer);this.activeInvite=null;this.qr.replaceChildren();}
  showInvitation(x){
    this.clearInvitation();this.activeInvite=x.invite_id;
    const code=this.el('p',x.code);code.style.cssText='font-size:clamp(22px,5vw,34px);font-weight:700;letter-spacing:1px;overflow-wrap:anywhere;user-select:all';
    const url=this.el('p',x.url);url.style.overflowWrap='anywhere';url.style.userSelect='all';
    const expires=new Date(x.expires_at*1000).toLocaleString('pl-PL');
    const invitation='Smart Gate — zaproszenie do aplikacji\nAdres serwera: '+x.url+'\nKod parowania: '+x.code+'\nWażny do: '+expires;
    this.qr.append(this.el('h2','Kod parowania — '+(x.name||'')),code,this.el('label','Adres serwera'),url,this.el('p','Ważny do: '+expires,'muted'),this.button('Kopiuj kod',()=>this.copy(x.code)),this.button('Kopiuj adres i kod',()=>this.copy(invitation)),this.button('Ukryj kod',async()=>{this.clearInvitation();this.updatePairHint();}));
    if(x.qr){const im=this.el('img');im.src='data:image/svg+xml;base64,'+x.qr;im.alt='Kod QR parowania';im.onerror=()=>{im.remove();this.setStatus(this.pairStatus,'Obraz QR nie został wyświetlony. Kod ręczny pozostaje ważny.');};this.qr.append(this.el('p','Możesz też zeskanować kod QR w aplikacji:'),im);}
    this.qr.append(this.el('p','Nie udostępniaj zaproszenia osobom postronnym. Możesz ponownie wyświetlić ważny kod z listy oczekujących zaproszeń.','muted'));
    this.qrTimer=setTimeout(()=>this.clearInvitation(),Math.max(0,x.expires_at*1000-Date.now()));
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
  async refresh(){if(this._busy)return;this._busy=true;try{const activeAtStart=this.activeInvite;const x=await this.call('list');this.modeNotice.textContent=(x.settings.automation_enabled?'AUTOMATYKA WŁĄCZONA':'AUTOMATYKA WYŁĄCZONA')+' • '+(x.settings.test_mode?'TRYB TESTOWY':'TRYB RZECZYWISTY (Companion)');this.gateInfo.textContent='Stan: '+({closed:'zamknięta',opening:'prawdopodobnie otwiera się',open:'otwarta',closing:'prawdopodobnie zamyka się',unknown:'nieznany',unavailable:'niedostępna'}[x.gate_status]||'nieznany')+' • Blokada globalna: '+(x.guard?.phase||'nieaktywna');this.renderPending(x.pending||[],activeAtStart);this.list.replaceChildren();if(!x.phones.length)this.list.append(this.el('p','Brak telefonów.','muted'));const status=v=>v===true?'tak':v===false?'nie':'brak danych';for(const p of x.phones){const row=this.el('div',undefined,'phone');row.append(this.el('strong',p.name+(p.car?' · '+p.car:'')),this.el('p',!p.enabled?'Zablokowany':p.online?'Dane aktualne':'Brak aktualnych danych','muted'));row.append(this.el('p',(p.source==='companion'?'HA Companion':'Smart Gate Android')+' • '+(p.locked?'Blokada ponownego otwarcia aktywna':'Gotowy do oceny warunków')));
      if(p.diagnostics){row.append(this.el('p',p.diagnostics.reason));const names={gps_fresh:'Świeży GPS',gps_accurate:'Dokładny GPS',bluetooth:'Bluetooth',moving:'Prędkość',near_gate:'Strefa bramy',gate_closed:'Brama zamknięta',unlocked:'Brak blokady',zones_valid:'Strefy skonfigurowane'};row.append(this.el('p',Object.entries(p.diagnostics.checks||{}).map(([k,v])=>(v?'✓ ':'✗ ')+(names[k]||k)).join(' • '),'muted'));}
      if(p.last_simulated_open)row.append(this.el('p','Ostatnia symulacja otwarcia: '+new Date(p.last_simulated_open*1000).toLocaleString('pl-PL')));
      if(p.report)row.append(this.el('p','Bluetooth: '+status(p.report.bluetooth_connected)+' • Brama: '+status(p.report.near_gate)+' • Bezpieczeństwo: '+status(p.report.near_reset)+' • Dom: '+status(p.report.near_home)+' • Ruch: '+status(p.report.moving)));row.append(this.button('Edytuj nazwę i samochód',async()=>{const display_name=prompt('Nazwa użytkownika',p.name);if(display_name===null)return;const car=prompt('Nazwa samochodu (opcjonalnie)',p.car||'');if(car===null)return;await this.call('phone_details',{name:p.id,display_name,car});await this.refresh();}),this.button('Resetuj blokadę indywidualną',async()=>{if(confirm('Zresetować blokadę indywidualną tego telefonu?')){await this.call('reset_lock',{name:p.id});await this.refresh();}}),this.button(p.enabled?'Zablokuj':'Odblokuj',async()=>{await this.call('enable',{name:p.id,enabled:!p.enabled});await this.refresh();}),this.button('Usuń',async()=>{if(confirm('Usunąć telefon i unieważnić jego klucz?')){await this.call('remove',{name:p.id});await this.refresh();}}));this.list.append(row);}return x;}finally{this._busy=false;}}
}
if(!customElements.get('smart-gate-panel'))customElements.define('smart-gate-panel',SmartGatePanel);
