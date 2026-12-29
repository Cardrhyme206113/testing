from pathlib import Path
import sys
root=Path(sys.argv[1])
WEB_JS = r'''// Touch UI speaks native action bits, analog axes and native menu commands.
let choice=null,root,hud,keyboard,editor,stick,thumb,lookSurface,hotbar,controlsMenu,layoutDone;
let menuFull,menuGear;
let playing=false,titleField=false,textWanted=false,flight=false,layoutEdit=false,configOpen=false;
let held=0,prev=0,pulse=0,dx=0,dy=0,ax=0,ay=0,prevAx=0,prevAy=0,move=null,look=null;
let sprint=false,sneak=false,hotTouch=null,hotTimer=null,lastGeometry='';
const active=new Map(),actions=[],widgets=new Map();
const defaults={scale:1,opacity:.65,sensitivity:1,floating:false,sprintToggle:true,sneakToggle:true,invert:false,zoom:false,positions:{}};
let prefs={...defaults,positions:{}};
try{const p=JSON.parse(localStorage.getItem('horizon.touch.v2')||'{}');
 for(const k of ['scale','opacity','sensitivity'])if(Number.isFinite(p[k]))prefs[k]=Math.max(k==='opacity'?.25:.5,Math.min(k==='opacity'?1:k==='scale'?1.5:2,p[k]));
 for(const k of ['floating','sprintToggle','sneakToggle','invert','zoom'])if(typeof p[k]==='boolean')prefs[k]=p[k];
 for(const [k,v] of Object.entries(p.positions||{}))if(Array.isArray(v)&&v.length===2&&v.every(Number.isFinite))prefs.positions[k]=v.map(x=>Math.max(0,Math.min(1,x)));
}catch{}
function save(){try{localStorage.setItem('horizon.touch.v2',JSON.stringify(prefs))}catch{}}
function mobileOn(){return choice===null?navigator.maxTouchPoints>0&&matchMedia('(pointer:coarse)').matches:choice}
export function horizon_mobile_enabled(){return mobileOn()}
export function horizon_mobile_toggle(){choice=!mobileOn();mobileClear();if(root)root.style.display='none'}
function enqueue(x){if(actions.length<40)actions.push(x)}
function clearHot(){if(hotTimer!==null)clearTimeout(hotTimer);hotTimer=null;hotTouch=null}
function mobileClear(){
 held=pulse=dx=dy=ax=ay=0;move=look=null;sprint=sneak=false;clearHot();actions.length=0;
 const captures=[...active];active.clear();for(const [id,a] of captures)try{a.node.releasePointerCapture(id)}catch{}
 if(thumb){thumb.style.translate='0px 0px';for(const k of ['left','top','right','bottom','width','height'])thumb.style[k]=''}
 if(stick)stick.classList.remove('floating-active');
 hud?.querySelectorAll('[data-held]').forEach(x=>delete x.dataset.held);
}
const css=(e,s)=>(Object.assign(e.style,s),e);
function make(parent,tag,cls,label){const e=document.createElement(tag);e.className=cls||'';if(label)e.textContent=label;parent.append(e);return e}
const icons={
 jump:'M12 3 3 12h5v9h8v-9h5z',down:'M8 3h8v9h5l-9 9-9-9h5z',sprint:'M2 5h8l6 7-6 7H2l6-7zm9 0h5l6 7-6 7h-5l6-7z',
 attack:'M20 3h-5L5 13l-2-2-2 2 4 4-2 2 2 2 2-2 4 4 2-2-2-2L21 8V3z',
 use:'M3 5 12 1l9 4v13l-9 5-9-5zm9 7 7-4-7-4-7 4zm1 2v6l6-3v-6zm-2 0-6-3v6l6 3z',
 pause:'M6 4h4v16H6zm8 0h4v16h-4z',chat:'M2 3h20v14H10l-6 5v-5H2zm4 5v2h12V8zm0 4v2h8v-2z',
 inv:'M3 4a2 2 0 1 0 0 4 2 2 0 0 0 0-4zm9 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4zm9 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4z',
 full:'M2 2h7v3H5v4H2zm13 0h7v7h-3V5h-4zM2 15h3v4h4v3H2zm17 0h3v7h-7v-3h4z',
 back:'M3 12 12 3v5h9v8h-9v5z',keyboard:'M2 5h20v14H2zm3 3v2h2V8zm4 0v2h2V8zm4 0v2h2V8zm4 0v2h2V8zM6 14v2h12v-2z',
 gear:'M10 1h4l1 4 3 1 3-2 2 4-3 3v3l3 2-2 4-4-2-2 1-1 4h-4l-1-4-3-1-3 2-2-4 3-3v-3L1 8l2-4 4 2 2-1zm2 7a4 4 0 1 0 0 8 4 4 0 0 0 0-8z',
 zoom:'M2 10a8 8 0 1 1 14 5l7 7-2 2-7-7A8 8 0 0 1 2 10zm3 0a5 5 0 1 0 10 0 5 5 0 0 0-10 0z'
};
function icon(b,key){b.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" fill-rule="evenodd" d="'+icons[key]+'"/></svg>'}
function button(parent,key,label,cls=''){let b=make(parent,'button','hmt-btn '+cls);b.type='button';b.tabIndex=-1;b.setAttribute('aria-label',label);icon(b,key);return b}
function bind(el,start,update,finish){
 el.addEventListener('pointerdown',e=>{
  if(e.pointerType==='mouse'&&e.button!==0||active.has(e.pointerId)||!start(e))return;
  active.set(e.pointerId,{node:el,update,finish});e.preventDefault();e.stopPropagation();
  try{el.setPointerCapture(e.pointerId)}catch{}
 });
 el.addEventListener('pointermove',e=>{let a=active.get(e.pointerId);if(a?.node!==el)return;a.update?.(e);e.preventDefault();e.stopPropagation()});
 for(const name of ['pointerup','pointercancel','lostpointercapture'])el.addEventListener(name,e=>{
  let a=active.get(e.pointerId);if(a?.node!==el)return;active.delete(e.pointerId);a.finish?.(e,name==='pointerup');e.stopPropagation();
 });
}
function keyAction(code){
 const key=({KeyT:'t',KeyE:'e',Escape:'Escape',Enter:'Enter',KeyC:'c'})[code]||code;
 const target=document.querySelector('canvas')||window;target.focus?.({preventScroll:true});
 target.dispatchEvent(new KeyboardEvent('keydown',{code,key,bubbles:true,cancelable:true}));
 setTimeout(()=>target.dispatchEvent(new KeyboardEvent('keyup',{code,key,bubbles:true,cancelable:true})),25)
}
function lookDelta(e,state){
 const scale=720/Math.max(280,Math.min(innerWidth,innerHeight))*prefs.sensitivity;
 dx=Math.max(-260,Math.min(260,dx+(e.clientX-state.x)*scale));
 dy=Math.max(-260,Math.min(260,dy+(e.clientY-state.y)*scale*(prefs.invert?-1:1)));
 state.x=e.clientX;state.y=e.clientY;
}
function applyPosition(k,el){
 const p=prefs.positions[k];el.style.left=p?(p[0]*100)+'%':'';el.style.top=p?(p[1]*100)+'%':'';
 el.style.right=p?'auto':'';el.style.bottom=p?'auto':'';el.style.transform=p?'translate(-50%,-50%)':'';
}
function applyPrefs(){
 if(!root)return;lastGeometry='';
 root.style.setProperty('--hmt-scale',prefs.scale);
 root.style.setProperty('--hmt-opacity',prefs.opacity);
 for(const [k,e] of widgets)applyPosition(k,e);
 widgets.get('zoom').style.display=prefs.zoom||layoutEdit?'grid':'none';
 stick.classList.toggle('floating',prefs.floating);
}
function positionWidget(id,b){widgets.set(id,b);applyPosition(id,b)}
function dragWidget(id,el,e){
 const r=el.getBoundingClientRect(),pad=Math.min(r.width,r.height)*.5;
 const x=Math.max(pad,Math.min(innerWidth-pad,e.clientX)),y=Math.max(pad,Math.min(innerHeight-pad,e.clientY));
 prefs.positions[id]=[x/innerWidth,y/innerHeight];applyPosition(id,el);
}
function hold(parent,id,label,bit,opts={}){
 const b=button(parent,id,label,'hmt-'+id);positionWidget(id,b);
 let p=null;
 bind(b,e=>{
  if(p&&active.has(p.id))return false;p={id:e.pointerId,x:e.clientX,y:e.clientY,start:performance.now()};
  if(layoutEdit){dragWidget(id,b,e);return true;}
  if(!playing||configOpen)return false;
  b.dataset.held='';
  const toggles=id==='sprint'&&prefs.sprintToggle||id==='down'&&prefs.sneakToggle&&!flight;
  p.toggle=toggles;
  if(toggles){if(id==='sprint')sprint=!sprint;else sneak=!sneak;if(id==='sprint'?sprint:sneak){held|=bit;pulse|=bit}else held&=~bit;}
  else {held|=bit;pulse|=bit}
  return true;
 },e=>{if(!p)return;if(layoutEdit)dragWidget(id,b,e);else if(opts.aim)lookDelta(e,p)},(_e,complete)=>{
  if(layoutEdit){save();p=null;return;}
  if(!p?.toggle){held&=~bit;if(!complete)pulse&=~bit;}
  if(!complete&&p?.toggle){if(id==='sprint')sprint=false;else sneak=false;held&=~bit;pulse&=~bit;}
  if(!(id==='sprint'&&sprint||id==='down'&&sneak&&!flight))delete b.dataset.held;
  p=null;
 });
 return b
}
function tap(parent,id,label,handler,cls=''){
 const b=button(parent,id,label,cls+' hmt-'+id);positionWidget(id,b);
 let drag=false;
 bind(b,e=>{if(layoutEdit){drag=true;dragWidget(id,b,e);}return true},e=>{if(drag)dragWidget(id,b,e)},(_e,done)=>{if(drag){save();drag=false;}else if(done)handler();});
 return b
}
function edit(send=false){
 if(!editor||layoutEdit||configOpen)return;
 editor.hidden=false;editor.style.display='flex';editor.dataset.send=String(send);editor.dataset.replace=String(!send&&titleField);
 editor.querySelector('[type=submit]').textContent=send?'Send':titleField?'Replace':'Insert';
 editor.querySelector('[aria-label="Toggle insert or replace"]').style.display=!send&&titleField?'block':'none';
 editor.elements.text.value='';editor.elements.text.focus();
}
function closeEditor(){if(!editor)return;editor.elements.text.blur();editor.hidden=true;editor.style.display='none';document.querySelector('canvas')?.focus({preventScroll:true})}
function openConfig(){
 if(layoutEdit)return;mobileClear();if(playing)enqueue('pause');configOpen=true;controlsMenu.hidden=false;controlsMenu.style.display='flex';closeEditor()
}
function closeConfig(){configOpen=false;controlsMenu.hidden=true;controlsMenu.style.display='none';save()}
function create(){
 root=make(document.body,'div','hmt-root');root.id='horizon-mobile-root';
 const style=make(root,'style');style.textContent=`
 .hmt-root{position:fixed;inset:0;pointer-events:none;z-index:30;touch-action:none;--hmt-scale:1;--hmt-opacity:.65;--hmt-size:calc(clamp(43px,8.5vmin,76px)*var(--hmt-scale));font:14px system-ui;color:#fff;user-select:none;-webkit-user-select:none}
 .hmt-hud,.hmt-look,.hmt-stick-zone,.hmt-hotbar{position:absolute;touch-action:none}
 .hmt-hud{inset:0;pointer-events:none}.hmt-look{inset:0;pointer-events:auto}
 .hmt-btn{box-sizing:border-box;position:absolute;display:grid;place-items:center;pointer-events:auto;touch-action:none;width:var(--hmt-size);height:var(--hmt-size);padding:0;color:rgba(255,255,255,.92);background:rgba(35,35,35,var(--hmt-opacity));border:2px solid rgba(255,255,255,.62);border-radius:8%;box-shadow:inset 0 0 0 2px #0005,0 1px 3px #0004;outline:none}
 .hmt-btn svg{width:64%;height:64%;filter:drop-shadow(1px 1px #0008);pointer-events:none}.hmt-btn[data-held]{background:rgba(180,180,180,.7);border-color:#fff;color:#fff}
 .hmt-stick-zone{bottom:var(--hmt-lift,42px);left:max(12px,env(safe-area-inset-left));width:calc(var(--hmt-size)*2.6);height:calc(var(--hmt-size)*2.6);pointer-events:auto;border-radius:50%;border:2px solid #fff8;background:rgba(26,26,26,calc(var(--hmt-opacity)*.56));box-sizing:border-box}
 .hmt-stick-zone.floating{border-color:transparent;background:transparent}.hmt-stick-zone.floating-active{border-color:#fffa;background:rgba(26,26,26,.42)}
 .hmt-thumb{position:absolute;inset:30%;border:2px solid #fffc;border-radius:12%;background:rgba(165,165,165,.65);box-shadow:inset 0 0 0 2px #3338;pointer-events:none}
 .hmt-stick-zone.floating:not(.floating-active) .hmt-thumb{visibility:hidden}.hmt-hotbar{pointer-events:auto;z-index:5}
 .hmt-sprint{left:max(18px,env(safe-area-inset-left));bottom:calc(var(--hmt-lift,42px) + var(--hmt-size)*2.8)}
 .hmt-jump{right:max(12px,env(safe-area-inset-right));bottom:calc(var(--hmt-lift,42px) + var(--hmt-size)*1.12)}
 .hmt-down{right:max(12px,env(safe-area-inset-right));bottom:var(--hmt-lift,42px)}
 .hmt-attack{right:calc(max(12px,env(safe-area-inset-right)) + var(--hmt-size)*1.22);bottom:calc(var(--hmt-lift,42px) + var(--hmt-size)*1.52)}
 .hmt-use{right:max(12px,env(safe-area-inset-right));bottom:calc(var(--hmt-lift,42px) + var(--hmt-size)*2.24)}
 .hmt-zoom{right:calc(max(12px,env(safe-area-inset-right)) + var(--hmt-size)*1.22);bottom:calc(var(--hmt-lift,42px) + var(--hmt-size)*.35)}
 .hmt-top{width:calc(var(--hmt-size)*.65);height:calc(var(--hmt-size)*.60);top:max(8px,env(safe-area-inset-top));padding:0}
 .hmt-chat{left:calc(50% - var(--hmt-size)*.75)}.hmt-pause{left:calc(50% + var(--hmt-size)*.08)}
 .hmt-full{left:max(8px,env(safe-area-inset-left));}.hmt-gear{right:max(8px,env(safe-area-inset-right))}
 .hmt-inv{width:calc(var(--hmt-size)*.85);height:calc(var(--hmt-size)*.65);padding:0;z-index:6}
 .hmt-back,.hmt-keyboard{width:50px;height:40px;padding:0;right:max(8px,env(safe-area-inset-right));bottom:max(8px,env(safe-area-inset-bottom))}
 .hmt-keyboard{bottom:calc(max(8px,env(safe-area-inset-bottom)) + 48px)}
 .hmt-panel{position:absolute;inset:0;display:none;align-items:center;justify-content:center;flex-direction:column;pointer-events:auto;background:#0009;touch-action:pan-y;z-index:10}
 .hmt-card{background:#242424;color:#fff;padding:16px;box-shadow:0 0 0 2px #777;max-height:85dvh;overflow:auto;width:min(400px,90vw);touch-action:pan-y}
 .hmt-card h2{margin:0 0 12px;font-size:18px}.hmt-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:7px 0}.hmt-row input{min-width:0;max-width:45%;accent-color:#83be62}.hmt-card button,.hmt-layout-done,.hmt-editor button{background:#4b4b4b;color:white;border:2px solid #888;padding:9px 14px;font:inherit;pointer-events:auto}
 .hmt-card button{margin:4px 4px 0 0}.hmt-layout-done{position:absolute;left:50%;top:12%;transform:translateX(-50%);z-index:20;display:none}
 .hmt-editor{position:absolute;left:8px;right:8px;bottom:max(8px,env(safe-area-inset-bottom));display:none;pointer-events:auto;gap:6px;padding:8px;background:#1a1a1a;z-index:15}.hmt-editor input{flex:1;min-width:0;font:16px system-ui;padding:8px}
 `;
 hud=make(root,'div','hmt-hud');lookSurface=make(hud,'div','hmt-look');
 bind(lookSurface,e=>{if(layoutEdit||!playing||configOpen||look)return false;look={id:e.pointerId,x:e.clientX,y:e.clientY};return true},e=>{if(look?.id===e.pointerId)lookDelta(e,look)},e=>{if(look?.id===e.pointerId)look=null});
 stick=make(hud,'div','hmt-stick-zone');stick.setAttribute('aria-label','Move joystick');positionWidget('stick',stick);thumb=make(stick,'div','hmt-thumb');
 function steer(e){let r=stick.getBoundingClientRect(),R=r.width*.37;
  const x=(e.clientX-move.x)/R,y=(e.clientY-move.y)/R,m=Math.hypot(x,y),norm=Math.max(1,m);
  const a=Math.max(0,Math.min(1,(m-.13)/.87));
  ax=m>0?-x/m*a:0;ay=m>0?-y/m*a:0;
  thumb.style.translate=(x*R/norm)+'px '+(y*R/norm)+'px';
 }
 bind(stick,e=>{if(move)return false;if(layoutEdit){move={id:e.pointerId};dragWidget('stick',stick,e);return true;}
  if(!playing||configOpen)return false;const r=stick.getBoundingClientRect();move={id:e.pointerId,x:r.left+r.width/2,y:r.top+r.height/2};
  if(prefs.floating){move.x=e.clientX;move.y=e.clientY;stick.classList.add('floating-active');thumb.style.left=(e.clientX-r.left-r.width*.2)+'px';thumb.style.top=(e.clientY-r.top-r.height*.2)+'px';thumb.style.right='auto';thumb.style.bottom='auto';thumb.style.width='40%';thumb.style.height='40%'}
  steer(e);return true;
 },e=>{if(layoutEdit)dragWidget('stick',stick,e);else if(move)steer(e)},()=>{if(layoutEdit)save();move=null;ax=ay=0;thumb.style.translate='0px 0px';for(const k of ['left','top','right','bottom','width','height'])thumb.style[k]='';stick.classList.remove('floating-active')});
 hold(hud,'sprint','Sprint',32);hold(hud,'jump','Jump / Fly up',16,{aim:true});hold(hud,'down','Sneak / Fly down',64,{aim:true});
 hold(hud,'attack','Attack / Mine',128,{aim:true});hold(hud,'use','Use / Place',256,{aim:true});hold(hud,'zoom','Zoom',512,{aim:true});
 hotbar=make(hud,'div','hmt-hotbar');hotbar.setAttribute('aria-label','Select hotbar slot');
 function getSlot(e){const r=hotbar.getBoundingClientRect();return Math.max(0,Math.min(8,Math.floor((e.clientX-r.left)/r.width*9)))}
 bind(hotbar,e=>{if(!playing||layoutEdit||hotTouch)return false;const slot=getSlot(e);hotTouch={id:e.pointerId,slot};enqueue('slot:'+slot);hotTimer=setTimeout(()=>{if(hotTouch?.id===e.pointerId&&playing)enqueue('drop')},650);return true},
 e=>{if(!hotTouch)return;const slot=getSlot(e);if(slot!==hotTouch.slot){clearTimeout(hotTimer);hotTimer=null;hotTouch.slot=slot;enqueue('slot:'+slot)}},clearHot);
 tap(hud,'inv','Inventory',()=>enqueue('inventory'));
 tap(hud,'chat','Chat',()=>{enqueue('chat');edit(true)},'hmt-top');
 tap(hud,'pause','Pause',()=>enqueue('pause'),'hmt-top');
 tap(hud,'full','Fullscreen',async()=>{try{if(document.fullscreenElement)await document.exitFullscreen();else await document.documentElement.requestFullscreen?.()}catch{}},'hmt-top');
 tap(hud,'gear','Touch controls',openConfig,'hmt-top');
 menuFull=button(root,'full','Fullscreen','hmt-top hmt-full');menuFull.addEventListener('click',async()=>{try{if(document.fullscreenElement)await document.exitFullscreen();else await document.documentElement.requestFullscreen?.()}catch{}});
 menuGear=button(root,'gear','Touch controls','hmt-top hmt-gear');menuGear.addEventListener('click',openConfig);
 const back=button(root,'back','Back','hmt-back');back.id='horizon-mobile-back';back.addEventListener('click',()=>{if(!editor.hidden)closeEditor();else if(configOpen)closeConfig();else enqueue('back')});
 keyboard=button(root,'keyboard','Keyboard','hmt-keyboard');keyboard.id='horizon-mobile-keyboard';keyboard.addEventListener('click',()=>edit(false));
 controlsMenu=make(root,'div','hmt-panel');controlsMenu.hidden=true;let card=make(controlsMenu,'section','hmt-card');make(card,'h2','','Touch Controls');
 function row(label,k,type,min,max,step){let l=make(card,'label','hmt-row',label);let input=make(l,'input');input.type=type;if(type==='range'){input.min=min;input.max=max;input.step=step;input.value=prefs[k]}else input.checked=prefs[k];input.dataset.option=k;input.addEventListener('input',()=>{prefs[k]=type==='range'?Number(input.value):input.checked;applyPrefs();save()})}
 row('Button size','scale','range',.6,1.5,.05);row('Opacity','opacity','range',.25,1,.05);row('Look sensitivity','sensitivity','range',.5,2,.05);row('Floating joystick','floating','checkbox');row('Toggle sprint','sprintToggle','checkbox');row('Toggle sneak','sneakToggle','checkbox');row('Invert vertical look','invert','checkbox');row('Show zoom button','zoom','checkbox');
 let custom=make(card,'button','','Customize layout');custom.addEventListener('click',()=>{closeConfig();layoutEdit=true;layoutDone.style.display='block';applyPrefs()});
 let reset=make(card,'button','','Reset');reset.addEventListener('click',()=>{prefs={...defaults,positions:{}};for(const input of card.querySelectorAll('input')){let k=input.dataset.option;if(input.type==='range')input.value=prefs[k];else input.checked=prefs[k]}applyPrefs();save()});
 let done=make(card,'button','','Done');done.addEventListener('click',closeConfig);
 layoutDone=make(root,'button','hmt-layout-done','Done · drag controls to move');layoutDone.addEventListener('click',()=>{layoutEdit=false;layoutDone.style.display='none';applyPrefs();save()});
 editor=make(root,'form','hmt-editor');editor.hidden=true;editor.id='horizon-mobile-editor';let field=make(editor,'input');field.name='text';field.type='text';field.maxLength=1024;field.autocomplete='off';field.autocapitalize='off';field.enterKeyHint='done';
 let submit=make(editor,'button','','Done');submit.type='submit';let alt=make(editor,'button','','Insert');alt.type='button';alt.setAttribute('aria-label','Toggle insert or replace');
 alt.addEventListener('click',()=>{let replace=editor.dataset.replace!=='true';editor.dataset.replace=String(replace);submit.textContent=replace?'Replace':'Insert';alt.textContent=replace?'Insert':'Replace';field.focus()});
 let cancel=make(editor,'button','','×');cancel.type='button';cancel.addEventListener('click',closeEditor);
 editor.addEventListener('submit',e=>{e.preventDefault();let value=field.value;if(editor.dataset.replace==='true')enqueue('replace:'+value);else if(value)enqueue('text:'+value);if(editor.dataset.send==='true')enqueue('submit');closeEditor()});
 window.addEventListener('blur',mobileClear);document.addEventListener('visibilitychange',()=>{if(document.hidden)mobileClear()});window.addEventListener('pagehide',mobileClear);
 window.addEventListener('resize',()=>{lastGeometry='';if(editor.hidden)mobileClear()});
 document.addEventListener('contextmenu',e=>{if(root.contains(e.target))e.preventDefault()});
 document.addEventListener('pointerup',e=>{if(e.pointerType==='touch'&&e.target===document.querySelector('canvas')&&!playing&&editor.hidden){setTimeout(()=>{if(textWanted&&!playing&&editor.hidden&&!configOpen&&!layoutEdit)edit(false)},60)}},true);
 applyPrefs();
}
function updateBar(gw,gh){
 const cv=document.querySelector('canvas');if(!cv||!(gw>180&&gh>22))return;
 const r=cv.getBoundingClientRect(),key=[r.left,r.top,r.width,r.height,gw,gh].join(',');if(lastGeometry===key)return;lastGeometry=key;
 const x=r.left+(Math.floor(gw/2)-91)/gw*r.width,y=r.top+(gh-22)/gh*r.height,w=182/gw*r.width,h=22/gh*r.height;
 css(hotbar,{left:x+'px',top:Math.max(0,y-3)+'px',width:w+'px',height:(h+3)+'px'});
 root.style.setProperty('--hmt-lift',Math.max(18,innerHeight-y+10)+'px');
 const inv=widgets.get('inv');if(!prefs.positions.inv){css(inv,{left:Math.min(innerWidth-54,Math.max(5,x+w+4))+'px',top:Math.max(0,y-17)+'px'});if(x+w>innerWidth-58){css(inv,{left:Math.max(8,x+w-52)+'px',top:Math.max(4,y-42)+'px'})}}
}
export function horizon_mobile_poll(play,text,title,gw,gh,flying){
 const on=mobileOn();titleField=title;textWanted=text;if(flight!==flying&&sneak){sneak=false;held&=~64;pulse&=~64;if(widgets.get('down'))delete widgets.get('down').dataset.held}flight=flying;
 const cv=document.querySelector('canvas');
 if(cv){if(on||!play){if(!cv.dataset.horizonTouchActionSaved)cv.dataset.horizonTouchActionSaved=cv.style.touchAction||'auto';cv.style.touchAction='none';}else if(cv.dataset.horizonTouchActionSaved){cv.style.touchAction=cv.dataset.horizonTouchActionSaved;delete cv.dataset.horizonTouchActionSaved;}}
 if(!on&&!root&&!prev&&!prevAx&&!prevAy)return '';
 if(on&&!root)create();
 if(root){
  if(playing&&!play){let queued=actions.splice(0);mobileClear();actions.push(...queued.filter(x=>x.startsWith('text:')||x.startsWith('replace:')||x==='submit'))}
  root.style.display=on?'block':'none';hud.style.display=on&&(play&&!configOpen||layoutEdit)?'block':'none';
  document.getElementById('horizon-mobile-back').style.display=on&&!play&&!configOpen&&!layoutEdit?'grid':'none';
  keyboard.style.display=on&&!play&&text&&editor.hidden&&!configOpen&&!layoutEdit?'grid':'none';
  menuFull.style.display=menuGear.style.display=on&&!play&&!configOpen&&!layoutEdit?'grid':'none';
  if(on&&(play||layoutEdit))updateBar(gw,gh);
 }
 playing=play;let follow=actions.shift()||'';
 if(!on||!play||configOpen||layoutEdit){ax=ay=0;held=pulse=dx=dy=0}
 if(!held&&!pulse&&!prev&&!dx&&!dy&&!ax&&!ay&&!prevAx&&!prevAy&&!follow)return '';
 const now=held|pulse;const out=now+','+dx+','+dy+','+ax+','+ay+'\n'+follow;
 prev=now;prevAx=ax;prevAy=ay;pulse=dx=dy=0;return out
}
'''
def replace(s,a,b):
    if s.count(a)!=1: raise RuntimeError(f'anchor expected exactly once: {a[:100]} / got {s.count(a)}')
    return s.replace(a,b,1)
