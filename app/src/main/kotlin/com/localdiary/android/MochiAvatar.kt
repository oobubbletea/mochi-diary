package com.localdiary.android

import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipPath

internal enum class AvatarTint(val label: String, val color: Color) {
    MIST("雾灰", Color(0xFFCECECE)), SAGE("鼠尾草", Color(0xFFACBEB1)), LILAC("芋紫", Color(0xFFC7B9CF)),
    PEACH("浅桃", Color(0xFFDFC2B9)), BLUE("雾蓝", Color(0xFFADBFCD)), OAT("燕麦", Color(0xFFD6C9B2)),
    RICE("米白", Color(0xFFF4E9D8)), HONEY("蜜黄", Color(0xFFE9CA88)), ROSE("豆沙", Color(0xFFD3A7AB)),
    MINT("水绿", Color(0xFFB2D4CA)), COCOA("可可", Color(0xFFC3A38C)), SKY("晴蓝", Color(0xFFB2D4E3)),
    BUTTER("奶油黄", Color(0xFFE8DCAE)), APRICOT("浅杏", Color(0xFFE6C5A4)), TEA("乌龙", Color(0xFFC6CCAB)),
    IRIS("鸢尾", Color(0xFFB8B7D2)), DUSK("暮蓝", Color(0xFF98AABC)), SAKURA("樱粉", Color(0xFFE3C6D0))
}
internal enum class AvatarFace(val label: String) {
    SLEEPY("困困"), SMILING("弯弯眼"), CURIOUS("好奇"), CALM("淡定"),
    WINK("眨眼"), SHY("害羞"), PUFF("鼓腮"), GRIN("咧嘴笑"),
    FOCUSED("认真"), DAZED("发呆"), SMUG("偷乐"), UNIMPRESSED("无语"),
    SOB("大哭"), HOWL("仰天大笑"), FUMING("气炸了"), SHOCK("震惊"),
    TEETH("露八颗"), SNORT("憋不住"), WHEEZE("笑岔气"),
    POOL("泪汪汪"), DRIP("默默流泪"), WAVES("哭成海"),
    VOID("已宕机"), SIDE("啊对对对"),
    HUSH("不是我"), OVERLOAD("脑袋打结"), SWAG("帅一下"), BUFFER("信号不佳"),
    PEEK("吃瓜中"), PROP("强行开机"), CACKLE("笑歪了"), PANIC("完蛋了"),
    WHAT("啊？"), FIXATED("盯上了"), IGNORE("没听见"), FLOATING("灵魂出窍"),
    FISHBOWL("脑子养鱼"), DIZZY("转晕了"), BUBBLE("困冒泡"), LOW_POWER("还剩1%"),
    SNEAK("偷偷瞄"), STIFLE("忍住不笑"), WHO_ME("我吗？"), RASPBERRY("略略略"),
    BUTTERFLY_NOSE("鼻尖停蝶"), BREAD_DREAM("梦到面包"), CLOUD_PUFF("呼出一朵云"), STAR_CATCH("接住星星"),
    DRUMSTICK("梦到鸡腿"), BOBA("想喝奶茶"), MELON("西瓜自由"), SUNNY_EGG("脑内煎蛋"),
    KITTEN("想当小猫"), SAILING("漂去海上"), SAUCER("等飞碟接"), NESTED_DREAM("梦中梦")
}
internal enum class AvatarTrim(val label: String) { NONE("无"), LEAF("小芽"), BOW("蝴蝶结"), FLOWER("小雏菊"), STAR("星星夹"), HEADPHONES("头戴耳机"), SCARF("围巾"),
    CAMERA("胶片相机"), MUSIC("音符夹"), GAMEPAD("手柄夹"), RECORD("黑胶徽章"), PALETTE("调色盘"),
    CAP("棒球帽"), BERET("贝雷帽"), SPORT("运动发带"), BANDANA("方巾"), SHELL("贝壳夹"), CHERRIES("樱桃夹"), MOON("月亮夹"),
    TERMINAL("终端电脑"), FLASK("锥形瓶"), STETHOSCOPE("听诊器"), MANUSCRIPT("手稿板"),
    CASSETTE("磁带机"), PAINTBRUSH("耳边画笔"), HANDHELD("掌机"), CLOUD("小云朵"), RAINBOW("小彩虹"), BUTTERFLY("蝴蝶"), TULIP("郁金香"), SPARKLES("闪闪星"),
    EARBUDS("白色入耳"), DARK_EARBUDS("深色入耳"), STUDS("银色耳钉"), PEARL_STUDS("珍珠耳钉"), HOOPS("细耳圈"),
    BOBBY_PIN("一字夹"), SNAP_CLIP("细边夹"), PLAIN_HEADBAND("素色发带"),
    CAT("头顶小猫"), DOG("头顶小狗"),
    NOVEL("翻书"), PHONE("看手机"), SIP("喝茶"), NOODLES("吃面"), SNAP("拍照"),
    EASEL("画画"), GUITAR("弹吉他"), FLOWERS("抱花"), HEART("送心心"), PILLOW("趴枕头")
}
internal enum class AvatarShape(val label: String) { ROUND("圆团"), FLAT("扁团"), TALL("长团") }
internal enum class AvatarGlasses(val label: String) { NONE("无眼镜"), ROUND("圆眼镜"), SQUARE("方框镜"), SUN("墨镜") }
internal enum class PetCoat(val label:String,val color:Color?) {
    ORIGINAL("原色",null), BLACK("黑",Color(0xFF626568)), WHITE("白",Color(0xFFE9E6DD)),
    GRAY("灰",Color(0xFFA7ACAF)), ORANGE("橘",Color(0xFFC99768)),
    BROWN("棕",Color(0xFFAD8B6C)), DARK_BROWN("深棕",Color(0xFF79624F));
    fun fur(cat:Boolean)=color ?: if(cat) Color(0xFF91A3AC) else Color(0xFFC5AF92)
}

internal val avatarActions = listOf(
    "敲键盘" to AvatarTrim.TERMINAL, "玩掌机" to AvatarTrim.HANDHELD,
    "写手稿" to AvatarTrim.MANUSCRIPT, "做实验" to AvatarTrim.FLASK
) + listOf(AvatarTrim.NOVEL, AvatarTrim.PHONE, AvatarTrim.SIP, AvatarTrim.NOODLES, AvatarTrim.SNAP,
    AvatarTrim.EASEL, AvatarTrim.GUITAR, AvatarTrim.FLOWERS, AvatarTrim.HEART, AvatarTrim.PILLOW).map { it.label to it }

internal enum class AccessorySlot { SKY, LEFT, RIGHT, HEAD, NECK, EARS, EARLOBE }

internal val AvatarTrim.slot: AccessorySlot?
    get() = when (this) {
        AvatarTrim.NOVEL, AvatarTrim.PHONE, AvatarTrim.SIP, AvatarTrim.NOODLES, AvatarTrim.SNAP,
        AvatarTrim.EASEL, AvatarTrim.GUITAR, AvatarTrim.FLOWERS, AvatarTrim.HEART, AvatarTrim.PILLOW,
        AvatarTrim.NONE, AvatarTrim.TERMINAL, AvatarTrim.HANDHELD, AvatarTrim.MANUSCRIPT, AvatarTrim.FLASK -> null
        AvatarTrim.CLOUD, AvatarTrim.RAINBOW, AvatarTrim.SPARKLES -> AccessorySlot.SKY
        AvatarTrim.EARBUDS, AvatarTrim.DARK_EARBUDS -> AccessorySlot.EARS
        AvatarTrim.STUDS, AvatarTrim.PEARL_STUDS, AvatarTrim.HOOPS -> AccessorySlot.EARLOBE
        AvatarTrim.LEAF, AvatarTrim.FLOWER, AvatarTrim.BOW, AvatarTrim.CHERRIES,
        AvatarTrim.MUSIC, AvatarTrim.PALETTE, AvatarTrim.PAINTBRUSH, AvatarTrim.TULIP,
        AvatarTrim.BOBBY_PIN, AvatarTrim.SNAP_CLIP -> AccessorySlot.LEFT
        AvatarTrim.STAR, AvatarTrim.SHELL, AvatarTrim.MOON, AvatarTrim.GAMEPAD, AvatarTrim.RECORD,
        AvatarTrim.BUTTERFLY -> AccessorySlot.RIGHT
        AvatarTrim.HEADPHONES, AvatarTrim.CAP, AvatarTrim.BERET, AvatarTrim.SPORT, AvatarTrim.PLAIN_HEADBAND,
        AvatarTrim.CAT, AvatarTrim.DOG -> AccessorySlot.HEAD
        else -> AccessorySlot.NECK
    }

