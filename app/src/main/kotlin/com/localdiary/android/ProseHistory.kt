package com.localdiary.android

import androidx.compose.runtime.mutableStateListOf

/** Only retain changed characters during this editing session. Blocks own their own undo. */
internal class ProseHistory {
    private data class Edit(val run:Int, val at:Int, val removed:String, val added:String, val time:Long,
        val before:String,val after:String)
    data class Result(val layout:DiaryPhotoLayout,val run:Int,val caret:Int,val lettering:String)
    private val past=mutableStateListOf<Edit>()
    private val future=mutableStateListOf<Edit>()
    val canUndo get()=past.isNotEmpty()
    val canRedo get()=future.isNotEmpty()
    fun reset() { past.clear();future.clear() }

    fun record(run:Int, start:Int, old:String, new:String, now:Long,before:String="",after:String="") {
        if(old==new && before==after)return
        val left=old.commonPrefixWith(new).length
        val right=old.substring(left).commonSuffixWith(new.substring(left)).length
        var edit=Edit(run,start+left,old.substring(left,old.length-right),new.substring(left,new.length-right),now,before,after)
        val prev=past.lastOrNull()
        if(prev!=null && old!=new && prev.added!=prev.removed && future.isEmpty() && prev.run==run && now-prev.time in 0..850) {
            val combined=when {
                prev.removed.isEmpty() && edit.removed.isEmpty() && prev.at+prev.added.length==edit.at &&
                    '\n' !in prev.added && '\n' !in edit.added ->
                    edit.copy(at=prev.at,added=prev.added+edit.added)
                prev.added.isEmpty() && edit.added.isEmpty() && edit.at+edit.removed.length==prev.at ->
                    edit.copy(removed=edit.removed+prev.removed)
                else -> null
            }
            if(combined!=null) { past.removeAt(past.lastIndex); edit=combined.copy(before=prev.before) }
        }
        future.clear()
        past.add(edit)
        while(past.size>40 || (past.size>1 && past.sumOf { it.added.length+it.removed.length }>100_000)) past.removeAt(0)
    }

    fun step(layout:DiaryPhotoLayout, redo:Boolean):Result? {
        val from=if(redo)future else past
        val edit=from.lastOrNull() ?: return null
        val run=layout.runs.getOrNull(edit.run)
        val old=if(redo)edit.removed else edit.added
        val new=if(redo)edit.added else edit.removed
        if(run==null || !run.startsWith(old,edit.at)) { reset();return null }
        from.removeAt(from.lastIndex)
        (if(redo)past else future).add(edit)
        return Result(layout.write(edit.run,run.replaceRange(edit.at,edit.at+old.length,new)),edit.run,edit.at+new.length,
            if(redo)edit.after else edit.before)
    }
}
