// Blind A/B: for each screen, the favourite stays on and meets the next challenger.
const CFG=typeof AB==='object'?AB:{};
const CONTENDERS=CFG.ids||[1,3,10,15,16];
const SCREENS=CFG.screens||['Chat','Flights','Approval','Welcome','Sign-in','Voice','Search','Settings'];
const KEY=CFG.key||'hm-ab-v1';
const byId=id=>styles.find(s=>s.id===id);
const shuffle=a=>{a=a.slice();for(let i=a.length-1;i>0;i--){const j=Math.floor(Math.random()*(i+1));[a[i],a[j]]=[a[j],a[i]]}return a};
function fresh(){
 const screens={};
 for(const p of SCREENS){const q=shuffle(CONTENDERS);screens[p]={queue:q,champ:q[0],next:1,flip:Math.random()<.5,log:[],done:false}}
 return {screens,cur:SCREENS[0],night:false,blind:true,undo:[]};
}
function load(){try{const s=JSON.parse(localStorage.getItem(KEY));if(s&&s.screens&&SCREENS.every(p=>s.screens[p]))return s}catch(e){}return fresh()}
let st=load();
const save=()=>{try{localStorage.setItem(KEY,JSON.stringify(st))}catch(e){}};
const root=document.getElementById('review');
const total=SCREENS.length*(CONTENDERS.length-1);
const played=()=>SCREENS.reduce((n,p)=>n+st.screens[p].log.length,0);
const label=id=>byId(id).short||`${num(id)} ${byId(id).name}`;

function pair(p){const sc=st.screens[p];const ch=sc.queue[sc.next];return sc.flip?[ch,sc.champ]:[sc.champ,ch]}
function pick(choice){ // 'a' | 'b' | 'tie'
 const p=st.cur,sc=st.screens[p];if(sc.done)return;
 st.undo.push(JSON.stringify({p,sc}));if(st.undo.length>60)st.undo.shift();
 const [a,b]=pair(p);
 const win=choice==='a'?a:choice==='b'?b:sc.champ;
 sc.log.push({a,b,win,tie:choice==='tie'});
 sc.champ=win;sc.next++;sc.flip=Math.random()<.5;
 if(sc.next>=sc.queue.length){sc.done=true;const nxt=SCREENS.find(x=>!st.screens[x].done);notice(`${p}: ${st.blind?'done':label(win)+' wins'}`);if(nxt)st.cur=nxt}
 save();render();
}
function undo(){const u=st.undo.pop();if(!u)return;const {p,sc}=JSON.parse(u);st.screens[p]=sc;st.cur=p;save();render()}

