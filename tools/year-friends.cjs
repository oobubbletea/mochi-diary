// Paired annual frontispieces. Reuse the same cheeks, eyes and paws as the photo booth.
const sharp=require('sharp')
const path=require('path')
const {ink,milk,p,e,l,at,eye,happy,smile,dot,hand,star,leaf,berry,both,pal,heart,note}=require('./drink-stamps.cjs')
const out=path.resolve(__dirname,'../app/src/main/res/drawable-nodpi')
const blush='#edaca1', tan='#ce9065', cocoa='#986044', peach='#f3b2af', jade='#7ea994', gold='#edb256'
const blob=c=>p(c,'M-41 4C-41-19-23-35 0-35C25-35 41-13 41 5C41 22 26 34 0 34C-27 34-41 22-41 4Z')
const eyes=both(e(ink,16,-4,3.2,4.2))
const nose=e(ink,0,3,4.3,3.5)
const cheeks=both(e(blush,24,5,5,2.8))
const happyEyes=both(at(17,-3,.68,happy))
const snout=c=>e(c,0,11,23,15)+both(e(ink,9,10,2.4,3.2))
const foot=(c,x,y,r=0)=>at(x,y,.83,hand(0,0,r).replace('#aaa7a4',c))
const sprig=at(-1,0,.86,leaf,18)+at(1,0,.73,leaf,-90)
const tiny=at(0,0,.8,star,9)
const hearts=at(0,0,.34,heart,-13)
const ear=(c,a)=>both(at(25,-24,1,p(c,'M-12 10Q-11-10-4-25Q0-33 7-22Q14-8 12 12Z'),a))
const sleep=both(at(16,-3,.61,eye,4))
const ratC='#93a5bb'
const rat=both(e(ratC,28,-27,19)+e(peach,28,-27,11))+blob(ratC)+eyes+nose+cheeks+
 both(l(ink,2.5,'M31 6L46 3M32 12L46 15'))
const cheese=p('#f2bf60','M-21 13L-19-5L14-21Q24-14 22-1V14Z')+p('#ffe2a0','M-19-5L14-21Q24-16 22-4Z')+e('#d89442',-7,4,4)+e('#d89442',11,9,3)
const ox=both(p('#ccaa72','M15-23Q20-52 26-44Q28-27 40-26L28-14')+at(38,-16,1,e('#a4785b',0,0,17,9),24))+
 blob('#fffaeb')+p('#ad785b','M-39-7Q-30-33-5-35Q-5-14-20-14Q-34-12-39-7')+eyes+snout(peach)
const tiger=both(e(gold,29,-26,14)+e('#b37849',29,-26,8))+blob(gold)+both(
 p('#965b3a','M-2-35Q0-9 4-35M11-34Q8-13 18-31M38-10Q14-9 40-3M41 3Q17 5 40 11'))+
 e('#fff1d7',0,12,22,13)+happyEyes+nose+at(0,8,.7,smile)
const rabbit=both(at(17,-36,1,e('#fffaf0',0,-8,12,29)+e(peach,0,-11,6,18),14))+
 blob('#fffaf0')+eyes+cheeks+at(0,4,.75,smile)
const dragon=both(l('#d89e50',7,'M15-29Q14-49 24-57M17-37Q30-39 31-47')+
 at(32,-23,1,p('#5e9983','M-8 0Q8-15 21-10Q17 9-4 10Z'),-8))+
 blob('#91c2a6')+p('#f7d282','M-14-32Q-2-39 4-45Q14-31-1-25Q10-34 14-30Q14-22 0-18Q-18-21-14-32')+
 happyEyes+snout('#f9ddab')+both(l('#b57243',2.8,'M19 14C43 26 55-12 44-4'))
const snake=l(jade,25,'M-21 30C45 56 37 10 19 7Q-3 3 4-22')+
 l('#cde0b4',9,'M-26 32Q-1 40 5 24Q-4 13-2-13')+
 at(-6,-29,.95,blob('#9cc794')+eyes+cheeks+smile+l('#e27572',3,'M0 5L-3 15L-8 18M-3 15L0 20'),-12)+
 at(-9,-61,.75,sprig)
const horse=at(29,-6,1,p('#975944','M-13-23C18-51 38-23 26-18C56-12 35 5 32 5Q55 32 2 31Z'))+
 ear(tan,14)+blob(tan)+p('#ffefd7','M-9-32Q0-40 9-33L5-2L13 12H-10L-5-3Z')+
 p(cocoa,'M-12-32Q-6-56 20-40L13-34Q36-33 30-18Q22-24 11-19Q-7-10-12-32')+
 eyes+snout('#ffdfb4')
const wool='#fff9eb'
const sheep=both(at(35,-2,1,e('#d3ad87',0,0,17,8),16))+
 Array.from({length:12},(_,i)=>at(0,0,1,e(wool,0,-30,15),30*i)).join('')+
 e('#f1cfaa',0,5,31,26)+sleep+cheeks+at(0,6,.84,smile)+
 both(e(wool,12,-23,14)+e('#c49365',35,-14,14)+l('#ffe2b1',3.2,'M28-8C17-22 47-29 42-11Q35-3 34-14'))+e(wool,0,-21,13)
const monkey=both(e('#b58058',38,0,15)+e('#f4c391',38,0,9))+blob('#b58058')+
 both(e('#ffe0b4',13,-4,18,20))+e('#ffe0b4',0,12,29,18)+happyEyes+at(0,5,1.2,smile)
