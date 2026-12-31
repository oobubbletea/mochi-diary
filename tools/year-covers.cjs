// Annual book jackets. The middle 420 x 900 is the phone composition.
// Let the sky and landscape bleed another 60 units on each side for wider displays.
const sharp=require('sharp')
const path=require('path')
const {ink,p,e,l,at,eye,happy,smile,dot,hand,star,leaf,berry,both,pal,note}=require('./drink-stamps.cjs')
const {rat,ox,tiger,rabbit,dragon,snake,horse,sheep,monkey,chick,dog,pig,cheese,foot,wool,peach,jade,hearts,sprig,tan,cocoa,gold}=require('./year-friends.cjs')
const join=arr=>arr.join('')
const times=(n,f)=>join(Array.from({length:n},(_,i)=>f(i)))
const mirror=s=>'<g transform="translate(420 0) scale(-1 1)">'+s+'</g>'
const tint=(s,c)=>s.replace(/#[\da-fA-F]{6}/g,c)
const rect=(c,x,y,w,h,r=0)=>'<rect fill="'+c+'" x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" rx="'+r+'"/>'
const cream='#fff8e4',white='#fffdf8',lemon='#ffd581',sage='#789d81',pine='#557c71',coral='#e48269'
const sky=(a,b)=>'<defs><linearGradient id="air" x2="0" y2="1"><stop stop-color="'+a+'"/><stop offset=".62" stop-color="'+b+'"/></linearGradient></defs>'+rect('url(#air)',-60,0,540,900)
const horizon=(c,d)=>p(c,d+' L490 930H-70Z')
const scatter=(art,pts)=>join(pts.map(([x,y,s=1,r=0])=>at(x,y,s,art,r)))
const sparkle=(pts,c)=>scatter(tint(star,c||lemon),pts)
const cloud=p(white,'M-67 0C-71-8-54-17-41-16C-32-47 10-46 20-25C40-31 49-15 47-11Q72-8 66 0C61 7-62 9-67 0')
const clouds=pts=>scatter(cloud,pts)
const bird=l('#747c80',3.1,'M-12-5Q-3-5 0 3Q4-6 13-7')
const petal=(color,center)=>times(5,i=>at(0,0,1,e(color,0,-7,5.6,7),72*i))+e(center,0,0,4.4)
const daisy=petal(white,'#edb354')
const grass=both(p('#8ca967','M0 1Q-5-23-24-24Q-20-5 0 1'))+p('#719581','M0 0Q-10-29 1-41Q10-27 0 0')
const grassland=(c,d)=>horizon(c,d)+scatter(grass,[[21,635,.8,-12],[368,702,.56,12],[88,796,.43],[402,818,1.4,-22],[276,647,.4],[112,600,.35],[5,849,1.7,12]])+
 scatter(daisy,[[40,602,.5],[78,705,.86],[383,640,.69],[320,727,.43],[53,825,.52],[167,628,.45],[340,836,.88],[306,861,.43],[12,682,.4]])
const buddy=(x,y,k=1,angle=0,eyes=eye,mouth=smile,dx=0,dy=-5)=>at(x,y,k,pal(0,0,angle,eyes,mouth,dx,dy))
const paw=(x,y,a=0)=>at(x,y,1.5,hand(0,0,a))
const toes=(c,x,y,a=0)=>at(x,y,1.55,foot(c,0,0,a))
const crescent=p(cream,'M10-41A43 43 0 1 0 41 20Q11 29-4 6Q-18-16 10-41')
const stringStar=(x,y,k)=>e(cream,x,54,2.2)+l('#ffefc0',1.25,'M'+x+' 54V'+y)+at(x,y,k,tint(star,lemon),6)
const stars=sparkle([[47,126,.54],[362,236,.62,-14],[105,293,.57,18],[268,86,.4],[86,230,.28],[131,97,.33],[325,146,.41],[226,320,.51],[57,326,.24],[248,284,.25],[148,348,.32]],cream)
const snow=times(61,i=>e(white,(i*197)%446-12,(i*131)%503,1.4+i%4*.68))
const water=(c,d)=>horizon(c,d)+times(34,i=>rect('#ffffff68',i*139%477-36,580+i*71%320,10+i*13%54,3+i%3,3))
const hill=(c,y)=>horizon(c,'M-70 '+y+' Q44 '+(y-69)+' 205 '+y+' T490 '+(y-6))
const gingham=(c,y)=>rect(c,-60,y,540,900-y)+times(13,i=>rect('#ffffff40',-52+i*44,y,21,900-y))+
 times(10,i=>rect('#ffffff44',-60,y+i*44,540,20))
const cookie=e('#d39354',0,0,21)+e('#efbd78',0,-3,21)+scatter(e('#986049',0,0,3),[[-10,-7],[9,-11],[4,8],[-7,5],[13,1]])
const scenes={}
const motion=(x,y,k,a)=>at(x,y,k,l(white,5,'M-16-4L-35-9 M-10-15L-23-32 M3-19L1-34'),a)
const sprinkle=(c,pts)=>scatter(e(c,0,0,4.4,8),pts)
const swoop=(x,y,k,r)=>at(x,y,k,l(white,3,'M-20 8Q8-14 25-6M0 8Q10 2 19 3'),r)

// At midnight the littlest thief fishes the cheese straight off a sleepy face.
scenes.rat=sky('#94abcf','#e2d7ea')+at(327,306,1.05,crescent,7)+stars+
 horizon('#7587a8','M-70 440L-9 385L49 438V414L64 380L123 448V455L215 435L282 497L378 406L452 366L490 391')+
 times(14,i=>rect('#ffe6af',-28+i*37,444-(i%3)*13,13,19,3))+
 bothCurtains()+buddy(175,558,2.57,7,eye,dot,8,-3)+
 l('#879bb4',6,'M104 422C37 433 50 341 69 370Q81 388 65 387')+
 at(137,406,1.12,rat,9)+
 l('#995f46',6,'M153 433Q222 310 309 382')+l('#fff4d5',2.5,'M309 382L287 433')+
 toes('#849ab2',151,433,35)+toes('#849ab2',182,398,-25)+
 at(293,447,1.15,cheese,22)+motion(310,420,.72,92)+
 gingham('#dfa79c',641)+e('#fff7ea',196,679,132,28)+e('#ecddd1',196,679,108,17)+
 paw(103,642,-8)+at(321,560,1.4,hand(0,0,90))+swoop(342,532,.86,62)+
 scatter(cookie,[[156,665,1.21],[195,682,.82],[350,748,1,-12]])+at(245,675,.5,berry,28)+
 scatter(e('#c38b54',0,0,3),[[203,657],[227,672,.75],[214,664,1.3]])+
 sparkle([[200,323,.67],[85,297,.51]])+at(31,788,1.3,tint(leaf,sage),63)+at(45,795,1,berry,-27)
function bothCurtains(){
 const fabric=p('#faeadc','M-64 0H77Q69 190 18 314Q55 532 43 672H-64Z')+
 l('#d9a07e',10,'M-9 310L24 318')
 return fabric+mirror(fabric)
}
const mill=at(68,210,.93,p('#faf2de','M-13-12L-27 133H25L14-12Z')+p('#c77753','M-22-5L0-23L22-5Z')+
 times(4,i=>at(0,0,1,p('#b57650','M0-1L0-55H-12V-20Z'),90*i+34))+e(cream,0,0,5))
const pot=l('#568e90',10,'M-23-14C-72-35-64 29-23 12')+
 p('#619f9e','M10 4L58-27L65-18L24 23Z')+rect('#78b4ad',-32,-24,64,51,9)+
 rect('#528e90',-35,-28,70,9,4)+at(61,-23,1,rect('#467f86',-4,-13,9,26,3),-28)+at(0,2,.86,daisy)
scenes.ox=sky('#b8dce3','#fff1ce')+clouds([[6,138,.81],[390,265,.93],[212,287,.55]])+mill+
 hill('#c4d79c',337)+hill('#a7c492',388)+at(115,355,1.45,ox,5)+
 horizon('#8bb17e','M-68 391Q88 371 172 458T500 563')+
 grassland('#c9db9d','M-70 606Q141 556 490 649')+
 at(168,423,1.02,pot,30)+toes('#ad7f5c',123,399,36)+toes('#ad7f5c',171,439,-15)+
 times(3,i=>l('#68b9d3',4,'M'+(234+i*3)+' '+(437+i*3)+'q'+(27+i*9)+' -4 '+(40+i*8)+' '+(54+i*6)))+
 sprinkle('#62afcb',[[279,511,.8,-13],[308,524,.72,-16],[232,462,.75],[260,494,.55],[334,571,1,-26],[202,526,.87,22]])+
 e('#a7bc83',255,674,116,14)+buddy(251,588,1.9,-9,happy,smile,3,2)+
 at(239,508,1.54,sprig,7)+paw(162,634,32)+paw(337,623,-29)+
 scatter(petal('#ffad66','#f6f0d8'),[[71,658,.85],[345,685,1],[308,715,.58],[47,453,.72]])+
 scatter(grass,[[43,535,.9],[107,481,.49]])+sparkle([[314,437,.53],[339,387,.76]])
const fir=(c)=>rect('#986747',-5,-55,10,73)+p(c,'M0-124L-34-58H-21L-51 0Q-2 8 51 0L19-58H36Z')
const log=rect('#a16a50',-40,-7,80,15,7)+e('#edb07a',-34,0,7,7)
const flame=p('#ea8853','M3-69C8-29 26-42 26-58C56-15 26 8 0 8C-24 9-47-19-22-47Q-25-29-16-28Q4-50 3-69')+
 p('#ffde86','M2-39C2-20 19-18 15-6C12 7-11 8-15-5Q-17-16 2-39')
const marshmallow=(x,y,r)=>at(x,y,1,rect('#eac5a3',-14,-15,28,33,8)+rect(cream,-14,-15,28,28,8),r)
scenes.tiger=sky('#91a9c6','#ffce99')+stars+hill('#9393a9',449)+
 scatter(fir('#647687'),[[7,435,1.7],[71,418,.8],[380,455,1.72],[428,444,2.1]])+
 hill('#607b79',493)+hill('#e5ab76',588)+
 p('#ffdc95','M-60 609L157 270Q165 257 175 267L465 605Z')+
 p('#e09055','M168 262L316 606L472 611L286 301Z')+
 p('#94584c','M165 317Q112 459-19 603H305Q203 452 165 317')+
 l('#683e36',2,'M78 372Q155 408 254 368')+
 times(7,i=>e(i%2?cream:lemon,81+i*28,373+16*Math.sin(i*.54),6))+
 at(146,450,1.52,tiger,-12)+buddy(189,553,1.43,11,happy,smile,0,0)+
 toes(gold,106,493,21)+paw(166,586,22)+
 l('#6e4a38',5,'M209 456L311 488M250 574L282 536')+
 toes('#edac4e',211,457,-16)+paw(254,568,-21)+marshmallow(302,485,10)+marshmallow(283,535,34)+
 e('#d69660',308,656,104,16)+at(309,651,1.32,log,14)+at(309,650,1.24,log,-13)+at(309,634,1.26,flame)+
 sprinkle('#ffeca3',[[333,527,.55,33],[327,561,.69,10],[302,544,.47,10],[361,489,.42]])+
 scatter(grass,[[25,642],[382,717],[111,704,.69],[46,789,.5]])+
 sparkle([[335,435,.76],[348,463,.35],[99,262,.63]])
const patch=times(6,i=>at(0,0,1.65,tint(leaf,i%2?sage:pine),60*i))+at(10,-6,.66,berry,23)+at(-17,6,.39,berry,-5)
// A lopsided strawberry harvest: the fruit is almost bigger than the picker.
const basket=p('#c28e59','M-126 0H126L107 84Q103 100 84 100H-82Q-102 100-107 84Z')+
 times(8,i=>l('#e4af70',11,'M'+(-104+i*30)+' 8L'+(-90+i*26)+' 91'))+
 times(3,i=>rect('#f2be81',-117+4*i,20+26*i,234-8*i,11,5))+rect('#ac7549',-132,-8,264,21,10)
scenes.rabbit=sky('#f5cece','#fff0d8')+clouds([[13,168,1.17],[359,301,1.3],[118,330,.58]])+hill('#b5c69b',419)+
 scatter(patch,[[11,418,1.3],[418,439,1.48]])+hill('#d4dba9',533)+
 at(219,672,1.09,rect('#eba5a0',-220,-59,442,156,13)+times(13,i=>rect('#ffffff60',-212+34*i,-59,15,156))+
 times(4,i=>rect('#ffffff66',-220,-53+i*40,442,17)),-7)+
 l('#be814a',15,'M-9 574C-55 320 228 330 226 577')+
 at(121,517,2.05,rabbit,-12)+scatter(berry,[[20,536,.75,-27],[63,562,.69,-12],[163,559,.61,31]])+
 at(104,565,1.03,basket)+toes(wool,114,570,25)+
 buddy(301,607,1.5,14,happy,smile,0,4)+
 at(270,463,2.12,berry,11)+at(202,488,1.97,foot(wool,0,0,37))+paw(246,553,27)+paw(332,543,-32)+
 motion(322,386,.92,76)+scatter(patch,[[1,677,1.23],[394,704,1.49],[381,837,1.1],[34,827,.85]])+
 scatter(daisy,[[300,682],[55,706,.8],[374,751],[64,782,1.1]])+at(222,325,1.45,hearts)
const bank=(c,y)=>horizon(c,'M-70 '+y+' Q-5 '+(y-104)+' 70 '+(y-44)+' C98 '+(y-109)+' 182 '+(y-80)+' 193 '+(y-30)+' Q229 '+(y-52)+' 284 '+(y-31)+' Q333 '+(y-116)+' 415 '+(y-66)+'Q461 '+(y-125)+' 490 '+y)
const breeze=l('#ffffffe0',3,'M0 0Q55-44 109-6C129 6 156-9 144-23C136-31 127-21 131-17')
const dragonTrail='M310 367C470 221 223 265 333 152Q390 103 464 163'
scenes.dragon=sky('#9cceda','#f9f0d5')+e('#ffda94',79,360,68)+at(-39,290,.86,breeze,8)+
 l('#77aa93',55,dragonTrail)+l('#afce94',14,dragonTrail)+
 clouds([[41,387,1.2],[388,254,1.18],[331,112,1.48],[91,513,.47]])+
 at(284,360,2.23,dragon,18)+
 l('#f5b971',3,'M266 432C353 454 310 537 201 488C126 454 109 553 157 553')+
 e('#ffcf8388',204,490,41)+e('#ef9268',204,490,28)+e('#ffeab6',195,481,8)+toes(jade,267,430,34)+
 bank('#b4d7dd',665)+buddy(132,575,1.36,-17,eye,dot,6,-8)+paw(183,527,20)+paw(86,604,20)+
 clouds([[133,651,1.37],[355,565,1.21]])+bank('#f9fcfa',768)+bank('#e1eeeb',847)+
 at(-35,757,.91,breeze,8)+at(308,690,1,breeze)+sparkle([[161,421,.7],[75,448,.47],[257,543,.87],[353,623,.83],[55,691,1.1]])
const pad=p('#80ac94','M-56 0C-56-22 44-23 56-3L17 0L51 7C22 26-56 18-56 0')
const lotus=both(p('#eb9c9c','M0 0Q-24 5-31-23Q-9-24 0 0')+p('#f6bcb6','M0 0Q-22-13-16-35Q1-26 0 0'))+p('#ffdbcd','M0 0Q-17-19 0-42Q17-22 0 0')
const rain=times(48,i=>at((i*197)%462-20,(i*79)%430,.45+i%5*.14,l('#fffdf4ae',3,'M0 0L-9 19')))
scenes.snake=sky('#b4d1df','#d4e8df')+clouds([[27,91,1.03],[390,271,.88]])+rain+
 water('#a4cdd2','M-70 472Q123 437 490 498')+scatter(pad,[[40,484],[365,510],[326,769,1.36],[-4,715,1.8],[420,837,1.44]])+
 scatter(lotus,[[32,481,.82],[327,766,1.21],[30,718]])+at(202,655,3.43,pad)+
 l('#497b67',10,'M288 631Q301 511 245 361')+
 buddy(159,540,2.36,-8,eye,smile,5,0)+paw(93,622,28)+paw(285,572,-24)+
 at(190,439,1,snake,17)+
 at(212,315,1.08,p('#78ac8b','M-162 22Q-139-60-11-51Q119-62 167 26Q60 65-22 29Q-65 55-162 22')+
 p('#548d71','M-161 22Q-97 5-22 25Q75 2 166 26Q95 51-22 29Q-93 53-161 22')+
 l('#a2c699',4,'M-14-46Q-93-41-122 10M-14-46Q-44-25-53 5M-14-46Q55-42 90 9'),-9)+
 sprinkle(white,[[44,410,.91],[382,344,1.1],[370,390,.65],[126,694,.65],[297,459,.85]])+
 scatter(l(white,2,'M-27 0C-27-7 26-7 26 0S-27 7-27 0'),[[123,714],[211,752,.53],[359,687,.91]])
const sail=p(white,'M0-84L-35-6H0ZM5-58V-6H30Z')+p('#b37356','M-44 0H46L30 10H-28Z')
const surf=l('#fffbec',20,'M-80 532 Q58 461 235 545T510 556')
// A beach gallop. The scarf and hoofprints trail in the opposite direction.
const hoof=(x,y,a)=>at(x,y,1,rect(tan,-12,-22,24,48,12)+rect(cocoa,-12,8,24,20,8),a)
scenes.horse=sky('#f5c9b0','#fff2cd')+e('#ffb882',96,340,62)+clouds([[41,263,.78],[369,172,.98],[134,379,.8]])+
 scatter(bird,[[254,288,.75,-6],[285,277,.53],[328,303,.92,14]])+
 water('#90c4c7','M-70 406L490 406')+at(378,430,.59,sail)+at(35,458,.34,sail)+
 horizon('#f7d9ae','M-80 532 Q58 461 235 545T510 556')+surf+
 e('#e7b984',203,634,124,13)+
 p(cocoa,'M146 520Q109 472 39 507Q63 511 78 523L57 530Q92 560 139 544')+
 hoof(134,570,56)+hoof(173,579,22)+hoof(253,573,-27)+hoof(290,546,-72)+
 at(201,527,1,e(tan,0,0,99,61),-8)+
 p('#e77762','M177 472Q106 470 25 413L58 415L42 391Q111 432 179 447')+
 buddy(150,429,1.46,8,happy,smile,0,-10)+
 l('#e77762',15,'M106 457Q140 485 204 466')+paw(93,437,55)+
 mirror(at(137,491,1.59,horse,12))+paw(206,467,-34)+
 swoop(45,562,1.19,-14)+swoop(338,378,.7,-42)+sparkle([[220,346,.77],[242,367,.4],[313,591,.66]])+
 scatter(both(e('#dcae7c',6,0,3.1,7)),[[112,667,.91,-22],[80,704,1,-25],[36,720,1.15,-45],[-7,771,1.24,-23]])+
 scatter(tint(star,white),[[356,694,.77],[41,806,.57],[344,805,1.01]])
const comet=l('#fff1c8aa',3,'M78-38Q27-21 0 0')+at(0,0,.88,star,10)
// This sheep is the duvet. Keep the soft wool between the two sleeping faces.
const fleece=e(wool,0,0,145,101)+times(16,i=>e(wool,137*Math.cos(i*Math.PI/8),88*Math.sin(i*Math.PI/8),30+3*(i%3)))
const stitch=(x,y,k,r)=>at(x,y,k,l('#efdcbf',4,'M-13 3Q-9-7 0-1Q11-4 13 7'),r)
scenes.sheep=sky('#455784','#a2b4d7')+stars+stringStar(55,201,1.12)+stringStar(369,148,.97)+
 stringStar(332,94,.62)+at(316,341,1.48,crescent,10)+at(63,340,1.23,comet,-4)+
 bank('#c3cde8',628)+clouds([[431,457,1.03],[-5,509,1.02]])+
 at(204,560,1,fleece,-16)+
 buddy(152,433,1.54,24,eye,smile,5,0)+
 at(160,531,1,e(wool,-31,-18,35)+e(wool,8,-25,34)+e(wool,56,-22,39),18)+
 paw(106,472,31)+paw(181,498,-20)+
 stitch(163,558,1.07,-13)+stitch(83,515,.75,8)+stitch(211,630,.92,11)+
 at(292,502,1.85,sheep,-17)+toes('#d5aa88',315,592,-14)+
 bank('#e9edfc',716)+bank('#d8e1f7',804)+
 sparkle([[55,605,.84],[123,715,.42],[366,703,.97],[294,617,.6],[223,340,.53],[69,379,.41]],lemon)+
 at(237,389,1.12,hearts,7)
const canopy=c=>times(7,i=>e(c,78*i-25,i%2*38-12,75,90))
const banana=p(gold,'M-27-14Q-3 18 32-12Q21 38-27 1Z')
scenes.monkey=sky('#ddebd1','#fff1c7')+clouds([[20,245,1.26],[408,437,.82]])+hill('#a4c595',565)+
 grassland('#c3d79e','M-70 707Q91 619 490 697')+e('#a4c08d',146,710,99,11)+
 l('#ae8860',6,'M-18 0L59 633M28 0L211 606')+
 l('#a66b47',15,'M269 327C262 277 420 267 375 98Q358 47 323 67Q302 102 338 115')+
 canopy('#93b586')+at(0,-37,1,canopy('#6c9b76'))+
 scatter(tint(leaf,pine),[[64,124,1.01,155],[371,102,1.6,184],[397,286,1.5,-117],[33,296,1.15,139]])+
 at(273,351,1.57,monkey,199)+
 at(135,620,1,rect('#a8714f',-94,-4,188,22,8)+rect('#d49c6c',-94,-4,188,11,5),-10)+
 buddy(134,547,1.56,-19,happy,dot,6,-9)+paw(53,556,46)+
 at(215,442,1.88,banana,-31)+toes('#b58058',248,409,9)+paw(184,470,48)+
 at(68,395,1,note,-12)+at(80,343,.68,note,18)+swoop(265,471,1,-40)+
 scatter(tint(leaf,'#d79e52'),[[245,573,.82,128],[306,648,1.02,27]])
const rays=times(16,i=>at(0,0,1,l('#f9c564',6,'M0-90V-106'),i*22.5))
const alarm=both(at(28,-34,1,e('#c96d52',0,0,19,13),31)+l('#904f48',6,'M22 27L32 43'))+
 e('#e88866',0,0,41)+e(cream,0,0,34)+times(12,i=>at(0,0,1,e('#bd8b67',0,28,1.8),30*i))+
 l(ink,4,'M0-21V0L-12 8')
const squeeze=p(ink,'M-13-6Q-12-10-7-7L9-2Q13 1 9 4L-9 8Q-14 8-12 4L-2 1L-10-2Q-14-3-13-6')
scenes.rooster=sky('#ffdfa3','#fff9d8')+at(328,307,.92,rays+e('#ffbc58',0,0,77))+
 clouds([[37,243,.81],[390,374,1.31],[135,346,.67]])+hill('#dcd093',474)+hill('#afc48a',516)+
 rect('#bf9061',-60,466,540,220,42)+rect('#edba7e',-60,457,540,29,13)+
 at(99,429,1.39,chick,-11)+toes(gold,80,463,0)+toes(gold,125,465,-5)+
 at(187,427,.92,alarm,13)+motion(207,376,.82,61)+
 at(241,380,.99,note,11)+at(61,316,1.04,note,-18)+at(122,300,.64,note,9)+
 at(256,586,1,rect(white,-183,-104,366,211,49),-11)+
 at(236,595,2.43,p('#cecece','M-54 5C-54-17-33-45 0-45S54-17 54 5C54 28 35 45 0 45S-54 28-54 5')+
 both(at(23,-4,-.9,squeeze))+l(ink,3.8,'M-5 6Q0 2 5 6'),-6)+
 at(110,600,2.12,hand(0,0,74))+at(354,568,2.12,hand(0,0,94))+
 horizon('#98b7cc','M-72 615Q53 603 201 648T490 619')+
 l(cream,13,'M-72 615Q53 603 201 648T490 619')+
 times(9,i=>at(i*62-30,693+18*Math.sin(i),.7,daisy,22*i))+
 times(6,i=>at(i*97-30,842+18*Math.cos(i),1.12,daisy,18*i))
const kite=p(coral,'M0-58L52 0L0 72L-52 0Z')+p(cream,'M0-58V0H-52ZM0 0H52L0 72Z')
const bow=p('#da7856','M0 0Q-28-22-19 8Q-11 12 0 0Q30 23 19-8Q11-12 0 0')
scenes.dog=sky('#b7dfed','#fff3dd')+clouds([[388,190,.97],[63,311,.89],[194,454,.73]])+
 hill('#92bd9b',555)+grassland('#c6dba7','M-70 669Q235 553 490 651')+
 l('#957355',2.5,'M311 208C249 374 2 305 110 541')+at(311,208,1.25,kite,23)+
 l('#ec9979',4,'M276 291C229 426 407 350 344 521')+
 scatter(bow,[[272,335,.72,1],[321,376,.79,-29],[357,416,.82,8],[358,475,.72,25]])+
 e('#a0bf88',115,676,80,11)+e('#a0bf88',308,660,68,8)+
 buddy(120,598,1.38,-15,happy,smile,8,-6)+
 at(106,532,1,rect('#a97257',-10,-22,20,44,4)+rect(cream,-14,-12,28,24,3),24)+paw(98,540,26)+paw(191,589,-32)+
 at(290,554,1.35,dog,20)+toes('#d4935f',249,581,40)+toes('#d4935f',344,522,-41)+
 motion(367,504,.71,108)+swoop(211,540,.87,-67)+swoop(323,616,.73,-33)+
 scatter(tint(leaf,'#daa852'),[[34,463,.92,61],[218,690,.84,120],[336,727,.81,24]])
const fruit=e('#ffbd4d',0,0,19,17)+at(-1,-13,.71,tint(leaf,pine),23)
const steam=l('#ffffffab',6,'M0 0C21-21-24-33 0-56')
const mountain=p('#bdbbd4','M-170 0Q-10-185 8-162L182 0Z')+p('#f8f6ff','M-66-96Q-2-181 8-162L74-100L30-114L9-93L-12-110Z')
const duck=e('#ffc658',1,10,26,13)+e('#ffcc5e',-10,-6,15)+e(ink,-14,-9,2.4)+
 e('#f08d51',-25,-3,8,4)+e('#efaa43',7,10,11,6)
const ripple=(x,y,k)=>at(x,y,k,l('#e1f3ee',3,'M-85-8C-137 20 115 30 82-4M-66 21Q-6 40 57 21'))
scenes.pig=sky('#bebfd9','#f4dce2')+at(73,393,.77,mountain)+at(340,398,.96,mountain)+
 scatter(fir('#83959e'),[[5,407,1.02],[43,412,.74],[366,399,.83],[430,403,1.25]])+snow+
 bank('#f9f7fc',458)+water('#a9cbd0','M-70 532Q136 253 490 462')+
 at(282,440,1.55,pig,12)+at(289,383,.96,fruit,24)+
 buddy(132,602,1.91,12,eye,smile,5,-2)+at(142,512,1.13,fruit,-14)+
 horizon('#a9cbd0','M-70 667Q40 621 127 650T225 585Q220 496 213 478Q331 501 490 424')+
 ripple(283,483,.89)+ripple(131,650,1.21)+paw(188,642,-16)+toes('#edaaa6',246,484,35)+
 at(254,534,.99,duck,-12)+ripple(254,553,.47)+swoop(268,511,.46,-23)+
 scatter(steam,[[70,484,.84],[183,436,.62],[364,608,1.28],[249,716,.81]])+
 scatter(fruit,[[342,670,1.1,-17],[288,638,.63,30],[50,713,.71]])+bank('#e5e3f0',829)
async function draw(){
 for(const [key,art] of Object.entries(scenes)){
   const svg='<svg xmlns="http://www.w3.org/2000/svg" width="1350" height="2250" viewBox="-60 0 540 900">'+art+'</svg>'
   await sharp(Buffer.from(svg)).webp({quality:90,effort:5}).toFile(path.join(__dirname,'../app/src/main/res/drawable-nodpi/front_'+key+'.webp'))
 }
}
draw().catch(err=>{console.error(err);process.exitCode=1})
