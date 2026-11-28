class SmartGatePanel extends HTMLElement {
  constructor(){super();this.attachShadow({mode:'open'});this.ready=false;this._busy=false;}
  set hass(h){this._hass=h;if(this.isConnected&&!this.ready&&h?.user?.is_admin)this.init();}
  connectedCallback(){if(this._hass?.user?.is_admin&&!this.ready)this.init();}
  disconnectedCallback(){clearInterval(this.timer);clearTimeout(this.qrTimer);this.ready=false;this.activeInvite=null;}
  call(action,extra={}){return this._hass.callWS({type:'smart_gate/manage',action,...extra});}
  el(tag,txt,cls){const n=document.createElement(tag);if(txt!==undefined)n.textContent=txt;if(cls)n.className=cls;return n;}
  button(text,fn){const b=this.el('button',text);b.onclick=()=>this.run(fn);return b;}
  async run(fn){try{this.error.textContent='';await fn();}catch(e){this.error.textContent=e.message||String(e);}}
  async init(){this.ready=true;const r=this.shadowRoot;r.replaceChildren();
    const style=this.el('style');style.textContent=':host{display:block;color:var(--primary-text-color);background:var(--primary-background-color);height:100%;overflow:auto;font-family:inherit}main{max-width:900px;margin:auto;padding:20px}section{background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:14px;padding:18px;margin:16px 0}h1{font-size:27px}h2{font-size:18px}label{display:block;margin:12px 0 4px}input,select,button{font:inherit;color:inherit;background:var(--card-background-color);border:1px solid var(--divider-color);border-radius:8px;padding:10px;box-sizing:border-box}input,select{width:100%}button{cursor:pointer;margin:6px 6px 0 0}button:hover{border-color:var(--primary-color)}.muted{color:var(--secondary-text-color)}.phone{border-top:1px solid var(--divider-color);padding:12px 0}.error{color:var(--error-color,#d33)}img{width:min(240px,100%);background:white}.notice{border-left:4px solid var(--primary-color);padding-left:12px}';r.append(style);
    const main=this.el('main');r.append(main);main.append(this.el('h1','Smart Gate 0.3.0'),this.el('p','TRYB TESTOWY • Integracja nie steruje bramą. Nie przesyła współrzędnych telefonu.','notice'));
    this.error=this.el('p','','error');main.append(this.error);
    const settings=this.el('section');main.append(settings);settings.append(this.el('h2','Konfiguracja'));
    const field=(label,control)=>{settings.append(this.el('label',label),control);return control;};
    this.base=field('Zewnętrzny adres HTTPS Home Assistant',this.el('input'));this.base.placeholder='https://ha.example.pl';
    this.gate=field('Encja bramy (tylko zapis konfiguracji)',this.el('select'));
    this.zone=field('Strefa otwierania bramy',this.el('select'));
    this.zone_reset=field('Strefa bezpieczeństwa / resetu',this.el('select'));
    this.zone_home=field('Strefa domu',this.el('select'));
    settings.append(this.el('p','Na razie strefy służą wyłącznie konfiguracji i testowej telemetrii. Blokada ponownego otwarcia nie jest jeszcze aktywna.','muted'));
    this.interval=field('Interwał aktualizacji GPS aplikacji',this.el('select'));
    for(const i of [1,2,5])this.interval.add(new Option(i+' s',String(i)));
    settings.append(this.button('Zapisz ustawienia',async()=>{await this.call('settings',{base:this.base.value.trim(),gate:this.gate.value,zone:this.zone.value,zone_reset:this.zone_reset.value,zone_home:this.zone_home.value,interval:Number(this.interval.value)});await this.refresh();}));
    const pair=this.el('section');main.append(pair);pair.append(this.el('h2','Dodaj telefon'),this.el('p','Wyślij kod i adres serwera lub pokaż kod QR. Obie metody korzystają z tego samego jednorazowego zaproszenia.','muted'));
    this.name=this.el('input');this.name.placeholder='Nazwa telefonu';pair.append(this.el('label','Nazwa użytkownika / telefonu'),this.name);
    this.duration=this.el('select');for(const [sec,label] of [[300,'5 minut'],[3600,'1 godzina'],[86400,'24 godziny'],[604800,'7 dni']])this.duration.add(new Option(label,String(sec)));this.duration.value='3600';pair.append(this.el('label','Ważność kodu'),this.duration);
    this.qr=this.el('div');this.pendingList=this.el('div');
    pair.append(this.button('Generuj kod parowania',async()=>{const x=await this.call('pair',{name:this.name.value,duration:Number(this.duration.value)});this.showInvitation(x);await this.refresh();}),this.qr,this.el('h2','Oczekujące zaproszenia'),this.pendingList);
    const phones=this.el('section');main.append(phones);phones.append(this.el('h2','Zarejestrowane telefony'));this.list=this.el('div');phones.append(this.list,this.button('Odśwież',()=>this.refresh()));
    await this.run(async()=>{const x=await this.refresh();if(!x)return;const states=this._hass.states;this.gate.add(new Option('Nie wybrano',''));for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option('Wybierz strefę',''));for(const k of Object.keys(states).sort()){const label=(states[k].attributes.friendly_name||k)+' — '+k;if(/^(cover|switch|button|script)\./.test(k))this.gate.add(new Option(label,k));if(k.startsWith('zone.'))for(const z of [this.zone,this.zone_reset,this.zone_home])z.add(new Option(label,k));}this.base.value=x.settings.base||(location.protocol==='https:'?location.origin:'');this.gate.value=x.settings.gate;this.zone.value=x.settings.zone;this.zone_reset.value=x.settings.zone_reset||'';this.zone_home.value=x.settings.zone_home;this.interval.value=String(x.settings.interval);});this.timer=setInterval(()=>{if(this.isConnected)this.run(()=>this.refresh());},5000);
  }
  async copy(value){
    if(navigator.clipboard?.writeText){try{await navigator.clipboard.writeText(value);return;}catch(e){}}
    const field=document.createElement('textarea');field.value=value;field.readOnly=true;this.qr.append(field);field.select();this.error.textContent='Schowek niedostępny. Skopiuj zaznaczony tekst ręcznie.';
  }
  clearInvitation(){clearTimeout(this.qrTimer);this.activeInvite=null;this.qr.replaceChildren();}
  showInvitation(x){
    this.clearInvitation();this.activeInvite=x.invite_id;
    const code=this.el('p',x.code);code.style.cssText='font-size:clamp(22px,5vw,34px);font-weight:700;letter-spacing:1px;overflow-wrap:anywhere;user-select:all';
    const url=this.el('p',x.url);url.style.overflowWrap='anywhere';url.style.userSelect='all';
    const expires=new Date(x.expires_at*1000).toLocaleString('pl-PL');
    const invitation='Smart Gate — zaproszenie do aplikacji\nAdres serwera: '+x.url+'\nKod parowania: '+x.code+'\nWażny do: '+expires;
    const im=this.el('img');im.src='data:image/svg+xml;base64,'+x.qr;im.alt='Kod QR parowania';
    this.qr.append(this.el('h2','Kod parowania'),code,this.el('label','Adres serwera'),url,this.el('p','Ważny do: '+expires,'muted'),this.button('Kopiuj kod',()=>this.copy(x.code)),this.button('Kopiuj adres i kod',()=>this.copy(invitation)),this.el('p','Możesz też zeskanować kod QR w aplikacji:'),im,this.el('p','Nie udostępniaj zaproszenia osobom postronnym. Kod znika po opuszczeniu panelu; możesz wtedy wygenerować nowy i unieważnić poprzedni.','muted'));
    this.qrTimer=setTimeout(()=>this.clearInvitation(),Math.max(0,x.expires_at*1000-Date.now()));
  }
  renderPending(items,activeAtStart){
    this.pendingList.replaceChildren();
    if(this.activeInvite&&this.activeInvite===activeAtStart&&!items.some(p=>p.id===this.activeInvite))this.clearInvitation();
    if(!items.length)this.pendingList.append(this.el('p','Brak oczekujących zaproszeń.','muted'));
    for(const p of items){const row=this.el('div',undefined,'phone');row.append(this.el('strong',p.name),this.el('p','Ważne do: '+new Date(p.expires*1000).toLocaleString('pl-PL'),'muted'),this.button('Unieważnij kod',async()=>{await this.call('revoke_pair',{name:p.id});if(this.activeInvite===p.id)this.clearInvitation();await this.refresh();}));this.pendingList.append(row);}
  }
  async refresh(){if(this._busy)return;this._busy=true;try{const activeAtStart=this.activeInvite;const x=await this.call('list');this.renderPending(x.pending||[],activeAtStart);this.list.replaceChildren();if(!x.phones.length)this.list.append(this.el('p','Brak telefonów.','muted'));const status=v=>v===true?'tak':v===false?'nie':'brak danych';for(const p of x.phones){const row=this.el('div',undefined,'phone');row.append(this.el('strong',p.name),this.el('p',!p.enabled?'Zablokowany':p.online?'Dane aktualne':'Brak aktualnych danych','muted'));if(p.report)row.append(this.el('p','Bluetooth: '+status(p.report.bluetooth_connected)+' • Brama: '+status(p.report.near_gate)+' • Bezpieczeństwo: '+status(p.report.near_reset)+' • Dom: '+status(p.report.near_home)+' • Ruch: '+status(p.report.moving)));row.append(this.button(p.enabled?'Zablokuj':'Odblokuj',async()=>{await this.call('enable',{name:p.id,enabled:!p.enabled});await this.refresh();}),this.button('Usuń',async()=>{if(confirm('Usunąć telefon i unieważnić jego klucz?')){await this.call('remove',{name:p.id});await this.refresh();}}));this.list.append(row);}return x;}finally{this._busy=false;}}
}
if(!customElements.get('smart-gate-panel'))customElements.define('smart-gate-panel',SmartGatePanel);