const chick=at(0,-34,1,e('#de746a',-12,0,10,13)+e('#de746a',2,-5,9,16)+e('#de746a',14,1,10,11),12)+
 blob('#fff7e0')+eyes+cheeks+e('#df7163',0,16,5,8)+p(gold,'M-11 5Q0-9 11 5Q0 17-11 5Z')
const dog=blob('#edc085')+both(p('#b97e52','M21-29C32-49 63 6 45 8Q32 11 21-29'))+
 e('#fff6e4',0,9,20,14)+eyes+nose+e('#ec8a80',0,16,6,9)+both(l(ink,2.8,'M0 4Q0 14 10 10'))
const pig=ear(peach,32)+blob('#f7bdb9')+sleep+snout('#e8908d')+cheeks
const scenes={
 rat:pal(121,98,4,eye,smile,1,3)+at(114,45,.76,rat,-6)+at(166,117,.92,cheese,-7)+hand(147,122,30)+hand(187,116,-30),
 ox:pal(86,92,9,happy)+at(177,99,1.08,ox,-8)+at(102,49,1,sprig,8)+hand(119,123,18)+foot('#d4ac88',151,128),
 tiger:pal(87,94,-6,happy)+at(177,93,1.02,tiger,7)+hand(52,66,62)+hand(128,80,-66)+foot(gold,147,73,55)+foot(gold,216,64,-57)+at(133,44,.69,star),
 rabbit:pal(92,93,10)+at(176,102,1,rabbit,-8)+at(135,112,.45,berry,26)+hand(114,123,25)+foot(wool,152,122,-24),
 dragon:pal(80,99,8,eye,dot,-4,-8)+at(174,87,1,dragon,-6)+e('#ef9168',124,103,14)+e('#ffd6a1',120,98,4)+hand(111,115,18)+foot(jade,147,114,-32)+at(60,39,.72,star),
 snake:pal(94,85,5,eye,smile,-3,-6)+at(177,95,1,snake,8)+hand(75,123,30)+hand(136,119,-25)+at(53,48,.6,star),
 horse:pal(82,92,10,happy)+at(165,95,1.09,horse,-12)+hand(122,115,43)+foot(cocoa,192,122,-23)+at(128,34,.85,star,-12)+at(50,61,.5,star),
 sheep:pal(85,90,10,eye,smile,-1,-4)+at(174,96,1.04,sheep,-13)+hand(60,126,23)+hand(127,118,-23)+foot('#d6ae87',158,131,16)+at(130,38,.94,hearts),
 monkey:pal(93,94,-9,happy)+at(177,94,.99,monkey,9)+at(130,114,.8,p(gold,'M-24-14Q0 17 32-12Q21 40-24 1Z'),14)+hand(102,108,-40)+foot(tan,159,111,32)+at(134,38,.85,note,9),
 rooster:pal(107,99,-3,eye,dot,1,1)+at(114,45,.65,chick,10)+at(174,61,.81,note,12)+hand(68,124,27)+hand(150,121,-21)+at(192,88,.5,star),
 dog:pal(91,93,9,happy)+at(179,96,1.04,dog,-12)+hand(131,113,30)+foot('#edc085',158,122)+foot('#edc085',199,122)+at(138,40,1,hearts),
 pig:pal(89,89,10,eye,smile,-4,-8)+at(170,103,1.02,pig,-14)+hand(69,124,11)+hand(137,116,-19)+foot(peach,193,128,-18)+at(177,37,.71,p('#8ca1bc','M-12-10H12V-6L-3 7H11V12H-12V7L3-5H-12Z'),10)+at(62,39,.5,star)
}
const umbrella=p('#719bb9','M-70 4C-53-57 49-63 70 4Q49-5 32 7Q12-4 0 6Q-23-5-35 5Q-52-6-70 4')+
 p('#9fc6d8','M-35 5Q-33-28 0-42Q24-31 32 7Q12-4 0 6Q-23-5-35 5')
scenes.rain=pal(139,98,6)+l('#94775f',6,'M94 11V118Q98 138 113 124')+
 at(97,48,1.09,umbrella,-9)+hand(97,103,-26)+hand(176,126,-26)+
 l('#8fb9d0',6,'M36 85L29 96M60 108L53 120M213 38L206 49M227 79L220 90')
scenes.sun=pal(114,94,-12,happy)+hand(72,81,23)+hand(158,109,-16)+
 at(200,46,1,e('#f7bf59',0,0,23)+Array.from({length:8},(_,i)=>at(0,0,1,l('#ebab50',6,'M0-32V-38'),i*45)).join(''))+
 at(60,36,.83,star)+at(185,125,.65,star)
async function draw(){
 for(const [name,art] of Object.entries(scenes)){
  const svg='<svg xmlns="http://www.w3.org/2000/svg" width="780" height="480" viewBox="0 0 260 160">'+art+'</svg>'
  await sharp(Buffer.from(svg)).webp({lossless:true}).toFile(path.join(out,'year_'+name+'.webp'))
 }
}
module.exports={rat,ox,tiger,rabbit,dragon,snake,horse,sheep,monkey,chick,dog,pig,
  cheese,foot,wool,peach,jade,hearts,sprig,tan,cocoa,gold}
if(require.main===module)draw().catch(err=>{console.error(err);process.exitCode=1})
