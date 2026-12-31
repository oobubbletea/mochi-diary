package com.localdiary.android

/** One text run on each side of every photo, including empty runs between adjacent photos. */
internal data class DiaryPhotoLayout(val runs: List<String>, val photos: List<String>) {
    val body get() = runs.joinToString("")
    val offsets get() = buildList<Int> {
        var end = 0
        for (index in photos.indices) { end += runs[index].length; add(end) }
    }

    // This separator sits between adjacent attachment offsets, never in an editable run.
    // Stable across draft copies, backup renaming and gallery moves.
    val voices:Map<String,String> by lazy {
        buildMap {
            for (i in 1 until photos.size) if (runs[i]==voiceMarker) put(photos[i-1],photos[i])
        }
    }

    fun withVoice(ref:String,sound:String?):DiaryPhotoLayout {
        val i=photos.indexOf(ref)
        require(i>=0 && ref !in voices.values)
        val plain=if(ref in voices)write(i+1,"").remove(i+1) else this
        return if(sound==null)plain else plain.insert(i+1,0,listOf(sound)).write(i+1,voiceMarker)
    }

    fun write(index: Int, value: String) =
        copy(runs = runs.toMutableList().apply { set(index, value) })

    fun insert(index: Int, caret: Int, additions: List<String>): DiaryPhotoLayout {
        if (additions.isEmpty()) return this
        val original = runs[index]
        var cut = caret.coerceIn(0, original.length)
        if (cut in 1 until original.length && original[cut].isLowSurrogate() && original[cut-1].isHighSurrogate()) cut++
        val newRuns = runs.take(index) + original.take(cut) + List(additions.size-1) { "" } +
            original.drop(cut) + runs.drop(index+1)
        return DiaryPhotoLayout(newRuns, photos.take(index) + additions + photos.drop(index))
    }

    fun remove(index: Int) = DiaryPhotoLayout(
        runs.take(index) + (runs[index] + runs[index+1]) + runs.drop(index+2),
        photos.filterIndexed { i,_ -> i != index })

    fun move(photo: Int, run: Int, caret: Int): DiaryPhotoLayout {
        val next = remove(photo)
        val at = if (run > photo) run-1 else run
        val char = if (run == photo+1) runs[photo].length+caret else caret
        return next.insert(at,char,listOf(photos[photo]))
    }

    companion object {
        const val voiceMarker="<!-- diary-voice -->"
        fun from(body: String, refs: List<String>, locations: List<Int>): DiaryPhotoLayout {
            val cuts = if (locations.isEmpty()) List(refs.size) { body.length } else locations
            require(cuts.size == refs.size)
            val runs = ArrayList<String>(refs.size+1)
            var start = 0
            for (end in cuts) {
                require(end in start..body.length)
                runs += body.substring(start,end)
                start=end
            }
            runs += body.substring(start)
            return DiaryPhotoLayout(runs,refs)
        }
    }
}