private val AvatarTrim.occupiedSlots:Set<AccessorySlot>
    get()=if(this==AvatarTrim.CAT || this==AvatarTrim.DOG)
        setOf(AccessorySlot.HEAD,AccessorySlot.SKY,AccessorySlot.LEFT,AccessorySlot.RIGHT)
    else setOfNotNull(slot)

internal data class AvatarLook(
    val tint: AvatarTint = AvatarTint.MIST, val face: AvatarFace = AvatarFace.SLEEPY,
    val trim: AvatarTrim = AvatarTrim.NONE, val shape: AvatarShape = AvatarShape.ROUND,
    val glasses: AvatarGlasses = AvatarGlasses.NONE, val decorations: Set<AvatarTrim> = emptySet(),
    val petCoat:PetCoat=PetCoat.ORIGINAL,
    val thought:AvatarThought=AvatarThought.AUTO
) {
    val visibleThought:AvatarThought
        get()=if(thought==AvatarThought.AUTO) AvatarThought.forFace(face) else thought

    fun toggleDecoration(item: AvatarTrim): AvatarLook {
        if (item in decorations) return copy(decorations = decorations - item)
        val slot = item.slot ?: return this
        return copy(decorations = decorations.filterNot {
            it.occupiedSlots.any { occupied -> occupied in item.occupiedSlots } || (item == AvatarTrim.HEADPHONES && it.slot == AccessorySlot.EARS) ||
                (slot == AccessorySlot.EARS && it == AvatarTrim.HEADPHONES)
        }.toSet() + item)
    }

    fun encode():String {
        val fields=listOf(tint.name,face.name,trim.name,shape.name,glasses.name,
            decorations.sortedBy { it.ordinal }.joinToString(",") { it.name },petCoat.name).joinToString("/")
        return if(thought==AvatarThought.AUTO) "v5/$fields" else "v6/$fields/${thought.name}"
    }

    companion object {
        fun decode(raw: String): AvatarLook {
            val parts = raw.split('/')
            return runCatching {
                if ((parts.size == 7 && parts[0] == "v4") || (parts.size == 8 && parts[0] == "v5") ||
                    (parts.size == 9 && parts[0] == "v6")) {
                    val result = AvatarLook(AvatarTint.valueOf(parts[1]), AvatarFace.valueOf(parts[2]),
                        AvatarTrim.valueOf(parts[3]), AvatarShape.valueOf(parts[4]), AvatarGlasses.valueOf(parts[5]),
                        petCoat=parts.getOrNull(7)?.let { PetCoat.valueOf(it) } ?: PetCoat.ORIGINAL,
                        thought=parts.getOrNull(8)?.let { key -> AvatarThought.entries.find { it.name==key } }
                            ?: AvatarThought.AUTO)
                    parts[6].split(',').filter(String::isNotBlank).fold(result) { look, name ->
                        val item = AvatarTrim.valueOf(name)
                        if (item in look.decorations) look else look.toggleDecoration(item)
                    }
                } else {
                    val version = parts.first()
                    require((version == "v1" && parts.size == 7) || (version == "v2" && parts.size == 8) ||
                        (version == "v3" && parts.size == 9))
                    val oldGlasses = parts[4] == "GLASSES"
                    val oldTrim = if (oldGlasses) AvatarTrim.NONE else AvatarTrim.valueOf(parts[4])
                    AvatarLook(
                        tint = AvatarTint.valueOf(parts[2]), face = AvatarFace.valueOf(parts[3]),
                        trim = if (oldTrim.slot == null) oldTrim else AvatarTrim.NONE,
                        shape = if (version == "v1" && parts[1] == "CLASSIC") AvatarShape.ROUND else AvatarShape.valueOf(parts[5]),
                        glasses = if (oldGlasses) AvatarGlasses.ROUND else if (version == "v3") AvatarGlasses.valueOf(parts[8]) else AvatarGlasses.NONE,
                        decorations = if (oldTrim.slot != null) setOf(oldTrim) else emptySet()
                    )
                }
            }.getOrDefault(AvatarLook())
        }
    }
}

internal val avatarInk = Color(0xFF665E5B)
private val ink = avatarInk
private val blush = Color(0xFFCF958F)

// Targets are art-directed points in face coordinates. Both eyes aim at the same spot.
private enum class ActivityPose(
    val headAngle: Float, val headOffset: Offset, val faceOffset: Offset,
    val faceAngle: Float, val focus: Offset?
) {
    REST(0f, Offset.Zero, Offset.Zero, 0f, null),
    BOOK(1.5f, Offset(0f, -2f), Offset(2f, 2f), 1f, Offset(53f, 76f)),
    SIP(-2f, Offset(-2f, -1f), Offset(4f, 1f), -1f, Offset(73f, 74f)),
    BOWL(2f, Offset(0f, -2f), Offset(0f, 3f), 1f, Offset(49f, 80f)),
    CAMERA(-2f, Offset(-3f, 0f), Offset(4f, 0f), -1f, Offset(90f, 48f)),
    STRUM(3f, Offset(-2f, -2f), Offset(2f, 2f), 1f, Offset(68f, 71f)),
    HOLD(-3f, Offset(0f, 0f), Offset(0f, 0f), 0f, Offset(50f, 68f)),
    RESTING(4f, Offset(-1f, 2f), Offset(0f, 3f), 0f, Offset(55f, 71f)),
    // A slight glance toward the prop, like the phone mascot, rather than a side profile.
    READ_SCREEN(.5f, Offset(-3f, -1f), Offset(7f, 2f), .5f, Offset(85f, 68f)),
    PLAY(-1.5f, Offset(-3f, 0f), Offset(6f, 2.5f), 1f, Offset(58f, 68f)),
    WRITE(2f, Offset(-3f, -1f), Offset(6f, 3.5f), 1.5f, Offset(58f, 98f)),
    OBSERVE(-.75f, Offset(-4f, 0f), Offset(8f, 1.5f), .5f, Offset(90f, 53f))
}

