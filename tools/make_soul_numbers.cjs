// Numbers from the desktop Ghost's own movement files, for GhostSoulTest.
// node tools/make_soul_numbers.cjs ../desk-top-ai/core/assets/ghost > app/src/test/resources/ghost_soul.json
const fs=require('fs'),vm=require('vm'),dir=process.argv[2]
const load=f=>{const c={Math};vm.createContext(c);vm.runInContext(fs.readFileSync(`${dir}/${f}`,'utf8').replace('.pragma library',''),c);return c}
const M=load('Motion.js'),C=load('Character.js'),A=load('Acting.js'),I=load('Mind.js')
const r=x=>Math.round(x*1e6)/1e6
const phases=['IDLE','LISTENING','THINKING','SPEAKING','SLEEPING','TRAVELLING'],rnd=i=>(i*0.37+.11)%1
const motion=[],mind=[];{const s=M.make(),d=I.make();let t=0
for(let i=0;i<900;i++){const dt=i%3?1/60:1/30;t+=dt;const p=phases[Math.floor(i/60)%6],x=Math.sin(i/40),y=Math.cos(i/55)*.8,level=i%90<40?.3:0
const m=I.advance(d,t,dt,p,'playful',rnd(i),level,true)
const o=M.advance(s,t,dt,x,y,m.rest,m.listen,m.think,Math.sin(i/9)*.5,m.nod,m.micro),b=M.body(s,t,dt,x,y,m.rest,m.listen,m.think,m.energy,true)
if(i%45===44){motion.push([i,o.headTurn,o.headTilt,o.headPitch,o.leftArm,o.rightArm,o.clothLagX,o.clothLagZ,o.flutterX,o.flutterZ,o.flutterLift,o.gazeX,o.gazeY,b.x,b.y,b.roll,b.yaw,b.pitch].map(r));mind.push([i,m.gaze,m.head,m.nod,m.energy,m.micro,m.rest,m.listen,m.think].map(r))}}}
const poses=[];for(const n of ['cheer','kiss','think','giggle','fall','teleport','stretch','shy','proud'])for(const p of [.1,.3,.5,.8]){const q=C.pose(n,p,.9);poses.push([n,p,...[q.cheer,q.kiss,q.think,q.giggle,q.fall,q.fade,q.stretch,q.shy,q.proud].map(r),q.mouth])}
const acting=[];for(let p=0;p<=1.0001;p+=.05){const q=A.sample(p);acting.push([r(p),q.x,q.y,q.roll,q.yaw,q.stretch,q.vx,q.vy].map(r))}
const blink=[];for(let p=0;p<=1.0001;p+=.1)blink.push([r(p),r(M.blinkClosure(p))])
console.log(JSON.stringify({motion,mind,poses,acting,blink}))
