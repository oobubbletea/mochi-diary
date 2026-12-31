// Rebuild the transparent stamps and photo strip scenes with Node and sharp. Coordinates in 180 x 160.
const sharp = require('sharp')
const path = require('path')
const out = path.resolve(__dirname, '../app/src/main/res/drawable-nodpi')
const ink='#6b625e', milk='#fffbec', gray='#cecece', paw='#aaa7a4'
const p=(c,d)=>`<path fill="${c}" d="${d}"/>`
const e=(c,x,y,a,b=a)=>`<ellipse fill="${c}" cx="${x}" cy="${y}" rx="${a}" ry="${b}"/>`
const l=(c,w,d)=>`<path d="${d}" fill="none" stroke="${c}" stroke-width="${w}" stroke-linejoin="round" stroke-linecap="round"/>`
const at=(x,y,s,d,r=0)=>`<g transform="translate(${x} ${y}) rotate(${r}) scale(${s})">${d}</g>`
const head=p(gray,'M-54 5C-54-17-33-45 0-45S54-17 54 5C54 28 35 45 0 45S-54 28-54 5')
const eye=p(ink,'M-11-1C-9-4-3 0 8-3C12-4 14 1 8 2C1 4-13 4-11-1')
const happy=p(ink,'M-10 1Q0-10 10 1C12 4 8 6 6 4Q0-1-6 4C-9 6-13 4-10 1')
const smile=l(ink,3.8,'M-4 0Q0 5 5 0')
const dot=e(ink,0,1,3.8,4.3)
const face=(eyes=eye,mouth=smile)=>at(-22,0,1,eyes)+at(22,0,1,eyes)+at(0,8,1,mouth)
const hand=(x,y,r)=>at(x,y,1,p(paw,'M-10 1C-10-7 0-9 6-6C13-2 9 6 3 7C-5 9-11 6-10 1'),r)
const star=p('#efbd60','M0-14C3-14 1-5 12-2Q17 0 11 2C1 4 3 14 0 14S-3 4-12 2Q-17 0-12-2C-2-4-3-14 0-14')
const leaf=p('#86a46b','M0 0Q-6-21 21-24Q24-4 0 0')
const roastBean=p('#986b50','M-9 2C-9-15 8-17 9-2C10 13-8 18-9 2')+
  p('#efd3ad','M2-11C-7-1 7 2-2 11C3 1-9-1 2-11')
const berry=p('#dc7c79','M-37-10C-39-40-8-42 0-37C18-42 40-32 37-9Q33 19 9 39Q0 46-10 39Q-34 20-37-10')+
  p('#789765','M-1-32Q-18-56-26-33L-12-28Q-26-28-26-14Q-11-13 0-24Q10-12 25-17Q24-26 13-29L25-34Q16-51-1-32')+
  [[-21,-4],[0,-6],[21,-4],[-10,12],[10,12],[0,27]].map(([x,y])=>e('#ffe0ab',x,y,2.8,4)).join('')
const antlers=(x,y,k)=>[-1,1].map(d=>at(x+d*25*k,y,k,l('#4d76b4',8,`M0 0Q${d*20}-13 ${d*15}-34 M${d*12}-13Q${d*29}-15 ${d*30}-26`))).join('')
const flower=at(-5,3,1.7,leaf,-115)+at(8,4,1.7,leaf,32)+at(0,4,1.55,leaf,119)+
  Array.from({length:6},(_,i)=>at(0,0,1,p('#b0c7b4','M0 2C-37-17-5-57 11-31Q21-15 0 2'),i*60)).join('')+
  Array.from({length:6},(_,i)=>at(0,0,.88,p('#fffbed','M0 2C-37-17-5-57 11-31Q21-15 0 2'),i*60)).join('')+e('#e7b862',0,0,9)
const cup=(color,lid,emblem)=>p(color,'M-31-29L31-29L25 36Q25 43 17 43H-16Q-25 43-25 35Z')+
  p(lid,'M-36-23Q-39-29-31-32L-29-40Q-28-44-22-44H23Q29-44 30-36L31-32Q40-30 36-23Q35-20 28-20H-29Q-35-20-36-23')+emblem