@Composable
internal fun MochiAvatar(look: AvatarLook, modifier: Modifier = Modifier, backdrop:Boolean=true) {
    val pose = when (look.trim) {
        AvatarTrim.PHONE, AvatarTrim.TERMINAL -> ActivityPose.READ_SCREEN
        AvatarTrim.NOVEL -> ActivityPose.BOOK
        AvatarTrim.SIP -> ActivityPose.SIP
        AvatarTrim.NOODLES -> ActivityPose.BOWL
        AvatarTrim.SNAP -> ActivityPose.CAMERA
        AvatarTrim.EASEL -> ActivityPose.OBSERVE
        AvatarTrim.GUITAR -> ActivityPose.STRUM
        AvatarTrim.FLOWERS, AvatarTrim.HEART -> ActivityPose.HOLD
        AvatarTrim.PILLOW -> ActivityPose.RESTING
        AvatarTrim.HANDHELD -> ActivityPose.PLAY
        AvatarTrim.MANUSCRIPT -> ActivityPose.WRITE
        AvatarTrim.FLASK -> ActivityPose.OBSERVE
        else -> ActivityPose.REST
    }
    Spacer(modifier.aspectRatio(1f).drawWithCache {
        onDrawBehind {
            withTransform({ scale(size.width / 100f, size.height / 100f, Offset.Zero) }) {
                if(backdrop) drawCircle(Color(0xFFF1F1F0), 50f, Offset(50f,50f))
                withTransform({ if (pose == ActivityPose.PLAY || look.trim == AvatarTrim.SIP || look.trim == AvatarTrim.EASEL) scale(-1f, 1f, Offset(50f,50f)) }) {
                    withTransform({
                        if (pose != ActivityPose.REST) {
                            translate(pose.headOffset.x, pose.headOffset.y)
                            rotate(pose.headAngle, Offset(45f,64f))
                            scale(.92f, .94f, Offset(43f,60f))
                        }
                    }) { drawAvatarHead(look, pose) }
                    if (pose == ActivityPose.PLAY) {
                        withTransform({ translate(0f, -4f); rotate(-3f, Offset(69f,73f)) }) { drawTrim(look) }
                    } else if (pose != ActivityPose.REST) drawTrim(look)
                }
            }
        }
    })
}

// Keep the chosen face and wearable layers. The scene supplies the shared prop.
internal fun DrawScope.portraitHead(look: AvatarLook,withPaws:Boolean=true) = drawAvatarHead(look, ActivityPose.REST,withPaws)

// Shared-day portrait. Keep the two faces distinct even with matching tints.
@Composable
internal fun ClosePortrait(me: AvatarLook, friend: AvatarLook, modifier: Modifier) {
    Spacer(modifier.aspectRatio(2f).drawWithCache {
        fun radius(look: AvatarLook) = if (look.shape == AvatarShape.TALL) 39f else 45.5f
        val left = 104f - radius(me)
        val right = 96f + radius(friend)
        fun contour(look: AvatarLook, x: Float, y: Float, angle: Float) =
            mochiOutline(50f, 52f, 91f).apply {
                transform(android.graphics.Matrix().apply {
                    setScale(if (look.shape == AvatarShape.TALL) .86f else 1f,
                        if (look.shape == AvatarShape.FLAT) .82f else 1f, 50f, 59f)
                    postRotate(angle, 50f, 52f)
                    postTranslate(x - 50f, y - 52f)
                })
            }.asComposePath()
        val back = contour(me, left, 51f, 9f)
        val front = contour(friend, right, 53f, -10f)
        fun DrawScope.head(look: AvatarLook, x: Float, y: Float, angle: Float) {
            withTransform({
                translate(x - 50f, y - 52f)
                rotate(angle, Offset(50f, 52f))
            }) { portraitHead(look) }
        }
        onDrawBehind {
            withTransform({ scale(size.height / 100f, size.height / 100f, Offset.Zero) }) {
                head(me, left, 51f, 9f)
                clipPath(back) {
                    drawPath(front, Color(0x246A5B54), style = Stroke(width = 4f))
                }
                head(friend, right, 53f, -10f)
            }
        }
    })
}

private val avatarOutline = mochiOutline(50f,52f,91f).asComposePath()

private fun DrawScope.drawAvatarHead(look: AvatarLook, pose: ActivityPose,withPaws:Boolean=true) {
    withTransform({
        scale(if (look.shape == AvatarShape.TALL) .86f else 1f,
            if (look.shape == AvatarShape.FLAT) .82f else 1f, Offset(50f,59f))
    }) {
        drawPath(avatarOutline, look.tint.color)
        withTransform({
            translate(pose.faceOffset.x, pose.faceOffset.y)
            if (pose == ActivityPose.REST) {
                translate(0f, 6f)
                scale(1.18f, 1.18f, Offset(50f,49f))
            } else scale(.97f, 1f, Offset(50f,49f))
            rotate(pose.faceAngle, Offset(50f,49f))
            if (pose == ActivityPose.READ_SCREEN || pose == ActivityPose.OBSERVE) {
                scale(1f, .97f, Offset(50f,49f))
            }
        }) {
            when {
                look.face in comicFaces -> drawComicFace(look, atRest = pose == ActivityPose.REST)
                look.face==AvatarFace.HOWL && look.visibleThought!=AvatarThought.NONE ->
                    withTransform({translate(0f,6f)}) { drawExpression(look.face,pose.focus) }
                else -> drawExpression(look.face, pose.focus)
            }
            drawAvatarThought(look)
            if(look.face!=AvatarFace.SWAG || (look.glasses!=AvatarGlasses.NONE && look.glasses!=AvatarGlasses.SUN))
                drawGlasses(look.glasses, pose == ActivityPose.REST)
            if(pose==ActivityPose.REST && withPaws) drawComicPaws(look)
        }
        for (item in look.decorations.sortedBy { it.ordinal }) {
            val accessory = look.copy(trim = item)
            if (item.slot == AccessorySlot.NECK && pose != ActivityPose.REST) drawPosedTrim(accessory) else drawTrim(accessory)
        }
    }
}

internal fun DrawScope.inkPath(color: Color, width: Float = 0f, trace: Path.() -> Unit) {
    val path = Path().apply(trace)
    if (width == 0f) drawPath(path, color)
    else drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round))
}

private fun DrawScope.drawExpression(face: AvatarFace, focus: Offset?) {
    if (face !in baseFaces) return drawExtraExpression(face)
    for (left in listOf(32f, 64f)) {
        val far = focus != null && left > 50f
        val openEyeOffset = focus?.let {
            val direction = it - Offset(left + 2f, 49f)
            direction * ((if (far) 2.5f else 3.5f) / direction.getDistance().coerceAtLeast(1f))
        } ?: Offset.Zero
        withTransform({ scale(if (far) .94f else 1f, if (far) .98f else 1f, Offset(left+2f,49f)) }) {
            when (face) {
            AvatarFace.FOCUSED -> inkPath(ink,2.8f) {
                moveTo(left-3f,48f); lineTo(left+5f,49f)
            }
            AvatarFace.DAZED -> drawCircle(ink,2.8f,Offset(left+2f,49f) + openEyeOffset)
            AvatarFace.SMUG -> inkPath(ink,2.5f) {
                moveTo(left-4f,49f); quadraticTo(left+2f,46f,left+8f,49f)
            }
            AvatarFace.UNIMPRESSED -> drawLine(ink,Offset(left-3f,49f),Offset(left+6f,49f),2.8f,StrokeCap.Round)
            AvatarFace.WINK -> if (left < 50f) drawOval(ink, Offset(left,45f) + openEyeOffset, Size(6f,7f))
                else inkPath(ink, 2.8f) { moveTo(left-3f,50f); quadraticTo(left+1f,44f,left+8f,49f) }
            AvatarFace.SHY -> {
                drawOval(blush, Offset(left-7f,53f), Size(14f,5f))
                inkPath(ink,2.8f) { moveTo(left-3f,48f); quadraticTo(left+1f,52f,left+6f,47f) }
            }
            AvatarFace.PUFF -> {
                drawCircle(ink,2.6f,Offset(left+2f,49f) + openEyeOffset)
                inkPath(blush,2f) { moveTo(left+3f,55f); quadraticTo(left+7f,60f,left,61f) }
            }
            AvatarFace.GRIN -> inkPath(ink,2.8f) { moveTo(left-4f,50f); quadraticTo(left+1f,42f,left+8f,50f) }
            AvatarFace.SLEEPY -> inkPath(ink) {
                moveTo(left-5f,49f); cubicTo(left-5f,47f,left-2f,47.6f,left+1f,47.6f)
                cubicTo(left+6f,47.7f,left+9f,45.9f,left+9f,48.7f)
                cubicTo(left+9f,52.6f,left-4f,53.1f,left-5f,49f); close()
            }
            AvatarFace.SMILING -> inkPath(ink, 2.6f) {
                moveTo(left-4f,50f); cubicTo(left-1f,44.5f,left+5f,45.3f,left+8f,49.5f)
            }
            AvatarFace.CURIOUS -> drawOval(ink, Offset(left,45.5f) + openEyeOffset, Size(5.6f,8f))
            AvatarFace.CALM -> drawLine(ink, Offset(left-3f,48.4f), Offset(left+6f,49.2f), 3f, StrokeCap.Round)
            else -> Unit
        }
        }
    }
    if (face == AvatarFace.DAZED) drawOval(ink,Offset(49.5f,56f),Size(3.5f,4.5f))
    else if (face == AvatarFace.SMUG) inkPath(ink,2f) { moveTo(48f,56f); quadraticTo(53f,58f,56f,54f) }
    else if (face == AvatarFace.UNIMPRESSED) inkPath(ink,1.9f) {
        moveTo(48f,56f); lineTo(51f,55f); lineTo(54f,56f)
    }
    else if (face == AvatarFace.GRIN) inkPath(ink) {
        moveTo(43f,54f); quadraticTo(51f,55f,59f,53f); cubicTo(58f,65f,45f,66f,43f,54f); close()
    } else if (face == AvatarFace.PUFF) drawCircle(ink,2.2f,Offset(51f,56f))
    else if (face == AvatarFace.SMILING || face == AvatarFace.WINK || face == AvatarFace.SHY) inkPath(ink,2.2f) {
        moveTo(47f,55f); quadraticTo(51f,60f,55f,54.8f)
    } else if (face == AvatarFace.CURIOUS) drawOval(ink, Offset(49f,54f), Size(4.2f,4.8f))
    else drawLine(ink, Offset(48.5f,55f), Offset(53f,55f), 2.8f, StrokeCap.Round)
}

