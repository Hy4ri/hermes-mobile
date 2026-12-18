// Card colour study. Every contender is Sentence + Ink; only the cards Hermes makes change colour.
// Each tint is [card surface, action colour, text on action] for travel (fl) and email/message (ml) cards.
(function(){
 const base=styles.find(s=>s.name==='Sentence + Ink');
 const one=(tile,act,on)=>({fl:[tile,act,on],ml:[tile,act,on]});
 const mk=(id,short,note,day,dark)=>({...base,id,short,name:'Sentence + Ink · '+short,note,cards:day&&{day,dark}});
 const V=[
  mk(21,'Black','Control: cards use the same black as your messages.'),
  mk(22,'Blue','One calm blue for everything Hermes makes.',one('F3F6FD','3157D5','FFFFFF'),one('141A2A','93AEFF','0D1533')),
  mk(23,'Sage','A muted green that sits next to the green confirmations.',one('F2F6F3','2F6A4C','FFFFFF'),one('141C17','A4D6B8','0D1F15')),
  mk(24,'Violet','Raksha-style violet, like her immersive reply links.',one('F5F3FE','5A45DB','FFFFFF'),one('19172B','B6A9FF','17113D')),
  mk(25,'Clay','A warm terracotta. Friendly, never alarming.',one('FBF4EF','B4532A','FFFFFF'),one('231812','F2A47F','2B1206')),
  mk(26,'By task','Each kind of card gets its own tint: sky for travel, clay for email, green once done.',
   {fl:['EFF5FC','2D62C6','FFFFFF'],ml:['FBF2EB','B0502A','FFFFFF']},{fl:['121B27','8DB5FF','0B1631'],ml:['251812','F2A47F','2B1206']})
 ];
 for(const v of V)looks[v.name]=looks[base.name];
 styles.splice(0,styles.length,...V);
})();
var AB={ids:[21,22,23,24,25,26],screens:['Approval','Flights','Chat'],key:'hm-ab-colour-v1',title:'Hermes card colour',
 q:p=>`Which <b>${p}</b> cards look better? Only the colour of Hermes’s cards changes.`};