const camera=p('#465566','M-34 22Q-43 22-43 13V-16Q-43-23-32-23H-17L-10-32H9L17-23H35Q43-22 43-15V15Q43 22 34 22Z')+p('#95b0b6','M-43-12H43V14H-43Z')+e('#e7e5d7',0,0,22)+e('#354354',0,0,17)+e('#fffef4',-6,-7,4)+e('#e89172',30,-17,3)
// Each mark is a small companion to the pose. Avoid tiny printed type at stamp size.
const dark='#4e4a50',white='#fffdf5',red='#d55756',teaInk='#215e42'
const both=art=>art+'<g transform="scale(-1 1)">'+art+'</g>'
const flake=Array.from({length:6},(_,i)=>at(0,0,1,l(white,4.4,'M0 0V-17M-5-12L0-7L5-12'),60*i)).join('')
const one=p(teaInk,'M-23-5Q-14-7-12-15L-6-15Q-12 4-10 8L-6 10L-6 13H-25L-24 10L-20 8L-16-4H-23')+
  [2,17].map(x=>at(x,0,1,e(teaInk,0,1,6,6)+p(teaInk,'M0-4Q2-11 8-11Q8-6 0-4')+
    e(teaInk,-4,11,2.3)+e(teaInk,3,11,2.3))).join('')
// Round-tipped shoots and an offset snow dot, distinct from the angular Mixue flake.
const snowSprig=c=>[-72,-12,48,108,168,228].map(a=>at(0,0,1,l(c,3.1,'M0 0L0-14')+e(c,0,-14,4.7),a+12)).join('')+e(c,9,-16,3.1)
const jasmine=c=>Array.from({length:4},(_,i)=>at(0,0,1,p(c,'M0-1C-6-3-9-12 0-21C8-13 6-5 0-1'),i*90)).join('')
const deer=both(l(white,4,'M5 1Q17-3 12-14M14-6Q21-7 20-11'))+p(white,'M0 19C-24 6-10-5 0 4C10-6 25 6 0 19')
const siren=at(0,-4,1.16,star)+both(l('#e2f5db',3.5,'M1 17Q7 10 17 11M8 20Q12 16 16 17'))
const rouge='#b93947',pearl='#fff6e0'
const opera=e(rouge,0,0,23)+e(pearl,0,6,12,10)+both(at(5,6,.35,eye.replace(ink,rouge)))+
  [-2,-1,0,1,2].map(i=>e(pearl,i*7,-13+2*i*i,4.25)).join('')+
  both(l(pearl,2.5,'M16 1L16 12'))+e(rouge,0,10,1.5)
// A continuous arc of pompons, ear rosettes and pendants, following the brow.
const headdress=p(rouge,'M-51 6Q-43-29 0-31Q41-32 52 6L41 16Q28-7 0-7Q-29-7-41 16Z')+
  both(l(rouge,3.4,'M48 13Q48 29 50 45')+e('#e9b261',49,31,3.8)+
    p(rouge,'M50 36Q56 40 55 56L46 56Q45 43 50 36')+
    e(rouge,48,12,12)+e(pearl,48,12,8)+e('#de8c53',48,12,4.3))+
  [-2,-1,0,1,2].map(i=>at(20*i,-21+4.65*i*i,1,e(rouge,0,0,13)+e(pearl,0,0,9.8))).join('')+
  both(e('#eaaf57',11,-10,3.2)+e('#eaaf57',29,-3,3.2))+
  p(rouge,'M-7-11L0 3Q2 5 7-11Z')+at(0,-5,.43,star)
const crown=p('#f2b74f','M-16 6L-20-9Q-20-11-17-10L-8-5L-1-14Q0-16 2-13L9-5L18-9Q21-10 20-7L16 6Z')
const snowy=e(white,0,6,17,14)+at(0,-8,.74,crown)+both(at(7,5,.36,eye))+at(0,8,.58,smile)
const gu=e('#343333',0,0,22)+e('#ffe2b6',0,0,18)+
  p(dark,'M-3-15Q0-17 3-13L2-1H-2ZM-14-10L-5-9Q-4-3-14-8ZM6-9L12-11L15-7L5-6Z')+
  l(dark,3.9,'M-9 4L8 3L6 12L-6 13Z')
