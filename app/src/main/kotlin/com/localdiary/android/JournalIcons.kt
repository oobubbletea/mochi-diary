package com.localdiary.android

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Tints turn layered illustrations into solid silhouettes. Apply only opacity to these.
@Composable internal fun JournalIcon(imageVector:ImageVector,contentDescription:String?,
    modifier:Modifier=Modifier,tint:Color=LocalContentColor.current,theme:Appearance=appearance) {
    val painted=imageVector.name.startsWith("Journal/")
    val opacity=if(painted && tint!=Color.Unspecified)tint.alpha else 1f
    Icon(JournalIcons.variant(imageVector,theme),contentDescription,if(opacity<1f)modifier.alpha(opacity) else modifier,
        if(painted)Color.Unspecified else tint)
}

internal object JournalIcons {
    // One accent family per glyph. Keep small details in graphite for contrast.
    private const val ink = 0xff363a40
    private const val pencil = 0xff5c626b
    private const val shade = 0xff868e99
    private const val fog = 0xffbbc2cb
    private const val pale = 0xffe4e7eb
    private const val paper = 0xffffffff

    private const val deepBlue = 0xff506d80
    private const val blue = 0xff7d9bb1
    private const val sky = 0xffc0d4e0
    private const val deepSage = 0xff5c8279
    private const val sage = 0xff85a99d
    private const val mint = 0xffb6d0c5
    private const val rose = 0xffbc8988

