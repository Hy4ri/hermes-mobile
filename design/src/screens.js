// Screen templates. Every direction renders the same story, so differences come from the design, not the content.
const looks={
 'Ink':'soft soft float',
 'Air Mail':'paper paper float scene',
 'Pip':'round soft float',
 'Edition':'open rule line',
 'Fjord':'glass glass glass scene',
 'Relay':'tail line bar',
 'Deck':'soft deck float scene',
 'Echo':'open glass glass scene',
 'Transit':'square ticket bar',
 'Sentence':'open sentence float',
 'Oxblood':'paper rule line',
 'Lumen':'glass glass glass',
 'Verbatim':'open line float',
 'Postcard':'paper paper float scene',
 'Still':'soft line float',
 'Sentence + Ink':'soft sentence float'
};
function look(s){const [bubble,card,composer,scene]=looks[s.name].split(' ');return {bubble,card,composer,scene:!!scene}}

const hb=(name,label,go)=>`<button class="hb" aria-label="${label}"${go?` data-go="${go}"`:''}>${icon(name,19)}</button>`;
const markBtn=(s,cls='')=>`<button class="hmark ${cls}" aria-label="Hermes settings" data-go="Settings">${logo(s)}</button>`;

function header(s){
 const search=hb('search','Search','Search'), voice=hb('mic','Voice','Voice');
 switch(s.header){
  case 'center':return `<header class="hd hd-center">${search}${markBtn(s)}${voice}</header>`;
  case 'greeting':return `<header class="hd hd-left">${markBtn(s,'sm')}<div class="ttl"><b>Hermes</b></div>${search}</header>`;
  case 'tiny':return `<header class="hd hd-center tiny">${search}${markBtn(s,'xs')}${voice}</header>`;
  case 'mast':return `<header class="hd hd-mast">${search}<button class="mast" data-go="Settings"><b>The Hermes</b><span>Wed 17 Dec · Mumbai</span></button>${voice}</header>`;
  case 'left':return `<header class="hd hd-left">${markBtn(s,'sm')}<div class="ttl"><b>Hermes</b><span><i class="ok"></i>Here when you are</span></div>${search}</header>`;
  case 'contact':return `<header class="hd hd-contact">${search}<button class="contact" data-go="Settings">${logo(s)}<span>Hermes ${icon('next',11)}</span></button>${voice}</header>`;
  case 'bar':return `<header class="hd hd-bar">${markBtn(s,'sm')}<div class="ttl"><b>HERMES</b><span>Online · Tailscale</span></div>${search}</header>`;
  case 'agent':return `<header class="hd hd-left">${markBtn(s,'sm')}<div class="ttl"><b>Hermes</b><span>Your agent</span></div>${search}</header>`;
  default:return `<header class="hd hd-center plain">${search}<button class="plainmark" data-go="Settings"><i></i>Hermes</button>${voice}</header>`;
 }
}
function sheetHeader(title,sub,left='down',right='enlarge'){
 return `<header class="hd hd-sheet">${hb(left,left=='down'?'Minimise':'Back')}<div class="ttl"><b>${title}</b>${sub?`<span>${sub}</span>`:''}</div>${right?hb(right,'Expand'):'<span class="hb ghost"></span>'}</header>`;
}

const me=t=>`<div class="m me"><div class="b">${t}</div></div>`;
const hm=t=>`<div class="m hm"><div class="b">${t}</div></div>`;
const stamp=t=>`<div class="stamp">${t}</div>`;
const work=(t,live)=>`<button class="work${live?' live':''}">${live?'<i class="pulse"></i>':icon('check',13)}<span>${t}</span>${icon('next',12)}</button>`;
const term=(t,e)=>`<span class="term">${t}<i>${e}</i></span>`;
const pills=list=>`<div class="pills">${list.map(p=>`<button>${p}</button>`).join('')}</div>`;

function composer(draft){
 return `<div class="cp"><button class="cp-add" aria-label="Attach">${icon('plus',20)}</button><div class="cp-field${draft?' has':''}"><span class="cp-text">${draft||'Message Hermes'}</span><button class="cp-go" aria-label="${draft?'Send':'Voice note'}">${icon(draft?'up':'mic',17)}</button></div></div>`;
}
const thread=(...parts)=>`<div class="th">${parts.join('')}</div>`;

