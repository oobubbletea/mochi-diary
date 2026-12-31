package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Person
import java.util.UUID
import kotlin.math.abs

internal data class NickArea(val bounds:Rect,val paper:Int)

// WeChat draws a smaller caption just above the incoming bubble, aligned to its left.
// Require a short blank gutter, glyph-sized ink, and a nearby start. This excludes
// centred times, the previous bubble and most busy patches of wallpaper.
internal fun nicknameArea(image:Bitmap,box:Rect,avatar:Rect?=null):NickArea? {
    val w=avatar?.let{it.width()*10} ?: image.width
    if(w<160 || (avatar==null && box.left !in w/12..w/4))return null
    if(avatar!=null && avatar.top>=box.top-avatar.width()/7)return null
    val x=box.left-w/160
    val y=maxOf(0,box.top-w*65/1000)
    val height=box.top-y-maxOf(1,w/240)
    val width=minOf(image.width-x,w*65/100)
    if(height<w/60)return null
    val pixels=IntArray(width*height)
    image.getPixels(pixels,0,width,x,y,width,height)
    val samples=List(height){image.getPixel(x-w/160,y+it)}
    val bg=samples.sortedBy{Color.green(it)}[height/2]
    val columns=IntArray(width)
    for(i in pixels.indices) if(contrast(pixels[i],bg)>31)columns[i%width]++
    val first=columns.indexOfFirst{it>=2}
    if(first !in 0..w/28)return null
    var end=first
    for(i in first until width) {
        if(i-end>w/45)break
        if(columns[i]>=2)end=i+1
    }
    if(end-first<w/100)return null
    var t=height
    var b=0
    var count=0
    for(j in 0 until height){
        val n=(first until end).count{contrast(pixels[j*width+it],bg)>31}
        if(n<2)continue
        count+=n;t=minOf(t,j);b=j+1
    }
    if(b-t !in w/80..w/23 || height-b>w/34 || count*10 !in (b-t)*(end-first)..7*(b-t)*(end-first))return null
    return NickArea(Rect(x+first,y+t,x+end,y+b),bg)
}

// Normalize low-contrast grey labels for the same local recognizer in either theme.
internal fun nicknamePatch(source:Bitmap,area:NickArea):Bitmap {
    val r=area.bounds
    val a=IntArray(r.width()*r.height())
    source.getPixels(a,0,r.width(),r.left,r.top,r.width(),r.height())
    for(i in a.indices){
        val v=255-((contrast(a[i],area.paper)-10)*4).coerceIn(0,255)
        a[i]=Color.rgb(v,v,v)
    }
    val raw=Bitmap.createBitmap(a,r.width(),r.height(),Bitmap.Config.ARGB_8888)
    if(r.height()>=40)return raw
    val scaled=Bitmap.createScaledBitmap(raw,40*r.width()/r.height(),40,true)
    raw.recycle()
    return scaled
}

internal fun cleanNickname(text:String)=text.trim().takeIf { s->
    s.length in 1..40 && '\n' !in s && s.any{it.isLetterOrDigit()} &&
        !s.matches(Regex("""\d{1,2}[:：]\d{2}"""))
}

private class Avatar(val small:Bitmap,val rgb:IntArray) {
    fun resembles(other:Avatar):Boolean {
        var total=0
        var outliers=0
        val cells=ChatAvatarKey.interior
        for(i in cells){
            val d=contrast(rgb[i],other.rgb[i])
            total+=d
            if(d>45)outliers++
        }
        return total<=cells.size*18 && outliers*10<=cells.size
    }
}

// Estimate the avatar square from the space reserved to the left of the bubble.
// The thumbnail and pixels are only used during review.
private fun estimatedAvatar(image:Bitmap,box:Rect,nick:NickArea?):Rect? {
    val edge=box.left
    if(edge !in image.width/12..image.width/4 || edge<28)return null
    val left=edge*19/100
    val side=edge*64/100
    val expected=nick?.let{it.bounds.top-side/14} ?: box.top
    val start=maxOf(1,box.top-side*65/100)
    val stop=minOf(image.height-side,box.top+side/9)
    if(start>stop || expected<0)return null
    val row=IntArray(side*(stop-start+2))
    image.getPixels(row,0,side,left,start-1,side,stop-start+2)
    var top=expected.coerceIn(start,stop)
    var best=0
    for(y in start..stop) {
        var contrast=0
        for(i in side/9 until side-side/9) {
            val p=(y-start)*side+i
            contrast+=contrast(row[p],row[p+side]).coerceAtMost(75)
        }
        val score=contrast/side-abs(y-expected)*16/side
        if(score>best){best=score;top=y}
    }
    if(best<9)top=expected.coerceIn(start,stop)
    return Rect(left,top,left+side,top+side)
}

