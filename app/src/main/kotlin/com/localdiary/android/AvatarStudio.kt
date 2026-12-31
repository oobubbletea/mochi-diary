package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.localdiary.android.data.Person
import kotlinx.coroutines.launch

@Composable
internal fun EditablePersonAvatar(person: Person, size: androidx.compose.ui.unit.Dp=48.dp) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val write = rememberSaveOperation()
    var open by rememberSaveable(person.id) { mutableStateOf(false) }
    Box(Modifier.size(size).clip(CircleShape).clickable(role = Role.Button,
        onClickLabel = "捏${person.name}的团子头像") { open = true }, contentAlignment = Alignment.Center) {
        MochiAvatar(remember(person.avatar) { AvatarLook.decode(person.avatar) }, Modifier.size(size-4.dp))
    }
    if (open) AvatarStudio(person.avatar, close = { if (!write.busy) { open = false; write.clearError() } },
        busy=write.busy,error=write.error) { code ->
        write.run {
            app.database.personal().setAvatar(person.id, code)
            open = false
        }
    }
}

private enum class Feature(val label: String) {
    COLOR("颜色"), SHAPE("脸型"), FACE("表情"), THOUGHT("想法"), ACTION("动作"), TRIM("配饰")
}

private enum class AccessoryGroup(val label: String, vararg val items: AvatarTrim) {
    DAILY("日常", AvatarTrim.EARBUDS, AvatarTrim.DARK_EARBUDS, AvatarTrim.STUDS, AvatarTrim.PEARL_STUDS,
        AvatarTrim.HOOPS, AvatarTrim.BOBBY_PIN, AvatarTrim.SNAP_CLIP, AvatarTrim.PLAIN_HEADBAND, AvatarTrim.CAT, AvatarTrim.DOG),
    NATURE("小自然", AvatarTrim.CLOUD, AvatarTrim.RAINBOW, AvatarTrim.SPARKLES, AvatarTrim.FLOWER,
        AvatarTrim.TULIP, AvatarTrim.LEAF, AvatarTrim.BUTTERFLY, AvatarTrim.MOON),
    CHARMS("小饰物", AvatarTrim.BOW, AvatarTrim.STAR, AvatarTrim.SHELL, AvatarTrim.CHERRIES,
        AvatarTrim.MUSIC, AvatarTrim.GAMEPAD, AvatarTrim.RECORD, AvatarTrim.PALETTE, AvatarTrim.PAINTBRUSH),
    WEAR("穿戴", AvatarTrim.CAP, AvatarTrim.BERET, AvatarTrim.SPORT, AvatarTrim.HEADPHONES,
        AvatarTrim.SCARF, AvatarTrim.BANDANA, AvatarTrim.CAMERA, AvatarTrim.CASSETTE, AvatarTrim.STETHOSCOPE),
    GLASSES("眼镜")
}

private data class AvatarOption(val label: String, val preview: AvatarLook, val selected: Boolean,
    val next: AvatarLook = preview)

