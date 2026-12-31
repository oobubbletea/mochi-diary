package com.localdiary.android

// OCR and pasted text may switch width or insert invisible separators. Only
// normalize for matching. Folding printable ASCII preserves UTF-16 offsets.
private fun Char.isShareVariant() = this in '\uFE00'..'\uFE0F'
private fun Char.isShareGap() = isWhitespace() || category==CharCategory.FORMAT || isShareVariant()
private fun Char.foldWidth() = if(this in '\uFF01'..'\uFF5E') this-0xFEE0 else this

private fun String.matchText(offsets:IntArray?=null):String {
    if(offsets==null && none { it.isShareGap() || it in '\uFF01'..'\uFF5E' })return this
    return buildString(this.length) {
        for(i in this@matchText.indices){
            val c=this@matchText[i]
            if(c.isShareGap())continue
            if(offsets!=null)offsets[length]=i
            append(c.foldWidth())
        }
    }
}

private val separators=charArrayOf('，',',','、','\n')
private const val marker="＊＊"

// Only expand a whole mobile number, never remove dashes from ordinary
// words, dates or pickup codes. Full-width hyphens already fold to ASCII.
private const val mobileDash="[-‐‑‒–—−﹣]?"
private val mobileShape=Regex("1[3-9][0-9]${mobileDash}[0-9]{4}${mobileDash}[0-9]{4}")
private fun String.mobileDigits()=filter { it in '0'..'9' }

// A selection spanning two lines can still be one name. Don't silently split
// a selected sentence at a comma and hide unrelated fragments everywhere.
internal fun String.addShareWord(selection:String):String? {
    val word=selection.replace('\n',' ').trim { it.isWhitespace() || it in separators }
    val key=word.matchText()
    if(key.isEmpty() || word.any { it in separators })return null
    if(split(*separators).any { it.matchText().equals(key,true) })return this
    return if(isBlank())word else "$this、$word"
}

internal class ShareTextMask(words:String) {
    private val masks=words.split(*separators).map{it.matchText()}.filter{it.isNotEmpty()}.distinct()
    private val mobiles=masks.mapNotNull { if(mobileShape.matches(it))it.mobileDigits() else null }.toSet()

    private fun maskSpans(text:String):IntArray? {
        if(masks.isEmpty() || text.isEmpty())return null
        val offsets=if(text.any(Char::isShareGap))IntArray(text.length) else null
        val joined=text.matchText(offsets)
        // Match on the original text. Replacing a name first could otherwise
        // expose the rest of an overlapping address, or a repeated syllable.
        var ends:IntArray?=null
        fun cover(start:Int,last:Int) {
            val spans=ends ?: IntArray(text.length).also { ends=it }
            val first=offsets?.get(start) ?: start
            var until=(offsets?.get(last) ?: last)+1
            // A selector belongs to its preceding glyph, not the next word.
            while(until<text.length && text[until].isShareVariant())until++
            spans[first]=maxOf(spans[first],until)
        }
        for(word in masks) {
            var start=joined.indexOf(word,ignoreCase=true)
            while(start>=0) {
                cover(start,start+word.length-1)
                start=joined.indexOf(word,start+1,ignoreCase=true)
            }
        }
        if(mobiles.isNotEmpty()) {
            var match=mobileShape.find(joined)
            while(match!=null) {
                if(match.value.mobileDigits() in mobiles)cover(match.range.first,match.range.last)
                // An adjacent number may be another candidate's prefix.
                match=mobileShape.find(joined,match.range.first+1)
            }
        }
        val spans=ends ?: return null
        var hiddenUntil=0
        for(i in spans.indices){
            val end=spans[i]
            if(i<hiddenUntil)spans[i]=-1
            hiddenUntil=maxOf(hiddenUntil,end)
        }
        return spans
    }
    fun mask(text:String):String = maskPart(text,maskSpans(text),0)

    // A partial selection can cut through a masked name or phone number.
    // Protect both the original match and any new match across the joined parts.
    fun maskExcerpt(original:String,ranges:List<IntRange>,selected:String):Paragraph {
        val source=maskSpans(original)
        val joined=maskSpans(selected)
        if(source==null)return Paragraph(maskPart(selected,joined,0),joined,0)
        val spans=joined ?: IntArray(selected.length)
        var at=0
        for(range in ranges){
            if(at>0)at++
            for(i in range){
                if(source[i]!=0 && spans[at]==0)spans[at]=if(i==range.first)1 else source[i]
                at++
            }
        }
        return Paragraph(maskPart(selected,spans,0),spans,0)
    }

    // A photo, quote or chat can split one address across several paragraphs.
    fun maskParagraphs(parts:List<String>):List<Paragraph> {
        val spans=if(masks.isEmpty())null else maskSpans(parts.joinToString(""))
        var base=0
        return parts.map { part ->
            val visible=Paragraph(maskPart(part,spans,base),spans,base)
            base+=part.length
            visible
        }
    }

    // Styles index the original prose. Project them onto the visible text in
    // one pass. Never style a replacement or expose how many spans it covered.
    class Paragraph(val text:String,private val spans:IntArray?,private val base:Int) {
        fun visibleInk(styles:List<InkRun>):List<InkRun> {
            if(spans==null || styles.isEmpty())return styles
            var old=0
            var at=0
            return buildList {
                for(run in styles) {
                    var start=-1
                    while(old<run.until) {
                        val span=spans[base+old]
                        if(span==0) {
                            if(old>=run.from && start<0)start=at
                            at++
                        } else {
                            if(start>=0)add(InkRun(start,at,run.bits))
                            start=-1
                            if(span>0)at+=marker.length
                        }
                        old++
                    }
                    if(start>=0)add(InkRun(start,at,run.bits))
                }
            }
        }
    }

    private fun maskPart(text:String,spans:IntArray?,base:Int,bubble:Boolean=false):String {
        if(spans==null || text.indices.none{spans[base+it]!=0})return text
        return buildString {
            for(i in text.indices) {
                when(spans[base+i]){
                    0->append(text[i])
                    -1->if(bubble && i==0)append(marker)
                    else->append(marker)
                }
            }
        }
    }
    // A phone number can span several bubbles. Match once per uninterrupted
    // speaker before adding anonymous labels. Keep a marker in each bubble,
    // including ones entirely covered by a match from the preceding message.
    fun maskChat(lines:List<ChatLine>):List<ChatLine> {
        if(masks.isEmpty())return lines
        val result=lines.toMutableList()
        var start=0
        while(start<lines.size){
            val first=lines[start]
            var end=start+1
            while(end<lines.size && lines[end].mine==first.mine && lines[end].author?.id==first.author?.id)end++
            val text=if(end==start+1)first.text else lines.subList(start,end).joinToString(""){it.text}
            val spans=maskSpans(text)
            if(spans!=null){
                var offset=0
                for(i in start until end){
                    val line=lines[i]
                    result[i]=line.copy(text=maskPart(line.text,spans,offset,bubble=true))
                    offset+=line.text.length
                }
            }
            start=end
        }
        return result
    }
}
