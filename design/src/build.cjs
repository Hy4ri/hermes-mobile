const fs = require('fs');
const read=f=>fs.readFileSync(f,'utf8');
const fonts = [['Sans','dm-sans'],['Editorial','newsreader'],['Round','nunito'],['Modern','manrope'],['Soft','fraunces'],['Mono','ibm-plex-mono']];
let licenses='', styles='';
for(const [family,name] of fonts){
 const dir = 'node_modules/@fontsource'+(family=='Mono'?'':'-variable')+'/'+name+'/';
 const contents=fs.readFileSync(dir+'files/'+name+'-latin-'+(family=='Mono'?'500':'wght')+'-normal.woff2').toString('base64');
 styles+='@font-face{font-family:'+family+';font-weight:'+(family=='Mono'?'500':'100 900')+';font-style:normal;font-display:swap;src:url(data:font/woff2;base64,'+contents+') format("woff2")}\n';
 licenses+='\n'+name+'\n'+read(dir+'LICENSE')+'\n';
}
const swallow = fs.readFileSync('swallow.webp').toString('base64');
const output=`<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${process.env.TITLE||'Hermes · A study in sixteen messengers'}</title>
<!-- Embedded font licenses
${licenses.replaceAll('--','—')} -->
<style>
${styles}
:root{--swallow:url(data:image/webp;base64,${swallow})}
${read('design.css')}${process.env.EXTRACSS?read(process.env.EXTRACSS):''}
</style>
</head>
<body>
<main id="review" aria-label="Hermes design review"></main>
<div id="notice" role="status" aria-live="polite"></div>
<script>
'use strict';
${read('data.js')}
${read('art.js')}
${read('screens.js')}
${process.env.PREJS?read(process.env.PREJS):''}
${read(process.env.SHELLJS||'review.js')}
</script>
</body>
</html>`;
fs.writeFileSync(process.env.DEST+'/'+(process.env.OUT||'Hermes.html'),output);
console.log(Math.round(output.length/1024)+' KB');