const moustache=both(p(white,'M0-4C-8-11-13 1-22 0Q-17 5-11 4L-13 6Q-4 8 0 3Z'))
const grand=at(0,2,1.06,moustache)
const cotti=l(white,5,'M15 9C24-10 1-25-12-11C-25 3-9 24 7 16M15 9Q8 10 8 0Q3-10-5-4C-14 5 3 13 7 2')
const avocado=p('#54814d','M-15 0C-11-11-12-26 1-26Q13-26 15-5C29 28-27 31-15 0')+
  p('#dbe788','M-10 1Q-5-24 2-20Q8-19 12 3C17 20-17 21-10 1')+e('#95654b',1,6,8)
const more=e('#205942',0,0,21)+l(milk,2.35,'M-11-11H10M-6-14V-8M-10-4H10M-8 1H8M0-7V16M-1 1Q-4 11-12 12M1 1Q4 11 12 12')+e(milk,7,-11,3)
const manner=l('#544439',2.7,'M-19-14H19L0 18Z')+
  p('#cb9e72','M-23-9H23V5H-23Z')+l('#544439',2.5,'M-20 1H-10 M-6 2L-5-6L0 0L6-6L7 2 M11 1H20')
// Rounded, hand-lettered 卡旺卡. Two identical 卡 flank the little rising sun in 旺.
const kaStroke=l(white,2.7,'M-1-8V8M0-6H5M-5-2H6M0 0L5 4')
const ka=at(-19,0,1,kaStroke)+at(19,0,1,kaStroke)+
  l(white,2.2,'M-9-6H-3V6H-9ZM-9 0H-3M1-6H9M5-6V7M2 0H8M1 7H9')
// The broad, upswept horn mark becomes a second sleeping face.
const cow=p('#493a37','M-28-14C-24 14 23 18 28-14L26 14Q25 20 15 21L11 24Q0 26-11 24L-15 21Q-24 20-26 14Z')+
  both(at(10,13,.54,eye.replace(ink,milk)))+at(0,16,.62,smile.replace(ink,milk))
const cold=(color,lid,logo)=>p(color,'M-32-32H32L26 35Q25 43 18 43H-18Q-25 43-26 35Z')+
  l(lid,8,'M-33-32H33')+at(0,3,1,logo)
const scarf=p('#cc4c50','M-33-6Q0 3 32-5Q40-6 36 6Q34 12 12 12L-12 12Q-37 10-38 1Q-39-8-33-6')
// Stepped Huizhou gable with a tiny mandarin hanging from the left eave.
const roofTile='#55575b'
const huiGable=p('#fffdf6','M-31 10L-31-3H-20V-12H-10V-21H10V-12H20V-3H31V10Q30 12 26 10Q0 1-26 10Q-31 12-31 10Z')+
  both(p(roofTile,'M8-21H12V-13Q20-12 24-16C26-10 22-8 18-8L9-9Q8-9 8-11Z')+
    p(roofTile,'M18-10H22V-4Q30-3 35-7Q36 1 29 1L19 0Q18 0 18-2Z'))+
  p(roofTile,'M-14-25Q-9-22 0-22Q9-22 14-25Q15-18 9-18H-9Q-15-18-14-25')
