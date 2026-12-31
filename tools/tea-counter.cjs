// Extra tea-counter illustrations. All coordinates use the same 180 × 160 stage as drink-stamps.
const sharp = require('sharp')
const path = require('path')
const {ink,milk,gray,paw,p,e,l,at,head,eye,happy,smile,dot,face,hand,star,leaf,berry,both,pal,heart,note} = require('./drink-stamps.cjs')
const output = path.join(__dirname,'../app/src/main/res/drawable-nodpi')
const cream='#fffaea',red='#cc5251',green='#598262',mint='#94b787',gold='#eeb34e',brown='#754e3c',navy='#335474',tea='#e3af7d'
const seeds=(c,n=5)=>Array.from({length:n},(_,i)=>e(c,-17+34*i/(n-1),i%2?26:33,4)).join('')
const cup=(base,cap,sign,bottom='',straw=true)=> (straw?l(cap,5,'M8-30L16-49'):'')+
 p(base,'M-31-34L31-34L25 39Q24 45 17 45H-17Q-24 45-25 39Z')+bottom+
 (straw?l(cap,8,'M-32-34H32'):p(cap,'M-35-29Q-39-34-33-36L-30-42Q-29-45-24-45H24Q28-45 30-41L32-36Q40-33 35-29Z'))+at(0,-2,1,sign)
const foam=c=>p(c,'M-27 16Q-16 11-6 17Q6 24 27 13L25 39Q24 45 17 45H-17Q-24 45-25 39Z')
const petal=(c,n=5)=>Array.from({length:n},(_,i)=>at(0,0,1,e(c,0,-10,7,10),i*360/n)).join('')+e(gold,0,0,6)
const badge=(color,mark)=>e(color,0,0,20)+at(0,0,.75,mark)
const fruit=(c)=>e(c,0,0,16)+at(0,-14,.43,leaf,17)+l(cream,3,'M-10-4Q-9-7-5-9')
const pearl=e('#613d35',0,-4,14)+e('#b67957',-4,-10,4,2)+e(cream,-5,-4,2)+e(cream,5,-4,2)+l(cream,1.8,'M-2 1Q0 4 2 1')
const twoLeaves=both(at(0,0,.69,leaf,15))
const fan=Array.from({length:7},(_,i)=>at(0,12,1,p(i%2?'#eeaa91':cream,'M0 0L-4-26Q0-30 4-26Z'),(i-3)*16)).join('')+l('#a66a57',3,'M0 11V17')
const bun=e('#623e39',8,-15,6)+e('#623e39',0,-1,15,14)+e('#fff1d7',0,1,11,10)+p('#623e39','M-13-1Q-2-2 3-11Q6-4 13-2L10-11L-3-15L-11-9Z')+both(l('#764b46',1.9,'M4 1Q6 2 7 0'))+l(red,2,'M-2 6Q0 8 2 6')+at(-12,-10,.28,petal(cream))
const scarf=p('#be6758','M-17 0Q-15-18 1-17Q18-17 18 1L14 5L19 17L8 12L2 16L-5 6Q-11 8-17 0')
const specs=both(e(cream,7,1,6)+e(brown,7,0,2.6))+l(cream,2,'M-2 1H2')
const sparkle=at(-10,0,.82,star)+at(8,-8,.56,star)+at(10,8,.34,star)
const blossom=petal('#ec9298')+e(cream,0,0,5)
const wave=both(l(cream,3.3,'M0 10Q-13 14-16 3Q-18-7-9-5Q-2-2-8 3'))+at(0,-6,.62,twoLeaves)
const mountain=p('#657c67','M-23 13L-6-15Q-3-20 0-13L7-1L12-8L23 13Z')+e('#d67858',12,-14,5)+l(cream,2,'M-16 10Q-4 9 0 4T14 0')
const nut=p('#e79a47','M-16-9Q-4-24 13-8Q24 12 0 16Q-23 16-16-9')+l(cream,3,'M-11-4Q0 6 11-4')+at(1,-11,.58,leaf,-2)
const brew=both(l(cream,3.6,'M-9-15Q-3-6-11-1T-9 10'))+l(cream,3,'M-18 14H18')
const holds=(x,y,s,a,art)=>at(x,y,s,art+hand(-29,9,48)+hand(29,9,-46),a)
// Tea counter, drawn for small sizes. Keep the vessel silhouettes distinct.
const ochre='#d69a2e',jade='#657949',wine='#88344a',clay='#bd6234',dark='#483b38'
const topLid=c=>p(c,'M-35-29Q-39-34-33-36L-30-42Q-29-45-24-45H24Q28-45 30-41L32-36Q40-33 35-29Z')
const clearTop=l('#f8faf5',6,'M-32-33H32')+l('#b8c9ca',2.1,'M-32-36H32')
const tapered=(c,body,lid=clearTop)=>p(c,'M-31-33H31L25 39Q24 45 17 45H-17Q-24 45-25 39Z')+body+lid
const roundLabel=e(ochre,0,1,19)+l(cream,2.3,'M-10-10H-2M-9-6H-3M-11-2H-1M2-10H12M3-3H12M7-10V0M3-7L4-6M11-7L10-6M-6 3L-5 4M-11 6H-1M-7 6L-10 13M-8 9H-3L-4 13M2 4H12M5 3V5M9 3V5M1 9L7 6L13 9M7 9V14M4 11L2 13M10 11L12 13')
const mango=tapered('#fff6de',p('#ffc54a','M-31-34H31L29-9Q20 5 0-7T-29-3Z')+
 foam('#ffb537')+p('#fff6de','M-26 18Q-2 26 25 17L24 30Q15 26 6 32T-25 27Z')+roundLabel,
 clearTop+at(-7,-38,1,p('#ffb03a','M-15 2L-9-8H1L5 3ZM4 3L9-6H18L22 3Z'),-5))
