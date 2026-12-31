package com.localdiary.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Person
import java.util.UUID

@Composable internal fun ScreenshotReview(scan:ChatScan,close:()->Unit,stage:(ChatHints)->Unit={},
                                         state: SpeakerReview? = null, roster: List<Person>? = rememberPeopleSnapshot(),
                                         accept:(List<ChatLine>)->Unit) {
    val people=roster.orEmpty()
    val list=rememberLazyListState()
    val suggestions=remember(scan,people){scan.suggestions(people)}
    val selection = state ?: remember(scan) { SpeakerReview(scan) }
    val guests = selection.guests
    var choices by selection.choices
    var exceptions by selection.exceptions
    val skipped by selection.skipped
    val skippedAvatars by selection.skippedAvatars
    var choosing by selection.choosing
    var single by selection.single
    val assigned=scan.speakers.indices.map{ choices[it] ?: suggestions[it] ?: guests[it] }
    val aliases=remember(scan,people,choices,exceptions){scan.speakers.indices.map{scan.newAlias(it,people,choices,exceptions)}}
    val avatars=remember(scan,people,assigned,exceptions){scan.speakers.indices.map{scan.newAvatar(it,people,assigned[it],exceptions)}}
    fun finish(){
        if(roster==null)return
        val lines=scan.assign(assigned).mapIndexed { i,line->
            exceptions[i]?.let{line.copy(author=it)} ?: line
        }
        val additions=aliases.filterIndexed{i,_->i !in skipped}.filterNotNull()
        val keys=avatars.filterIndexed{i,_->i !in skippedAvatars}.filterNotNull()
        stage(ChatHints(additions.toMap(),keys.associate{(id,key)->id to key.encode()}))
        accept(lines)
    }
    fun pick(m:ChatMember){
        if(single>=0) exceptions=HashMap(exceptions).apply { put(single,m) }
        else {
            choices=HashMap(choices).apply{put(choosing,m)}
            // Per-message corrections override the group until explicitly reset.
        }
        choosing=-1;single=-1
    }
    if(choosing>=0){
        val guest=guests[choosing]
        val temporary=(assigned+exceptions.values).filter { it.id.startsWith("guest:") }
            .distinctBy { it.id }
        val labels=temporary.speakerLabels()
        PersonPicker(roster,if(single>=0)"这句是谁说的" else "关联人物",{choosing=-1;single=-1},
            suggestion=if(single<0) scan.speakers[choosing].nick.orEmpty() else "",
            extras={term,_->
                val label=term.ifBlank{guest.name}
                val shown=if(label==guest.name)selection.sourceLabels.getValue(guest.id) else label
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    val colors=ButtonDefaults.textButtonColors(containerColor=DateWash,contentColor=DateAccent)
                    TextButton({
                        pick(if(label==guest.name)guest else ChatMember("guest:"+UUID.randomUUID(),label))
                    },colors=colors) {
                        Text("只用称呼「$shown」",Modifier.widthIn(max=200.dp),maxLines=1,softWrap=false,
                            overflow=TextOverflow.MiddleEllipsis)
                    }
                    if(term.isEmpty() && single in exceptions) {
                        TextButton({
                            exceptions=HashMap(exceptions).apply{remove(single)}
                            choosing=-1;single=-1
                        },colors=colors){Text("恢复整组设置")}
                    }
                    val others=temporary.filter{it.id!=guest.id && it.name.contains(term,true)}
                    others.forEach{other->
                        val otherLabel=selection.sourceLabels[other.id] ?: labels.getValue(other.id)
                        TextButton({pick(other)},colors=colors){
                            Text(otherLabel,Modifier.widthIn(max=170.dp),maxLines=1,softWrap=false,
                                overflow=TextOverflow.MiddleEllipsis)
                        }
                    }
                }
            }) {p->pick(ChatMember(p.id,p.name))}
        return
    }
    JournalPage("确认发言人",close,actions={ConfirmAction("确认发言人并继续",roster!=null,onClick=::finish)}) {
        if(roster==null) PeopleLoading() else SpeakerReviewList(selection,list,assigned,aliases,avatars)
    }
}

