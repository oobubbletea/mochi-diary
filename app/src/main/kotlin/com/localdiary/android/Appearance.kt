package com.localdiary.android

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class Appearance(val label:String,
    val paper:Color=Color(0xffeff0f2),val ink:Color=Color(0xff202123),val secondary:Color=Color(0xff616469),
    val line:Color=Color(0xffdcdee1),val accent:Color=Color(0xff333538),val wash:Color=Color(0xffe5e6e9),
    val quiet:Color=Color(0xffe9eaed),val card:Color=Color.White) {
    COLOR("彩色"), MONO("灰色"), SOFT("低饱和"),
    LILAC("雾紫",Color(0xfff0eff6),Color(0xff373044),Color(0xff6a6578),Color(0xffdfdbe9),
        Color(0xff625575),Color(0xffe2dced),Color(0xffeae7f2),Color(0xfffffeff)),
    TEA("青茶",Color(0xffedf3ef),Color(0xff233b36),Color(0xff526961),Color(0xffd4e2db),
        Color(0xff386158),Color(0xffd9e8e1),Color(0xffe3ede8),Color(0xfffdfffd));

    fun pigment(base:Long):Long = when(this) {
        MONO -> {
            val y=(((base shr 16 and 255)*30+(base shr 8 and 255)*59+(base and 255)*11)/100)
            0xff000000L+y*0x010101
        }
        LILAC -> when(base) {
            0xff506d80L,0xff5c8279L->0xff735e87
            0xff7d9bb1L->0xff9b90b8
            0xff85a99dL->0xffb69db9
            0xffc0d4e0L,0xffb6d0c5L->0xffd6cae5
            0xffbc8988L->0xffb77d9b
            else->base
        }
        TEA -> when(base) {
            0xff506d80L,0xff5c8279L->0xff416e66
            0xff7d9bb1L->0xff77a494
            0xff85a99dL->0xff91a97d
            0xffc0d4e0L,0xffb6d0c5L->0xffbdd9ca
            0xffbc8988L->0xffae9064
            else->base
        }
        else -> base
    }
}

internal var appearance by mutableStateOf(Appearance.SOFT)
    private set

// A date is a selection, not a primary action. Leave the artwork in its own colours.
internal val DateAccent: Color get() = when (appearance) {
    Appearance.COLOR -> Color(0xff336c8b)
    Appearance.SOFT -> Color(0xff506d80)
    Appearance.MONO -> SecondaryInk
    Appearance.LILAC, Appearance.TEA -> Clay
}
internal val DateWash: Color get() =
    androidx.compose.ui.graphics.lerp(CardPaper, DateAccent, .14f)

private fun Context.appearancePrefs()=getSharedPreferences("appearance",Context.MODE_PRIVATE)

internal fun restoreAppearance(context:Context) {
    val saved=context.appearancePrefs().getString("theme",null)
    appearance=Appearance.entries.firstOrNull { it.name==saved } ?: Appearance.SOFT
}

@Composable internal fun AppearancePage(close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    PanelPage("外观",close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup().padding(vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for(theme in Appearance.entries) {
                val selected=appearance==theme
                Row(Modifier.fillMaxWidth().clip(personalCard).background(theme.card)
                    .selectable(selected,role=Role.RadioButton) {
                        if(!selected) {
                            app.appearancePrefs().edit().putString("theme",theme.name).apply()
                            appearance=theme
                            app.refreshWidgetStyle()
                        }
                    }.padding(horizontal=16.dp,vertical=18.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(32.dp).background(theme.wash,CircleShape),contentAlignment=Alignment.Center) {
                        Box(Modifier.size(17.dp).background(theme.accent,CircleShape))
                    }
                    Text(theme.label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,color=theme.ink)
                    for(icon in listOf(JournalIcons.Diary,JournalIcons.Thoughts,JournalIcons.Heart)) {
                        JournalIcon(icon,null,Modifier.size(22.dp),theme=theme)
                    }
                    Box(Modifier.size(24.dp),contentAlignment=Alignment.Center) {
                        if(selected)JournalIcon(JournalIcons.Check,"已选",Modifier.size(19.dp),tint=theme.ink)
                    }
                }
            }
        }
    }
}
