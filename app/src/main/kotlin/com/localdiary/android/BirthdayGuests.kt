package com.localdiary.android

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.localdiary.android.data.Person
import java.time.LocalDate
import kotlinx.coroutines.delay

// Only inspect the changed range and its neighbours. Avoid both ambiguous nicknames and replaying old mentions.
internal class BirthdayGuests(people:List<Person>,day:LocalDate) {
    private val owners=people.flatMap { p -> (p.aliases+p.name).map { it.trim().lowercase() to p } }
        .filter { it.first.isNotBlank() }.groupBy({it.first},{it.second})
    private val tokens=owners.keys.sortedByDescending { it.length }
    private val pattern=if(people.none {day.isBirthday(it.birthday)} || tokens.isEmpty())null else tokens.joinToString("|") { token ->
        fun latin(c:Char)=c in 'a'..'z' || c in '0'..'9' || c=='_'
        (if(latin(token.first()))"(?<![a-z0-9_])" else "")+Regex.escape(token)+(if(latin(token.last()))"(?![a-z0-9_])" else "")
    }.toRegex(RegexOption.IGNORE_CASE)
    private val birthday=day
    private val greeted=mutableSetOf<String>()
    var visitor by mutableStateOf<Person?>(null)
        private set
    fun edited(before:String,after:String) {
        val matcher=pattern ?: return
        if(after.isEmpty() || before==after)return
        var start=0
        while(start<minOf(before.length,after.length) && before[start]==after[start])start++
        var end=after.length
        var oldEnd=before.length
        while(end>start && oldEnd>start && after[end-1]==before[oldEnd-1]){end--;oldEnd--}
        if(end==start)return
        for(match in matcher.findAll(after,(start-tokens.first().length-1).coerceAtLeast(0))) {
            if(match.range.first>=end)break
            if(match.range.last<start)continue
            val p=owners[match.value.lowercase()]?.distinctBy{it.id}?.singleOrNull() ?: continue
            if(birthday.isBirthday(p.birthday) && greeted.add(p.id)){ visitor=p;return }
        }
    }
    fun leave(){visitor=null}
}

@Composable internal fun rememberBirthdayGuests(date:LocalDate,key:String):BirthdayGuests {
    val dao=annualDateDao()
    val people by remember(dao){dao.people()}.collectAsState(initial=emptyList())
    val guests=remember(date,key,people){BirthdayGuests(people,date)}
    LaunchedEffect(guests,guests.visitor) {
        if(guests.visitor!=null){delay(5100);guests.leave()}
    }
    return guests
}

@Composable internal fun GreetingGuest(p:Person,modifier:Modifier) {
    val progress=remember(p.id){androidx.compose.animation.core.Animatable(0f)}
    LaunchedEffect(p.id) { progress.animateTo(1f,androidx.compose.animation.core.tween(4900,easing=androidx.compose.animation.core.LinearEasing)) }
    PartyAvatar(p,modifier.aspectRatio(1.13f).semantics { contentDescription=p.name+"的生日" }.graphicsLayer {
        val t=progress.value
        val appear=t.beat(0f,.12f,.9f,1f)
        translationY=size.height*.17f*(1-appear)
        rotationZ=5f*wave(t*2)*appear
        alpha=if(android.animation.ValueAnimator.areAnimatorsEnabled())appear else 1f
    })
}