private fun DrawScope.drawExtraExpression(face: AvatarFace) {
    val milk=Color(0xFFFFF6E3)
    val blue=Color(0xFF7EACC4)
    val gleam=Color(0xFFD5EAF1)
    val lip=Color(0xFF795A55)
    fun dot(x:Float,y:Float,r:Float,c:Color=ink)=drawCircle(c,r,Offset(x,y))
    fun line(x:Float,y:Float,u:Float,v:Float,w:Float,c:Color=ink)=
        drawLine(c,Offset(x,y),Offset(u,v),w,StrokeCap.Round)
    fun arch(x:Float,y:Float,bend:Float,w:Float=3f)=inkPath(ink,w) {
        moveTo(x-5f,y);quadraticTo(x,y+bend,x+5f,y-.7f)
    }
    fun stream(x:Float,y:Float,side:Float,dy:Float) {
        inkPath(blue) {
            moveTo(x-4f,y);quadraticTo(x,y+2f,x+4f,y)
            cubicTo(x+3f,y+7f,x+8f*side+5f,dy-3f,x+5f*side,dy)
            cubicTo(x+4f*side-6f,dy+2f,x-3f,y+9f,x-4f,y);close()
        }
        line(x-1f,y+3f,x-1f+side*1.2f,y+8f,1.6f,gleam)
    }
    fun grin() {
        inkPath(lip) {
            moveTo(26f,41f);cubicTo(35f,42f,56f,43f,72f,40f)
            cubicTo(79f,38f,71f,67f,50f,67f)
            cubicTo(30f,67f,19f,39f,26f,41f)
        }
        inkPath(milk) {
            moveTo(28f,44f);quadraticTo(50f,46f,71f,43f)
            quadraticTo(70f,47f,67f,49f);quadraticTo(50f,52f,32f,50f);close()
        }
        inkPath(blush) {
            moveTo(38f,60f);quadraticTo(48f,53f,62f,59f)
            quadraticTo(51f,72f,38f,60f)
        }
        inkPath(milk) {
            moveTo(33f,55f);cubicTo(46f,60f,57f,59f,67f,54f)
            cubicTo(61f,67f,43f,69f,33f,55f)
        }
        for(i in -1..1) {
            line(50f+i*9f,45f,50f+i*8f,50f,1f,lip.copy(alpha=.38f))
            line(50f+i*7f,58f,50f+i*6f,62f,1f,lip.copy(alpha=.34f))
        }
    }
    when(face) {
        AvatarFace.HOWL -> withTransform({translate(0f,-2f);rotate(-4f,Offset(50f,50f))}) {
            // Push the eyes up and let the mouth take over the lower half.
            arch(35f,36f,-3f,3.3f);arch(65f,36f,-3f,3.3f)
            grin()
        }
        AvatarFace.TEETH -> {
            dot(34f,43f,2.6f);dot(66f,43f,2.6f)
            inkPath(lip){moveTo(27f,51f);quadraticTo(50f,47f,73f,51f);cubicTo(71f,70f,29f,70f,27f,51f)}
            inkPath(milk){moveTo(30f,52f);quadraticTo(50f,50f,70f,52f);cubicTo(66f,66f,34f,66f,30f,52f)}
            for(i in -1..1)line(50f+i*11f,51f,50f+i*10f,61f,1.4f,ink)
            line(32f,56f,68f,56f,1.3f)
        }
        AvatarFace.SNORT -> {
            arch(34f,46f,2f);arch(66f,46f,2f)
            for(x in listOf(32f,68f)) drawOval(blush,Offset(x-7f,51f),Size(14f,9f))
            inkPath(ink,2.8f){moveTo(40f,53f);cubicTo(42f,65f,51f,45f,55f,56f);quadraticTo(58f,61f,61f,52f)}
        }
        AvatarFace.WHEEZE -> withTransform({rotate(15f,Offset(50f,50f))}) {
            arch(33f,45f,-6f);arch(65f,42f,-4f)
            drawOval(lip,Offset(39f,44f),Size(22f,25f))
            drawOval(blush,Offset(42f,58f),Size(15f,8f))
            for(s in listOf(-1f,1f)) {line(50+s*21,47f,50+s*26,51f,4f,blue);dot(50+s*28,57f,2f,blue)}
        }
        AvatarFace.SOB -> {
            for(s in listOf(-1f,1f)) {
                val x=50+17*s
                stream(x,44f,s,63f)
                line(x+5*s,44f,x-5*s,41f,3.5f)
            }
            inkPath(lip){
                moveTo(36f,60f);cubicTo(39f,39f,61f,41f,64f,60f)
                cubicTo(65f,68f,55f,62f,50f,65f);cubicTo(42f,63f,35f,69f,36f,60f)
            }
            inkPath(blush){moveTo(39f,61f);quadraticTo(50f,53f,61f,61f);quadraticTo(50f,65f,39f,61f)}
        }
        AvatarFace.POOL -> {
            for(x in listOf(34f,66f)) {
                dot(x,46f,9f); dot(x-3f,43f,3.3f,milk);dot(x+4f,47f,1.6f,milk)
                drawOval(blue,Offset(x-8f,50f),Size(16f,6f))
            }
            arch(50f,60f,-5f,2.4f)
        }
        AvatarFace.DRIP -> {
            arch(34f,46f,1f);arch(66f,46f,1f)
            stream(66f,48f,1f,64f);line(47f,55f,53f,55f,2.1f)
        }
        AvatarFace.WAVES -> {
            arch(34f,42f,-6f);arch(66f,42f,-6f)
            drawOval(lip,Offset(44f,45f),Size(12f,14f))
            for(x in listOf(34f,66f))line(x,45f,x,59f,7f,blue)
            inkPath(blue){
                moveTo(20f,55f);cubicTo(31f,61f,35f,52f,47f,56f)
                cubicTo(61f,61f,72f,52f,80f,55f);cubicTo(73f,79f,25f,79f,20f,55f)
            }
            line(31f,62f,43f,61f,2f,gleam);line(55f,66f,64f,64f,2f,gleam)
        }
        AvatarFace.FUMING -> {
            for(s in listOf(-1f,1f)) {
                val x=50+s*16
                dot(x,51f,3.3f);line(x+6*s,40f,x-7*s,48f,4f)
                drawOval(blush,Offset(x-7f,55f),Size(14f,6f))
            }
            arch(50f,59f,-6f)
        }
        AvatarFace.SHOCK -> {
            for(x in listOf(34f,66f)) {dot(x,43f,8f,milk);dot(x,43f,2f)}
            drawOval(ink,Offset(44f,51f),Size(12f,17f))
        }
        AvatarFace.VOID -> {
            for(x in listOf(34f,66f)){line(x-4,42f,x+4,50f,3.4f);line(x+4,42f,x-4,50f,3.4f)}
            line(43f,56f,57f,56f,3f);line(52f,59f,52f,64f,7f,blush)
        }
        AvatarFace.SIDE -> {
            for(x in listOf(34f,66f)){
                drawOval(milk,Offset(x-8f,43f),Size(16f,9f));dot(x+4f,47f,3.5f)
                line(x-7f,43f,x+7f,44f,3.2f)
            }
            inkPath(ink,2.3f){moveTo(45f,57f);quadraticTo(57f,62f,64f,54f)}
        }
        else -> Unit
    }
}

