// Exercise the exact inline JS from a patched horizon-os/src/web.rs.
// Usage: node browser.test.cjs <patched source root OR web.rs>
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
let srcPath=process.argv[2]||path.join(process.cwd(),'crates/horizon-os/src/web.rs');
if(fs.existsSync(srcPath)&&fs.statSync(srcPath).isDirectory())srcPath=path.join(srcPath,'crates/horizon-os/src/web.rs');
if(!fs.existsSync(srcPath))srcPath=path.join(__dirname,'browser-check','crates/horizon-os/src/web.rs');
const rust=fs.readFileSync(srcPath,'utf8'),start=rust.indexOf('r#"')+3,end=rust.indexOf('"#)]',start);
assert(start>=3&&end>start,'missing inline JS');
let source=rust.slice(start,end).replace(/^export function /gm,'function ');
assert(source.includes('horizon.touch.native'));assert(!source.includes('hmt-root'),'visible legacy overlay remains');
source+='\n;globalThis.bridge={horizon_mobile_enabled,horizon_mobile_pref,horizon_mobile_set_pref,horizon_mobile_toggle,horizon_mobile_poll,horizon_menu_touch_ratio,mobileOn,debug:()=>({held,prev,pulse,ax,ay,active:[...active.keys()],swallowed:[...swallowed],commands:[...commands],imeOpen})};';
function harness({touch=5,coarse=true,ua='Android',storage=new Map()}={}){
 let now=0,fullscreen=0,writes=0,doc,lastGW=450,lastGH=250;
 class Target{
  constructor(tag=''){this.tagName=tag.toUpperCase();this.events={};const priorities={};this.style={setProperty(k,v,p=''){this[k]=String(v);priorities[k]=p},getPropertyValue(k){return this[k]||''},getPropertyPriority(k){return priorities[k]||''},removeProperty(k){const old=this[k];delete this[k];delete priorities[k];return old}};this.dataset={};this.attrs={};this.children=[];this.captures=new Set();this.value='';this.selectionStart=this.selectionEnd=0;}
  addEventListener(kind,f){(this.events[kind]??=[]).push(f)}
  setAttribute(k,v){this.attrs[k]=v}
  append(e){this.children.push(e)}
  focus(){if(doc.activeElement===this)return;const old=doc.activeElement;doc.activeElement=this;if(old)old.emit('blur');}
  blur(){if(doc.activeElement===this){doc.activeElement=null;this.emit('blur')}}
  setSelectionRange(start,end){this.selectionStart=start;this.selectionEnd=end;}
  getBoundingClientRect(){const r=this.rect||{left:20,top:30,width:900,height:500};return this.style.height?.endsWith?.('px')?{...r,height:parseFloat(this.style.height)}:r}
  setPointerCapture(id){this.captures.add(id)}hasPointerCapture(id){return this.captures.has(id)}releasePointerCapture(id){this.captures.delete(id)}
  dispatchEvent(e){return this.dispatch(e.type,e)}
  dispatch(type,e){for(const f of this.events[type]||[]){f(e);if(e.immediate)break}return e;}
  emit(type,extra={}){return this.dispatch(type,event(type,{target:this,...extra}))}
 }
 function event(type,extra={}){return {type,pointerType:'touch',pointerId:1,button:0,clientX:0,clientY:0,key:'',isComposing:false,defaultPrevented:false,stopped:false,immediate:false,preventDefault(){this.defaultPrevented=true},stopPropagation(){this.stopped=true},stopImmediatePropagation(){this.immediate=true;this.stopped=true},...extra}}
 const win=new Target('window'),body=new Target('body'),html=new Target('html');win.visualViewport=new Target('visualViewport');Object.assign(win.visualViewport,{height:500,scale:1});let canvas=new Target('canvas');canvas.style.touchAction='pan-x';body.append(canvas);
 doc=new Target('document');Object.assign(doc,{body,documentElement:html,activeElement:null,hidden:false,fullscreenElement:null,querySelector:q=>q==='canvas'?canvas:null,createElement:t=>new Target(t),hasFocus:()=>true});
 html.requestFullscreen=()=>{fullscreen++;doc.fullscreenElement=html;return Promise.resolve()};doc.exitFullscreen=()=>{fullscreen++;doc.fullscreenElement=null;return Promise.resolve()};
 const navigator={get maxTouchPoints(){return touch},get userAgent(){return ua}},ctx={window:win,document:doc,navigator,matchMedia:()=>({get matches(){return coarse}}),localStorage:{getItem:k=>storage.get(k)??null,setItem:(k,v)=>{writes++;storage.set(k,v)}},performance:{now:()=>now},console,setTimeout,queueMicrotask,KeyboardEvent:class{constructor(type,extra){Object.assign(this,event(type,extra))}}};
 vm.createContext(ctx);vm.runInContext(source,ctx,{filename:'patched-web-inline.js'});
 const d=ctx.bridge;
 const playLayout=['joy,10,130,80,80','sprint,95,160,20,20','jump,405,180,30,30','down,365,180,30,30','attack,345,136,35,35','use,405,136,35,35','chat,190,5,20,20','pause,215,5,20,20','full,10,5,20,20','settings,250,5,20,20','inv,322,228,20,20',...Array.from({length:9},(_,i)=>'slot'+i+','+(140+i*20)+',228,20,20')].join(';');
 const menuLayout='back,410,228,30,20;full,10,5,20,20;keyboard,410,199,30,20';
 function poll(play=true,text=false,title=false,flying=false,layout=play?playLayout:menuLayout,gw=450,gh=250){lastGW=gw;lastGH=gh;let s=d.horizon_mobile_poll(play,text,title,gw,gh,flying,layout);if(!s)return {empty:true,bits:0,dx:0,dy:0,ax:0,ay:0,cmd:''};let [head,...cmd]=s.split('\n'),[bits,dx,dy,ax,ay]=head.split(',').map(Number);assert([bits,dx,dy,ax,ay].every(Number.isFinite));return {empty:false,bits,dx,dy,ax,ay,cmd:cmd.join('\n')};}
 function pointer(type,id,x,y,extra={}){
  let r=canvas.getBoundingClientRect(),e=event(type,{pointerId:id,clientX:r.left+x*r.width/lastGW,clientY:r.top+y*r.height/lastGH,target:canvas,...extra});
  win.dispatch(type,e);if(!e.stopped)canvas.dispatch(type,e);return e;
 }
 function tap(id,x,y,extra={}){const a=pointer('pointerdown',id,x,y,extra),b=pointer('pointerup',id,x,y,extra);assert(a.immediate&&b.immediate,'tap not captured');}
 return {d,doc,win,body,poll,pointer,tap,playLayout,menuLayout,get canvas(){return canvas},get fullscreen(){return fullscreen},get writes(){return writes},get field(){return body.children.find(x=>x.id==='horizon-mobile-ime')},advance:ms=>now+=ms,setCoarse:v=>coarse=v,setTouch:n=>touch=n,setUA:s=>ua=s,setRect:r=>canvas.rect=r,storage};
}
// Generated bindgen snippet must also import in DOM-free workers and Node QA.
{
 const ctx={console};vm.createContext(ctx);vm.runInContext(source,ctx);assert.equal(ctx.bridge.horizon_mobile_enabled(),false);
 assert.equal(ctx.bridge.horizon_mobile_poll(false,false,false,450,250,false,''),'');
}
{
 const h=harness();const {d,poll,pointer,tap}=h;
 assert.equal(d.horizon_mobile_enabled(),true);assert(poll().empty);assert.equal(h.canvas.style.touchAction,'none');
 assert.equal(h.body.children.length,1,'no visible or hidden overlay exists before IME');
 assert(pointer('pointerdown',1,50,148).immediate);let p=poll();assert(p.ay>.5&&p.ay<1);assert.equal(p.ax,0);
 pointer('pointermove',1,66,148);p=poll();assert(p.ax<-.3&&p.ay>.5);
 pointer('pointerdown',2,225,112);pointer('pointermove',2,235,118);
 pointer('pointerdown',3,355,150);p=poll();assert(p.bits&128);assert(p.dx>0&&p.dy>0&&p.ay>.5);
 pointer('pointermove',3,360,154);p=poll();assert(p.bits&128&&p.dx>0&&p.dy>0);
 // The second finger cannot steal a live button; its release leaves the first held.
 pointer('pointerdown',4,355,150);pointer('pointerup',4,355,150);assert(poll().bits&128);
 pointer('pointercancel',3,360,154);pointer('pointerup',1,66,148);pointer('pointerup',2,235,118);p=poll();assert.equal(p.bits,0);assert.equal(p.ax,0);assert.equal(p.ay,0);
 // Very short jump gets a pulse; canceled/lost-captured presses never stick.
 tap(5,415,190);assert(poll().bits&16);assert.equal(poll().bits,0);
 pointer('pointerdown',6,355,150);assert(poll().bits&128);pointer('lostpointercapture',6,355,150);assert.equal(poll().bits,0);assert(pointer('pointerup',6,355,150).immediate);
 pointer('pointerdown',7,415,190);pointer('pointercancel',7,415,190);assert(poll().empty);
 tap(8,105,170);assert(poll().bits&32);tap(9,105,170);assert.equal(poll().bits&32,0);
 tap(10,380,190);assert(poll().bits&64);assert.equal(poll(true,false,false,true).bits&64,0);
 pointer('pointerdown',11,380,190);assert(poll(true,false,false,true).bits&64);pointer('pointerup',11,380,190);assert.equal(poll(true,false,false,true).bits&64,0);
 // Exact native slot boundaries, drag-selection, and one long-hold drop.
 tap(12,140,237);assert.equal(poll().cmd,'slot:0');
 tap(13,160,237);assert.equal(poll().cmd,'slot:1');
 pointer('pointerdown',14,305,237);assert.equal(poll().cmd,'slot:8');h.advance(651);assert.equal(poll().cmd,'drop');h.advance(1000);assert.equal(poll().cmd,'');pointer('pointerup',14,305,237);assert(poll().empty);
 pointer('pointerdown',15,150,237);assert.equal(poll().cmd,'slot:0');pointer('pointermove',15,225,237);assert.equal(poll().cmd,'slot:4');h.advance(900);assert.equal(poll().cmd,'');pointer('pointerup',15,225,237);
 tap(16,330,236);assert.equal(poll().cmd,'inventory');
 pointer('pointerdown',17,222,10);pointer('pointermove',17,230,60);pointer('pointerup',17,230,60);assert(poll().empty);
 tap(18,222,10);assert.equal(poll().cmd,'pause');
 tap(19,15,12);assert.equal(h.fullscreen,1);tap(20,15,12);assert.equal(h.fullscreen,2);
 // Native camera delta: 10 GUI pixels (20 CSS px) across a 900px long side.
 pointer('pointerdown',200,225,112);pointer('pointermove',200,235,112);let delta=poll();assert(Math.abs(delta.dx-(20/900*1200))<.00001);pointer('pointerup',200,235,112);
 // A relayout/rotation releases held controls, consumes old terminal events,
 // and hits the new native rect not the old CSS position.
 pointer('pointerdown',21,50,148);assert(poll().ay>0);h.win.emit('resize');assert.equal(poll().ay,0);assert(pointer('pointerup',21,50,148).immediate);
 pointer('pointerdown',22,50,148);assert(poll().ay>0);let relocated=h.playLayout.replace('joy,10,130,80,80','joy,85,130,80,80');assert.equal(poll(true,false,false,false,relocated).ay,0);assert(pointer('pointerup',22,50,148).immediate);
 pointer('pointerdown',23,125,148);assert(poll(true,false,false,false,relocated).ay>0);pointer('pointerup',23,125,148);poll();
 // Actual canvas CSS position and device scaling may change independently.
 h.setRect({left:77,top:12,width:675,height:375});poll();tap(24,160,237);assert.equal(poll().cmd,'slot:1');
 // Leaving play clears live bits, then old touches never click the paused menu.
 pointer('pointerdown',25,355,150);assert(poll().bits&128);assert.equal(poll(false).bits,0);assert(pointer('pointerup',25,355,150).immediate);
 const raw=pointer('pointerdown',26,200,100);assert(!raw.immediate&&!raw.defaultPrevented,'native menu touch must pass through');assert.equal(d.horizon_menu_touch_ratio(26),'0.4444444444444444,0.4');
 pointer('pointerdown',260,100,100);assert.equal(d.horizon_menu_touch_ratio(260),'0.2222222222222222,0.4');assert.equal(d.horizon_menu_touch_ratio(99999),'','missing ID must not use a different live finger');
 pointer('pointerup',260,100,100);assert.equal(d.horizon_menu_touch_ratio(99999),'','ambiguous terminal event not reusable');pointer('pointermove',26,200,110);assert.equal(d.horizon_menu_touch_ratio(99999),'0.4444444444444444,0.44');pointer('pointerup',26,200,100);
 tap(27,420,235);assert.equal(poll(false).cmd,'back');
 // App's title/menu owns all native field visuals; only optional invisible input.
 poll(false,true,true);tap(28,420,205);assert(d.debug().imeOpen);assert.equal(h.body.children.length,2);assert.equal(h.field.style.opacity,'0');assert.equal(h.field.style.pointerEvents,'none');assert.equal(h.doc.activeElement,h.field);
 h.field.value='\u200bTürkçe';h.field.emit('input');assert.equal(poll(false,true,true).cmd,'text:Türkçe');
 h.field.value='\u200bTürk';h.field.emit('input');assert.equal(poll(false,true,true).cmd,'erase:2');
 h.field.emit('compositionstart');h.field.value='\u200bTürk한';h.field.emit('input',{isComposing:true});assert(poll(false,true,true).empty);h.field.emit('compositionend');assert.equal(poll(false,true,true).cmd,'text:한');
 h.field.value='\u200bTürk';h.field.emit('input');assert.equal(poll(false,true,true).cmd,'erase:1');
 h.field.emit('keydown',{key:'Enter'});assert.equal(poll(false,true,true).cmd,'submit');assert(!d.debug().imeOpen);
 // Chat must open first even if a keyboard input arrives before the next game frame.
 poll();tap(29,200,12);assert(d.debug().imeOpen);h.field.value='\u200bhello';h.field.emit('input');assert.equal(poll().cmd,'chat');assert.equal(poll(false,true,false).cmd,'text:hello');
 h.field.value='\u200bhell';h.field.emit('input');assert.equal(poll(false,true,false).cmd,'erase:1');
 h.field.emit('keydown',{key:'Enter'});assert.equal(poll(false,true,false).cmd,'submit');assert(!d.debug().imeOpen);
 // Safari's visualViewport may shrink but leave the layout canvas huge.
 // Fit the real native canvas and map its new GUI rectangles; restore exact
 // inline style when keyboard closes via the native keyboard button.
 h.setRect({left:20,top:30,width:900,height:500});h.win.visualViewport.height=500;
 h.canvas.style.setProperty('height','500px','important');poll(false,true,true);tap(291,420,205);assert(d.debug().imeOpen);h.win.visualViewport.height=300;h.win.visualViewport.emit('resize');assert.equal(h.canvas.style.getPropertyValue('height'),'300px');assert.equal(h.canvas.style.getPropertyPriority('height'),'important');
 const compactMenu='back,410,128,30,20;full,10,5,20,20;keyboard,410,99,30,20';poll(false,true,true,false,compactMenu,450,150);tap(292,420,108);assert(!d.debug().imeOpen);assert.equal(h.canvas.style.getPropertyValue('height'),'500px');assert.equal(h.canvas.style.getPropertyPriority('height'),'important');
 h.canvas.style.removeProperty('height');h.win.visualViewport.height=500;poll(false,true,true);tap(293,420,205);h.win.visualViewport.height=280;h.win.visualViewport.emit('resize');assert.equal(h.canvas.style.getPropertyValue('height'),'280px');h.field.blur();assert(!d.debug().imeOpen);assert.equal(h.canvas.style.getPropertyValue('height'),'');h.win.visualViewport.height=500;
 // A menu click can focus a different native field: pending IME must not leak there.
 poll(false,true,true);tap(30,420,205);h.field.value='\u200bnot applied';h.field.emit('input');assert(!pointer('pointerdown',31,200,100).immediate);assert(!d.debug().imeOpen);assert(poll(false,true,true).empty);pointer('pointerup',31,200,100);
 // Disabling controls releases bits and restores the original touch style in play.
 poll();pointer('pointerdown',32,355,150);assert(poll().bits&128);d.horizon_mobile_set_pref('mode',2);assert.equal(poll().bits,0);assert.equal(h.canvas.style.touchAction,'pan-x');assert(!pointer('pointerdown',33,355,150).immediate);assert(pointer('pointerup',32,355,150).immediate);
 d.horizon_mobile_set_pref('mode',1);poll();assert(d.horizon_mobile_enabled());let count=h.writes;d.horizon_mobile_set_pref('mode',1);assert.equal(h.writes,count);d.horizon_mobile_set_pref('opacity',20);assert.equal(d.horizon_mobile_pref('opacity'),1);d.horizon_mobile_set_pref('scale',0);assert.equal(d.horizon_mobile_pref('scale'),.5);
 console.log('PASS native hitboxes, analog axes, simultaneous look/attack, duplicate finger, pulse/cancel, flight and toggles, hotbar exact edges/drag/drop, fullscreen, relayout, canvas offsets/scale, native menu passthrough, invisible live IME, exact Safari keyboard resize/restore, safe multi-touch native fallback, mode/setting persistence');
}
{
 const desktop=harness({touch:0,coarse:false,ua:'X11 Linux'});assert(!desktop.d.horizon_mobile_enabled());assert(desktop.poll().empty);assert.equal(desktop.body.children.length,1);assert.equal(desktop.canvas.style.touchAction,'pan-x');assert(!desktop.pointer('pointerdown',1,355,150,{pointerType:'mouse'}).immediate);
 desktop.d.horizon_mobile_toggle();assert.equal(desktop.d.horizon_mobile_pref('mode'),1);desktop.poll();assert(desktop.pointer('pointerdown',2,355,150,{pointerType:'mouse'}).immediate);assert(desktop.poll().bits&128);desktop.pointer('pointerup',2,355,150,{pointerType:'mouse'});desktop.poll();
 desktop.d.horizon_mobile_toggle();assert.equal(desktop.d.horizon_mobile_pref('mode'),2);assert(!desktop.d.horizon_mobile_enabled());desktop.d.horizon_mobile_toggle();assert.equal(desktop.d.horizon_mobile_pref('mode'),0);assert(!desktop.d.horizon_mobile_enabled());
 const tablet=harness({touch:10,coarse:false,ua:'Android 16 tablet desktop mode'});assert(tablet.d.horizon_mobile_enabled());
 const hybrid=harness({touch:10,coarse:false,ua:'Windows NT'});assert(!hybrid.d.horizon_mobile_enabled());hybrid.setCoarse(true);assert(hybrid.d.horizon_mobile_enabled());hybrid.setCoarse(false);assert(!hybrid.d.horizon_mobile_enabled());hybrid.poll();assert(hybrid.pointer('pointerdown',1,200,100).immediate);assert(hybrid.d.horizon_mobile_enabled());hybrid.pointer('pointerup',1,200,100);
 console.log('PASS DOM-free import, desktop unchanged, explicit mode cycle, forced touch desktop preview, mobile OS with connected mouse, actual touch hybrid auto-detection');
}
