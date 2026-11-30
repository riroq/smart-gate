const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const source=fs.readFileSync('custom_components/smart_gate/frontend/panel.js','utf8');
const ctx=vm.createContext({HTMLElement:class{},customElements:{get:()=>true,define:()=>{}},Date,URL});
vm.runInContext(source+'\nthis.helpers={sgLatestApk,sgInvitationText,sgWrap,SmartGatePanel,sgBrowserLink};',ctx);
const {sgLatestApk,sgInvitationText,sgWrap,SmartGatePanel,sgBrowserLink}=ctx.helpers;
const apk=v=>'https://github.com/riroq/smart-gate/releases/download/android-v'+v+'/Smart-Gate-AK52-'+v+'.apk';
const release=v=>({tag_name:'android-v'+v,assets:[{name:'Smart-Gate-AK52-'+v+'.apk',browser_download_url:apk(v),size:123}]});
test('selects newest numeric Android release, not HA or draft',()=>{
  assert.equal(sgLatestApk([release('1.0.9'),release('1.0.10'),{...release('9.0.0'),draft:true},{tag_name:'v99.0.0'},release('0.9.9')]),apk('1.0.10'));
});
test('rejects forged URLs and missing assets',()=>{
  assert.equal(sgLatestApk([{...release('2.0.0'),assets:[{name:'Smart-Gate-AK52-2.0.0.apk',browser_download_url:'https://evil.invalid/a.apk',size:1}]}]),null);
  assert.equal(sgLatestApk([{tag_name:'android-v3.0.0',assets:[]}]),null);
});
test('invitation contains download link and exact manual pairing data',()=>{
  const text=sgInvitationText({name:'Jan',code:'123456789012',url:'https://ha.example.pl',expires_at:2000000000},apk('1.0.0'));
  for(const s of ['Jan','123456789012','https://ha.example.pl',apk('1.0.0'),'jednorazowe'])assert.ok(text.includes(s));
});
test('long URL wraps without losing characters',()=>{
  const url='https://ha.example.pl/very-long';const lines=sgWrap({measureText:s=>({width:s.length})},url,10);
  assert.equal(lines.join(''),url);assert.ok(lines.every(s=>s.length<=10));
});
test('expired or revoked exports are blocked',()=>{
  const state={id:'a',x:{expires_at:0}};
  assert.throws(()=>SmartGatePanel.prototype.requireInvitation.call({inviteExport:state,activeInvite:'a'},state));
  const fresh={id:'a',x:{expires_at:Date.now()/1000+600}};
  assert.throws(()=>SmartGatePanel.prototype.requireInvitation.call({inviteExport:fresh,activeInvite:'b'},fresh));
  assert.doesNotThrow(()=>SmartGatePanel.prototype.requireInvitation.call({inviteExport:fresh,activeInvite:'a'},fresh));
});

test('Chrome fallback contains only fixed panel URL, not pairing data',()=>{
  const result=sgBrowserLink('https://ha.example.pl:8123');
  assert.equal(result.page,'https://ha.example.pl:8123/smart-gate');
  assert.equal(result.intent,'intent://ha.example.pl:8123/smart-gate#Intent;scheme=https;action=android.intent.action.VIEW;package=com.android.chrome;end');
  for(const base of ['http://ha.example.pl','https://user:pass@ha.example.pl','https://ha.example.pl/?code=123456','https://ha.example.pl/#secret','https://ha.example.pl/other'])assert.throws(()=>sgBrowserLink(base));
});
