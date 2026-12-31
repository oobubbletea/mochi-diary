package com.localdiary.android

// A selection is meaningful only on the exact text the reader saw. Keep offsets
// and a revision in the share form, never another copy of the private diary.
internal data class StoryExcerpt(val version:String,val ranges:List<IntRange>)
internal class StaleStoryExcerpt:Exception()

internal fun String.storyExcerpt(ranges:List<IntRange>)=
    StoryExcerpt(versionOf(this),ranges.toList()).also { it.requireValid(this) }

private fun StoryExcerpt.requireValid(text:String) {
    if(ranges.isEmpty() || version!=versionOf(text))throw StaleStoryExcerpt()
    var last=-1
    for(range in ranges){
        if(range.isEmpty() || range.first<=last || range.last>=text.length ||
            text[range.first].isLowSurrogate() || text[range.last].isHighSurrogate())throw StaleStoryExcerpt()
        last=range.last
    }
}

internal data class StoryProse(val text:String,val styles:List<InkRun> = emptyList())

// Exclude embedded records, speakers and attachments even when their normal
// share switches are enabled. Piece offsets for lettering count only prose.
private fun RevisitRecord.proseForSelection(withStyles:Boolean):StoryProse {
    val entry=diary ?: return StoryProse(source.body)
    val layout=entry.storyLayout() ?: return StoryProse("")
    val pieces=layout.pieces()
    val paragraphs=layout.shareableParagraphs(pieces) ?: return StoryProse("")
    val ink=if(withStyles)entry.lettering.inkRuns() else emptyList()
    val styles=mutableListOf<InkRun>()
    val text=StringBuilder()
    var offset=0
    var i=0
    for(piece in pieces)if(piece is DiaryPiece.Prose){
        val raw=paragraphs[i++]
        val length=piece.end-piece.start
        if(raw.isNotEmpty()){
            if(text.isNotEmpty() && text.last()!='\n' && raw.first()!='\n')text.append('\n')
            if(ink.isNotEmpty() && length==raw.length) {
                for(run in ink.clipInk(offset,offset+length))
                    styles+=InkRun(run.from+text.length,run.until+text.length,run.bits)
            }
            text.append(raw)
        }
        offset+=length
    }
    return StoryProse(text.toString(),styles)
}

internal fun RevisitRecord.storyProse()=proseForSelection(false).text

internal fun RevisitRecord.selectedProse(selection:StoryExcerpt,mask:ShareTextMask):StoryProse {
    val original=proseForSelection(true)
    selection.requireValid(original.text)
    val styles=mutableListOf<InkRun>()
    val selected=buildString {
        for(range in selection.ranges){
            if(isNotEmpty())append('\n')
            for(run in original.styles.clipInk(range.first,range.last+1))
                styles+=InkRun(run.from+length,run.until+length,run.bits)
            append(original.text,range.first,range.last+1)
        }
    }
    val visible=mask.maskExcerpt(original.text,selection.ranges,selected)
    return StoryProse(visible.text,visible.visibleInk(styles))
}