private fun DrawScope.drawPosedTrim(look: AvatarLook) {
    val trim = look.trim
    when (trim) {
        AvatarTrim.FLASK -> {
            val grip = Offset(41f,84f)
            withTransform({
                translate(20f, -2f)
                rotate(7f, Offset(51f,80f))
                scale(.88f, 1.04f, Offset(51f,80f))
            }) {
                drawTrim(look)
                val paw = lerp(look.tint.color, ink, .12f)
                drawOval(paw, Offset(grip.x-6f, grip.y-3.4f), Size(12f,7.5f))
            }
        }
        AvatarTrim.CASSETTE, AvatarTrim.CAMERA, AvatarTrim.STETHOSCOPE,
        AvatarTrim.SCARF, AvatarTrim.BANDANA -> withTransform({
            translate(3f, 0f)
            rotate(1.5f, Offset(51f,78f))
        }) { drawTrim(look) }
        else -> drawTrim(look)
    }
}

internal fun DrawScope.drawTrim(look: AvatarLook) {
    when (look.trim) {
        AvatarTrim.NOVEL, AvatarTrim.PHONE, AvatarTrim.SIP, AvatarTrim.NOODLES, AvatarTrim.SNAP,
        AvatarTrim.EASEL, AvatarTrim.GUITAR, AvatarTrim.FLOWERS, AvatarTrim.HEART, AvatarTrim.PILLOW ->
            drawEverydayAction(look)
        AvatarTrim.CAT, AvatarTrim.DOG -> drawRestingPet(look.trim==AvatarTrim.CAT,look.petCoat)
        AvatarTrim.EARBUDS, AvatarTrim.DARK_EARBUDS -> {
            val shell=if(look.trim==AvatarTrim.EARBUDS) Color(0xFFF5F4F0) else Color(0xFF6D7379)
            val edge=if(look.trim==AvatarTrim.EARBUDS) Color(0xFFA4ABA9) else Color(0xFF535B60)
            // Worn at the cheek edge; a rounded bud and short stem, without a headband.
            for(x in listOf(9f,91f)) {
                drawLine(edge,Offset(x,53f),Offset(x,62f),5.1f,StrokeCap.Round)
                drawLine(shell,Offset(x,53f),Offset(x,61.5f),3.4f,StrokeCap.Round)
                drawOval(edge,Offset(x-3.6f,48f),Size(7.2f,9f))
                drawOval(shell,Offset(x-2.7f,48.8f),Size(5.4f,7.2f))
            }
        }
        AvatarTrim.STUDS, AvatarTrim.PEARL_STUDS -> {
            val pearl=look.trim==AvatarTrim.PEARL_STUDS
            for(x in listOf(11f,89f)) {
                drawCircle(if(pearl) Color(0xFFAEA59A) else Color(0xFF899398),if(pearl) 3.1f else 2.6f,Offset(x,68f))
                drawCircle(if(pearl) Color(0xFFF2EADD) else Color(0xFFDDE3E5),if(pearl) 2.2f else 1.7f,Offset(x,67.7f))
            }
        }
        AvatarTrim.HOOPS -> {
            for(x in listOf(11f,89f)) {
                drawOval(Color(0xFF929B9F),Offset(x-3.2f,65f),Size(6.4f,8.5f),style=Stroke(1.9f))
            }
        }
        AvatarTrim.BOBBY_PIN -> withTransform({rotate(-28f,Offset(26f,29f))}) {
            drawLine(Color(0xFF686B70),Offset(17f,29f),Offset(35f,29f),2.8f,StrokeCap.Round)
            drawLine(Color(0xFF929599),Offset(18f,28.7f),Offset(32f,28.7f),.7f,StrokeCap.Round)
        }
        AvatarTrim.SNAP_CLIP -> withTransform({rotate(-28f,Offset(26f,29f))}) {
            inkPath(Color(0xFF8E969F),1.9f) {
                moveTo(18f,26f);quadraticTo(14f,29f,18f,32f)
                lineTo(35f,30f);quadraticTo(38f,29f,35f,28f);close()
            }
        }
        AvatarTrim.PLAIN_HEADBAND -> {
            inkPath(Color(0xFF8A96A1),5.3f) {
                moveTo(15f,33f);cubicTo(29f,8f,71f,8f,85f,33f)
            }
        }
        AvatarTrim.CLOUD -> {
            val cloud = Color(0xFFD3DEE1)
            drawRoundRect(cloud,Offset(40f,8f),Size(30f,8f),androidx.compose.ui.geometry.CornerRadius(4f))
            drawCircle(cloud,6f,Offset(48f,8f)); drawCircle(cloud,7.5f,Offset(58f,7f))
        }
        AvatarTrim.RAINBOW -> {
            for ((index,color) in listOf(Color(0xFFD3A3A0),Color(0xFFDFCA94),Color(0xFF9CB8AF)).withIndex()) {
                val inset = index * 3f
                inkPath(color,3.2f) {
                    moveTo(40f+inset,16f); cubicTo(43f+inset,-3f+inset,65f-inset,-3f+inset,68f-inset,16f)
                }
            }
        }
        AvatarTrim.SPARKLES -> {
            for ((x,y,r) in listOf(Triple(46f,9f,6f),Triple(62f,5f,4f))) {
                inkPath(Color(0xFFCAA66E)) {
                    moveTo(x,y-r); quadraticTo(x+1f,y-1f,x+r,y)
                    quadraticTo(x+1f,y+1f,x,y+r); quadraticTo(x-1f,y+1f,x-r,y)
                    quadraticTo(x-1f,y-1f,x,y-r); close()
                }
            }
        }
        AvatarTrim.BUTTERFLY -> {
            inkPath(Color(0xFFABA3C9)) {
                moveTo(77f,25f); cubicTo(63f,8f,58f,26f,72f,28f)
                cubicTo(62f,37f,77f,39f,77f,25f)
                cubicTo(82f,8f,94f,22f,82f,27f); cubicTo(93f,33f,79f,42f,77f,25f); close()
            }
            drawLine(Color(0xFF7C7298),Offset(76f,23f),Offset(80f,32f),2f,StrokeCap.Round)
        }
        AvatarTrim.TULIP -> {
            inkPath(Color(0xFF8EA18B),2.2f) { moveTo(25f,35f); quadraticTo(23f,28f,25f,23f) }
            inkPath(Color(0xFFC58D9D)) {
                moveTo(16f,15f); lineTo(23f,19f); lineTo(26f,12f); lineTo(29f,19f); lineTo(35f,15f)
                cubicTo(36f,34f,17f,34f,16f,15f); close()
            }
        }
        AvatarTrim.FLOWER -> {
            val petal = Color(0xFFFCEDCD)
            for ((x,y) in listOf(28f to 17f,34f to 21f,32f to 28f,25f to 28f,22f to 21f))
                drawCircle(petal,4.6f,Offset(x,y))
            drawCircle(Color(0xFFC69C61),3.7f,Offset(28f,23f))
        }
        AvatarTrim.STAR -> inkPath(Color(0xFFCC9A50)) {
            moveTo(74f,18f); lineTo(77f,24f); lineTo(84f,25f); lineTo(79f,30f)
            lineTo(80f,37f); lineTo(74f,33f); lineTo(67f,36f); lineTo(69f,29f)
            lineTo(64f,24f); lineTo(71f,24f); close()
        }
        AvatarTrim.HEADPHONES -> {
            val band = Color(0xFF627887)
            inkPath(band,4f) { moveTo(9f,51f); cubicTo(7f,1f,85f,-3f,91f,49f) }
            for (x in listOf(5f,85f)) drawRoundRect(band,Offset(x,43f),Size(10f,21f),
                androidx.compose.ui.geometry.CornerRadius(5f,5f))
        }
        AvatarTrim.SCARF -> inkPath(Color(0xFFB67771)) {
            moveTo(17f,73f); quadraticTo(48f,87f,84f,73f); quadraticTo(81f,83f,72f,85f)
            lineTo(78f,93f); quadraticTo(75f,96f,69f,94f); lineTo(63f,86f)
            quadraticTo(31f,91f,17f,78f); close()
        }
        AvatarTrim.NONE -> Unit
        AvatarTrim.LEAF -> {
            inkPath(Color(0xFF7F927F),2f) { moveTo(36f,22f); quadraticTo(36f,17f,39f,13f) }
            inkPath(Color(0xFF8FA58C)) { moveTo(38f,15f); quadraticTo(38f,5f,50f,6f); quadraticTo(50f,16f,38f,15f); close() }
            inkPath(Color(0xFFA3B79D)) { moveTo(37f,17f); quadraticTo(26f,18f,24f,10f); quadraticTo(34f,9f,37f,17f); close() }
        }
        AvatarTrim.BOW -> inkPath(Color(0xFFB78183)) {
            moveTo(26f,24f); cubicTo(10f,14f,10f,21f,14f,32f); quadraticTo(16f,36f,26f,27f)
            cubicTo(38f,32f,42f,26f,36f,17f); quadraticTo(33f,15f,26f,24f); close()
        }
        AvatarTrim.CAMERA -> {
            val leather = Color(0xFF866E5E)
            inkPath(leather, 2f) { moveTo(25f,74f); quadraticTo(35f,85f,51f,87f); quadraticTo(69f,83f,77f,73f) }
            drawRoundRect(leather,Offset(38f,80f),Size(25f,15f),androidx.compose.ui.geometry.CornerRadius(4f))
            drawRoundRect(leather,Offset(42f,77f),Size(8f,5f),androidx.compose.ui.geometry.CornerRadius(2f))
            drawCircle(Color(0xFFE4D3B5),5.4f,Offset(52f,87f)); drawCircle(ink,3.3f,Offset(52f,87f))
        }
        AvatarTrim.MUSIC -> {
            val brass = Color(0xFFAA795D)
            inkPath(brass,2.8f) { moveTo(22f,34f); lineTo(22f,19f); lineTo(35f,15f); lineTo(35f,29f) }
            drawOval(brass, Offset(15f,31f),Size(9f,6f)); drawOval(brass,Offset(28f,26f),Size(9f,6f))
        }
        AvatarTrim.GAMEPAD -> {
            val casing = Color(0xFF8086A8)
            inkPath(casing) {
                moveTo(64f,19f); quadraticTo(68f,15f,71f,18f); lineTo(79f,19f)
                quadraticTo(87f,17f,87f,30f); quadraticTo(88f,37f,82f,32f)
                lineTo(77f,28f); lineTo(70f,27f); quadraticTo(57f,35f,61f,24f); close()
            }
            drawLine(Color.White,Offset(65f,23f),Offset(71f,23f),1.6f,StrokeCap.Round)
            drawLine(Color.White,Offset(68f,20f),Offset(68f,26f),1.6f,StrokeCap.Round)
            drawCircle(Color(0xFFFFD6AE),1.8f,Offset(80f,23f))
        }
        AvatarTrim.RECORD -> {
            drawCircle(ink,9f,Offset(75f,28f)); drawCircle(Color(0xFFDCA392),4.1f,Offset(75f,28f))
            drawCircle(ink,1.3f,Offset(75f,28f))
            inkPath(Color(0xFFB2A9A1),1.2f) { moveTo(69f,27f); quadraticTo(70f,23f,73f,22f) }
        }
        AvatarTrim.PALETTE -> {
            val wood = Color(0xFFBD9C74)
            inkPath(wood) {
                moveTo(16f,24f); cubicTo(18f,15f,34f,14f,36f,24f)
                quadraticTo(37f,29f,32f,28f); quadraticTo(27f,26f,28f,32f)
                cubicTo(27f,38f,13f,34f,16f,24f); close()
            }
            for ((x,y,c) in listOf(Triple(21f,24f,0xFFB96862),Triple(27f,20f,0xFFF5DA8B),Triple(32f,23f,0xFF779D95)))
                drawCircle(Color(c),2.2f,Offset(x,y))
        }
        AvatarTrim.CAP -> {
            val denim = Color(0xFF6D8793)
            inkPath(denim) { moveTo(11f,35f); cubicTo(15f,2f,65f,-1f,76f,27f); quadraticTo(42f,24f,11f,35f); close() }
            inkPath(Color(0xFF546D7A)) { moveTo(40f,28f); cubicTo(59f,19f,81f,18f,91f,24f); quadraticTo(83f,34f,40f,32f); close() }
        }
        AvatarTrim.BERET -> {
            val wool = Color(0xFF9A7788)
            inkPath(wool) { moveTo(11f,35f); cubicTo(-1f,24f,18f,8f,42f,9f); cubicTo(61f,2f,77f,11f,75f,20f)
                quadraticTo(47f,21f,18f,37f); close() }
            drawLine(wool,Offset(43f,12f),Offset(46f,5f),4f,StrokeCap.Round)
        }
        AvatarTrim.SPORT -> {
            inkPath(Color(0xFF789D95),7f) { moveTo(11f,40f); quadraticTo(43f,23f,86f,37f) }
            inkPath(Color(0xFFECE8DA),1.8f) { moveTo(12f,38f); quadraticTo(44f,22f,86f,35f) }
        }
        AvatarTrim.BANDANA -> inkPath(Color(0xFF7889A1)) {
            moveTo(17f,72f); quadraticTo(51f,84f,83f,72f); quadraticTo(67f,85f,54f,95f)
            quadraticTo(40f,87f,17f,75f); close()
        }
        AvatarTrim.SHELL -> {
            val shell = Color(0xFFCC9D88)
            inkPath(shell) {
                moveTo(72f,34f); cubicTo(63f,32f,57f,23f,64f,22f)
                quadraticTo(62f,17f,68f,18f); quadraticTo(70f,12f,74f,18f)
                quadraticTo(81f,14f,80f,21f); quadraticTo(88f,20f,83f,27f); close()
            }
            inkPath(Color(0xFFFADEC4),1.6f) { moveTo(68f,22f); lineTo(72f,31f); lineTo(77f,21f) }
        }
        AvatarTrim.CHERRIES -> {
            inkPath(Color(0xFF79917A),1.9f) { moveTo(17f,31f); quadraticTo(20f,24f,28f,17f); quadraticTo(23f,25f,28f,32f) }
            drawCircle(Color(0xFFAC6F76),4.6f,Offset(17f,31f)); drawCircle(Color(0xFFC08687),4.6f,Offset(28f,32f))
        }
        AvatarTrim.TERMINAL -> {
            withTransform({ translate(-4f, 0f); scale(1.18f, 1.30f, Offset(82f,88f)) }) {
            // The hinge recedes to the right. The keyboard extends back toward the sitter.
            inkPath(Color(0xFF64797A)) {
                moveTo(38f,81f); lineTo(65f,74f); lineTo(87f,80f); lineTo(87f,83f)
                lineTo(64f,90f); quadraticTo(62f,91f,59f,90f); lineTo(38f,84f); close()
            }
            inkPath(Color(0xFFB6C3BD)) {
                moveTo(38f,81f); lineTo(65f,74f); lineTo(87f,80f); lineTo(63f,87f); close()
            }
            inkPath(Color(0xFF889A95)) {
                moveTo(47f,81f); lineTo(65f,76f); lineTo(76f,79f); lineTo(58f,84f); close()
            }
            val paw = lerp(look.tint.color, ink, .18f)
            inkPath(paw) {
                moveTo(41f,74f); cubicTo(44f,71f,49f,74f,54f,77f)
                cubicTo(58f,81f,53f,83f,49f,82f); quadraticTo(39f,79f,41f,74f); close()
            }
            // Only the lid's exterior is visible. Its lower edge meets the hinge.
            inkPath(Color(0xFF596E70)) {
                moveTo(63f,87f); lineTo(69f,61f); quadraticTo(70f,58f,73f,57f)
                lineTo(93f,52f); quadraticTo(96f,51f,95f,55f); lineTo(89f,79f)
                quadraticTo(88f,82f,86f,83f); lineTo(65f,89f); quadraticTo(62f,90f,63f,87f); close()
            }
            inkPath(Color(0xFF97AAAA),1.3f) {
                moveTo(65f,85f); lineTo(71f,61f); quadraticTo(71.5f,59f,74f,58.5f); lineTo(92f,54f)
            }
            }
        }
        AvatarTrim.FLASK -> {
            val glass = Color(0xFF75928F)
            inkPath(Color(0xFFDFEAE5)) {
                moveTo(73f,25f); lineTo(83f,25f); lineTo(83f,44f)
                lineTo(96f,79f); quadraticTo(99f,88f,91f,88f)
                lineTo(59f,88f); quadraticTo(52f,88f,56f,79f)
                lineTo(73f,44f); close()
            }
            inkPath(Color(0xFF8FB4A0)) {
                moveTo(58f,78f); quadraticTo(69f,75f,79f,78f)
                quadraticTo(88f,80f,94f,77f); lineTo(96f,84f)
                quadraticTo(96f,87f,91f,87f); lineTo(60f,87f)
                quadraticTo(54f,87f,58f,78f); close()
            }
            inkPath(glass,2f) {
                moveTo(73f,26f); lineTo(73f,44f); lineTo(56f,79f)
                quadraticTo(52f,88f,59f,88f); lineTo(91f,88f)
                quadraticTo(99f,88f,96f,79f); lineTo(83f,44f); lineTo(83f,26f)
            }
            drawLine(glass,Offset(71f,25f),Offset(85f,25f),3.6f,StrokeCap.Round)
            val paw = lerp(look.tint.color, ink, .16f)
            inkPath(paw) {
                moveTo(46f,71f); quadraticTo(51f,66f,57f,68f)
                cubicTo(63f,70f,61f,76f,56f,77f); quadraticTo(46f,79f,46f,71f); close()
            }
        }
        AvatarTrim.STETHOSCOPE -> {
            val tube = Color(0xFF527E7D)
            inkPath(tube,3.4f) {
                moveTo(22f,64f); cubicTo(18f,81f,35f,87f,39f,65f)
                moveTo(29f,79f); cubicTo(28f,99f,63f,98f,67f,80f)
            }
            for (x in listOf(22f,39f)) drawCircle(ink,2.8f,Offset(x,64f))
            drawCircle(tube,6.7f,Offset(68f,76f)); drawCircle(Color(0xFFC9DAD6),3.8f,Offset(68f,76f))
        }
        AvatarTrim.MANUSCRIPT -> {
            // The board lies across the lap. The nib meets the last stroke on the page.
            inkPath(Color(0xFF9E8979)) {
                moveTo(43f,80f); lineTo(66f,69f); lineTo(89f,77f); quadraticTo(91f,78f,88f,80f)
                lineTo(64f,93f); quadraticTo(62f,94f,59f,93f); lineTo(42f,84f); close()
            }
            inkPath(Color(0xFFF6E9CF)) {
                moveTo(46f,80f); lineTo(66f,71.5f); lineTo(86f,78f); lineTo(62f,90f); close()
            }
            drawLine(Color(0xFF7C8790),Offset(70f,73f),Offset(77f,75.5f),3f,StrokeCap.Round)
            inkPath(Color(0xFFA79B88),1.3f) {
                moveTo(60f,77f); lineTo(69f,80f); moveTo(55f,80f); lineTo(61f,82f)
            }
            drawLine(Color(0xFF627F8A),Offset(60f,80.5f),Offset(49f,63f),3.7f,StrokeCap.Round)
            inkPath(ink) { moveTo(58f,79.5f); lineTo(61f,78.5f); lineTo(61.5f,82.5f); close() }
            val paw = lerp(look.tint.color, ink, .18f)
            inkPath(paw) {
                moveTo(43f,72f); cubicTo(44f,68f,49f,69f,54f,71f); quadraticTo(59f,74f,55f,77f)
                cubicTo(50f,80f,41f,78f,43f,72f); close()
            }
        }
        AvatarTrim.CASSETTE -> {
            inkPath(Color(0xFF997C74),1.9f) { moveTo(27f,71f); quadraticTo(44f,88f,73f,71f) }
            drawRoundRect(Color(0xFFB47872),Offset(35f,72f),Size(32f,20f),androidx.compose.ui.geometry.CornerRadius(4f))
            drawRoundRect(Color(0xFFF1DEBF),Offset(38f,75f),Size(26f,10f),androidx.compose.ui.geometry.CornerRadius(4f))
            for (x in listOf(44f,58f)) drawCircle(ink,2.6f,Offset(x,80f))
            drawLine(Color(0xFFE3BCAB),Offset(43f,89f),Offset(59f,89f),2f,StrokeCap.Round)
        }
        AvatarTrim.PAINTBRUSH -> {
            drawLine(Color(0xFFE6C28F),Offset(12f,49f),Offset(26f,26f),4.8f,StrokeCap.Round)
            drawLine(Color(0xFFCCD2CB),Offset(24f,30f),Offset(29f,22f),5.2f,StrokeCap.Round)
            inkPath(Color(0xFF698995)) {
                moveTo(26f,23f); cubicTo(24f,17f,32f,14f,34f,9f)
                cubicTo(36f,19f,35f,25f,29f,26f); close()
            }
        }
        AvatarTrim.HANDHELD -> {
            val paw = lerp(look.tint.color, ink, .18f)
            drawOval(paw, Offset(79f,62f), Size(10f,9f))
            withTransform({ rotate(-14f, Offset(71f,73f)) }) {
                drawRoundRect(Color(0xFF65667E),Offset(51f,62f),Size(39f,22f),
                    androidx.compose.ui.geometry.CornerRadius(6f))
                drawRoundRect(Color(0xFF9997B5),Offset(52f,64f),Size(37f,20f),
                    androidx.compose.ui.geometry.CornerRadius(5f))
                // Shoulder buttons and a vent identify the back of the handheld.
                for (x in listOf(56f,79f)) drawLine(Color(0xFF666981),Offset(x,63f),Offset(x+5f,63f),2.6f,StrokeCap.Round)
                for (x in listOf(68f,71f,74f)) drawLine(Color(0xFF787894),Offset(x,68f),Offset(x,70f),1.3f,StrokeCap.Round)
                inkPath(paw) {
                    moveTo(47f,75f); quadraticTo(50f,71f,54f,72f); quadraticTo(60f,74f,58f,78f)
                    cubicTo(56f,82f,46f,83f,47f,75f); close()
                }
            }
        }
        AvatarTrim.MOON -> inkPath(Color(0xFFD3AC69)) {
            moveTo(80f,15f); cubicTo(64f,11f,60f,32f,74f,35f); quadraticTo(81f,37f,85f,30f)
            cubicTo(72f,32f,69f,20f,80f,15f); close()
        }
    }
}