function tally(){
 const t=Object.fromEntries(CONTENDERS.map(id=>[id,{wins:0,games:0,screens:[]}]));
 for(const p of SCREENS){const sc=st.screens[p];
  for(const m of sc.log){t[m.a].games++;t[m.b].games++;if(!m.tie)t[m.win].wins++}
  if(sc.done)t[sc.champ].screens.push(p)}
 return CONTENDERS.map(id=>({id,...t[id]})).sort((x,y)=>y.screens.length-x.screens.length||y.wins-x.wins);
}
function resultsText(){
 const lines=[(CFG.title||'Hermes A/B')+' results'];
 for(const p of SCREENS){const sc=st.screens[p];lines.push(`${p}: ${sc.done?label(sc.champ):'not finished'}`)}
 lines.push('');lines.push('Overall: '+tally().map(r=>`${label(r.id)} ${r.screens.length} screens, ${r.wins} wins`).join(' · '));
 return lines.join('\n');
}
function results(){
 const t=tally(),done=SCREENS.filter(p=>st.screens[p].done);
 if(!done.length)return '';
 const top=t[0];
 return `<section class="ab-res"><h2>${done.length===SCREENS.length?'Your pick':'So far'}</h2>
  <p class="ab-verdict"><b>${label(top.id)}</b> won ${top.screens.length} of ${done.length} screen${done.length>1?'s':''}${top.screens.length<done.length?'. The rest went elsewhere, so the final design can borrow from them.':'.'}</p>
  <div class="ab-board">${t.map(r=>`<div class="ab-bar"><span>${label(r.id)}</span><i style="--w:${done.length?r.screens.length/done.length*100:0}%"></i><em>${r.screens.length} screen${r.screens.length==1?'':'s'} · ${r.wins} win${r.wins==1?'':'s'}</em></div>`).join('')}</div>
  <div class="ab-wins">${SCREENS.map(p=>{const sc=st.screens[p];return `<figure class="${sc.done?'':'pending'}">${sc.done?phone(byId(sc.champ),p,st.night):'<div class="ab-ph"></div>'}<figcaption><b>${p}</b><span>${sc.done?label(sc.champ):'Not finished'}</span></figcaption></figure>`}).join('')}</div>
  <button class="rv-btn" data-act="copy">${icon('copy',14)} Copy results</button></section>`;
}
function render(){
 const sc=st.screens[st.cur],n=played();
 const tabs=SCREENS.map(p=>{const s=st.screens[p];return `<button data-act="go" data-v="${p}" class="${p===st.cur?'on':''}${s.done?' done':''}">${s.done?icon('check',13):''}${p}</button>`}).join('');
 let stage;
 if(SCREENS.every(p=>st.screens[p].done))stage=`<div class="ab-fin"><h1>All done</h1><p>${total} choices across ${SCREENS.length} screens.</p></div>`;
 else if(sc.done)stage=`<div class="ab-fin"><h1>${st.cur} is decided</h1><p>${st.blind?'Names are revealed in the results below.':label(sc.champ)+' won.'}</p><button class="rv-btn" data-act="redo">Run ${st.cur} again</button></div>`;
 else{
  const [a,b]=pair(st.cur),round=sc.next,of=sc.queue.length-1;
  const fig=(id,side)=>`<figure class="ab-fig"><div class="ab-side">${side}${st.blind?'':`<span>${label(id)}</span>`}</div><div class="ab-phone">${phone(byId(id),st.cur,st.night)}</div><button class="ab-choose" data-act="pick" data-v="${side.toLowerCase()}">Prefer ${side}</button></figure>`;
  stage=`<p class="ab-q">${CFG.q?CFG.q(st.cur):`Which <b>${st.cur}</b> would you rather open every day?`}</p>
   <div class="ab-pair">${fig(a,'A')}<div class="ab-or">or</div>${fig(b,'B')}</div>
   <div class="ab-acts"><button class="rv-btn" data-act="pick" data-v="tie">Can’t decide</button><button class="rv-btn" data-act="undo"${st.undo.length?'':' disabled'}>Undo</button></div>
   <p class="ab-hint">Round ${round} of ${of} on this screen. The one you prefer stays on for the next round. Keys: ← A · → B · ↓ can’t decide · Z undo</p>`;
 }
 root.innerHTML=`<header class="rv-top ab-top"><div class="rv-brand"><b>${CFG.title||'Hermes A/B'}</b><span>${n} of ${total} choices</span></div>
  <div class="ab-prog"><i style="--p:${n/total*100}%"></i></div>
  <div class="rv-ctrls"><div class="rv-seg"><button data-act="night" data-v="0" class="${st.night?'':'on'}">Light</button><button data-act="night" data-v="1" class="${st.night?'on':''}">Dark</button></div>
  <button class="rv-btn${st.blind?' on':''}" data-act="blind">${st.blind?'Names hidden':'Names shown'}</button>
  <button class="rv-btn" data-act="reset">Start over</button></div>
  <nav class="rv-screens">${tabs}</nav></header><main class="ab-stage">${stage}</main>${results()}`;
 fit();
}
function fit(){const h=innerHeight-330,w=(Math.min(innerWidth,1200)-120)/2;document.documentElement.style.setProperty('--z',Math.max(.42,Math.min(1,h/760,w/360)).toFixed(3))}
addEventListener('resize',fit);
function notice(t){const n=document.getElementById('notice');n.textContent=t;n.classList.add('show');clearTimeout(notice.t);notice.t=setTimeout(()=>n.classList.remove('show'),1600)}
function copy(text){const done=()=>notice('Results copied');
 if(navigator.clipboard&&window.isSecureContext)navigator.clipboard.writeText(text).then(done,fb);else fb();
 function fb(){const a=document.createElement('textarea');a.value=text;document.body.appendChild(a);a.select();try{document.execCommand('copy');done()}catch(e){notice('Copy failed')}a.remove()}}
document.addEventListener('click',e=>{
 const b=e.target.closest('button');if(!b)return;const act=b.dataset.act,v=b.dataset.v;
 if(act==='pick')return pick(v);
 if(act==='undo')return undo();
 if(act==='copy')return copy(resultsText());
 if(act){
  if(act==='go')st.cur=v;
  if(act==='night')st.night=v==='1';
  if(act==='blind')st.blind=!st.blind;
  if(act==='redo'){const q=shuffle(CONTENDERS);st.screens[st.cur]={queue:q,champ:q[0],next:1,flip:Math.random()<.5,log:[],done:false}}
  if(act==='reset'){if(!confirm('Clear every choice and start over?'))return;st=fresh()}
  save();const y=scrollY;render();scrollTo(0,y);return;
 }
 const ph=b.closest('.phone');if(!ph)return;
 if(b.matches('.opt')){b.parentElement.querySelectorAll('.opt').forEach(o=>o.classList.toggle('on',o===b));const t=b.querySelector('.o-time b').textContent;const tot=ph.querySelector('.g-foot b');if(tot)tot.textContent=b.querySelector('.o-price').textContent;const d=ph.querySelector('.cp-text');if(d)d.textContent='Book the '+t+' flight, Saver'}
 else if(b.parentElement.matches('.seg'))b.parentElement.querySelectorAll('button').forEach(o=>o.classList.toggle('on',o===b));
 else if(b.matches('.tg'))b.classList.toggle('on');
});
document.addEventListener('keydown',e=>{
 if(e.target.isContentEditable||e.metaKey||e.ctrlKey||e.altKey)return;
 const k=e.key;
 if(k==='ArrowLeft'||k==='a'){e.preventDefault();pick('a')}
 else if(k==='ArrowRight'||k==='b'){e.preventDefault();pick('b')}
 else if(k==='ArrowDown'){e.preventDefault();pick('tie')}
 else if(k==='z'||k==='Backspace'){e.preventDefault();undo()}
});
render();