    private class Brush(val builder:ImageVector.Builder,val style:Appearance){
        fun tone(base:Long,classic:Long)=if(style==Appearance.COLOR)classic else base
        fun fill(color:Long,d:String){
            builder.addPath(PathParser().parsePathString(d).toNodes(),fill=SolidColor(Color(style.pigment(color))))
        }
        fun stroke(color:Long,w:Float,d:String){
            builder.addPath(PathParser().parsePathString(d).toNodes(),stroke=SolidColor(Color(style.pigment(color))),
                strokeLineWidth=w,strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
        }
        fun dot(color:Long,x:Float,y:Float,r:Float){
            val k=.56f*r
            fill(color,"M${x-r} $y c0 ${-k} ${r-k} ${-r} $r ${-r} s$r ${r-k} $r $r s${k-r} $r ${-r} $r s${-r} ${k-r} ${-r} ${-r}Z")
        }
    }
    private val variants=mutableMapOf<String,Map<Appearance,ImageVector>>()
    fun variant(icon:ImageVector, style:Appearance)=variants[icon.name]?.get(style) ?: icon
    private fun art(name:String,painted:Boolean=true,draw:Brush.()->Unit):ImageVector {
        val key=(if(painted)"Journal/" else "Control/")+name
        fun drawFor(style:Appearance):ImageVector {
            val b=ImageVector.Builder(key,24.dp,24.dp,24f,24f)
            Brush(b,style).draw()
            return b.build()
        }
        if(painted && name!="Trash")variants[key]=Appearance.entries.filterNot{it==Appearance.SOFT}.associateWith(::drawFor)
        return drawFor(Appearance.SOFT)
    }
    val Diary=art("Diary"){
        fill(tone(pencil,0xff54786f),"M2 6Q3 4 12 6Q20 3 22 6L22 19Q22 21 19 20Q15 19 12 21Q7 19 4 20Q1 21 1.6 18Z")
        fill(tone(sky,0xffd9bd92),"M3 4Q8 2 12 5L13 19Q9 16 3 18Z")
        fill(tone(pale,0xffead6ae),"M12 5Q17 2 21 4L20.5 18Q15 16.5 12 19Z")
        stroke(tone(blue,0xffbc7951),1.35f,"M12 5Q11.7 11 12 18")
        fill(tone(deepBlue,0xffd8877a),"M16 3.6L18.7 3.3L18.8 11L17.2 9.5L15.7 11Z")
        stroke(tone(ink,0xff594a45),1.3f,"M5.7 8Q7.6 7.6 9.2 8.6M5.6 11.5L8.7 11.9")
    }
    val Thoughts=art("Thoughts"){
        fill(tone(sage,0xff8eb3a6),"M2 12C1 6 6 2 13 3C20 3 23 7 22 13Q21 20 10 19Q8 21 4 21Q5 19 5 17Q2 15 2 12Z")
        fill(tone(deepSage,0xff54786f),"M4 15Q8 19 15 17Q20 16 22 12Q22 20 10 19Q7 21 4 21Q5 19 4 15")
        for(i in 0..2)dot(tone(paper,0xfffff9ec),7.4f+4.6f*i,11.2f-i*.2f,1.34f)
    }
    val Conversation=art("Conversation"){
        fill(tone(deepSage,0xff8b7999),"M9 12Q9 8 14 8L19 8Q23 8 23 13Q23 17 20 18L21 22L16 19Q8 20 9 12")
        fill(tone(paper,0xfff6f3ee),"M1 7Q6 2 15 4Q19 5 18 13Q18 17 7 17Z")
        fill(tone(sage,0xff89a9c1),"M1 9Q1 3 7 3L12 2.8Q17 3 16.5 8Q17 15 8 14.8L3 18L3.6 14Q1 13 1 9")
        stroke(tone(paper,0xfffff9ec),1.8f,"M5 8.7Q9 8.3 12 8.5")
    }
    val Postmark=art("Postmark"){
        fill(tone(pencil,0xff54786f),"M3 5Q2 3 5 3L18 2Q21 2 21 5L22 18Q22 20 19 20L6 22Q4 22 4 19Z")
        fill(tone(paper,0xfffff9ec),"M5 5L19 4L20 18L6 20Z")
        fill(tone(sky,0xffb5cddb),"M6 6L18 5.4L18.5 14L7 15Z")
        dot(tone(paper,0xffe9aa60),14.7f,8.7f,2.1f)
        fill(tone(blue,0xff8eb3a6),"M6.8 13L10 9Q11 8 12 10L15 14.5L7 15Z")
        stroke(tone(ink,0xff594a45),1.5f,"M12 17Q14 15 17 16T23 15M13 20Q15 18 18 19T23 18")
    }
    val MoveToCursor=art("MoveToCursor"){
        fill(tone(sky,0xffefd2a8),"M2 5Q2 3 4 3L11 3.2Q13 3 13 5L12.6 12L2 12Z")
        stroke(tone(deepBlue,0xff657d91),1.7f,"M5 6L10 6M5 9L8 9")
        stroke(tone(deepBlue,0xff657d91),2.2f,"M3.5 12Q3 17 9 17L14 17M11 14L14 17L11 20")
        stroke(tone(ink,0xff554944),2f,"M16.5 3.4L22 3M19 3.5L19.3 20M16.5 20.6L22 20.5")
    }
    val Unfold=art("Unfold"){
        fill(tone(deepSage,0xff567a70),"M3 3Q3 1.8 6 2L19 1.6Q21 2 21 4L21 7Q21 8 19 8L5 8.4Q3 8.4 3 7Z")
        fill(tone(sage,0xff88b8a7),"M3 18Q3 16 5 16L19 15.6Q21 15.6 21 18L21 20Q21 22 19 22L5 22Q3 22 3 20Z")
        stroke(tone(paper,0xfffffaee),1.5f,"M6 5.3L12 5M6 19L15 18.8")
        stroke(tone(ink,0xff59504b),1.8f,"M9 10.8Q11 12.8 12 13.4L15 10.6")
    }
    val Web=art("Web"){
        dot(tone(deepBlue,0xff627e96),12f,12f,10.2f)
        dot(tone(sky,0xffbbe0e5),12f,12f,8.5f)
        stroke(tone(deepBlue,0xff627e96),1.55f,"M11.8 3Q4.4 12 11.8 21M12.2 3Q19.6 12 12.2 21M3.6 9Q12 10.8 20.4 8.8M3.6 15Q12 13 20.5 15")
    }
    val PhotoStrip=art("PhotoStrip"){
        fill(tone(fog,0xffebb8bd),"M2 5Q1.5 3.4 4 3L12 2L15 20L6 22Q4 22 4 20Z")
        fill(tone(pencil,0xff6e626d),"M7 3Q7 1 9 1.3L20 2.5Q22 2.5 21.6 5L20 21Q19.8 23 18 22.8L7 21.8Q5 21.5 5.4 19Z")
        fill(tone(sky,0xfff0d191),"M9 3.5L19.7 4.5L19 11L8.3 10ZM8 12L18.8 13L18 19.8L7.4 18.7Z")
        dot(paper,16.9f,6.8f,1.5f)
        fill(tone(blue,0xffbc8b94),"M8.5 8L11 6Q12 5 13 7L16 10.7L8.3 10ZM8 17L11 14L14 17L16 15L18 18L18 19.8L7.4 18.7Z")
    }
    val OfflineMap=art("OfflineMap"){
        fill(tone(mint,0xffb7d0b0),"M2 6Q2 5 4 4L9 2L9 19L3 21Q1 22 1.5 20Z")
        fill(tone(deepSage,0xff638878),"M9 2L15 5L15.5 22L9 19Z")
        fill(tone(sage,0xffe4b470),"M15 5L21 2Q22 2 22 4L22.4 18Q22.5 19 20 20L15.5 22Z")
        stroke(tone(paper,0xfffffaee),1.9f,"M3 15L8.7 10.7L15.4 13.4L21 8.7")
        dot(ink,8.7f,10.7f,2.2f)
    }
    val FontLicense=art("FontLicense"){
        fill(tone(sky,0xffded1ea),"M4 4Q4 2 6 2L15 2L20 7L20 20Q20 22 17 22L6 22Q3 22 3.5 19Z")
        fill(tone(blue,0xffa691b7),"M15 2L20 7L16 7.4Q14.7 7 15 2")
        stroke(tone(ink,0xff5b4f60),2f,"M7.8 10L8 8L16 8.2L16.3 10M12 8.7L11.8 18M9.6 18L14.3 18")
    }
    val MedicalNotes=art("MedicalNotes"){
        fill(tone(pencil,0xff64777c),"M3 6Q3 3 6 3L18 3Q21 3 21 6L21 19Q21 22 18 22L6 22Q3 22 3 19Z")
        fill(tone(pale,0xfffff7e9),"M5 5L19 5L19 20L5 20Z")
        fill(tone(sage,0xff84b2a1),"M8 4Q8 1.4 10 1.4L14 1.4Q16 1.4 16 4L16 6L8 6Z")
        stroke(tone(deepSage,0xff537967),2.5f,"M12 10L12 16M9 13L15 13")
    }
    val AddDate=art("AddDate"){
        fill(tone(sage,0xffd48e84),"M2 7Q2 4 5 4L19 3.6Q22 4 22 7L22 18Q22 21 19 21L5 21.5Q2 21.5 2 18Z")
        stroke(tone(ink,0xff594a45),2.1f,"M7 2L7 6M17 2L17.2 6")
        stroke(tone(paper,0xfffff9ec),2.4f,"M8 13.6L16 13.4M12 9.5L12 17.5")
    }
    val Photo=art("Photo"){
        fill(tone(pencil,0xff52616c),"M2 6Q2 4 5 4L19 3Q22 3 22 6L22 17Q22 20 19 20L5 21Q2 21 2 18Z")
        fill(tone(sky,0xffb5cddb),"M3.7 6Q4 5 7 5.2L19.8 4.6L20.4 17L4 19Z")
        dot(tone(paper,0xffffefbc),15.9f,8.8f,2.5f)
        fill(tone(deepBlue,0xff54786f),"M3.6 14L8 9.5Q9 8.6 10 10L17 18L4 19Z")
        fill(tone(blue,0xff8eb3a6),"M9 18Q17 8 20.5 14L20.6 18L7 19Z")
    }
    val Video=art("Video"){
        fill(tone(pencil,0xff52616c),"M15 10L21 6Q23 5 23 8L23 17Q23 20 20 18L15 15Z")
        fill(tone(blue,0xff89a9c1),"M1 9Q1 5 5 5L13.2 5Q17 5 17 9L17 16Q17 20 13 20L5 20Q1 20 1 16Z")
        fill(tone(paper,0xfffff9ec),"M7 9Q7 8 8 8.6L13 12Q14 12.6 13 13L8 16Q7 16.5 7 15Z")
    }
    val Dice=art("Dice"){
        fill(tone(deepSage,0xff648897),"M4 7Q3 4 6 3L16 1.8Q20 1 21 5L22 15Q23 19 19 20L8 22Q4 22 4 19Z")
        fill(tone(mint,0xffe9c294),"M2 8Q1 5 5 4L15 3Q18 2 19 6L20 16Q20 19 17 19L6 21Q3 21 3 18Z")
        dot(ink,6.25f,8.3f,1.65f)
        dot(ink,10.9f,12f,1.65f)
        dot(ink,15.5f,15.4f,1.65f)
    }
    val MediaShelf=art("MediaShelf"){
        fill(tone(deepBlue,0xff556b87),"M2 5Q2 3 4 3L13 2Q15 2 15 5V18L4 20Q2 20 2 18Z")
        fill(tone(sky,0xffccd8e9),"M5 5L13 4V17L5 18Z")
        stroke(paper,1.4f,"M5 18L12 17")
        dot(tone(deepSage,0xff9b615a),15.2f,14.7f,7.3f)
        stroke(tone(mint,0xffe9ba93),1.2f,"M10 14Q10.5 11 14 9.8M16.5 19.7Q20 18.8 20.4 15.3")
        dot(paper,15.2f,14.7f,2.3f)
    }
    val Audio=art("Audio"){
        stroke(tone(deepSage,0xff8b7999),3.2f,"M3 10L3.1 14M12 3Q11.6 11 12 21M21 10L21 14")
        stroke(tone(sage,0xffb29bb9),3f,"M7.6 6.6L7.4 17.5M16.6 7.3L16.4 16.8")
    }
    val Microphone=art("Microphone"){
        stroke(tone(pencil,0xff52616c),2.1f,"M4.4 11Q5 18 12 18Q19 18 19.7 11M12 18L12 21M8 21.7L16 21.7")
        fill(tone(blue,0xff89a9c1),"M7 7C7 0 17 0 17 7L16.8 11C17 17 7 17 7 11Z")
        stroke(tone(paper,0xfffff9ec),1.4f,"M7.2 7L10 7M7.4 10L10 10")
    }
    val Pin=art("Place"){
        fill(tone(deepSage,0xffd8877a),"M12 22C8 20 3 13 3.5 10C3.2 -1 21 -1 20.5 10Q20 16 13.5 22Q13 23 12 22")
        fill(tone(pencil,0xffb76158),"M9 19Q17 16 20 9Q21 14 13 22Q12 23 9 19")
        dot(tone(paper,0xfffff9ec),12f,9.6f,3.8f)
    }
    val AddPerson=art("AddPerson"){
        dot(blue,8f,7f,4.5f)
        fill(deepBlue,"M1 19Q1 13 8 13Q15 13 15 19Q15 21 12 21H4Q1 21 1 19Z")
        stroke(pencil,2.2f,"M15 10H23M19 6V14")
    }
    val AppearanceIcon=art("Appearance") {
        fill(fog,"M12 2C5 2 1 8 2 14Q4 22 13 22Q17 21 15 18Q13 15 19 14C25 13 22 2 12 2Z")
        dot(tone(blue,0xff89a9c1),7f,10f,2.2f)
        dot(tone(deepSage,0xffd8877a),12f,6.6f,2.2f)
        dot(tone(pencil,0xffe9aa60),17.4f,9.2f,2.1f)
        dot(paper,8f,16.4f,2f)
    }
    val Crop=art("Crop") {
        fill(sky,"M7 7H17V17H7Z")
        stroke(deepBlue,2.6f,"M3 6H16Q18 6 18 8V21")
        stroke(pencil,2.6f,"M6 3V16Q6 18 8 18H21")
    }
    val Locate=art("Locate"){
        stroke(deepBlue,2f,"M12 2V5M12 19V22M2 12H5M19 12H22")
        dot(deepBlue,12f,12f,8.2f)
        dot(paper,12f,12f,6.2f)
        dot(blue,12f,12f,3.5f)
    }
    val Person=art("Profile"){
        fill(tone(deepBlue,0xff54786f),"M3 19C4 11 19 10 21 18Q22 22 17 22L7 22Q2 22 3 19")
        fill(tone(blue,0xff8eb3a6),"M6 8C6 0 18 0 18 8C18 15 6 15 6 8")
        fill(tone(sky,0xffb8d3c5),"M8 14Q12 13 16 14Q12 19 8 14")
    }
    val ChatGroup=art("ChatGroup"){
        fill(tone(blue,0xff87b3a1),"M2 13Q1 11 1 7Q1 2 7 2L11 2Q16 2 16 7Q16 13 9 13L5 16L5 13Z")
        fill(tone(deepBlue,0xff547e77),"M8 14Q8 8 15 8Q23 8 23 14Q23 18 20 19L20 22L16 20Q8 20 8 14Z")
        dot(paper,12f,14f,1.1f);dot(paper,15.5f,14f,1.1f);dot(paper,19f,14f,1.1f)
    }
    val Search=art("Search"){
        stroke(tone(pencil,0xff594a45),3.5f,"M15 15Q18 17 21 21")
        dot(tone(pencil,0xff52616c),10.2f,10f,8.5f);dot(tone(sky,0xffb5cddb),10.2f,10f,6.2f)
        stroke(tone(paper,0xfffff9ec),1.8f,"M6.7 9Q7 7 9.7 6.4")
    }
    val ListView=art("List"){
        stroke(tone(pencil,0xff52616c),2.6f,"M9 5.3Q13 5 20.4 5.1M9 12Q15 12.2 20.7 11.9M9 18.9L18 18.6")
        dot(tone(sage,0xff8eb3a6),4f,5.3f,1.9f);dot(tone(sage,0xffe9aa60),4f,12f,1.9f);dot(tone(sage,0xffd8877a),4f,18.9f,1.9f)
    }
    val Statistics=art("Statistics"){
        stroke(tone(blue,0xff8eb3a6),4.6f,"M5 11.5L5.2 19")
        stroke(tone(deepBlue,0xff89a9c1),4.7f,"M12 4.6Q11.7 14 12 19")
        stroke(tone(blue,0xffe9aa60),4.6f,"M19 9L19 19")
    }
    val Filter=art("Filter"){
        stroke(tone(pencil,0xff52616c),2f,"M3 6.5Q12 6 21 6.5M3 17L21 17.4")
        dot(tone(deepSage,0xff54786f),8f,6.4f,3.8f);dot(tone(sage,0xff8eb3a6),8f,6.4f,2.3f)
        dot(tone(deepSage,0xffbc7951),16f,17f,3.8f);dot(tone(sage,0xffe9aa60),16f,17f,2.3f)
    }
    val Calendar=art("Calendar"){
        fill(tone(pencil,0xff89a9c1),"M2 8Q2 5 6 5H18Q22 5 22 9V18Q22 22 18 22H6Q2 22 2 18Z")
        fill(tone(paper,0xfffff9ec),"M3.6 9L20.4 9L20.4 18Q20.4 20.5 17 20.4H7Q3.6 20.5 3.6 18Z")
        fill(tone(blue,0xffd8877a),"M2 10V7Q2 4 6 4H18Q22 4 22 7V10Z")
        stroke(tone(ink,0xff594a45),2.5f,"M7 2.7L7 6M17 2.6L17 6")
        stroke(tone(deepBlue,0xff54786f),2f,"M9 15L11.4 17L15.5 12.8")
    }
    val Meal=art("Meal"){
        stroke(tone(ink,0xff594a45),1.7f,"M13 11L21 2M15 12L23 5")
        fill(tone(shade,0xffd4bd93),"M2 12Q2 7 5 7Q6 4 9 5Q13 2 16 7Q20 6 21 12Z")
        fill(tone(paper,0xfffff9ec),"M3 12Q4 8 6 8Q7 5 10 6Q14 4 15 8Q19 7 20 12Z")
        stroke(tone(deepSage,0xff54786f),3f,"M8 20.6L16 20.6")
        fill(tone(sage,0xff8eb3a6),"M1 11Q11 12 23 11Q22 21 12 21Q3 21 1 11")
        stroke(tone(deepSage,0xff54786f),1.5f,"M2 11Q10 12 22 11")
    }
    val Cup=art("Cup"){
        stroke(tone(deepBlue,0xffbc7951),2.5f,"M16 9Q23 7 22 12Q22 16 16 16")
        fill(tone(blue,0xffd89965),"M2 7Q9 5 18 7L17 15Q16 19 10 19Q4 19 3 15Z")
        stroke(tone(pencil,0xff594a45),1.7f,"M4 8Q9 9 16 8M3 21Q10 22 19 21")
        stroke(tone(shade,0xffa3948b),1.8f,"M7 4L8 2M12 4L13 2")
    }
    val Store=art("Store"){
        fill(tone(fog,0xffdab589),"M3 8H21V21H3Z")
        fill(tone(pencil,0xff54786f),"M6 21V14Q9 13 11 14V21Z")
        fill(tone(paper,0xfffff9ec),"M13 14H19V18H13Z")
        fill(tone(deepSage,0xffd8877a),"M1 9L4 3H20L23 9Q23 14 18 11Q15 14 12 11Q9 14 6 11Q1 14 1 9")
        fill(tone(paper,0xfffff9ec),"M6 11L8 3H11L10 11Q8 13 6 11M14 11L13 3H16L18 11Q16 13 14 11")
    }
    val Pencil=art("Pencil"){
        fill(tone(sage,0xffe9aa60),"M5 13L15 3Q17 1 19 3L21 5Q23 7 21 9L10 19L3 21Z")
        fill(tone(deepSage,0xffd8877a),"M14 4L16 2Q18 1 21 5Q23 7 20 10Z")
        fill(tone(ink,0xff594a45),"M3 16L8 21L2 22Z")
        stroke(tone(deepSage,0xffbc7951),1.6f,"M8 16L15 9")
    }
    val Heart=art("Heart"){
        fill(tone(rose,0xffd8877a),"M12 21C9 20 2 14 2 9C2 2 10 2 12 7C16 1 23 4 22 10Q21 15 12 21")
        stroke(tone(paper,0xfffff9ec),1.7f,"M5.3 9Q5.3 7 7.2 6.8")
    }
    val Envelope=art("Envelope"){
        fill(tone(sky,0xffd7a979),"M1 7Q1 4 4 4L20 4Q23 4 23 8L23 17Q23 20 20 20L4 20Q1 20 1 17Z")
        fill(tone(pale,0xfff9dbab),"M1 6Q1 4 5 4L19 4Q23 4 23 6L12 15Z")
        stroke(tone(deepBlue,0xffbc7951),1.6f,"M2 7L12 15L22 7")
        dot(tone(deepBlue,0xffd8877a),12f,14f,3.1f)
    }
    val Folder=art("Folder"){
        fill(tone(deepBlue,0xff54786f),"M2 18L2 6Q2 3 5 3H10L13 6H20Q22 6 22 9V18Z")
        fill(tone(paper,0xfffff9ec),"M4 8L20 7V16H4Z")
        fill(tone(blue,0xff8eb3a6),"M1 12Q1 10 4 10L21 9Q23 9 23 12L22 18Q22 21 19 21H5Q2 21 2 18Z")
        stroke(tone(paper,0xfffff9ec),2f,"M9 14.5L15 14.4")
    }
    val Stack=art("Stack"){
        fill(tone(deepSage,0xff54786f),"M1 16L12 12L23 16Q24 18 12 22Q0 18 1 16")
        fill(tone(sage,0xff8eb3a6),"M1 11L12 7L23 11Q24 13 12 17Q0 13 1 11")
        fill(tone(mint,0xffe0aa68),"M1 7Q0 6 12 2Q24 6 23 7L12 12Z")
    }
    val Unsave=art("Unsave"){
        fill(tone(sage,0xffd8877a),"M3.6 5Q3.6 2 7 2L15 1.9Q18 2 18 5L17.6 20Q17.4 22 11 17Q4 22.5 4 20Z")
        dot(tone(pencil,0xff7a5247),17.2f,16.7f,5.8f)
        stroke(paper,1.9f,"M14.6 16.8L20 16.7")
    }
    val Unlink=art("Unlink"){
        stroke(tone(deepBlue,0xff517b94),3.1f,"M10 18L8.9 19.2C4.4 23.5 .3 17 3.7 13.7L6.5 10.9Q9 8.5 11.5 11")
        stroke(tone(blue,0xff92b9ce),3.1f,"M14 6L15 5C19.6.2 24 7 20.2 10.3L17.7 13Q15 15.5 12.9 13")
        stroke(tone(pencil,0xff725245),1.9f,"M8 3L9.5 6M4 6L6 7.4M15 18L16.4 21M18.4 16.7L20.9 18")
    }
    val ComposeNew=art("ComposeNew"){
        fill(tone(sky,0xffd2dfb8),"M3 6Q3 2 6 2L15 1.7Q18 2 18.1 5L18 17Q18 20 15 20.3L6 20.7Q3 21 3 18Z")
        stroke(tone(deepBlue,0xff608b76),1.9f,"M6.5 6.5L14 6.2M6.5 10L10 9.9")
        dot(tone(deepBlue,0xff608b76),16.8f,16.7f,6.1f)
        stroke(paper,1.8f,"M16.8 13.7L16.9 19.7M13.8 16.8L19.8 16.6")
    }
    val DonePage=art("DonePage"){
        fill(tone(mint,0xffe7c79c),"M3.6 5Q3.6 2 7 2L17 1.7Q20 2 20.2 5L20.1 19Q20 22 17 22L7 22.3Q3.8 22 3.7 19Z")
        stroke(tone(deepSage,0xffa3673e),2.8f,"M9.5 3.4L14.5 3.3")
        stroke(tone(deepSage,0xff965737),2.4f,"M7.5 12L10.6 15.1Q13.8 11 16.5 9.5")
    }
    val RedoInput=art("RedoInput"){
        fill(tone(sky,0xffffd998),"M2 5Q2 3 4 3L14 2.7Q17 3 17 6L17 17Q17 21 14 21L5 21.3Q2 21 2 18Z")
        stroke(tone(deepBlue,0xff965737),2.5f,"M6 15Q7 8 14 8L21 8M17.5 4.4L21 8L17.5 12")
        stroke(tone(blue,0xffd59f61),1.7f,"M6 18L12 17.8")
    }
    val BookmarkOutline=art("BookmarkOutline",false){
        stroke(ink,1.8f,"M5 6Q5 2 8 2H16Q19 2 19 6L18.6 21Q18 22 12 17Q5 22 5 21Z")
    }
    val Bookmark=art("Bookmark"){
        fill(tone(deepSage,0xffd8877a),"M5 6Q5 2 8 2H16Q19 2 19 6L18.6 21Q18 23 12 17Q5 23 5 21Z")
        stroke(tone(paper,0xfffff9ec),1.9f,"M9 7L15 7")
    }
    // Destructive actions keep their warning colour even in the monochrome palette.
    val Trash=art("Trash"){
        fill(0xffd96360,"M4.5 8H19.5L18.4 19Q18.1 22 15 22H9Q6 22 5.6 19Z")
        stroke(0xffbf4949,2.6f,"M3.6 5H20.4M9.6 2.6H14.4")
        stroke(paper,1.7f,"M9.4 11L9.8 18M14.6 11L14.2 18")
    }
    val Clock=art("Clock"){
        dot(tone(pencil,0xff52616c),12f,12f,10.4f);dot(tone(sky,0xffd9e7e5),12f,12f,8.3f)
        stroke(tone(ink,0xff594a45),2.2f,"M12 6.4L11.8 12L16 14.5")
        dot(tone(deepBlue,0xffbc7951),12f,12f,1.55f)
    }
    val Smile=art("Mood"){
        fill(tone(mint,0xffedb565),"M1 13C1 8 5 3 12 3C19 3 23 8 23 13C23 18 19 21 12 21C5 21 1 18 1 13")
        dot(tone(ink,0xff594a45),7.5f,11f,1.4f);dot(tone(ink,0xff594a45),16.5f,11f,1.4f)
        stroke(tone(ink,0xff594a45),1.9f,"M9 15Q12 18 15 15")
    }
    val Settings=art("Settings"){
        stroke(tone(pencil,0xff52616c),4.8f,"M12 3V21M3 12H21M5.6 5.6L18.4 18.4M5.6 18.4L18.4 5.6")
        dot(tone(pencil,0xff52616c),12f,12f,9f);dot(tone(sky,0xffb5cddb),12f,12f,5f);dot(tone(paper,0xfffff9ec),12f,12f,3f)
    }
    val Download=art("Download",false){
        stroke(tone(ink,0xff594a45),2.2f,"M12 3Q11.7 9 12 15M7 10L12 15L17 10M3 15Q2 21 6 21L18 20.8Q21 21 21 15")
    }
    val Share=art("Share",false){
        stroke(tone(ink,0xff594a45),2.1f,"M6 12L18 5M6 12L18 19")
        dot(tone(ink,0xff594a45),5f,12f,3.3f);dot(tone(ink,0xff594a45),18f,5f,3.3f);dot(tone(ink,0xff594a45),18f,19f,3.3f)
    }
    val Undo=art("Undo",false){
        stroke(ink,1.9f,"M8 4.5L3 9.5L8 14.5M3.5 9.5H13Q21 9.5 21 19")
    }
    val Redo=art("Redo",false){
        stroke(ink,1.9f,"M16 4.5L21 9.5L16 14.5M20.5 9.5H11Q3 9.5 3 19")
    }
    val Reset=art("Reset",false){
        stroke(tone(ink,0xff594a45),2.1f,"M3 4Q2.5 8 3 10L8 9.6M3 9C7 -1 21 2 21 12C21 22 8 24 4 16")
    }
    val Preview=art("Preview"){
        fill(deepBlue,"M1 12Q5 4 12 4Q19 4 23 12Q19 20 12 20Q5 20 1 12Z")
        fill(paper,"M3.7 12Q7 6.5 12 6.5Q17 6.5 20.3 12Q17 17.5 12 17.5Q7 17.5 3.7 12Z")
        dot(deepBlue,12f,12f,4.2f)
        dot(paper,13.5f,10.6f,1.2f)
    }
    val SwapSides=art("SwapSides"){
        stroke(deepBlue,2.4f,"M4 8H20L16 4M20 16H4L8 20")
    }
    val ZoomIn=art("ZoomIn",false){
        stroke(ink,2f,"M17.5 10.2C17.5 14.4 14.4 17.5 10.2 17.5C6 17.5 2.9 14.4 2.9 10.2C2.9 6 6 2.9 10.2 2.9C14.4 2.9 17.5 6 17.5 10.2ZM15.6 15.6L21 21M7 10.2H13.4M10.2 7V13.4")
    }
    val Back=art("Back",false){
        stroke(tone(ink,0xff594a45),2.1f,"M10 5Q6 8 3 12Q6 15 10 19M3 12Q12 11.6 21 12")
    }
    val Forward=art("Forward",false){
        stroke(tone(ink,0xff594a45),2.1f,"M14 5Q18 8 21 12Q18 15 14 19M3 12Q12 11.6 21 12")
    }
    val Chevron=art("Chevron",false){stroke(ink,2.35f,"M6 9Q8 11.5 12 15L18 9")}
    val More=art("More",false){
        dot(tone(ink,0xff594a45),4.6f,12.1f,1.9f);dot(tone(ink,0xff594a45),12f,12f,2f);dot(tone(ink,0xff594a45),19.5f,11.9f,1.95f)
    }
    val Play=art("Play",false){fill(ink,"M6 5Q6 2 9 4L20 11Q22 12 20 14L9 21Q6 22 6 19Z")}
    val Pause=art("Pause",false){stroke(ink,4f,"M7.7 5V19M16.3 5V19")}
    val Plus=art("Plus",false){stroke(ink,2.2f,"M4 12Q11 11.7 20 12M12 4Q11.7 12 12 20")}
    val InsertBefore=art("InsertBefore"){
        stroke(deepSage,2.3f,"M8 6H16M12 2V10")
        fill(blue,"M5 13H19Q22 13 22 16V18Q22 21 19 21H5Q2 21 2 18V16Q2 13 5 13Z")
    }
    val InsertAfter=art("InsertAfter"){
        fill(blue,"M5 3H19Q22 3 22 6V8Q22 11 19 11H5Q2 11 2 8V6Q2 3 5 3Z")
        stroke(deepSage,2.3f,"M8 18H16M12 14V22")
    }
    val NewRecord=art("NewRecord",false){stroke(ink,2.8f,"M5 12Q11 11.8 19 12M12 5Q11.8 12 12 19")}
    val Send=art("Send",false){stroke(ink,2.4f,"M12 21L12 4M5 11Q8 7 12 4L19 11")}
    val Close=art("Close",false){stroke(ink,2.25f,"M5.5 5.5Q13 12.5 18.5 18.5M18.5 5.5Q13 11.5 5.5 18.5")}
    val Check=art("Check",false){fill(ink,"M3.4 13Q2 10 4.8 11L9.5 15Q15 9 20 5Q22.5 4 21 7Q16 12 10.8 18Q9.7 19.4 8.3 18Z")}
}