private fun DrawScope.drawRestingPet(cat:Boolean,coat:PetCoat) {
    val fur=coat.fur(cat)
    val pale=coat==PetCoat.WHITE
    val outline=Color(0xFFB5AFA6)
    val shade=lerp(fur,Color(0xFF494846),if(pale) .3f else .23f)
    val faceInk=if(fur.luminance()<.2f) Color(0xFFF0E6D5) else lerp(fur,Color(0xFF47423E),.65f)
    if(cat) {
        drawRestingCat(fur,faceInk,pale)
        return
    }
    fun filledPetPath(path:Path) {
        drawPath(path,fur)
        if(pale) drawPath(path,outline,style=Stroke(1.15f,cap=StrokeCap.Round))
    }
    fun paleOvalEdge(offset:Offset,ovalSize:Size) {
        if(pale) drawOval(outline,offset,ovalSize,style=Stroke(1.15f))
    }
    // A low, relaxed body follows the crown; the paws drape down onto the forehead.
    filledPetPath(Path().apply {
        moveTo(34f,22f);cubicTo(34f,8f,48f,4f,61f,8f)
        cubicTo(73f,9f,79f,18f,73f,24f);cubicTo(63f,28f,44f,24f,34f,22f);close()
    })
    inkPath(fur,5f) {
        moveTo(70f,20f);quadraticTo(81f,19f,79f,12f)
    }
    drawOval(shade,Offset(21f,21f),Size(12f,13f))
    drawOval(fur,Offset(22f,20f),Size(11f,12f))
    paleOvalEdge(Offset(22f,20f),Size(11f,12f))
    drawOval(shade,Offset(48f,20f),Size(12f,13f))
    drawOval(fur,Offset(48f,19f),Size(11f,13f))
    paleOvalEdge(Offset(48f,19f),Size(11f,13f))
    run {
        drawOval(fur,Offset(21f,6f),Size(27f,22f))
        paleOvalEdge(Offset(21f,6f),Size(27f,22f))
        withTransform({rotate(15f,Offset(23f,14f))}) {drawOval(shade,Offset(18f,9f),Size(9f,17f))}
        withTransform({rotate(-15f,Offset(46f,14f))}) {drawOval(shade,Offset(42f,9f),Size(9f,17f))}
        drawOval(lerp(fur,Color(0xFFF2EBDD),.35f),Offset(28f,18f),Size(13f,9f))
    }
    for(x in listOf(29f,39f)) inkPath(faceInk,1.6f) {
        moveTo(x-2f,16f);quadraticTo(x,17.5f,x+2f,16f)
    }
    drawOval(faceInk,Offset(32f,20f),Size(4f,2.5f))
}

