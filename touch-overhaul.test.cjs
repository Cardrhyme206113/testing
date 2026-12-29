const vm=require('vm'),fs=require('fs'),assert=require('assert');
let now=0,touch=5,viewport=[900,500];
class Node{
 constructor(tag){this.tagName=tag;this.children=[];this.dataset={};this.style={setProperty(k,v){this[k]=v}};this.events={};this.attrs={};this.className='';this.classList={add:k=>{if(!this.className.includes(k))this.className+=' '+k},remove:k=>{this.className=this.className.split(' ').filter(x=>x!==k).join(' ')},toggle:(k,on)=>on?this.classList.add(k):this.classList.remove(k)};this.hidden=false}
 append(e){this.children.push(e);e.parent=this} setAttribute(k,v){this.attrs[k]=v} addEventListener(k,f){(this.events[k]??=[]).push(f)} setPointerCapture(){} releasePointerCapture(){} focus(){}blur(){} contains(n){return n===this||this.children.some(c=>c.contains(n))}
 all(){return [this,...this.children.flatMap(c=>c.all())]}
 querySelectorAll(q){return this.all().filter(n=>q==='[data-held]'?'held'in n.dataset:q==='input'?n.tagName==='input':false)}
 querySelector(q){return this.all().find(n=>q==='[type=submit]'?n.type==='submit':q.startsWith('[aria-label=')?n.attrs['aria-label']===q.slice(13,-2):false)}
 get elements(){return {text:this.all().find(n=>n.name==='text')}}
 getBoundingClientRect(){if(this.tagName==='canvas')return {left:0,top:0,width:900,height:500};if(this.className.includes('hotbar'))return {left:300,top:458,width:300,height:42};if(this.className.includes('stick-zone'))return {left:20,top:300,width:120,height:120};return {left:780,top:380,width:55,height:55}}
 emit(type,e={}){for(const f of this.events[type]||[])f({pointerType:'touch',pointerId:1,button:0,clientX:80,clientY:360,target:this,preventDefault(){},stopPropagation(){},...e})}
}
const body=new Node('body'),canvas=new Node('canvas');body.append(canvas);
const document={body,hidden:false,createElement:t=>new Node(t),addEventListener(){},hasFocus:()=>true,querySelector:q=>q==='canvas'?canvas:null,getElementById:id=>body.all().find(n=>n.id===id),documentElement:{requestFullscreen(){}}};
let timeouts=new Map(),seq=0;
const ctx={document,window:{addEventListener(){}},navigator:{get maxTouchPoints(){return touch}},matchMedia:()=>({matches:touch>0}),performance:{now:()=>now},innerWidth:900,innerHeight:500,localStorage:{getItem(){},setItem(){}},setTimeout:f=>{let id=++seq;timeouts.set(id,f);return id},clearTimeout:id=>timeouts.delete(id),console,KeyboardEvent:class{}};
vm.createContext(ctx);
vm.runInContext((()=>{const src=fs.readFileSync(process.argv[2]||'/tmp/horizon-touch/mobile.mjs','utf8');const start=src.indexOf('let choice=null,root,hud,keyboard,editor');const end=src.indexOf('export function horizon_download',start);return (end<0?src:src.slice(start,end)).replace(/export function/g,'function')})()+';globalThis.debug={mobileOn,horizon_mobile_poll,horizon_mobile_toggle,widgets,active,openConfig,closeConfig,look:()=>lookSurface,hot:()=>hotbar,axes:()=>[ax,ay]};',ctx);
let d=ctx.debug, poll=(play=true,text=false,title=false,flying=false)=>d.horizon_mobile_poll(play,text,title,450,250,flying), get=k=>d.widgets.get(k), parts=s=>s.split('\n')[0].split(',').map(Number);
assert.equal(d.mobileOn(),true);assert.equal(poll(),'');
let stick=get('stick');stick.emit('pointerdown',{clientX:80,clientY:330,pointerId:10});
let first=parts(poll());assert(first[4]>.5&&first[4]<1,first);
let look=d.look();look.emit('pointerdown',{pointerId:11,clientX:500,clientY:250});look.emit('pointermove',{pointerId:11,clientX:525,clientY:270});
let atk=get('attack');atk.emit('pointerdown',{pointerId:12,clientX:800,clientY:350});
let both=parts(poll());assert(both[0]&128);assert(both[1]>0&&both[2]>0);assert(both[4]>.5);
atk.emit('pointermove',{pointerId:12,clientX:810,clientY:355});let movingAttack=parts(poll());assert(movingAttack[0]&128&&movingAttack[1]>0);
atk.emit('pointercancel',{pointerId:12});stick.emit('pointerup',{pointerId:10});look.emit('pointerup',{pointerId:11});let release=parts(poll());assert.equal(release[0],0);assert.equal(release[4],0);
let hb=d.hot();hb.emit('pointerdown',{pointerId:13,clientX:460});assert(poll().endsWith('\nslot:4'));hb.emit('pointermove',{pointerId:13,clientX:590});assert(poll().endsWith('\nslot:8'));hb.emit('pointerup',{pointerId:13});
get('jump').emit('pointerdown',{pointerId:14});get('jump').emit('pointerup',{pointerId:14});assert(parts(poll())[0]&16);assert.equal(parts(poll())[0],0);
get('sprint').emit('pointerdown',{pointerId:15});get('sprint').emit('pointerup',{pointerId:15});assert(parts(poll())[0]&32);
get('sprint').emit('pointerdown',{pointerId:16});get('sprint').emit('pointerup',{pointerId:16});assert.equal(parts(poll())[0]&32,0);
get('down').emit('pointerdown',{pointerId:17});get('down').emit('pointerup',{pointerId:17});assert(parts(poll())[0]&64);assert.equal(parts(poll(true,false,false,true))[0]&64,0);
d.openConfig();assert(poll().endsWith('\npause'));d.closeConfig();poll(false);
d.horizon_mobile_toggle();assert.equal(d.mobileOn(),false);assert.equal(poll(false),'');
console.log('PASS analog joystick, simultaneous multitouch, attack drag aim, pointer cancellation, direct hotbar, tap pulse, sprint/sneak latches, flying transition, settings pause, input off');
