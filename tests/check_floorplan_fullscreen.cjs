const fs=require('node:fs');
const vm=require('node:vm');
const assert=require('node:assert/strict');
const target='http://home-assistant.test:8123/home-3d/0';
const code=fs.readFileSync('app/src/main/assets/ghost-floorplan-kiosk.js','utf8').replace('__GHOST_DASHBOARD_URL__',JSON.stringify(target));
class Root {
  constructor(children=[]){this.children=children;}
  querySelectorAll(){return this.children;}
  getElementById(id){return this.children.find(n=>n.id===id)||null;}
  appendChild(n){this.children.push(n);}
}
function element(tag,children){return {localName:tag,shadowRoot:new Root(children||[])};}
function setup(path='/home-3d/0',hasDashboard=true){
 const drawer=element('ha-drawer');
 const card=element('neonplan3d-card');
 const hui=element('hui-root',[card]);
 const main=element('home-assistant-main',hasDashboard?[drawer,hui]:[drawer]);
 const doc=new Root([main]);doc.createElement=tag=>({localName:tag,id:'',textContent:''});
 const window={addEventListener(){}};
 // Presentation must never access credentials or call Home Assistant services.
 Object.defineProperty(window,'localStorage',{get(){throw Error('No access to credentials/storage');}});
 const location={pathname:path,origin:'http://home-assistant.test:8123'};
 const timers=[];
 const context={document:doc,window,location,URL,WeakSet,MutationObserver:class{observe(){}},requestAnimationFrame:fn=>fn(),setTimeout:fn=>timers.push(fn)};
 vm.runInNewContext(code,context);
 return {context,doc,drawer,card,hui,main,window,location,timers};
}
const view=setup();
for(const n of [view.drawer,view.hui,view.card,view.main])assert.ok(n.shadowRoot.getElementById('ghost-floorplan-fullscreen'));
assert.match(view.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/header.*toolbar.*display:none/);
assert.match(view.card.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/height:100dvh/);
assert.match(view.drawer.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/position:fixed.*inset:0.*width:100vw.*height:100dvh/,'Reserved sidebar area must not offset the plan');
assert.match(view.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/#view\{position:fixed.*inset:0/,'Viewport must fill remaining bottom space');
const count=view.hui.shadowRoot.children.length;
vm.runInNewContext(code,view.context);assert.equal(view.hui.shadowRoot.children.length,count,'Repeated activation must not duplicate styles');
view.location.pathname='/config';assert.equal(view.window.__ghostFloorplanView.refresh(),false,'Only the configured dashboard is targeted');
for(const path of ['/auth/authorize','/onboarding']){
 const login=setup(path);assert.equal(login.window.__ghostFloorplanView,undefined);
 assert.equal(login.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),null,'Login controls remain visible');
 login.location.pathname='/home-3d/0';
 vm.runInNewContext(code,login.context);
 assert.ok(login.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),'SPA return from login must install fullscreen without a page-finished event');
}
const other=setup('/neonplan3d');
assert.equal(other.window.__ghostFloorplanView,undefined,'Never install styles on a different HA page');
other.location.pathname='/home-3d/0';vm.runInNewContext(code,other.context);
assert.ok(other.window.__ghostFloorplanView,'SPA dashboard arrival must be detected');
const wrongOrigin=setup('/config');wrongOrigin.location.pathname='/home-3d/0';wrongOrigin.location.origin='http://another-server.test';
vm.runInNewContext(code,wrongOrigin.context);assert.equal(wrongOrigin.window.__ghostFloorplanView,undefined);
const defaultView=setup('/config');defaultView.location.pathname='/home-3d/0';
vm.runInNewContext(code.replace(JSON.stringify(target),JSON.stringify('http://home-assistant.test:8123/home-3d')),defaultView.context);
assert.ok(defaultView.window.__ghostFloorplanView,'Dashboard base addresses may redirect to their default /0 view');
const delayed=setup('/home-3d/0',false);
assert.equal(delayed.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),null);
delayed.main.shadowRoot.children.push(delayed.hui);
delayed.timers.shift()();
assert.ok(delayed.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),'Async dashboard mounting receives fullscreen styles');
const lateCard=setup();lateCard.hui.shadowRoot.children=[];
lateCard.card=element('neonplan3d-card');lateCard.hui.shadowRoot.children.push(lateCard.card);
lateCard.timers.shift()();assert.ok(lateCard.card.shadowRoot.getElementById('ghost-floorplan-fullscreen'),'Late shadow-root/card mounting must still receive styles after the view is ready');
console.log('PASS: scoped fullscreen, SPA login/navigation recovery, viewport margins, idempotence and delayed shadow-root mounting');