private fun avatarFor(image:Bitmap,row:LocatedChat):Avatar? {
    val bounds=row.avatar ?: estimatedAvatar(image,row.box,nicknameArea(image,row.box)) ?: return null
    val thumb=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
    Canvas(thumb).drawBitmap(image,bounds,Rect(0,0,64,64),Paint(Paint.FILTER_BITMAP_FLAG))
    val bg=image.getPixel(maxOf(0,bounds.left-bounds.width()/10),bounds.centerY())
    val rgb=IntArray(100) { k->
        val x=4+6*(k%10)
        val y=4+6*(k/10)
        var r=0;var g=0;var b=0
        for(j in y-2..y+2)for(i in x-2..x+2){
            val c=thumb.getPixel(i,j)
            r+=Color.red(c);g+=Color.green(c);b+=Color.blue(c)
        }
        Color.rgb(r/25,g/25,b/25)
    }
    if(rgb.count{contrast(it,bg)>25}<20){thumb.recycle();return null}
    return Avatar(thumb,rgb)
}

internal data class ScanSpeaker(val nick:String?,val avatar:Bitmap?,val indices:List<Int>,val key:ChatAvatarKey?=null)
private fun Person.hasNickname(nick:String)=name.trim().equals(nick,true) ||
    aliases.any{it.trim().equals(nick,true)}

// A close match to a different person's avatar is ambiguous even if it isn't
// strong enough to identify them. Use the same boundary as suggestions().
private fun Collection<Person>.canLearnAvatar(id:String,key:ChatAvatarKey) =
    none { it.knowsAvatar(key,loose=it.id!=id) }

// Re-read inside the transaction so a newer profile edit is never overwritten.
internal suspend fun DiaryDatabase.rememberChatAliases(additions:List<Pair<String,String>>,
    avatars:List<Pair<String,ChatAvatarKey>> = emptyList(),recordKey:String?=null) {
    if(additions.isEmpty() && avatars.isEmpty())return
    withTransaction {
        val dao=personal()
        val people=dao.allPeople().associateBy{it.id}.toMutableMap()
        val names=additions.map { (id,nick)->id to nick.trim() }
        for((id,nick) in names){
            val p=people[id] ?: continue
            if(recordKey!=null && recordKey in p.excluded)continue
            if(names.any{it.first!=id && it.second.equals(nick,true)})continue
            if(nick.isBlank() || people.values.any{it.hasNickname(nick)})continue
            val updated=p.copy(aliases=p.aliases+nick)
            people[id]=updated
            dao.save(updated)
        }
        for((id,key) in avatars){
            val p=people[id] ?: continue
            if(recordKey!=null && recordKey in p.excluded)continue
            if(avatars.any{it.first!=id && it.second.similar(key,true)})continue
            if(!people.values.canLearnAvatar(id,key))continue
            val updated=p.copy(chatAvatars=p.chatAvatars+key.encode())
            people[id]=updated
            dao.save(updated)
        }
    }
}

internal data class ChatScan(val lines:List<ChatLine>,val speakers:List<ScanSpeaker>) {
    fun guest(index:Int)=ChatMember("guest:"+UUID.randomUUID(),speakers[index].nick ?: if(speakers.size==1)"对方" else "朋友 ${index+1}")
    fun suggestions(people:List<Person>):List<ChatMember?> {
        val known=people.flatMap{p->p.chatAvatars.mapNotNull{ChatAvatarKey.read(it)?.let{key->p to key}}}
        val matches=speakers.map { speaker->
            val name=speaker.nick?.trim()?.takeIf{it.isNotEmpty()}
            if(name!=null && speakers.count{it.nick?.trim().equals(name,true)}>1)return@map null
            val names=if(name==null)emptyList() else people.filter{it.hasNickname(name)}
            val key=speaker.key
            if(names.size>1)return@map null
            if(key!=null && speakers.any{it!==speaker && it.key?.similar(key,true)==true})return@map null
            val nearby=if(key==null) emptyList() else known.filter{it.second.similar(key,true)}
            val owners=nearby.map{it.first}.distinctBy{it.id}
            if(owners.size>1 || (names.isNotEmpty() && owners.isNotEmpty() && names.first().id!=owners.first().id))
                return@map null
            val match=names.singleOrNull() ?: owners.singleOrNull()?.takeIf {
                key!=null && nearby.any{it.second.similar(key)}
            }
            match?.let{ChatMember(it.id,it.name)}
        }
        // Distinct avatars with the same label must not both get the same person automatically.
        return matches.map { m->m?.takeIf{matches.count{it==m}==1} }
    }
    fun newAvatar(index:Int,people:List<Person>,member:ChatMember,
                  exceptions:Map<Int,ChatMember>):Pair<String,ChatAvatarKey>? {
        val source=speakers[index]
        val key=source.key ?: return null
        if(people.none{it.id==member.id} || !people.canLearnAvatar(member.id,key))return null
        if(speakers.any{it!==source && it.key?.similar(key,true)==true})return null
        if(source.indices.any{(exceptions[it]?.id ?: member.id)!=member.id})return null
        return member.id to key
    }
    // Only an explicit whole-group assignment can teach a name. Never learn
    // generated labels, shared names, or a group split across multiple people.
    fun newAlias(index:Int,people:List<Person>,choices:Map<Int,ChatMember>,
                 exceptions:Map<Int,ChatMember>):Pair<String,String>? {
        val id=choices[index]?.id ?: return null
        val source=speakers[index]
        val nick=source.nick?.trim()?.takeIf{it.isNotBlank()} ?: return null
        if(id.startsWith("guest:") || people.none{it.id==id} || people.any{it.hasNickname(nick)})return null
        if(speakers.count{it.nick?.trim().equals(nick,true)}!=1)return null
        if(source.indices.any{(exceptions[it]?.id ?: id)!=id})return null
        return id to nick
    }
    fun assign(choices:List<ChatMember>):List<ChatLine> {
        require(choices.size==speakers.size)
        val out=lines.toMutableList()
        speakers.forEachIndexed { i,s->for(j in s.indices)out[j]=out[j].copy(author=choices[i]) }
        return out
    }
}

