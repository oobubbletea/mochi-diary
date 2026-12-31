package com.localdiary.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*

// The preset is the default pairing, not a dependency on an installed expression pack.
internal enum class AvatarThought(
    val label:String, val preset:AvatarFace?=null, val expression:String?=null, val tilt:Float=0f
) {
    AUTO("随表情"), NONE("无"),
    BREAD("面包",AvatarFace.BREAD_DREAM,"睡馋了",-12f),
    BOBA("奶茶",AvatarFace.BOBA,"嘬一口",11f),
    DRUMSTICK("鸡腿",AvatarFace.DRUMSTICK,"流口水",-6f),
    MELON("西瓜",AvatarFace.MELON,"嚼嚼",-11f),
    SUNNY_EGG("煎蛋",AvatarFace.SUNNY_EGG,"揉揉眼",9f),
    FISH("小鱼",AvatarFace.FISHBOWL,"愣住了",-9f),
    KITTEN("小猫",AvatarFace.KITTEN,"学猫叫",-7f),
    SAILING("帆船",AvatarFace.SAILING,"吹吹风",7f),
    SAUCER("飞碟",AvatarFace.SAUCER,"举爪",-5f),
    NESTED_DREAM("梦中梦",AvatarFace.NESTED_DREAM,"趴着睡",-5f),
    STARS("星星",AvatarFace.DIZZY,"晕乎乎",-7f),
    BATTERY("电量",AvatarFace.LOW_POWER,"没力气",8f),
    SPIRIT("小幽灵",AvatarFace.FLOATING,"放空中"),
    KNOT("乱线团",AvatarFace.OVERLOAD,"懵了"),
    DUCK("小黄鸭",tilt=-6f), DINO("小恐龙",tilt=5f), SNAIL("蜗牛",tilt=-6f), JELLY("水母",tilt=9f),
    PUPPY("小狗",tilt=8f), BUNNY("兔兔",tilt=-8f), PENGUIN("企鹅",tilt=5f), CAPY("水豚",tilt=-5f),
    SOCK("一只袜子",tilt=13f), CONE("路障锥",tilt=-9f), WASHER("洗衣机",tilt=7f), FAN("小风扇",tilt=-7f),
    GAMEPAD("手柄",tilt=-10f), MUSIC("耳机",tilt=7f), CAMERA("拍立得",tilt=-7f), PAINT("调色盘",tilt=6f),
    CASH("钱飞了",tilt=-9f), PILLOW("回笼觉",tilt=-8f), FLASK("做实验",tilt=10f), ISLAND("小岛",tilt=-5f),
    PLANET("土星",tilt=-14f), ROCKET("火箭",tilt=28f), RAIN("下雨云",tilt=5f), PAPER_PLANE("纸飞机",tilt=-9f);

    companion object {
        private val defaults=entries.filter { it.preset!=null }.associateBy { it.preset }
        fun forFace(face:AvatarFace)=defaults[face] ?: NONE
    }
}

// Draw in face coordinates for both the picker and all portrait sizes.
internal fun DrawScope.drawThoughtSample(thought:AvatarThought) {
    val k=size.minDimension/(if(thought==AvatarThought.STARS) 46f else 39f)
    val x=when(thought) {
        AvatarThought.KNOT -> 45f
        AvatarThought.SPIRIT -> 54f
        AvatarThought.NESTED_DREAM -> 53f
        else -> 50f
    }
    withTransform({
        translate(center.x,center.y)
        scale(k,k,Offset.Zero)
        translate(-x,-31f)
    }) { drawThoughtArt(thought) }
}