const peaks=l(cream,3.3,'M-18 11L-2-14L15 11ZM8-7L13-14L21-3')+l('#f8dcba',2.3,'M-15 17H14')
const kraft=cup('#b98762',milk,peaks,'',false)
const hill=p('#799477','M-26 8L-10-12Q-7-15-4-11L3-2L10-9Q13-12 16-8L28 8Q0 16-26 8')+e('#e6ad56',7,-13,6)
const smallCup=p('#fff1dc','M-17-4H17Q16 11 0 11Q-14 11-17-4')+e('#c18a48',0,-4,17,5)+e('#915b37',0,-4,13,3)
const stamp=p(cream,'M-16-18H16V18H-16Z')+[-12,-6,0,6,12].map(y=>both(e(jade,16,y,1.6))).join('')+
 at(-3,3,.82,leaf,8)+at(-4,5,.68,leaf,-65)+l('#ac903f',2,'M-10 12H10')
const chao=tapered(jade,stamp+l(milk,6,'M-21 42H21'),topLid('#fffaf1')+l('#c59a61',6,'M0-38V-54'))
const pot=p(clay,'M-15-6Q-20 10-13 13Q0 17 13 13Q19 11 15-6Z')+l('#9a502f',4,'M-15-5H15')+
 p('#d98a50','M-16-7Q0-23 16-7Z')+e('#a65234',0,-14,4,3)+l('#ffbf82',3,'M-10 1L-9 6')
const thai=tapered('#e57d32',foam('#f1ac67')+at(0,3,1.12,smallCup)+l(milk,3,'M-4-7Q-10-12-3-17M4-6Q-1-11 6-15'),clearTop+e('#ffc080',0,-30,29,3))
const can=p('#dcf1ef','M-22-41H22C22-34 29-32 29-22V32Q29 45 19 45H-19Q-29 45-29 32V-22C-29-32-22-34-22-41')+
 p('#96d6d7','M-29 8Q-13-1 1 7T29 4V33Q29 45 18 45H-18Q-29 45-29 33Z')+
 l('#aec6cd',5,'M-23-41H23')+l('#548182',1.9,'M-22-1C-23-31 22-29 22 0S-20 32-22-1Z')+
 l('#335b5d',4,'M-13-4H13M-13 3H13M-7 9H7')+at(-10,-27,.47,leaf,-26)
const cocoHalf=p('#91654e','M-18-4Q-16 16 1 16Q18 15 18-4')+e(milk,0,-4,18,8)+e('#d4eced',0,-4,13,5)
const greenCap=p('#94b75f','M-31-34H31L29-9Q14 2-2-5T-29-4Z')+l('#67974c',4,'M-26-19Q-8-24 4-20T26-22')
const yee=tapered('#f6f3dd',greenCap+l('#618956',2.8,'M-21 7L-16 15L-12 7M-16 15V21M-4 18C-10 24-14 12-7 12Q-4 12-4 15L-11 16M6 18C0 24-4 12 3 12Q6 12 6 15L-1 16M10 7H19L13 13C22 12 21 24 11 20'))
const swirl=p('#b1cb7b','M-21 7C-27-1-13-13-4-12Q0-24 8-14Q17-15 17-6Q30 8 15 11Q-16 16-21 7')+
 l('#789a4a',3,'M-12-3L-7-5M1 6L6 5M10-6L13-4')