internal fun groupSpeakers(image:Bitmap,rows:List<LocatedChat>):ChatScan {
    class Group(var name:String?,val avatar:Avatar?,val indices:MutableList<Int>)
    val groups=mutableListOf<Group>()
    val withoutAvatar=mutableListOf<Int>()
    rows.forEachIndexed { i,row->
        if(row.line.mine)return@forEachIndexed
        val face=avatarFor(image,row)
        if(face==null) {
            withoutAvatar+=i
            return@forEachIndexed
        }
        val group=groups.singleOrNull { g->
            (g.name==null || row.nick==null || row.nick.equals(g.name,true)) &&
                g.avatar!=null && face.resembles(g.avatar)
        }
        if(group==null)groups+=Group(row.nick,face,mutableListOf(i))
        else {
            group.indices+=i
            if(group.name==null)group.name=row.nick
            face.small.recycle()
        }
    }
    // A later bubble can reveal a second person with the same nickname.
    // Wait until all visible avatars have been grouped before assigning a cropped one.
    for(i in withoutAvatar) {
        val name=rows[i].nick
        val group=if(name==null)null else groups.singleOrNull { name.equals(it.name,true) }
        if(group==null)groups+=Group(name,null,mutableListOf(i)) else group.indices+=i
    }
    groups.forEach { it.indices.sort() }
    groups.sortBy { it.indices.first() }
    return ChatScan(rows.map{it.line},groups.map{ ScanSpeaker(it.name,it.avatar?.small,it.indices,
        it.avatar?.let{face->ChatAvatarKey.fromGrid(face.rgb)}) })
}


// Match only across adjacent boundaries. Never remove a repeated short reply on its own.
internal fun ChatScan.appendScreen(next:ChatScan):ChatScan {
    if(lines.isEmpty())return next
    if(next.lines.isEmpty())return this
    fun ScanSpeaker.same(other:ScanSpeaker):Boolean {
        val names=nick!=null && other.nick!=null
        if(names && !nick.equals(other.nick,true))return false
        if(key!=null && other.key!=null)return key.similar(other.key)
        // A flat avatar can lack a usable recognition key. Its nickname alone
        // must not override two visibly different thumbnails.
        if(avatar!=null && other.avatar!=null)return names && avatar.sameAs(other.avatar)
        return names
    }
    // Resolve both directions *before* trimming the overlap. Two same-name
    // senders on either page must never compete for the same missing avatar.
    val countBefore=IntArray(speakers.size)
    val targets=next.speakers.map { incoming ->
        speakers.indices.filter { old -> speakers[old].same(incoming) }
            .onEach { countBefore[it]++ }.singleOrNull()
    }.map { old -> old?.takeIf { countBefore[it]==1 } }
    val before=IntArray(lines.size){-1}
    val after=IntArray(next.lines.size){-1}
    speakers.forEachIndexed { i,s -> s.indices.forEach { before[it]=i } }
    next.speakers.forEachIndexed { i,s -> s.indices.forEach { after[it]=targets[i] ?: -1 } }
    fun sameLine(i:Int,j:Int):Boolean {
        val a=lines[i]
        val b=next.lines[j]
        if(a.mine!=b.mine || a.text.trim()!=b.text.trim())return false
        if(a.mine)return true
        return before[i]>=0 && before[i]==after[j]
    }
    val overlap=(minOf(lines.size,next.lines.size) downTo 1).firstOrNull { count->
        (count>1 || next.lines.first().text.trim().length>=6) &&
            (0 until count).all{sameLine(lines.size-count+it,it)}
    } ?: 0
    val merged=speakers.toMutableList()
    next.speakers.forEachIndexed { index,new->
        val indices=new.indices.filter{it>=overlap}.map{lines.size+it-overlap}
        if(indices.isEmpty())return@forEachIndexed
        val target=targets[index]
        if(target==null)merged+=new.copy(indices=indices)
        else {
            val old=merged[target]
            merged[target]=old.copy(nick=old.nick ?: new.nick,avatar=old.avatar ?: new.avatar,
                key=old.key ?: new.key,indices=old.indices+indices)
        }
    }
    return ChatScan(lines+next.lines.drop(overlap),merged)
}
