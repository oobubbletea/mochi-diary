package com.localdiary.android

import android.graphics.*
import androidx.core.graphics.PathParser
import kotlin.math.*

internal enum class AnniversaryStyle(val key:String, val label:String, @androidx.annotation.DrawableRes val icon:Int) {
    Cherries("cherries", "双樱桃", R.drawable.occasion_cherries),
    Stars("stars", "初遇", R.drawable.occasion_stars),
    Letter("letter", "情书", R.drawable.occasion_letter),
    Cheers("cheers", "碰杯", R.drawable.occasion_cheers),
    Bouquet("bouquet", "花束", R.drawable.occasion_bouquet),
    Rings("rings", "对戒", R.drawable.occasion_rings),
    Home("home", "小屋", R.drawable.occasion_home),
    Suitcase("suitcase", "行李箱", R.drawable.occasion_suitcase),
    Graduation("graduation", "毕业帽", R.drawable.occasion_graduation),
    Paw("paw", "小爪印", R.drawable.occasion_paw),
    Camera("camera", "相机", R.drawable.occasion_camera),
    Sprout("sprout", "新芽", R.drawable.occasion_sprout);

    companion object {
        fun fromKey(key:String) = entries.firstOrNull { it.key == key } ?: Letter
    }
}

// Draw directly in the same two-times keyboard viewport as the 160 x 142 sprites.
internal class AnniversaryArtist : MochiBrush(){
    private val paths=hashMapOf<String,Path>()
    private val dark=0xff645852
    private val gold=0xffebb65e
    private val pink=0xffdb8983
    private val green=0xff789b88
    private val cloud=0xfffdf2d8
    private val blue=0xff84a6bf
    private val apricot=0xffde935c
    private fun Canvas.shape(color:Long,d:String){
        ink.color=color.toInt()
        drawPath(paths.getOrPut(d){requireNotNull(PathParser.createPathFromPathData(d))},ink)
    }
    private inline fun Canvas.at(x:Float,y:Float,a:Float=0f,k:Float=1f,body:Canvas.()->Unit){
        save();translate(x,y);rotate(a);scale(k,k);body();restore()
    }
    private fun Canvas.hand(x:Float,y:Float,a:Float=0f,k:Float=1f)=at(x,y,a,k){paw(0f,0f,0f)}
    private fun Canvas.friend(x:Float,y:Float,scale:Float=1f,angle:Float=0f,look:Float=0f,up:Float=0f,
                              grin:Float=0f,o:Float=0f){
        at(x,y,angle,scale){
            translate(-222f,-224f)
            head(dx=look-13f,dy=up-7f,smile=grin,round=o)
        }
    }
    private fun Canvas.spark(x:Float,y:Float,s:Float,color:Long=gold,a:Float=0f){
        if(s>.02f)at(x,y,a,s){
            shape(color,"M0 -25C6 -25 3 -7 20 -4Q31 0 20 4Q6 7 4 21Q0 32 -4 21Q-7 6 -21 4Q-30 0 -21 -4C-4 -7 -6 -25 0 -25")
        }
    }
    private fun Canvas.heart(x:Float,y:Float,s:Float){
        if(s>.02f)at(x,y,-6f,s){shape(pink,"M0 18C-12 9 -28 -1 -17 -12Q-8 -20 0 -8Q10 -22 19 -11Q28 -1 0 18")}
    }
    private fun Canvas.leaf(x:Float,y:Float,a:Float,k:Float=1f,color:Long=green){
        at(x,y,a,k){shape(color,"M0 0C8 -25 37 -24 56 -14C48 2 20 15 0 0")}
    }
    private fun Canvas.tulip(x:Float,y:Float,angle:Float,size:Float,color:Long) {
        at(x,y,angle,size) {
            shape(color,"M0 14C-16 13 -24 0 -20 -24Q-19 -27 -10 -17L-2 -27Q0 -30 3 -26L11 -17Q21 -28 21 -22C24 1 16 13 0 14")
        }
    }
    fun paint(c:Canvas,style:AnniversaryStyle,t:Float)=with(c){
        val breath=wave(2*t)
        when(style){
            AnniversaryStyle.Letter -> error("Uses the original envelope scene")
            AnniversaryStyle.Cherries ->{
                val n=t.beat(.09f,.36f,.63f,.9f)
                val sw=wave(t)*5
                val x=83f+9*n+sw
                val u=237f-9*n+sw
                line(green,8f){
                    moveTo(x,157f);quadTo(144f,115f,166f,42f)
                    quadTo(172f,112f,u,151f)
                }
                leaf(163f,47f,34f+sw,1.17f,0xff93ad91)
                line(0xff6a866b,9f){moveTo(166f,50f);lineTo(171f,32f)}
                for(side in 0..1){
                    val sign=if(side==0)1f else -1f
                    val x0=if(side==0)x else u
                    val lift=if(side==0)breath*3 else -breath*3
                    at(x0,194f+lift,sign*(4*n-4)){
                        friend(0f,-2f,.74f,0f,11*sign,0f,n)
                        shape(if(side==0)0xffcf7470 else 0xffe99b82,"M-67 18Q-42 9 -4 21Q38 8 66 18C72 60 40 75 0 75C-43 75 -70 55 -67 18")
                        hand(-43f,17f,-4f,.73f);hand(40f,17f,5f,.73f)
                        line(0xffffd9bd,7f){moveTo(-49f,35f);quadTo(-46f,46f,-34f,50f)}
                    }
                }
                heart(159f+sw,153f-34*n,n*.78f)
            }
            AnniversaryStyle.Stars ->{
                val reach=t.beat(.08f,.38f,.57f,.84f)
                val land=t.beat(.12f,.38f,.58f,.87f)
                val bounce=t.beat(.35f,.42f,.45f,.54f)
                val x=255f-52*land
                val y=46f+159*land+9*bounce
                friend(120f,185f+4*breath+5*bounce,.99f,-7+10*reach,15f,-19+22*reach,land,1-land)
                spark(x,y,.91f+.12f*wave(2*t),gold,28*wave(t))
                spark(270f-8*breath,121f-44*reach,.51f+.08f*breath,blue,6f)
                hand(113f+66*reach,231f-4*reach+8*bounce,-21f+43*reach)
                hand(210f+16*reach,223f-6*reach+8*bounce,-22f)
                spark(192f,133f,bounce*.48f,0xffe49b75)
            }
            AnniversaryStyle.Cheers ->{
                val lift=t.beat(.07f,.37f,.58f,.85f)
                val tap=t.beat(.31f,.4f,.415f,.52f)
                for(i0 in 0..1){
                    val s=if(i0==0)1f else -1f
                    val tip=lift*(if(i0==0)1f else .86f)
                    friend(160f-s*(81f-8*lift),177f+2*breath-.5f*i0,.78f,4*s*tip,s*12,-3*tip,
                        lift)
                    at(160f-s*(63f-29*lift-4*tap),242f-29*tip, s*(12*lift-6*tap)){
                        val tone=if(i0==0)0xffce9166 else 0xff82ac9e
                        line(tone,9f){moveTo(-19*s,-15f);cubicTo(-54*s,-22f,-49*s,15f,-20*s,10f)}
                        shape(tone,"M-30 -20Q0 -27 30 -20Q31 23 16 25Q0 29 -17 25Q-30 22 -30 -20")
                        ink.color=if(i0==0)0xff845d4b.toInt() else 0xff51756f.toInt()
                        drawOval(-28f,-25f,28f,-14f,ink)
                        hand(-35*s,6f,10*s,.86f);hand(19*s,13f,-8*s,.76f)
                    }
                }
                val h=t.beat(.32f,.46f,.54f,.68f)
                heart(160f,135f-50*h,1.1f*h)
                spark(160f,149f,tap*.55f)
            }
            AnniversaryStyle.Bouquet ->{
                val sniff=t.beat(.12f,.4f,.6f,.9f)
                friend(105f,134f+2*sniff+3*breath,1f,4+4*sniff,6f,2*sniff,sniff)
                at(204f-11*sniff,221f-9*sniff+2*breath,19-6*sniff,.85f){
                    leaf(-21f,-10f,-137f,1.23f)
                    leaf(21f,-17f,-23f,1.26f)
                    leaf(-7f,-33f,-90f,1.12f,0xff96af8e)
                    leaf(8f,-29f,-39f,1.16f,0xff95b291)
                    shape(0xff799879,"M-65 -26Q0 -65 64 -30L27 20L-28 21Z")
                    // Taller flowers lean back. Lower blooms overlap the gaps in front.
                    tulip(-30f,-40f,-13f,.82f,0xffd78383)
                    tulip(5f,-57f,5f+3*breath,.91f,0xfff1b58b)
                    tulip(40f,-45f,24f,.84f,0xffe7a2a7)
                    tulip(-52f,-17f,-30f,.85f,gold)
                    tulip(51f,-18f,29f,.89f,0xffdf915e)
                    tulip(19f,-21f,10f,1f,0xffbe666f)
                    tulip(-18f,-17f,-9f,.96f,0xfff6c0bb)
                    shape(0xffdfba92,"M-68 -12Q-12 -1 59 10L12 60L-11 60Z")
                    shape(0xfff4dbb6,"M-40 22L68 -13L11 60Z")
                    line(0xffbe736d,7f){moveTo(-17f,40f);lineTo(20f,38f)}
                    hand(-45f,15f,22f);hand(43f,16f,-30f)
                }
                spark(226f,79f,.7f*sniff);spark(258f,101f,.4f*sniff,0xffefae96)
            }
            AnniversaryStyle.Rings ->{
                val open=t.beat(.04f,.36f,.74f,.97f)
                val glint=t.beat(.34f,.43f,.49f,.64f)
                friend(155f,152f+breath*3-31*open,1f,-4+5*open,1f,5f,open)
                at(160f,201f){
                    // The hinge is at y=0. Only the lid and the right paw move.
                    val edge=41f-94f*open
                    val lidTop=-22f-32f*open
                    box(-79f,lidTop,158f,14f-lidTop,18f,0xffd78c8c)
                    box(-69f,lidTop+8f,138f,3f-lidTop,13f,0xfff6dbcc)
                    box(-86f,18f,172f,52f,18f,0xffb66a70)
                    shape(0xffe8a6a3,"M-78 -2Q-74 -9 -62 -9L62 -9Q74 -9 78 -2L86 29Q89 48 70 48H-70Q-89 48 -86 29Z")
                    shape(0xffa06069,"M-68 5Q-66 -1 -55 -1H55Q66 -1 68 5L74 30Q76 40 63 40H-63Q-76 40 -74 30Z")
                    for (side in -1..1 step 2) {
                        val x=side*29f
                        box(x-24f,23f,48f,11f,6f,0xff774c54)
                        // The cushion covers the bottom third of each band.
                        save()
                        clipRect(x-27f,-25f,x+27f,29f)
                        ink.style=Paint.Style.STROKE
                        ink.strokeWidth=8.5f
                        ink.color=if(side>0)0xffffc666.toInt() else 0xfff5cca1.toInt()
                        drawCircle(x,17f,19f,ink)
                        ink.style=Paint.Style.FILL
                        restore()
                    }
                    shape(blue,"M14 -11L21 -19L36 -19L44 -11L29 2Z")
                    shape(0xffcde2e8,"M14 -11L21 -19L27 -10L29 2Z")
                    val width=86f-9f*open
                    box(-width,lidTop,2*width,edge-lidTop+6f,16f,0xffdf9898)
                    box(-width,edge-6f,2*width,13f,8f,0xffd18787)
                    box(-12f,43f,24f,11f,4f,0xfff7ce7b)
                    hand(-80f,39f,22f);hand(78f,edge+3f,-16f)
                    spark(47f,-24f,glint*.64f);spark(98f,-77f,glint*.36f)
                }
            }
            AnniversaryStyle.Home ->{
                val peek=t.beat(.07f,.39f,.68f,.95f)
                box(62f,104f,197f,164f,12f,0xffe4c499)
                box(210f,47f,29f,73f,6f,0xffae745e)
                shape(0xffc9806f,"M37 111L148 33Q159 24 172 32L283 110Q293 122 270 124L46 125Q24 124 37 111")
                box(79f,134f,162f,107f,9f,0xff997262)
                box(88f,143f,144f,90f,5f,0xfff9dfab)
                save();clipRect(88f,142f,232f,232f)
                friend(160f+6*wave(t),237f-47*peek,.71f,6*breath,11*breath,-7f,peek)
                restore()
                for(s in intArrayOf(-1,1)){
                    at(160f+74*s,145f){
                        val span=74f-130*peek
                        scale(-s*span/71f,1f)
                        box(0f,-1f,72f,89f,5f,green)
                        line(0xffa0baa2,5f){moveTo(18f,13f);lineTo(18f,76f);moveTo(51f,13f);lineTo(51f,76f)}
                    }
                }
                box(65f,230f,190f,13f,6f,0xffae745e)
                if(peek>.49f)for(s in intArrayOf(-1,1))hand(160+38f*s,243f-15*peek,0f,.79f*peek)
                at(159f,87f){shape(cloud,"M0 18C-12 9 -28 -1 -17 -12Q-8 -20 0 -8Q10 -22 19 -11Q28 -1 0 18")}
            }
            AnniversaryStyle.Suitcase ->{
                val rise=t.beat(.02f,.28f,.68f,.93f)
                val hello=wave(t*5)*t.beat(.27f,.36f,.56f,.66f)
                val tilt=4f*breath
                box(81f,243f,24f,30f,10f,dark);box(215f,243f,24f,30f,10f,dark)
                at(160f,162f,-11*rise){
                    line(dark,10f){moveTo(-33f,-28f);lineTo(-32f,-54f);quadTo(0f,-58f,32f,-54f);lineTo(33f,-28f)}
                    box(-104f,-35f,208f,46f,14f,0xff658399)
                }
                save();clipRect(42f,20f,280f,183f)
                friend(153f,239f-118*rise,.91f,tilt,7*breath,-6f,rise)
                restore()
                box(56f,163f,208f,95f,18f,blue)
                for(s in intArrayOf(-1,1))box(151f+63*s,163f,18f,95f,5f,0xff547288)
                at(173f,211f,-13f){
                    box(-26f,-18f,52f,36f,5f,0xfffaeacb)
                    dot(12f,-6f,7f,gold)
                    shape(green,"M-21 14L-10 -7L1 4L8 -3L22 14Z")
                }
                if(rise>.19f){
                    hand(113f,173-10*rise,-6f,rise)
                    hand(216f+9*hello,176-29*rise+8*hello,58f-46*hello,rise)
                }
            }
            AnniversaryStyle.Graduation ->{
                val fling=t.beat(.04f,.13f,.4f,.6f)
                val air=((t-.11f)/.51f).coerceIn(0f,1f)
                val jump=4*air*(1-air)
                val bump=t.beat(.56f,.63f,.64f,.73f)
                friend(157f,192f+5*bump-6*jump,.99f,-4+6*jump,0f,-25*jump,fling)
                hand(79f-4*jump,232f-80*fling,-20f+56*fling)
                hand(233f+5*jump,232f-74*fling,20f-67*fling)
                at(155f+15*wave(air),122f-67*jump+6*bump,-6+12*wave(air)+7*bump){
                    shape(0xff597186,"M-51 -4L50 -4L52 17Q2 40 -52 18Z")
                    shape(0xff819bb4,"M-82 -11L-8 -39Q0 -42 7 -40L85 -12Q93 -8 83 -5L7 18Q0 21 -9 18L-83 -4Q-92 -8 -82 -11")
                    val tail=17*wave(air)+10*breath
                    line(gold,5.5f){moveTo(2f,-10f);lineTo(64f,0f);quadTo(66f,25f,66+tail,40f)}
                    at(66+tail,38f,-tail){dot(0f,0f,6f,apricot);shape(gold,"M-3 -1Q-11 10 -8 19L8 20Q11 11 3 0Z")}
                }
            }
            AnniversaryStyle.Paw ->{
                val pat=t.beat(.19f,.37f,.46f,.6f)+.7f*t.beat(.61f,.69f,.75f,.88f)
                val lean=4f*wave(t)
                friend(152f,191f+4*pat,1.03f,lean,7*pat,-12f,pat)
                at(150f,105f+2*breath,lean){
                    line(apricot,18f){moveTo(56f,-6f);cubicTo(108f,9f,121f,-39f,107f+14*breath,-47f)}
                    shape(0xffecb274,"M-50 13C-77 -26 32 -44 71 -18Q96 0 67 20L-50 24Z")
                    shape(0xfff1bb81,"M-76 -10L-73 -43Q-70 -52 -46 -30Q-33 -32 -20 -29Q3 -49 4 -38L6 -9C21 33 -87 41 -76 -10")
                    shape(pink,"M-69 -17L-68 -36L-54 -24ZM-13 -22L-1 -33L-1 -17Z")
                    line(dark,4f){moveTo(-62f,0f);quadTo(-57f,4f,-50f,0f);moveTo(-25f,0f);quadTo(-20f,4f,-14f,0f)}
                    dot(-38f,7f,3.6f,0xffa36b53)
                    for(q in 0..2)line(0xffc08049,5f){moveTo(25f+q*13,-26f+q);lineTo(21f+q*13,-15f+q*3)}
                    line(0xfff7ddbb,29f){moveTo(13f,13f);quadTo(13f+6*pat,20f+10*pat,12f+pat*13,24f+19*pat)}
                    at(12f+pat*13,24f+19*pat,-12f+38*pat){
                        shape(0xfff7ddbb,"M-15 -18Q-25 23 -6 24Q16 29 16 3Q14 -15 9 -19Z")
                        dot(-1f,9f,6f,0xffdc9f91)
                        for(j in -1..1)dot(8f*j,0f+abs(j)*2,3f,pink)
                    }
                    shape(0xfff5d7af,"M-64 14Q-70 36 -56 38Q-43 40 -38 23Q-46 11 -64 14")
                }
            }
            AnniversaryStyle.Camera ->{
                val eye=t.beat(.06f,.29f,.49f,.7f)
                val flash=t.beat(.32f,.36f,.38f,.5f)
                val print=t.beat(.58f,.8f,.89f,1f)
                friend(154f,167f,.99f,-4+3*eye,-8*eye,6f,print)
                at(162f-48*eye,226f-65*eye+3*flash,-4+3*eye){
                    box(-69f,-40f,139f,83f,17f,0xff766a82)
                    box(-23f,-51f,49f,19f,7f,0xff766a82)
                    box(-69f,-18f,139f,46f,2f,0xffb4a0c2)
                    box(32f,-46f,18f,8f,3f,0xffd3966b)
                    dot(-4f,2f,33f,cloud);dot(-4f,2f,24f,0xff516171);dot(-12f,-6f,8f,0xffabc6cf)
                    dot(-46f,-28f,6f,gold)
                    hand(-66f,7f,18f);hand(59f+17*print,1f-26*eye-56*print,-23f)
                    spark(-45f,-29f,1.58f*flash,0xffffdf86)
                    if(print>.01f){
                        save();clipRect(-46f,-135f,130f,-45f)
                        at(14f+57*print,-19f-64*print,15f*print,.91f){
                            box(-42f,-36f,84f,70f,4f,0xfffff7df)
                            box(-35f,-30f,70f,48f,3f,0xffa3c4d1)
                            dot(18f,-17f,8f,gold)
                            shape(green,"M-35 18L-14 -12L4 6L14 -2L35 18Z")
                        };restore()
                    }
                }
            }
            AnniversaryStyle.Sprout ->{
                val tilt=t.beat(.03f,.23f,.44f,.68f)
                val grow=t.beat(.29f,.64f,.88f,1f)
                friend(108f,170f+breath*3,.98f,2f*tilt,16f,-3f-10*grow,grow)
                box(214f,255f,83f,17f,8f,0xffb88b6e)
                at(254f,259f){
                    scale(.39f+.61f*grow,.2f+.8f*grow)
                    line(green,7f){moveTo(0f,0f);quadTo(-9f,-39f,6f,-66f)}
                    leaf(1f,-32f,-132f+5*breath,.81f,0xffacbd8c);leaf(2f,-59f,-26f+5*breath,.95f)
                }
                at(132f,231f-15*tilt,33*tilt-9,.95f){
                    line(0xff63889a,10f){moveTo(-25f,-23f);cubicTo(-75f,-39f,-78f,33f,-26f,24f)}
                    shape(0xff729caf,"M29 10Q65 2 83 -40L93 -35Q78 19 35 30Z")
                    box(-39f,-30f,83f,65f,18f,0xff8aafc5)
                    box(-34f,-32f,72f,10f,4f,0xff62869a)
                    hand(-56f,0f,10f);hand(23f,-19f,-13f)
                }
                for(j in 0..2){
                    val f=((t-.15f-j*.085f)/.19f).coerceIn(0f,1f)
                    if(f>0f && f<1f)dot(228f+19*f,217f+35*f*f,6f*sin(PI*f).toFloat(),0xff87badd)
                }
                spark(277f,149f,.51f*grow)
            }
        }
    }
}