internal fun DrawScope.drawAvatarThought(look:AvatarLook) {
    val thought=look.visibleThought
    if(thought==AvatarThought.NONE) return
    val nested=thought==AvatarThought.NESTED_DREAM
    val small=look.decorations.any { it.slot==AccessorySlot.HEAD }
    val pet=AvatarTrim.CAT in look.decorations || AvatarTrim.DOG in look.decorations
    val highEyes=look.face in raisedEyes
    withTransform({
        if(small) {
            // The gap between the pet's paws sits left of the face centre.
            val k=when { highEyes -> .59f; pet -> .68f; else -> .73f }
            val dx=when { nested -> -12f; pet -> -10f; else -> -5f }
            val dy=when { highEyes -> 2f; pet && look.glasses!=AvatarGlasses.NONE -> 2.6f; else -> 4f }
            translate(dx,dy)
            scale(k,k,Offset(50f,31f))
        } else if(highEyes) {
            translate(0f,-2f)
            scale(.8f,.8f,Offset(50f,31f))
        }
    }) { drawThoughtArt(thought) }
}

private val raisedEyes=setOf(AvatarFace.HOWL,AvatarFace.WHEEZE,AvatarFace.WAVES,AvatarFace.WHAT,
    AvatarFace.CACKLE,AvatarFace.PEEK,AvatarFace.SHOCK,AvatarFace.OVERLOAD,AvatarFace.IGNORE,
    AvatarFace.BUTTERFLY_NOSE,AvatarFace.PANIC,AvatarFace.POOL)

private fun DrawScope.drawThoughtArt(thought:AvatarThought) {
    val ink=avatarInk
    val whites=Color(0xFFFFFBEE)
    rotate(thought.tilt,Offset(50f,31f)) {
        when(thought) {
            AvatarThought.AUTO,AvatarThought.NONE -> Unit
            AvatarThought.FISH -> {
                comicMark(Color(0xFFE99A5F)) {
                    moveTo(45f,31f)
                    cubicTo(49f,24f,58f,25f,60f,31f)
                    cubicTo(57f,37f,49f,37f,45f,32f)
                    cubicTo(37f,39f,40f,33f,40f,31f)
                    cubicTo(39f,26f,40f,26f,45f,31f)
                }
                drawCircle(ink,1.1f,Offset(56f,30.5f))
                drawCircle(whites,1.6f,Offset(64f,30f))
                drawCircle(whites,1f,Offset(66f,26f))
            }
            AvatarThought.STARS -> {
                comicMark(whites,1.5f) {
                    moveTo(37f,33f)
                    cubicTo(47f,38f,67f,35f,65f,30f)
                    moveTo(57f,27f)
                    cubicTo(47f,25f,36f,27f,35f,30f)
                }
                comicFleck(36f,31f,5.8f)
                comicFleck(63f,28f,4.6f)
            }
            AvatarThought.BATTERY -> {
                drawRoundRect(whites,Offset(40f,26.5f),Size(18f,9f),androidx.compose.ui.geometry.CornerRadius(2.5f))
                comicMark(whites,2.2f){moveTo(59f,30f);lineTo(59f,32f)}
                comicMark(Color(0xFFD77569),3.2f){moveTo(43.7f,29.8f);lineTo(43.7f,32.2f)}
            }
            AvatarThought.SPIRIT -> {
                // A tiny copy of the mochi drifts away, trailing a wisp.
                comicMark(whites) {
                    moveTo(51f,42f)
                    cubicTo(58f,38f,43f,35f,47f,28f)
                    cubicTo(52f,19f,66f,25f,62f,33f)
                    cubicTo(60f,37f,56f,36f,51f,42f)
                }
                for(x in listOf(51f,58f)) drawCircle(ink,1.15f,Offset(x,30f))
            }
            AvatarThought.KNOT -> {
                comicMark(ink,1.9f) {
                    moveTo(34f,35f);cubicTo(38f,28f,54f,24f,51f,31f)
                    cubicTo(46f,39f,34f,29f,44f,27f)
                    cubicTo(50f,26f,46f,38f,56f,31f)
                }
            }
            else -> withTransform({
                translate(53f,if(thought==AvatarThought.NESTED_DREAM)33f else 31f)
            }) { drawDaydream(thought) }
        }
    }
}