const parkLogo=l('#3a302c',3.4,'M-18-12H-9M-14-12V-1M-5-9V-1M1-10V-1Q8-1 7-6Q7-10 1-10M-17 16V6Q-9 5-11 10L-17 11M-8 16L-5 6L-2 16M-7 13H-3M2 16V6Q10 5 7 10L3 11L8 16M12 6V16M18 6L12 11L18 16')+l('#3a302c',3,'M14-14C8-14 9-5 14-5S20-14 14-14Z')+e(dark,-5,-14,1.9)
const park=tapered('#df9d6b',foam('#d18b57')+seeds('#8f563d',4)+parkLogo,clearTop)
const ice=at(0,0,1,p('#b1d8ed','M-14-6Q-14-13-7-13H9Q15-13 15-7V8Q15 14 9 14H-8Q-14 14-14 7Z')+l(milk,3,'M-8 1V-6H-1'),-15)
const plaque=l('#f6cdac',1.8,'M-19-9Q-19-14-14-14Q0-23 14-14Q19-14 19-9V10Q19 15 14 15Q0 24-14 15Q-19 15-19 10Z')+
 l(milk,2.15,'M-12-9L-9-7M-13-4H-8L-13 3M-10-1V9M-4-8L-6-5M0-8L2-5M-6 0L-2-4L2 0M-5 3H1V9H-5ZM5-8H15M8-10V-6M12-10V-6M6-2H15M9-4L6 2H15M11-2V6M5 5Q8 10 15 9')
const yu=cup(wine,'#42373a',plaque,'',false)
const puddingTop=p('#efb55a','M-17 10L-12-10H12L17 10Q0 19-17 10')+e('#a34c36',0,-9,13,5)+l('#ffd98d',4,'M-8-1L-9 6')
const scenes={
  left:(drink,trim)=>pal(103,72,-4,eye,smile,-3,-9)+at(122,31,.96,trim,14)+holds(49,118,.81,-7,drink),
  right:(drink,trim)=>pal(76,74,5,happy,smile,3,-10)+at(52,34,.96,trim,-13)+holds(128,117,.83,8,drink),
  hug:(drink,trim)=>pal(94,78,-4,eye,smile,0,-13)+at(66,39,1,trim,-18)+holds(100,119,.83,4,drink),
  top:(drink,trim)=>pal(91,82,-2,happy,dot,0,-14)+at(90,41,1,trim,0)+l(ink,4,'M91 77L85 79L81 91')+holds(76,120,.81,-6,drink)
}
const bow=both(p('#b94d52','M0 0C-26-22-25 18-13 11L0 3'))+e('#e17666',0,0,6)
const drops={
  coco:[cup('#e9803d',cream,badge(cream,pearl),seeds(brown)), 'right',nut],
  chayan:[cup('#bc4848','#734440',fan,foam('#973840'),false),'left',fan],
  ama:[cup('#efe1c8','#875440',scarf+specs,foam('#b17658'),false),'right',at(1,5,1.05,p('#a46255','M-25 4Q-16-19 11-11L27 4Q4-2-25 4')+both(at(9,-4,.2,petal(cream)))+at(27,1,.58,bow),-16)],
  chali:[cup('#4a776d','#395951',wave,foam('#85a495'),false),'left',blossom],
  chahuanong:[cup('#efe3cd','#6d7b64',mountain,foam('#d0b485'),false),'right',at(0,0,.93,petal('#fff7e1'))],
  quchashan:[kraft,'left',at(-4,-2,1,hill,9)],
  chayueshan:[chao,'right',at(7,-2,1.2,smallCup,10)],
  shilon:[thai,'hug',at(2,-6,1.12,pot,18)],
  koukou:[can,'right',at(3,-3,1.02,cocoHalf,-5)],
  yee3:[yee,'left',at(-3,1,.92,swirl,12)],
  tidoo:[park,'hug',at(0,-6,1,ice,7)],
  yulian:[yu,'right',at(6,-4,1,puddingTop,6)],
  sanpingfang:[mango,'left',at(-5,1,1,p('#ffb338','M-13-7Q-14-10-10-10L0-11Q3-11 3-8L4 3Q4 6 1 6L-10 8Q-13 8-13 5Z')+at(10,0,1,p('#ffc854','M-5-5Q-5-7-3-7H7Q9-7 9-4V5Q9 7 7 7H-3Q-5 7-5 4Z'),19),10)],
  localtea:[cup('#e7b78d',cream,badge(cream,pearl),seeds('#6f483d')),'hug',at(0,5,.9,twoLeaves)],
  localcoffee:[cup('#a57c68','#63483e',brew,foam('#92614b'),false),'left',sparkle],
  localjuice:[cup('#e6a599',cream,fruit('#ca6355'),foam('#d57763')),'right',at(0,0,.6,berry,20)]
}
const svg=art=>Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="720" height="640" viewBox="0 0 180 160">${art}</svg>`)
const render=(key,art)=>sharp(svg(art)).resize(360,320).webp({lossless:true}).toFile(path.join(output,'drink_'+key+'.webp'))
async function main(){
  for(const [key,[drink,pose,trim]] of Object.entries(drops)){
    if(process.argv[2] && process.argv[2]!==key) continue
    await render(key,scenes[pose](drink,trim))
    await render(key+'_seal',at(90,82,1.5,drink))
  }
}
main().catch(err=>{console.error(err);process.exitCode=1})