private fun DrawScope.drawRestingCat(fur:Color,faceInk:Color,pale:Boolean) {
    val edge=Color(0xFFB5AFA6)
    fun silhouette(path:Path) {
        drawPath(path,fur)
        if(pale) drawPath(path,edge,style=Stroke(1.05f,cap=StrokeCap.Round))
    }
    // The tail curls behind the rump, tapering at its tip rather than forming a perfect ring.
    silhouette(Path().apply {
        moveTo(67f,20f);cubicTo(77f,25f,87f,17f,82f,8f)
        cubicTo(79f,3f,73f,4f,72f,8f);cubicTo(71f,11f,73f,12f,74.5f,10f)
        cubicTo(76f,7.5f,79f,9f,78.5f,12f);cubicTo(78f,17f,73f,19f,68f,16.5f)
        cubicTo(65f,15.5f,64f,18.5f,67f,20f);close()
    })
    // Back, cheek and resting paws share a contour. The two relaxed paws have different bends.
    silhouette(Path().apply {
        moveTo(21f,13f)
        cubicTo(20f,10f,20f,6f,20.5f,3.8f)
        cubicTo(21f,1.5f,26f,5.6f,29f,8f)
        cubicTo(32f,7.2f,35f,7.4f,38f,8.1f)
        cubicTo(41f,5.6f,44f,2.8f,45f,3.4f)
        cubicTo(46f,4f,44.8f,8.6f,44.2f,10.2f)
        cubicTo(50f,6.8f,59f,7.2f,66f,10f)
        cubicTo(73f,12.8f,77f,18.5f,73f,23f)
        cubicTo(70f,26f,64f,25.6f,59f,24.5f)
        cubicTo(60f,27.8f,59f,31.5f,56.4f,32.5f)
        cubicTo(54f,33.5f,50f,33f,48.6f,31.3f)
        cubicTo(47.2f,29.7f,47.8f,27.1f,47.4f,25f)
        cubicTo(42.8f,25.4f,37.2f,24.3f,33f,24.4f)
        cubicTo(32.6f,28f,33f,31f,30.2f,32.8f)
        cubicTo(28.4f,34f,23.8f,33.5f,22.1f,31.7f)
        cubicTo(20.5f,30f,21.3f,26.2f,22f,23.8f)
        cubicTo(18.8f,22.4f,18.3f,17.2f,21f,13f);close()
    })
    val crease=if(pale) edge else lerp(fur,faceInk,.22f)
    inkPath(crease,1.05f) {
        moveTo(26f,23f);cubicTo(29f,24.8f,32f,24.9f,35.2f,23.7f)
        moveTo(47f,21.8f);quadraticTo(48.7f,24.4f,47.7f,27.4f)
    }
    for(x in listOf(28f,38f)) inkPath(faceInk,1.6f) {
        moveTo(x-2f,16.2f);quadraticTo(x,17.7f,x+2f,16f)
    }
    inkPath(faceInk) {
        moveTo(31f,20f);quadraticTo(33f,19.3f,35f,20f)
        quadraticTo(34f,22.6f,32.4f,21.7f);quadraticTo(31f,21.4f,31f,20f);close()
    }
}

