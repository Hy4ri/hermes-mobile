function logo(s){
 let art='';
 const kind=s.mark;
 const ray=(count,draw)=>Array.from({length:count},(_,i)=>`<g transform="rotate(${i*360/count} 24 24)">${draw}</g>`).join('');
 const glyph=content=>`<svg aria-hidden="true" viewBox="0 0 48 48" width="100%" height="100%" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">${content}</svg>`;
 if(kind==='wing')art=glyph('<path d="M12 32c4-18 9-20 27-22-6 14-11 20-26 22Zm0 0-4 6m7-9 16-12m-6 8h-5l1-6m8 2h-1"/>');
 if(kind==='swallow')art='<span class="waterbird"></span>';
 if(kind==='pip')art=glyph(`<path d="M10 36C5 27 7 6 23 6c15 0 20 18 15 30-3 5-25 5-28 0Z" fill="#52423b" stroke="#52423b"/>
 <path d="M36 33c1-9-3-18-8-18-3-2-4 2-7 0C13 12 9 26 13 35c5 6 18 5 23-2Z" fill="#fff4df" stroke="none"/>
 <path d="M20 5c-2-3-3-3-5-3M21 6q0-4 4-4" stroke="#52423b"/>
 <path d="M13 36q-4 4-2 5h7m11 0h7q1-3-2-5" stroke="#bf7b38"/>
 <g stroke="#3e342c" stroke-width="3.5"><path d="M18 21v1m12-1v1"/></g><path d="m21 25 3 3 3-3-3-2Z" stroke="#ea9c35" fill="#ea9c35"/>
 <path d="M7 24q-4 9-2 11l5-4m29-7q4 8 3 11l-5-4" stroke="#52423b" fill="#52423b"/>`);
 if(kind==='word'||kind==='seal')art='<b>H</b>';
 if(kind==='peak')art=glyph('<path d="m4 34 13-20 7 10L32 9l12 25M7 37h34M12 22l4 1 4-4M26 21l6-2 5 3M18 34l8-14"/>');
 if(kind==='chat')art=icon('chat',24);
 if(kind==='sprig')art=glyph('<path d="M12 41Q19 21 34 9M18 30C6 27 8 18 10 13c7 4 10 9 8 17Zm4-6C21 13 27 7 37 6c-1 8-6 16-15 18Zm-5 9q9-12 23-8-10 12-23 8Z"/>');
 if(kind==='plane')art=icon('plane',24);
 if(kind==='flower')art=glyph(ray(6,'<ellipse cx="24" cy="14" rx="6.5" ry="11" fill="currentColor" stroke="none"/>')+'<circle cx="24" cy="24" r="4" fill="#ffda91" stroke="none"/>');
 if(kind==='line')art=glyph('<path d="M9 34 20 12m-2 23 11-23m-2 23 11-23M10 24h25" stroke-width="3"/>');
 if(kind==='spark')art=glyph(ray(12,'<path d="M24 5v13" stroke-width="3.5"/>'));
 if(kind==='sun')art=glyph(ray(12,'<path d="M24 3v6"/>')+'<circle cx="24" cy="24" r="11" fill="currentColor"/>');
 if(kind==='grain')art=glyph(Array.from({length:37},(_,i)=>{const r=[0,6,12,17][i<1?0:i<7?1:i<19?2:3],n=[1,6,12,18][i<1?0:i<7?1:i<19?2:3],k=i<1?0:i<7?i-1:i<19?i-7:i-19,a=k/n*6.283+(r%12?0.3:0);return `<circle cx="${(24+r*Math.cos(a)).toFixed(1)}" cy="${(24+r*Math.sin(a)).toFixed(1)}" r="${(2.6-r/11).toFixed(2)}" fill="currentColor" stroke="none"/>`}).join(''));
 if(kind==='dot')art=glyph('<path d="M10 31c1-13 10-19 22-19M15 36c8-2 17-8 20-19M22 28v-8" stroke-width="3.5"/>');
 return `<span class="logo ${kind}" aria-hidden="true">${art}</span>`;
}
function landscape(s){
 // Travel illustrations use the palette of the selected direction.
 const scene=s.name;
 const svg=(content)=>`<svg class="landscape" aria-hidden="true" viewBox="0 0 330 100" preserveAspectRatio="xMidYMid slice">${content}</svg>`;
 const birds=`<g fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"><path d="M53 19q7-1 10 4 2-5 8-6m8 14q4 0 7 3 2-4 6-4m48-19q4 0 7 3 2-4 6-4"/></g>`;
 if(scene==='Fjord')return svg(`<circle cx="249" cy="31" r="18" fill="#ffefd1"/><path d="M0 79 77 22 139 61 176 29 232 58 290 24 330 48V100H0Z" fill="#84acaf"/><path fill="#e7f5f6" d="m38 51 39-29 38 24-27-8-17 7 3-8ZM146 55l30-26 26 14-18-3-7 6-2-7ZM266 38l24-14 22 14-16-5-4 4-4-4Z"/><path fill="#325e65" d="M0 45q47 9 89 27l97-17 46 16L330 48v52H0Z"/><path d="M0 77Q100 57 267 79L330 64v36H0Z" fill="#87b6b2"/><path d="M90 84h93m36 3h70m-148 6h127" fill="none" stroke="#c1d7cc"/>${Array.from({length:40},(_,i)=>`<path fill="#123c3e" transform="translate(${i<20?i*6:319-(i-20)*4} 102) scale(${.3+((i*37)%13)/26+Math.abs(i%20-19)*.029})" d="M0 0h11L3-14h6L2-29h4L0-47l-6 18h4l-7 15h6l-8 14Z"/>`).join('')}`);
 if(scene==='Echo')return svg(`<circle cx="205" cy="30" r="13" fill="#fceace"/><g fill="none" stroke="#b3aaf7" stroke-width=".8"><ellipse cx="204" cy="30" rx="109" ry="14" transform="rotate(-14 204 30)"/><ellipse cx="204" cy="30" rx="83" ry="9" transform="rotate(20 204 30)"/></g>${Array.from({length:54},(_,i)=>`<circle cx="${i*23%330}" cy="${i*i*3%89}" r="${.45+i%4/5}" fill="#cdd4ff"/>`).join('')}<path d="M0 95Q180 22 330 100V102H0" fill="#474172"/><path d="M0 87Q136 51 325 98" stroke="#aa95de" stroke-width="3" fill="none"/>`);
 if(scene==='Deck'){
  const flowers=Array.from({length:8},(_,i)=>`<g transform="translate(${[45,80,117,170,225,239,275,306][i]} ${[67,44,27,33,47,66,33,27][i]}) rotate(${i*31}) scale(${.7+i%3*.31})">${Array.from({length:5},(_,j)=>`<ellipse fill="${['#e4889a','#eeabb7','#efc4c9'][i%3]}" rx="9" ry="12" cy="-10" transform="rotate(${j*72})"/>`).join('')}<circle r="5" fill="#ffd99f"/></g>`).join('');
  return svg(`<path fill="none" d="M-10 97Q116-12 214 44T348 3m-150 33q74 2 65-36M68 50q35-4 69 11" stroke="#626445" stroke-width="2.6"/>${Array.from({length:14},(_,i)=>`<path d="M0 0q10-23 34-17Q22 4 0 0" fill="${['#7f9869','#9aab80','#627b50'][i%3]}" transform="translate(${i*24+7} ${[78,52,46,34,27,26,27,30,35,52,60,63,52,38][i]}) rotate(${i%2?-30:80})"/>`).join('')}${''&&flowers}`);
 }
 if(scene==='Postcard')return svg(`<circle cx="213" cy="41" r="34" fill="#ef8653"/><path d="M0 55Q121 66 330 54V101H0" fill="#73aba9"/><path d="M130 64h107m-82 8h51m8 5h70m-141 6h50" stroke="#fbe2b1" stroke-width="2"/><path d="M0 12l60 16 28 21 59 19-92 2L0 77Z" fill="#537768"/><path d="M0 42l49 7 29 17 23 6L0 88Z" fill="#304c41"/><path d="M109 100Q233 86 330 72V100Z" fill="#e6bd87"/><path d="M327 12q-33 39-35 95M324 21q-21-10-39 12 29-9 43-5m-4-6q-13-24-38-10 23 0 38 14m1-5q-41 12-38 43 13-28 41-37" stroke="#304c41" stroke-width="4" fill="none"/>${birds}`);
 return svg(`<circle cx="219" cy="35" r="28" fill="#ffdb9e"/><path d="M0 74q55-21 112-1t117-9q46-28 101-8v50H0" fill="#a1bcc3"/><path d="M0 79q81-24 153-4t177-16v47H0Z" fill="#64899a"/>
 <g fill="#be8057"><path d="M192 87V42h2V30h-3v-5h4v-5h39v5h4v5h-3v12h2v45h-14V66a9 9 0 0 0-18 0v21Z" fill-rule="evenodd"/><path d="M192 31h43M194 42h41m-40 3h40m-38-20h35m-33-6h31" stroke="#f3c58c" stroke-width="2"/><path d="M192 87h13V66q0-12 10-11-12-4-15 11v19h-8Zm31-22v22h14V42h-4v41h-6V65q-2-11-12-11 7 3 8 11Z" fill="#905342"/></g>
 <path d="M0 86Q54 69 92 83t102 4h43q19 6 93-7v20H0Z" fill="#395d6c"/>
 ${Array.from({length:19},(_,i)=>`<circle cx="${i<11?i*17:i*11+129}" cy="${87-(i*4)%12}" r="${8+i*13%11}" fill="${i%2?'#335659':'#466f6a'}"/>`).join('')}${birds}`);
}
function status(){return `<div class="status"><span>9:41</span><svg width="62" height="14" viewBox="0 0 62 14" fill="currentColor"><path d="M0 12h3V9H0zm4 0h3V7H4zm4 0h3V4H8zm4 0h3V1h-3zM20 4Q27-2 35 4l-7.5 9z"/><rect x="42" y="2" width="17" height="10" rx="2.5" stroke="currentColor" fill="none" stroke-width="1.3"/><rect x="43.8" y="3.7" width="12.3" height="6.6" rx="1.2"/><path d="M60 5h1.5v4H60z"/></svg></div>`}