p=root/'crates/horizon-os/src/web.rs'
s=p.read_text()
a=s.index('let choice;')
b=s.index('export function horizon_download',a)
s=s[:a]+WEB_JS+'\n'+s[b:]
s=replace(s,'fn horizon_mobile_poll(play: bool, text: bool, title: bool) -> String;', 'fn horizon_mobile_poll(play: bool, text: bool, title: bool, gw: f32, gh: f32, flying: bool) -> String;')
s=replace(s,'pub fn mobile_poll(play:bool,text:bool,title:bool)->String {horizon_mobile_poll(play,text,title)}','pub fn mobile_poll(play:bool,text:bool,title:bool,gw:f32,gh:f32,flying:bool)->String {horizon_mobile_poll(play,text,title,gw,gh,flying)}')
p.write_text(s)
p=root/'crates/horizon-client/src/game.rs'
s=p.read_text()
s=replace(s,'    mobile_held: u16,','    mobile_held: u16,\n    #[cfg(target_arch="wasm32")]\n    mobile_move: [f32;2],\n    #[cfg(target_arch="wasm32")]\n    mobile_menu_pending: Option<(Instant,winit::dpi::PhysicalPosition<f64>,bool)>,')
s=replace(s,'            mobile_held: 0,','            mobile_held: 0,\n            #[cfg(target_arch="wasm32")]\n            mobile_move: [0.0;2],\n            #[cfg(target_arch="wasm32")]\n            mobile_menu_pending: None,')
s=replace(s,'        let data=horizon_os::web::mobile_poll(play,text,self.title.is_some());','''        let (gw,gh)=self.gui_size();
        let flying=self.player.as_ref().is_some_and(|p|p.flying);
        let data=horizon_os::web::mobile_poll(play,text,self.title.is_some(),gw,gh,flying);
        if !play {self.mobile_move=[0.0;2];}''')
