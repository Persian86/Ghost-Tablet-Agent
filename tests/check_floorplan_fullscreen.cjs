const fs=require('node:fs');
const vm=require('node:vm');
const assert=require('node:assert/strict');
const code=fs.readFileSync('app/src/main/assets/ghost-floorplan-kiosk.js','utf8');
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
 const context={document:doc,window,location,WeakSet,MutationObserver:class{observe(){}},requestAnimationFrame:fn=>fn(),setTimeout:fn=>timers.push(fn)};
 vm.runInNewContext(code,context);
 return {context,doc,drawer,card,hui,main,window,location,timers};
}
const view=setup();
for(const n of [view.drawer,view.hui,view.card,view.main])assert.ok(n.shadowRoot.getElementById('ghost-floorplan-fullscreen'));
assert.match(view.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/header.*toolbar.*display:none/);
assert.match(view.card.shadowRoot.getElementById('ghost-floorplan-fullscreen').textContent,/height:100dvh/);
const count=view.hui.shadowRoot.children.length;
vm.runInNewContext(code,view.context);assert.equal(view.hui.shadowRoot.children.length,count,'Repeated activation must not duplicate styles');
view.location.pathname='/config';assert.equal(view.window.__ghostFloorplanView.refresh(),false,'Only the configured dashboard is targeted');
for(const path of ['/auth/authorize','/onboarding']){
 const login=setup(path);assert.equal(login.window.__ghostFloorplanView,undefined);
 assert.equal(login.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),null,'Login controls remain visible');
}
const delayed=setup('/home-3d/0',false);
assert.equal(delayed.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),null);
delayed.main.shadowRoot.children.push(delayed.hui);
delayed.timers.shift()();
assert.ok(delayed.hui.shadowRoot.getElementById('ghost-floorplan-fullscreen'),'Async dashboard mounting receives fullscreen styles');
console.log('PASS: scoped Home Assistant fullscreen styles, no login changes, no duplicate styles and delayed component mounting');