const tangerine=l(roofTile,2.1,'M-29 0V7')+e('#ee8c3b',-29,11,6.4,5.9)+at(-29,6,.265,leaf,23)
const hats={
  huizhou:huiGable+tangerine,
  teaCap:e('#6687a3',1,-21,3.8,2.5)+
    p('#84a9c7','M-26 3C-25-13-15-22 0-21Q24-22 28 4Q13 11-2 7Z')+
    p('#7498b8','M4-21Q25-20 28 4Q20 8 14 7Q13-14 4-21Z')+
    p('#6689aa','M-26-1C-56 5-46 14-33 12Q-18 9 11 6Q2-2-26-1Z')+
    p('#96b9d3','M-25-2Q3-3 13 5Q-20 4-38 10Q-47 10-43 6Q-37 0-25-2Z')+
    at(-6,-10,.44,one.replaceAll(teaInk,white)),
  beret:p('#444447','M-29 7C-39-11-5-22 21-14Q48-4 25 4Q6 2-14 13Q-22 17-29 7')+l('#444447',6,'M-4-11L-9-20'),
  sprout:at(0,0,1.2,leaf,-105)+at(0,0,1.1,leaf,8),
  opera:headdress,
  horns:both(p('#634d43','M19 1Q43 3 46-14Q50 10 23 11Z')+at(46,17,1,e('#645145',0,0,12,6),-16))
}
// Pose each drink independently. A straw path starts at the mouth and ends at the lid.
const hold=(x,y,s,angle,art)=>at(x,y,s,art+hand(-30,8,50)+hand(30,8,-45),angle)
const pal=(x,y,a,eyes=eye,mouth=smile,dx=0,dy=-10)=>at(x,y,1.05,head+at(dx,dy,1,face(eyes,mouth)),a)
const straw=(c,d)=>l(c,5,d)
const steam=l('#b79d8d',3,'M0 0Q6-5 1-10T1-20 M12-1Q17-6 12-12')
const capColor='#e3e0da', lidWhite='#fffefa'
const lidTop=p(lidWhite,'M-32-36L-29-45Q-28-50-24-50L24-50Q28-50 29-45L32-36Z')+l(capColor,1.6,'M-32-36L-29-45Q-28-50-24-50L24-50Q28-50 29-45L32-36')+l('#e5e1db',7,'M-32-35H32')+l(lidWhite,5,'M-32-36H32')
const plug=at(10,-51,.9,p('#db505a','M0 3C-18-7-6-16 0-9C7-16 16-7 0 3'))
const tall=c=>p(c,'M-31-34H31L24 46Q23 53 17 53H-17Q-23 53-24 46Z')
const cupText=(s,x,y,size,c,w=700)=>'<text x="'+x+'" y="'+y+'" font-family="Microsoft YaHei" font-weight="'+w+'" text-anchor="middle" font-size="'+size+'" fill="'+c+'">'+s+'</text>'
const good=tall('#efcda0')+p('#ffe7bd','M-31-34H31L27 4Q11-9 5-4Q-10 6-28 4Z')+
 p('#d7a674','M-25 32Q-12 40-1 32T25 31L24 46Q23 53 17 53H-17Q-23 53-24 46Z')+
 lidTop+at(-21,0,1,plug)+at(0,-10,.63,gu)+cupText('古茗',0,20,12,'#4c3930')
const fresh=tall('#eb9597')+p('#df676d','M-26 25Q-15 29-5 20Q7 12 26 19L24 46Q23 53 17 53H-17Q-23 53-24 46Z')+
 p('#fff5dd','M-31-35L31-35L29-14Q22-18 5-14Q-13-10-29-14Z')+
 [[-14,31],[4,36],[13,25],[-7,44]].map(([x,y])=>e('#fdb498',x,y,2,3)).join('')+
 lidTop+plug+'<rect x="-17" y="-19" width="34" height="34" rx="3" fill="#99bf43"/>'+at(0,-2,.74,snowSprig(white),-14)
const boba=p('#e4bd8b','M-34-34H34L32-18L29-15L23 40Q22 46 17 46H-17Q-22 46-23 40L-29-15L-32-18Z')+
 l('#b39065',1.8,'M-30-17Q-4-14 30-17')+l('#f6e5cf',5,'M-34-34H34')+
 at(0,-2,.8,one)+l('#367159',1.5,'M-17 13Q-9 11-2 13T17 13')+
 [[-17,29],[-8,26],[2,29],[11,26],[17,32],[-15,38],[-6,35],[5,38],[14,40]].map(([x,y])=>e('#694637',x,y,3.7)).join('')