s=replace(s,'        let dy=vals.next().and_then(|x|x.parse::<f64>().ok()).unwrap_or_default();','''        let dy=vals.next().and_then(|x|x.parse::<f64>().ok()).unwrap_or_default();
        let axis=|v:Option<&str>| v.and_then(|x|x.parse::<f32>().ok()).filter(|v|v.is_finite()).unwrap_or_default().clamp(-1.0,1.0);
        let (left,forward)=(axis(vals.next()),axis(vals.next()));
        let len=left.hypot(forward).max(1.0);
        self.mobile_move=if play {[left/len,forward/len]}else{[0.0;2]};''')
s=replace(s,'[KeyCode::KeyW,KeyCode::KeyA,KeyCode::KeyS,KeyCode::KeyD,KeyCode::Space,KeyCode::ControlLeft,KeyCode::ShiftLeft].into_iter()', '[KeyCode::KeyW,KeyCode::KeyA,KeyCode::KeyS,KeyCode::KeyD,KeyCode::Space].into_iter()')
s=replace(s,'        for (bit,button) in [(128,MouseButton::Left),(256,MouseButton::Right)] {','''        // Mobile has its own hold/toggle switch; do not flip Java's keyboard toggle latch twice.
        for (bit,key) in [(32,KeyCode::ControlLeft),(64,KeyCode::ShiftLeft)]{
            if held&bit!=0 {self.keys.press(key,Source::Agent);}
            else if prev&bit!=0 {self.keys.release(&key,Source::Agent);}
        }
        for (bit,button) in [(128,MouseButton::Left),(256,MouseButton::Right)] {''')