@Composable
internal fun AvatarStudio(initial: String, close: () -> Unit, busy: Boolean = false, error: String? = null, allowActions:Boolean=true, save: (String) -> Unit) {
    var code by rememberSaveable(initial) { mutableStateOf(AvatarLook.decode(initial).encode()) }
    val look = remember(code) { AvatarLook.decode(code) }
    var feature by rememberSaveable { mutableStateOf(Feature.COLOR) }
    var accessoryGroup by rememberSaveable { mutableStateOf(AccessoryGroup.DAILY) }
    var browsingFaces by rememberSaveable { mutableStateOf(false) }
    val faces = if (browsingFaces) extraFaces else baseFaces
    val options = when (feature) {
        Feature.ACTION -> (listOf("无动作" to AvatarTrim.NONE) + avatarActions).map { (label, trim) ->
            AvatarOption(label, look.copy(trim = trim), look.trim == trim)
        }
        Feature.COLOR -> AvatarTint.entries.map { AvatarOption(it.label, look.copy(tint = it), it == look.tint) }
        Feature.FACE -> faces.map {
            val label=if(look.thought==AvatarThought.AUTO) it.label else AvatarThought.forFace(it).expression ?: it.label
            AvatarOption(label, look.copy(face = it), it == look.face)
        }
        Feature.THOUGHT -> AvatarThought.entries.map {
            AvatarOption(it.label,look.copy(thought=it),it==look.thought)
        }
        Feature.SHAPE -> AvatarShape.entries.map { AvatarOption(it.label, look.copy(shape = it), it == look.shape) }
        Feature.TRIM -> if (accessoryGroup == AccessoryGroup.GLASSES) {
            AvatarGlasses.entries.map { AvatarOption(it.label,look.copy(glasses = it),look.glasses == it) }
        } else accessoryGroup.items.map {
            val selected = it in look.decorations
            AvatarOption(it.label, if (selected) look else look.toggleDecoration(it), selected, look.toggleDecoration(it))
        }
    }
    val original = remember(initial) { AvatarLook.decode(initial).encode() }
    val exit = editExit(code != original, busy, close)
    JournalPage(if (browsingFaces) "表情包" else "捏团子头像",
        { if (browsingFaces) browsingFaces = false else exit() }, actions = { ConfirmAction("保存头像",!busy) { save(code) } },canDismiss=!busy) {
        if (!browsingFaces) FeatureTip(Tip.Avatar)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val previewSize=(maxHeight*.22f).coerceIn(64.dp,128.dp)
        val columns=if((feature==Feature.FACE || feature==Feature.THOUGHT) && maxWidth>=252.dp) 4 else (maxWidth.value/68).toInt().coerceIn(3,6)
        Column(Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiAvatar(look, Modifier.size(previewSize).semantics {
                contentDescription = "头像预览，" + look.face.label
            })
            if (!browsingFaces) Row(Modifier.fillMaxWidth().selectableGroup()) {
                for (tab in Feature.entries) {
                    if(!allowActions && tab==Feature.ACTION) continue
                    Box(Modifier.weight(1f).clip(CircleShape).selectable(selected = tab == feature, role = Role.Tab,
                        onClick = { feature = tab }).heightIn(min=44.dp),contentAlignment=Alignment.Center) {
                        Text(tab.label, color = if (tab == feature) Ink else SecondaryInk,
                            style = if (tab == feature) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            val scroll=key(feature,accessoryGroup,browsingFaces) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (feature == Feature.TRIM) {
                JournalSegments(AccessoryGroup.entries, accessoryGroup, { it.label }) { accessoryGroup = it }
                if(look.decorations.any{it==AvatarTrim.CAT || it==AvatarTrim.DOG}) {
                    Text("宠物毛色",style=MaterialTheme.typography.labelLarge)
                    CenteredOptions(PetCoat.entries.size,PetCoat.entries.size,Modifier.selectableGroup(),4.dp) { index ->
                        val coat=PetCoat.entries[index]
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .selectable(coat==look.petCoat,role=Role.RadioButton,onClick={code=look.copy(petCoat=coat).encode()})
                            .padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(28.dp).border(if(coat==look.petCoat) 2.dp else 1.dp,if(coat==look.petCoat) DateAccent else Hairline,CircleShape)
                                .padding(4.dp).background(coat.fur(AvatarTrim.CAT in look.decorations),CircleShape))
                            Text(coat.label,style=MaterialTheme.typography.labelMedium,color=if(coat==look.petCoat) Ink else SecondaryInk)
                        }
                    }
                }
            }
            CenteredOptions(options.size,columns,alignToColumns=true) { index ->
                    val option=options[index]
                    val multiple = feature == Feature.TRIM && accessoryGroup != AccessoryGroup.GLASSES
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .then(if (option.selected) Modifier.background(QuietSurface) else Modifier)
                        .selectable(selected = option.selected, role = if (multiple) Role.Checkbox else Role.RadioButton,
                            onClick = { code = option.next.encode() })
                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(contentAlignment=Alignment.Center) {
                            if(feature==Feature.THOUGHT) ThoughtIcon(option.preview.thought)
                            else MochiAvatar(option.preview, Modifier.size(if (browsingFaces) 56.dp else 44.dp))
                            if (option.selected) JournalIcon(JournalIcons.Check, "已选",
                                Modifier.align(Alignment.BottomEnd).size(12.dp), tint = Ink)
                        }
                        Text(option.label, style = MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                            color = if (option.selected) Ink else SecondaryInk)
                    }
                }
                if (feature == Feature.FACE && !browsingFaces) {
                    TextButton(
                        onClick = { browsingFaces = true },
                        colors = ButtonDefaults.textButtonColors(containerColor = QuietSurface, contentColor = Ink),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        if (look.face in extraFaces) MochiAvatar(look, Modifier.size(26.dp), backdrop=false)
                        else JournalIcon(JournalIcons.Smile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("表情包")
                        Spacer(Modifier.width(5.dp))
                        JournalIcon(JournalIcons.Forward, null, Modifier.size(14.dp))
                    }
                }
            }
            }
        }
    }
}

@Composable private fun ThoughtIcon(thought:AvatarThought) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(QuietSurface),contentAlignment=Alignment.Center) {
        when(thought) {
            AvatarThought.AUTO -> JournalIcon(JournalIcons.Reset,null,Modifier.size(23.dp))
            AvatarThought.NONE -> JournalIcon(JournalIcons.Close,null,Modifier.size(21.dp))
            else -> androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawThoughtSample(thought) }
        }
    }
}