// A little dumpling taking a sip, echoing the larger one holding the cup.
const tea=tall('#af7b94')+p('#814963','M-27 11Q-12 21 1 13Q14 5 27 10L24 46Q23 53 17 53H-17Q-23 53-24 46Z')+
 p('#fff6e8','M-31-35H31L29-14Q15-20 5-13Q-14-8-29-14Z')+lidTop+
 at(0,5,1,l('#fff1cf',2.4,'M-7-1C-6-16 14-17 17-2C20 12 5 14-4 8')+
 p('#fff1cf','M-7-5Q-4-17 10-13Q22-8 18 5Q16 10 12 11L10 2Q7-6-7-5')+
 at(0,0,.33,eye.replace(ink,'#fff1cf'),12)+l('#fff1cf',2.4,'M-3 5L-9 6')+
 at(-13,9,.95,p('#fff1cf','M-7-7H7L5 8H-5Z')+l('#fff1cf',2,'M-8-7H8'),40),7)
const kawa=p('#ee9f4c','M-31-34H31L27 43Q27 51 20 51H-20Q-27 51-27 43Z')+
 p('#eba04e','M-31-34H31L29 0Q12 7 1 0Q-16-7-29 1Z')+
 p('#fff1d6','M-31-33H31L30-25Q15-17 7-23Q-6-27-18-20L-30-16Z')+
 l('#eee7df',11,'M-29-35H29')+l(lidWhite,7,'M-29-36H29')+
 at(0,-1,.84,ka)+cupText('COME WONKA',0,37,5.8,white)
const embrace=(x,y,s,r,art)=>at(x,y,s,art+hand(-28,8,48)+hand(28,8,-42),r)

const latte=cup('#557cba','#354f83',at(0,10,1,deer))
const green=cup('#488675','#295b50',at(0,9,1,siren))
const molly=cup('#f1b9c3','#423b41',at(0,10,1.02,jasmine('#48383c')))
const chagee=cold('#ffefdc',rouge,opera)
const snow=cold('#df6260','#b04447',snowy)
const yeye=cup('#7db699','#395c4a',at(0,8,1,grand))
const coffee=cup('#d85a54','#9f3e3a',at(0,10,1,cotti))
const chunks=[[-19,-39,-14],[-7,-48,19],[8,-41,-18],[20,-37,8],[-5,-36,31]].map(([x,y,r],i)=>
  at(x,y,1,p(i%2?'#96b454':'#bed579','M-8-5Q-8-9-4-9H6Q9-9 9-6V6Q9 9 6 9H-5Q-8 9-8 5Z'),r)).join('')