s=replace(s,'        } else {\n            match command {\n                "slot-" if play=>self.hotbar_step(false),','''        } else if let Some(slot)=command.strip_prefix("slot:").and_then(|s|s.parse::<usize>().ok()).filter(|s|*s<9) {
            if play {
                if self.spectator(){self.spectator_hotbar_key(slot as i32);}
                else{self.hotbar_presses.push(slot);}
            }
        } else {
            match command {
                "drop" if play && !self.spectator()=>{self.select_queued_hotbar();self.drop_held(false);},
                "slot-" if play=>self.hotbar_step(false),''')
s=replace(s,'                    let phase=t.phase;\n                    if terminal||!menu{self.mobile_touch=None;}','''                    let phase=t.phase;
                    // In containers use touch-native gestures: tap=pick/place, drag=spread/move,
                    // long stationary press=right-click/split. Native inventory handlers still
                    // own every slot, stack and remote packet; no browser copy of inventory.
                    if menu && (matches!(self.screen,Screen::Inventory|Screen::Creative)||self.mobile_menu_pending.is_some()){
                        if phase==TouchPhase::Started{
                            self.mobile_menu_pending=Some((Instant::now(),position,false));
                            self.handle_window_event_inner(event_loop,WindowEvent::CursorMoved{device_id,position});
                        }else if let Some((started,origin,mut dragging))=self.mobile_menu_pending.take(){
                            if phase==TouchPhase::Moved{
                                let (gw,_)=self.gui_size();
                                let scale=self.renderer.as_ref().map_or(1.0,|r|f64::from(r.config.width)/f64::from(gw.max(1.0)));
                                if !dragging&&(position.x-origin.x).hypot(position.y-origin.y)>6.0*scale{
                                    dragging=true;
                                    self.handle_window_event_inner(event_loop,WindowEvent::CursorMoved{device_id,position:origin});
                                    self.handle_window_event_inner(event_loop,WindowEvent::MouseInput{device_id,state:ElementState::Pressed,button:MouseButton::Left});
                                }
                                self.handle_window_event_inner(event_loop,WindowEvent::CursorMoved{device_id,position});
                                self.mobile_menu_pending=Some((started,origin,dragging));
                            }else if terminal{
                                self.handle_window_event_inner(event_loop,WindowEvent::CursorMoved{device_id,position});
                                if dragging{
                                    self.handle_window_event_inner(event_loop,WindowEvent::MouseInput{device_id,state:ElementState::Released,button:MouseButton::Left});
                                }else if phase==TouchPhase::Ended{
                                    let button=if started.elapsed().as_millis()>=500{MouseButton::Right}else{MouseButton::Left};
                                    self.handle_window_event_inner(event_loop,WindowEvent::MouseInput{device_id,state:ElementState::Pressed,button});
                                    self.handle_window_event_inner(event_loop,WindowEvent::MouseInput{device_id,state:ElementState::Released,button});
                                }
                            }
                        }
                        if terminal{self.mobile_touch=None;}
                        return;
                    }
                    if terminal||!menu{self.mobile_touch=None;self.mobile_menu_pending=None;}''')