const screens={
 Welcome(s,L){
  return header(s)+`<div class="welcome">${L.scene?`<div class="wl-art">${landscape(s)}</div>`:''}
   <div class="wl-mark">${logo(s)}</div>
   <h1>Evening, Om.</h1>
   <p>Away from your laptop? Text me like you would anyone. I’ll handle bookings, email and the rest.</p></div>
   <div class="chips">${['Find a flight','Reply to an email','Text someone','Change a booking'].map(c=>`<button class="chip">${c}</button>`).join('')}</div>`+composer();
 },
 Chat(s,L){
  return header(s)+thread(
   stamp('Today 6:02 PM'),
   me('Find me a flight to Delhi on Friday evening. Aisle, and nothing that lands after midnight.'),
   work('Checked IndiGo, Air India and Akasa · 18s'),
   hm(`Three nonstops fit. The ${term('6:40 IndiGo','✈️')} lands at 8:50, in time for dinner, and ${term('14C','💺')} is open.`),
   `<div class="card mini"><span class="ic">${icon('plane',18)}</span><span><b>6E 2134 · BOM → DEL</b><span>Fri 6:40 – 8:50 PM · ₹6,480</span></span><button class="sec sm" data-go="Flights">View</button></div>`,
   pills(['Cheaper option','Window instead','Add a hotel']),
   me('Hold it. And tell Priya yes for Saturday lunch, 1 pm works.'),
   work('Holding seat 14C',true)
  )+composer();
 },
 Flights(s,L){
  const opt=(on,t1,t2,meta,price)=>`<button class="opt${on?' on':''}" data-pick><span class="o-time"><b>${t1}</b> – ${t2}</span><span class="o-price">${price}</span><span class="o-meta">${meta}</span></button>`;
  return header(s)+thread(
   me('Show me the options'),
   `<div class="card gen">${L.scene?`<div class="g-art">${landscape(s)}</div>`:''}
    <div class="g-h"><span class="g-eye">Friday 19 December</span><b>BOM → DEL</b><span class="g-sub">Nonstop after 5 PM · aisle seats</span></div>
    <div class="opts">${opt(0,'5:15 PM','7:30 PM','Air India · 2h 15m · 22D','₹7,920')}${opt(1,'6:40 PM','8:50 PM','IndiGo · 2h 10m · 14C','₹6,480')}${opt(0,'9:05 PM','11:20 PM','Akasa · 2h 15m · 9C','₹5,110')}</div>
    <div class="seg"><button class="on">Saver</button><button>Flexi +₹900</button></div>
    <div class="g-foot"><span><small>Total</small><b>₹6,480</b></span><button class="pri">Use this flight</button></div></div>`,
   `<p class="aside">Choosing a flight drafts a reply. Nothing is booked until you send it.</p>`
  )+composer('Book the 6:40 IndiGo, Saver, seat 14C');
 },
 Approval(s,L){
  return header(s)+thread(
   me('Tell Priya yes for Saturday lunch, 1 pm works.'),
   `<div class="card done"><span class="ok-ic">${icon('check',14)}</span><span>Seat 14C held on 6E 2134 until 7:10 PM</span></div>`,
   hm('Here’s the reply. I’ll send it once you say so.'),
   `<div class="card ask"><p class="a-sent">Send <b>a reply to Priya</b> from <b>${icon('mail',16)} Personal Gmail</b>.</p>
    <div class="mail"><div class="mrow"><span>To</span>Priya Shah</div><div class="mrow"><span>Subject</span>Re: Saturday?</div>
    <div class="mbody" contenteditable="true" spellcheck="false">Yes! Saturday lunch sounds lovely. Does 1 pm work? Happy to come to Bandra.</div></div>
    <div class="a-acts"><button class="sec">Not now</button><button class="pri">Send reply</button></div>
    <p class="a-why">${icon('shield',13)} Hermes asked to use Gmail · you can edit before sending</p></div>`
  )+composer();
 },
 'Sign-in'(s,L){
  return sheetHeader('Hermes’s screen','<i class="livedot"></i>Live · booking 6E 2134')+`<div class="remote">
   <div class="url">${icon('lock',11)} airline sign-in</div>
   <div class="site"><div class="site-logo">${icon("plane",18)}</div><h3>Sign in to continue</h3><p>We sent a code to +91 98••• ••210</p>
   <div class="otp"><span>4</span><span>8</span><span class="caret"></span><span></span><span></span><span></span></div>
   <div class="site-btn">Verify</div><small>Resend code in 0:24</small></div>
   <div class="you">${icon('keyboard',13)} You’re typing</div></div>
   <div class="handoff"><div class="seg"><button>Watch</button><button class="on">Take over</button></div>
   <p class="hint">${icon('lock',13)} Keystrokes go straight to this screen. They aren’t saved in chat.</p>
   <button class="pri block">Hand back to Hermes</button></div>`;
 },
 Voice(s,L){
  return sheetHeader('Voice','Hermes is listening','down','keyboard')+`<div class="voice"><div class="vorb"><i></i><i></i><i></i></div>
   <div class="wave">${Array.from({length:23},(_,i)=>`<i style="--h:${[6,10,18,26,14,30,22,12,34,24,16,38,20,28,14,32,18,10,24,16,8,12,6][i]}px;--d:${(i%7)*90}ms"></i>`).join('')}</div>
   <p class="vt-me">“…and make sure it’s an aisle seat.”</p><p class="vt-hm">Got it. 14C is free on the 6:40.</p></div>
   <div class="vctl"><button class="vb" aria-label="Mute">${icon('mic',22)}</button><button class="vb end" aria-label="End">${icon('close',24)}</button><button class="vb" aria-label="Type">${icon('keyboard',22)}</button></div>`;
 },
 Search(s,L){
  const r=(d,who,t)=>`<button class="sr"><span class="sr-top"><b>${who}</b><span>${d}</span></span><span class="sr-t">${t}</span></button>`;
  return `<header class="hd hd-search"><div class="sf">${icon('search',16)}<span>priya</span><button aria-label="Clear">${icon('close',13)}</button></div><button class="cancel">Cancel</button></header>
   <div class="sr-meta">4 matches in this conversation</div><div class="srs">
   ${r('Today','You','Tell <mark>Priya</mark> yes for Saturday lunch, 1 pm works.')}
   ${r('Today','Hermes','Here’s the reply to <mark>Priya</mark>. I’ll send it once you say so.')}
   ${r('12 Dec','You','Remind me to call <mark>Priya</mark> about the Goa trip on Sunday.')}
   ${r('3 Nov','Hermes','<mark>Priya</mark>’s flight lands at 4:20 PM, Terminal 2. I added it to your calendar.')}</div>
   <p class="sr-foot">Searches messages and cards. Tool logs are left out.</p>`;
 },
 Settings(s,L){
  const row=(k,v)=>`<div class="row"><span>${k}</span><span class="v">${v}</span></div>`;
  const tg=(k,on,sub)=>`<div class="row"><span>${k}${sub?`<small>${sub}</small>`:''}</span><button class="tg${on?' on':''}" aria-label="${k}"><i></i></button></div>`;
  const grp=(t,rows)=>`<div class="grp"><div class="gt">${t}</div><div class="gb">${rows.join('')}</div></div>`;
  return sheetHeader('Settings','', 'prev', 'close')+`<div class="set">
   <div class="who">${logo(s)}<div><b>Hermes</b><span><i class="ok"></i>Connected over Tailscale</span></div></div>
   ${grp('Connection',[row('Server','hermes.tailnet · Renew sign-in')])}
   ${grp('Notify me about',[tg('Replies',1),tg('Approvals and questions',1)])}
   ${grp('Replies',[tg('Rich cards',1,'Flights, drafts, choices'),tg('Show work details',0,'Tool steps under each reply')])}
   ${grp('Appearance',[`<div class="row"><div class="seg"><button class="on">System</button><button>Light</button><button>Dark</button></div></div>`])}
   <p class="foot">Hermes Personal 5.2 · Clear this conversation</p></div>`;
 }
};

// Optional tints for cards Hermes makes: fl = travel cards, ml = email and message drafts.
function cardVars(s,night){const c=s.cards&&(night?s.cards.dark:s.cards.day);if(!c)return '';return ['fl','ml'].map(k=>`;--${k}-tile:#${c[k][0]};--${k}-act:#${c[k][1]};--${k}-on:#${c[k][2]}`).join('')}
function phone(s,page,night){
 const L=look(s);
 return `<div class="phone${night?' night':''}" data-style="${s.name}" data-bubble="${L.bubble}" data-card="${L.card}" data-composer="${L.composer}" data-header="${s.header}" data-page="${page}" style="${theme(s,night)}${cardVars(s,night)}">${status()}<div class="scr">${screens[page](s,L)}</div><div class="home"></div></div>`;
}