const yogurt=chunks+cold('#f9f9e6','#b9d188',more)+p('#9dbb70','M-26 24Q-11 16-1 24T26 21L25 36Q24 43 16 43H-17Q-25 43-26 35Z')
const flat=cold('#8cb0cb','#35435c',p('#cb9e72','M-31-23Q0-18 31-23L27 22Q0 27-27 22Z')+manner)+e('#35435c',0,-32,34,7)+e('#a9704f',0,-31,29,4)
const bull=cold('#f9ead2','#725544',at(0,4,1,cow))+at(0,-13,.48,star)
const bothSpecs=(x,y)=>at(x,y,1,both(l('#977247',3,'M5 0A17 16 0 1 0 39 0A17 16 0 1 0 5 0'))+l('#977247',3,'M-5 0Q0-4 5 0'),-4)
// The raised rim meets the mouth at (93, 76).
const sipFace=at(-19,0,.84,eye)+at(19,0,.96,eye)+at(0,8,1,dot)
const drawings={
  heytea:[at(0,-1,.98,tea),at(110,78,1.05,head+at(-16,-6,1,sipFace),17)+
    embrace(67,110,.78,58,tea)],
  yidiandian:[boba,pal(91,66,0,happy,dot,0,-6)+at(78,29,.96,hats.teaCap,-14)+
    straw('#fff9eb','M91 69L100 75L99 96')+embrace(99,116,.83,3,boba)],
  nayuki:[at(0,3,.90,fresh),pal(75,74,5,happy)+at(52,32,.45,berry,46)+
    embrace(121,111,.8,-6,fresh)],
  luckin:[latte,antlers(88,53,1.02)+pal(88,85,3)+hold(56,120,.8,-6,latte)+at(160,75,.97,roastBean,35)],
  starbucks:[green,pal(82,80,1,happy)+at(82,32,1.54,crown)+at(82,27,.65,star.replace("#efbd60",milk))+
    hold(115,119,.8,7,green)+at(20,54,.68,star)],
  molly:[molly,pal(96,79,-3,eye,smile,2,-8)+at(131,32,.63,flower,9)+
    at(153,56,.32,flower,6)+hold(57,115,.88,-6,molly)+at(36,45,.59,jasmine('#df9cae'),-16)],
  chagee:[chagee,pal(93,93,0,eye,dot,0,-14)+at(93,57,1.03,hats.opera)+
    straw(rouge,'M94 88L104 93L105 107')+hold(96,122,.75,-2,chagee)],
  mixue:[snow,pal(76,79,5,eye,smile,2,-8)+at(61,32,1.36,crown,-13)+at(73,113,1.05,scarf,6)+
    at(141,42,.73,flake.replaceAll(white,'#98bac8'))+straw(red,'M128 92L141 62')+hold(120,115,.86,7,snow)],
  goodme:[at(0,3,.90,good),pal(103,70,-5)+at(92,30,1.1,leaf,19)+embrace(60,112,.78,7,good)],
  yeye:[yeye,pal(81,74,-4,eye,at(0,10,1.52,moustache),0,-9)+
    bothSpecs(81,66)+hold(119,116,.87,6,yeye)],
  cotti:[coffee,pal(100,77,-6,happy,smile,-1,-9)+at(122,35,.93,hats.beret.replaceAll('#444447',red),17)+
    at(47,70,1,steam,-8)+hold(59,118,.84,-3,coffee)],
  moreyogurt:[at(0,7,.96,yogurt),pal(74,78,-5,happy,smile,-5,-10)+
    at(50,37,1.06,avocado,-34)+straw('#456d49','M133 95L144 52')+hold(118,117,.88,7,yogurt)],
  manner:[flat,pal(88,77,1,eye,smile,0,-13)+at(44,75,.88,steam,-13)+
    hold(89,114,.96,-2,flat)],
  kawangka:[at(0,-3,1,kawa),pal(77,76,-6,eye,smile,-3,-7)+at(64,36,1,hats.huizhou,-12)+
    embrace(117,111,.8,7,kawa)],
  taibenniu:[bull,pal(96,81,-4,eye,dot,-4,-10)+at(94,41,1,hats.horns,-4)+
    straw(dark,'M92 79L76 80L67 92')+hold(58,115,.88,8,bull)]
}
async function render(key,drawing) {
  const svg=`<svg xmlns="http://www.w3.org/2000/svg" width="720" height="640" viewBox="0 0 180 160">${drawing}</svg>`
  await sharp(Buffer.from(svg)).resize(360,320).webp({lossless:true}).toFile(path.join(out,'drink_'+key+'.webp'))
}
const booth={
  snap:at(88,87,1.06,head+at(0,-15,1,face(eye,smile)),-5)+at(99,119,.98,camera,-6)+hand(59,125,47)+hand(141,115,-48)+at(149,56,.9,star),
  peek:'<defs><clipPath id="edge"><rect width="180" height="108"/></clipPath></defs><g clip-path="url(#edge)">'+at(88,88,1.18,head+at(0,0,1,face(happy,smile)),7)+'</g>'+hand(53,108,6)+hand(119,108,-2),
  heart:at(83,82,1.13,head+at(0,-5,1,face(eye,smile)),6)+at(91,124,.8,p('#df8d8b','M0 36Q-61 0-33-21Q-16-32 0-13Q18-32 34-20Q61 1 0 36'),-8)+hand(60,127,50)+hand(119,122,-42),
  nap:at(88,99,1.08,head+at(0,3,1,face(eye,dot)),-12)+hand(56,138,8)+hand(125,138,-8)+l('#8997af',4,'M115 38h13l-13 12h13 M135 13h19l-19 18h19')
}

// Four more end stamps, plus poses that only appear between frames.
const heart=p('#e48789','M0 36Q-61 0-33-21Q-16-32 0-13Q18-32 34-20Q61 1 0 36')
const envelope=p('#f5cf94','M-38-22H38Q43-22 43-16V23H-42V-17Q-42-22-38-22')+
  p('#fff0ce','M-41-22H41L0 7Z')+at(0,4,.32,heart)