private fun DrawScope.drawGlasses(glasses: AvatarGlasses, front: Boolean) {
    if (glasses == AvatarGlasses.NONE) return
    val rim = Color(0xFF776861)
    if (front) {
        drawLine(rim,Offset(18f,47f),Offset(23f,49f),1.9f,StrokeCap.Round)
        drawLine(rim,Offset(77f,49f),Offset(82f,47f),1.9f,StrokeCap.Round)
    } else {
        inkPath(rim,1.9f) { moveTo(13f,46f); quadraticTo(18f,46f,23f,49f) }
        drawLine(rim,Offset(77f,49f),Offset(80f,47f),1.9f,StrokeCap.Round)
    }
    for (x in listOf(34f,66f)) withTransform({
        if (!front && x > 50f) scale(.94f,.98f,Offset(x,49f))
    }) { when (glasses) {
        AvatarGlasses.ROUND -> drawCircle(rim,11.2f,Offset(x,49f),style = Stroke(2.2f))
        AvatarGlasses.SQUARE -> drawRoundRect(rim,Offset(x-12f,42f),Size(24f,15f),
            androidx.compose.ui.geometry.CornerRadius(4f), style = Stroke(2.3f))
        AvatarGlasses.SUN -> drawRoundRect(Color(0xFF5E626B),Offset(x-12f,41f),Size(24f,17f),
            androidx.compose.ui.geometry.CornerRadius(6f))
        AvatarGlasses.NONE -> Unit
    } }
    inkPath(rim,2f) { moveTo(45f,49f); quadraticTo(50f,46.5f,if (front) 55f else 56f,49f) }
}