@Composable internal fun SpeakerReviewList(selection:SpeakerReview,list:LazyListState,assigned:List<ChatMember>,
    aliases:List<Pair<String,String>?>,avatars:List<Pair<String,ChatAvatarKey>?>) {
    val scan=selection.scan
    val exceptions=selection.exceptions.value
    var skipped by selection.skipped
    var skippedAvatars by selection.skippedAvatars
    var expanded by selection.expanded
    // The name beside each editable line follows the order in which people
    // first speak, just as it will in the conversation editor.
    val labels=remember(selection,assigned,exceptions) {
        val speakers=mutableMapOf<Int,ChatMember>()
        scan.speakers.forEachIndexed { i,source ->
            source.indices.forEach { index -> speakers[index]=exceptions[index] ?: assigned[i] }
        }
        (scan.lines.indices.mapNotNull { speakers[it] } + assigned).distinctBy { it.id }.speakerLabels()
    }
    val card=QuietSurface.copy(alpha=.6f)
    BoxWithConstraints(Modifier.fillMaxSize()){
        val scale=LocalDensity.current.fontScale
        val narrow=maxWidth<(196+104*scale).dp
        val together=maxWidth>=(28+264*scale).dp
        LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=20.dp)){
            scan.speakers.forEachIndexed { i,source->
                val indices=source.indices
                val open=expanded==i
                val member=assigned[i]
                item(key="speaker-$i") {
                    if(i>0)Spacer(Modifier.height(12.dp))
                    val name=selection.sourceLabel(i)
                    val linked=!member.id.startsWith("guest:")
                    val match=if(linked || member!=selection.guests[i])labels.getValue(member.id) else "关联人物"
                    val shape=if(open)RoundedCornerShape(topStart=20.dp,topEnd=20.dp) else personalCard
                    Column(Modifier.fillMaxWidth().clip(shape).background(card)) {
                        Surface(onClick={selection.choosing.intValue=i},color=androidx.compose.ui.graphics.Color.Transparent,
                            modifier=Modifier.semantics{contentDescription="关联发言人 ${i+1}"}) {
                            Row(Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment=if(narrow)Alignment.Top else Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                val avatar=source.avatar
                                if(avatar!=null)Image(avatar.asImageBitmap(),null,Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)))
                                else Box(Modifier.size(42.dp).background(CardPaper,CircleShape),contentAlignment=Alignment.Center){
                                    JournalIcon(JournalIcons.Person,null,Modifier.size(22.dp),tint=DateAccent)
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                    Text(name,style=MaterialTheme.typography.titleMedium,maxLines=1,softWrap=false,
                                        overflow=TextOverflow.MiddleEllipsis)
                                    if(!open)Text(scan.lines[indices.first()].text,style=MaterialTheme.typography.bodyMedium,
                                        fontFamily=journalSerif,maxLines=1,overflow=TextOverflow.Ellipsis,color=SecondaryInk)
                                    if(narrow)SpeakerMatch(match,linked)
                                }
                                if(!narrow)SpeakerMatch(match,linked,Modifier.widthIn(max=(112*scale).dp))
                            }
                        }
                        if(aliases[i]!=null || avatars[i]!=null){
                            @Composable fun options(){
                                if(aliases[i]!=null) RememberChoice("记住这个昵称",name,i !in skipped){
                                    skipped=ArrayList(if(it)skipped-i else skipped+i)
                                }
                                if(avatars[i]!=null) RememberChoice("记住这个头像",name,i !in skippedAvatars){
                                    skippedAvatars=ArrayList(if(it)skippedAvatars-i else skippedAvatars+i)
                                }
                            }
                            val padding=Modifier.fillMaxWidth().padding(horizontal=14.dp)
                            if(together)Row(padding,horizontalArrangement=Arrangement.SpaceBetween){options()}
                            else Column(padding){options()}
                        }
                        if(indices.size>1) {
                            val changed=indices.count{exceptions[it]!=null}
                            HorizontalDivider(Modifier.padding(horizontal=16.dp),color=Hairline)
                            TextButton({
                                expanded=if(open)-1 else i
                                // The previous group's messages disappear, so this header is now item i.
                                if(!open)list.requestScrollToItem(i)
                            },Modifier.fillMaxWidth()){
                                Text(if(open)"收起" else "查看 ${indices.size} 句"+if(changed>0)" · 已单改 $changed 句" else "",
                                    color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                // A long conversation must not compose every bubble at once.
                if(open)itemsIndexed(indices,key={_,index->"line-$index"}){position,index->
                    val shape=if(position==indices.lastIndex)RoundedCornerShape(bottomStart=20.dp,bottomEnd=20.dp)
                        else androidx.compose.ui.graphics.RectangleShape
                    TextButton({
                        selection.single.intValue=index
                        selection.choosing.intValue=i
                    },Modifier.fillMaxWidth().clip(shape).background(card),
                        contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)){
                        val speaker=labels.getValue((exceptions[index] ?: member).id)
                        if(narrow)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text(scan.lines[index].text,fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium,color=Ink)
                            Text(speaker,Modifier.align(Alignment.End),maxLines=1,softWrap=false,
                                overflow=TextOverflow.MiddleEllipsis,color=DateAccent)
                        } else {
                            Text(scan.lines[index].text,Modifier.weight(1f),fontFamily=journalSerif,
                                style=MaterialTheme.typography.bodyMedium,color=Ink)
                            Text(speaker,Modifier.padding(start=12.dp).widthIn(max=(100*scale).dp),
                                maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis,color=DateAccent)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun SpeakerMatch(label:String,linked:Boolean,modifier:Modifier=Modifier){
    Row(modifier.background(if(linked)DateWash else CardPaper,CircleShape)
        .padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
        if(linked)JournalIcon(JournalIcons.Check,null,Modifier.size(14.dp),tint=DateAccent)
        Text(label,Modifier.padding(horizontal=3.dp).weight(1f,fill=false),color=DateAccent,
            style=MaterialTheme.typography.labelLarge,maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
        if(!linked)JournalIcon(JournalIcons.Forward,null,Modifier.size(13.dp),tint=DateAccent)
    }
}

@Composable private fun RememberChoice(label:String,name:String,checked:Boolean,change:(Boolean)->Unit){
    Row(Modifier.clip(RoundedCornerShape(14.dp)).toggleable(checked,role=Role.Checkbox,onValueChange=change)
        .semantics{contentDescription="$label · $name"}.heightIn(min=44.dp).padding(horizontal=2.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        JournalSelectionMark(checked)
        Text(label,style=MaterialTheme.typography.bodyMedium,color=Ink)
    }
}