const wand=l('#9a7961',7,'M0 0V70')+at(0,0,1.75,star)
const note=l('#7299aa',5,'M0 0V-28L20-33V-5')+e('#7299aa',-6,0,10,7)+e('#7299aa',14,-5,10,7)
const nightcap=p('#8d9bb4','M-46 4Q-28-40 19-17L48 10Q10-6 9 20Q-16 4-46 4')+e(milk,48,12,11)
const frame=p('#7a8d9c','M-40-29H40V36H-40Z')+p('#fffdfa','M-36-26H36V32H-36Z')+
  p('#abd2dd','M-30-20H30V20H-30Z')+e('#fff2ae',14,-8,7)+p('#739d85','M-30 9L-11-6L4 8L14 1L30 12V20H-30Z')
const dash=l('#96a1a4',5,'M14 92H30M8 110H25M25 129H39')
const motion=l('#dc9a66',5,'M131 37L139 21M145 50L161 41')
const waving=at(85,94,1.06,head+at(0,-6,1,face(happy,smile)),9)+hand(47,127,35)+hand(140,80,-64)+motion
Object.assign(booth,{
  wish:pal(74,90,-8,happy)+at(141,57,1,wand,24)+hand(120,104,-25)+hand(55,129,30)+at(28,41,.86,star),
  bloom:pal(78,91,3)+at(52,40,.59,flower,-9)+l('#819e75',6,'M111 140Q138 115 139 85')+at(142,85,.59,flower,12)+hand(120,126,-23)+hand(50,126,18),
  music:pal(84,89,-8)+l('#60859c',11,'M23 96C10 6 133-1 142 78')+
    at(26,99,1,e('#486377',0,0,15,22),-14)+at(141,80,1,e('#486377',0,0,15,22),-11)+at(147,44,.88,note,13)+hand(48,115,37)+hand(124,102,-45),
  mail:pal(86,82,-4,happy)+at(95,120,1,envelope,9)+hand(54,113,43)+hand(137,125,-39)+at(143,42,.44,heart,12),
  wave:waving,
  run:dash+pal(92,82,-12,eye,dot,6,-6)+hand(56,119,55)+hand(145,81,22)+at(157,42,.82,star),
  print:pal(96,81,10,happy)+at(77,116,.95,frame,-12)+hand(39,118,38)+hand(114,121,-36),
  roll:at(87,77,1.13,head+at(0,0,1,face(eye,dot)),153)+hand(38,57,-29)+hand(115,33,32)+l('#ac9d8b',5,'M132 133Q156 118 157 92'),
  dream:at(87,98,1.05,head+at(0,0,1,face(eye,smile)),8)+at(120,39,.53,heart,12)+at(147,16,.28,heart,22)+hand(50,129,12)+hand(121,136,-2),
  bud:pal(88,89,7,happy)+at(89,45,1.26,hats.sprout,9)+hand(48,121,28)+hand(125,124,-19),
  hum:at(95,88,1.08,head+at(2,0,1,face(eye,dot)),15)+at(35,56,.86,note,-13)+hand(52,101,75)+hand(139,112,-25),
  toss:pal(75,93,10,happy)+at(136,41,.77,envelope,18)+hand(124,84,-60)+hand(45,133,12)+l('#ca9170',5,'M143 93Q156 83 158 71'),
  doze:at(90,104,1.1,head+at(0,0,1,face(eye,dot)),16)+at(125,65,.85,nightcap,-16)+hand(54,134,12)+hand(121,140,3),
  flash:pal(75,75,3,happy)+at(97,107,.97,camera,7)+hand(56,107,42)+hand(136,122,-44)+motion+at(106,30,1.02,star)
})

module.exports={ink,milk,gray,paw,p,e,l,at,head,eye,happy,smile,dot,face,hand,star,leaf,berry,both,pal,heart,note}
if(require.main===module)Promise.all([
  ...Object.entries(booth).map(([key,art])=>render('booth_'+key,art)),
  ...Object.entries(drawings).flatMap(([key,[small,large]])=>[
  render(key,large),render(key+'_seal',at(90,80,1.46,small))
])]).catch(err=>{console.error(err);process.exitCode=1})