s=replace(s,'                self.mobile_touch = None;','                self.mobile_touch = None;\n                self.mobile_menu_pending = None;\n                self.mobile_move = [0.0;2];')
p.write_text(s)
p=root/'crates/horizon-client/src/game/interface/play_input.rs'
s=p.read_text()
s=replace(s,'    pub(super) fn input_move(&self) -> Option<[f32; 2]> {\n        match &self.input_source {','''    pub(super) fn input_move(&self) -> Option<[f32; 2]> {
        #[cfg(target_arch="wasm32")]
        if self.mobile_move != [0.0;2] && self.screen==Screen::Playing && !self.input_source_muted() {return Some(self.mobile_move);}
        match &self.input_source {''')
s=replace(s,'    pub(super) fn input_move_for_tick(&self, external_server: bool) -> TickMove {\n        self.pad_move_for_tick(external_server)','''    pub(super) fn input_move_for_tick(&self, external_server: bool) -> TickMove {
        #[cfg(target_arch="wasm32")]
        if self.mobile_move != [0.0;2] && !self.input_source_muted() {
            let keys=horizon_client::gamepad::eight_direction_keys(self.mobile_move);
            if external_server {
                return (horizon_client::gamepad::heading(keys),false,Some(keys).filter(|k|*k!=[false;4]));
            }
            return (Some(self.mobile_move),true,Some(keys));
        }
        self.pad_move_for_tick(external_server)''')
s=replace(s,'    pub(super) fn input_holds(&self, mapping: &str) -> bool {\n        match &self.input_source {','''    pub(super) fn input_holds(&self, mapping: &str) -> bool {
        #[cfg(target_arch="wasm32")]
        if (mapping=="key.sprint" && self.mobile_held&32!=0)||(mapping=="key.sneak" && self.mobile_held&64!=0){return true;}
        match &self.input_source {''')
s=replace(s,'        let [forward, backward, left, right] = match &self.input_source {','''        #[cfg(target_arch="wasm32")]
        if self.mobile_move != [0.0;2] {
            let [forward,backward,left,right]=horizon_client::gamepad::eight_direction_keys(self.mobile_move);
            if match key{KeyCode::KeyW=>forward,KeyCode::KeyS=>backward,KeyCode::KeyA=>left,KeyCode::KeyD=>right,_=>false}{return true;}
        }
        let [forward, backward, left, right] = match &self.input_source {''')
p.write_text(s)
print('Installed native mobile touch overhaul')
