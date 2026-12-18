// Review shell: browse by direction or compare one screen across all of them. Shortlist persists locally.
const ORDER=['Welcome','Chat','Flights','Approval','Sign-in','Voice','Search','Settings'];
const store={get(k,d){try{return JSON.parse(localStorage.getItem(k))??d}catch(e){return d}},set(k,v){try{localStorage.setItem(k,JSON.stringify(v))}catch(e){}}};
const state={view:store.get('hm-view','style'),screen:store.get('hm-screen','Chat'),mode:store.get('hm-mode','auto'),only:false,picks:new Set(store.get('hm-picks',[])),flip:store.get('hm-flip',{})};
const root=document.getElementById('review');
const nightFor=s=>state.mode==='day'?false:state.mode==='night'?true:(state.flip[s.id]?!s.night:!!s.night);
const seg=(act,opts,cur)=>`<div class="rv-seg" role="group">${opts.map(([v,l])=>`<button data-act="${act}" data-v="${v}" class="${v===cur?'on':''}" aria-pressed="${v===cur}">${l}</button>`).join('')}</div>`;
const star=s=>`<button class="rv-pick${state.picks.has(s.id)?' on':''}" data-act="pick" data-v="${s.id}" aria-pressed="${state.picks.has(s.id)}">${icon('heart',15)}<span>${state.picks.has(s.id)?'Shortlisted':'Shortlist'}</span></button>`;

function render(){
 const list=styles.filter(s=>!state.only||state.picks.has(s.id));
 const top=`<header class="rv-top"><div class="rv-brand"><b>Hermes</b><span>Sixteen directions for a one-thread phone app</span></div>
  <div class="rv-ctrls">${seg('view',[['style','By direction'],['screen','By screen']],state.view)}
  ${seg('mode',[['auto','As designed'],['day','Light'],['night','Dark']],state.mode)}
  <button class="rv-btn${state.only?' on':''}" data-act="only" aria-pressed="${state.only}">Shortlist only · ${state.picks.size}</button>
  <button class="rv-btn" data-act="copy">${icon('copy',14)} Copy shortlist</button></div>
  ${state.view==='screen'?`<nav class="rv-screens">${ORDER.map(p=>`<button data-act="screen" data-v="${p}" class="${p===state.screen?'on':''}">${p}</button>`).join('')}</nav>`:''}</header>`;
 const intro=`<section class="rv-intro"><p>Every direction tells the same Friday: a Mumbai to Delhi flight, a reply to Priya and a sign-in Hermes can’t do alone. Compare how each one carries real content, then shortlist the ones you’d open every day.</p>
  <p class="rv-refs">Drawn from Instinct’s quiet thread, Poke’s warmth, Muse’s inline cards and Raksha T’s sentence actions, glass dials and immersive replies (10 Sentence, 12 Lumen, 13 Verbatim). 16 combines Sentence and Ink.</p></section>`;
 let body='';
 if(!list.length)body=`<p class="rv-empty">Nothing shortlisted yet. Tap the heart on any direction.</p>`;
 else if(state.view==='style')body=list.map(s=>`<section class="rv-style" id="s${s.id}">
  <div class="rv-meta"><span class="rv-n">${num(s.id)}</span><h2>${s.name}</h2><p>${s.note}</p>
  <div class="rv-tags"><span>${s.font}</span><span>${look(s).card} cards</span><span>${s.night?'Dark first':'Light first'}</span></div>
  <div class="rv-acts">${star(s)}${state.mode==='auto'?`<button class="rv-btn sm" data-act="flip" data-v="${s.id}">${icon(nightFor(s)?'light':'moon',14)} ${nightFor(s)?'Light':'Dark'}</button>`:''}</div></div>
  <div class="rv-row">${ORDER.map(p=>`<figure>${phone(s,p,nightFor(s))}<figcaption>${p}</figcaption></figure>`).join('')}</div></section>`).join('');
 else body=`<div class="rv-grid">${list.map(s=>`<figure>${phone(s,state.screen,nightFor(s))}<figcaption><span><b>${num(s.id)}</b> ${s.name}</span>${star(s)}</figcaption></figure>`).join('')}</div>`;
 root.innerHTML=top+intro+body;
}
function notice(t){const n=document.getElementById('notice');n.textContent=t;n.classList.add('show');clearTimeout(notice.t);notice.t=setTimeout(()=>n.classList.remove('show'),1800)}
function copy(text){
 const done=()=>notice('Shortlist copied');
 if(navigator.clipboard&&window.isSecureContext)navigator.clipboard.writeText(text).then(done,fallback);else fallback();
 function fallback(){const a=document.createElement('textarea');a.value=text;document.body.appendChild(a);a.select();try{document.execCommand('copy');done()}catch(e){notice(text)}a.remove()}
}
document.addEventListener('click',e=>{
 const b=e.target.closest('button');if(!b)return;
 const act=b.dataset.act,v=b.dataset.v;
 if(act){
  if(act==='view'){state.view=v;store.set('hm-view',v)}
  if(act==='mode'){state.mode=v;store.set('hm-mode',v)}
  if(act==='screen'){state.screen=v;store.set('hm-screen',v)}
  if(act==='only')state.only=!state.only;
  if(act==='pick'){const id=+v;state.picks.has(id)?state.picks.delete(id):state.picks.add(id);store.set('hm-picks',[...state.picks])}
  if(act==='flip'){state.flip[v]=!state.flip[v];store.set('hm-flip',state.flip)}
  if(act==='copy'){const p=styles.filter(s=>state.picks.has(s.id));return copy(p.length?'Hermes shortlist: '+p.map(s=>num(s.id)+' '+s.name).join(', '):'Hermes shortlist: none yet')}
  const y=window.scrollY;render();window.scrollTo(0,y);return;
 }
 // Small in-phone interactions so the cards feel real.
 const ph=b.closest('.phone');if(!ph)return;
 if(b.matches('.opt')){b.parentElement.querySelectorAll('.opt').forEach(o=>o.classList.toggle('on',o===b));const t=b.querySelector('.o-time b').textContent,price=b.querySelector('.o-price').textContent;
  const total=ph.querySelector('.g-foot b');if(total)total.textContent=price;const d=ph.querySelector('.cp-text');if(d)d.textContent='Book the '+t+' flight, Saver';}
 else if(b.parentElement.matches('.seg'))b.parentElement.querySelectorAll('button').forEach(o=>o.classList.toggle('on',o===b));
 else if(b.matches('.tg'))b.classList.toggle('on');
 else if(b.matches('.pri')&&ph.dataset.page==='Approval'){const c=b.closest('.card');c.classList.add('sent');b.innerHTML=icon('check',15)+' Sent';b.previousElementSibling.remove()}
 else if(b.dataset.go&&state.view==='style'){const t=document.querySelector(`#s${styles.find(s=>s.name===ph.dataset.style).id} [data-page="${b.dataset.go}"]`);if(t)t.scrollIntoView({behavior:'smooth',inline:'center',block:'nearest'})}
});
render();
