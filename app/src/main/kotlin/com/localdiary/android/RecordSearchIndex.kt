package com.localdiary.android

import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Person
import com.localdiary.android.data.Thought
import java.io.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Comments move when a preceding one is deleted. The same comment ID can also
// exist on a second record after keeping both copies during a restore.
internal data class CommentTarget(val recordKey: String, val commentId: String) : Serializable
internal data class SearchFocus(val piece: Int, val offset: Int, val word: String, val message: Int = -1,
    val bookmark: Boolean = false, val ref: String? = null, val commentTarget: CommentTarget? = null) : Serializable

internal fun DiaryPhotoLayout.readablePieces() = pieces().filter { piece ->
    piece !is DiaryPiece.Prose || runs[piece.run].substring(piece.start, piece.end).isNotBlank()
}

private data class Passage(val text: String, val piece: Int, val message: Int = -1)
private fun diaryPassages(entry: DiaryEntry): List<Passage> {
    val layout = DiaryPhotoLayout.from(entry.markdown, entry.photos, entry.photoOffsets)
    return buildList {
        layout.readablePieces().forEachIndexed { index, piece -> when (piece) {
            is DiaryPiece.Prose -> add(Passage(layout.runs[piece.run].substring(piece.start, piece.end), index))
            is DiaryPiece.Moment -> add(Passage(piece.text.ifBlank { piece.clock + " · " + piece.label }, index))
            is DiaryPiece.Conversation -> {
                add(Passage(piece.partnerName, index))
                add(Passage(piece.scene, index))
                val labels=piece.members.speakerLabels()
                piece.messages.forEachIndexed { msg, line -> add(Passage(line.displaySpeaker(labels) + "：" + line.text, index, msg)) }
            }
            is DiaryPiece.Photo, is DiaryPiece.Gallery -> Unit
        } }
    }
}

internal val searchDate = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val searchWhitespace = Regex("""[\s　]+""")
internal fun recordSearchWords(query: String) = query.trim().split(searchWhitespace).filter(String::isNotEmpty)
internal fun recordSearchTerms(query: String) = recordSearchWords(query).associateWith { DateTerm.parse(it) }

// Prefer a complete sentence when there is a natural break just before the match.
// Leave short titles alone and never split a surrogate at either edge.
internal fun String.searchExcerpt(words:List<String>, before:Int=10, limit:Int?=null):String {
    if (words.isEmpty() && limit==null) return this
    val hit=words.asSequence().map { indexOf(it,ignoreCase=true) }.filter { it>=0 }.minOrNull() ?: 0
    var start=(hit-before).coerceAtLeast(0)
    if (start>0) {
        for (i in hit-1 downTo start) {
            if (this[i] in "。！？；\n\r") { start=i+1; break }
        }
    }
    var end=minOf(length,start+(limit ?: 100))
    if (start in 1 until length && this[start].isLowSurrogate()) start--
    if (end<length && this[end].isLowSurrogate()) end++
    val snippet=substring(start,end).trim().replace('\n',' ').replace('\r',' ')
    return (if (start>0) "…" else "")+snippet+(if (end<length) "…" else "")
}

// Match whole components of a record date. Substrings make "2月" include December and
// "3日" include the 13th and 23rd. Free text can still mention a different date.
internal data class DateTerm(val year: Int?, val month: Int?, val day: Int?) {
    fun matches(date: LocalDate?) = date != null && (year == null || date.year == year) &&
        (month == null || date.monthValue == month) && (day == null || date.dayOfMonth == day)

    companion object {
        private val yearOnly = Regex("""(\d{4})年?""")
        private val dayOnly = Regex("""(\d{1,2})[日号]""")
        private val chinese = Regex("""(?:(\d{4})年)?(\d{1,2})月(?:(\d{1,2})[日号]?)?""")
        private val numeric = Regex("""(\d{4})[-/](\d{1,2})(?:[-/](\d{1,2}))?""")
        private val shortDate = Regex("""(\d{1,2})[-/](\d{1,2})""")
        fun parse(word: String): DateTerm? {
            if (word.firstOrNull()?.isDigit() != true) return null
            yearOnly.matchEntire(word)?.let { return DateTerm(it.groupValues[1].toInt(), null, null) }
            dayOnly.matchEntire(word)?.let { return DateTerm(null, null, it.groupValues[1].toInt()) }
            shortDate.matchEntire(word)?.let { return DateTerm(null, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            val match = chinese.matchEntire(word) ?: numeric.matchEntire(word) ?: return null
            val (year, month, day) = match.destructured
            return DateTerm(year.toIntOrNull(), month.toInt(), day.toIntOrNull())
        }
    }
}

internal data class RecordHit(val record: PersonRecord, val place: String, val snippet: String,
    val words: List<String>, val focus: SearchFocus?, val associatedNames: List<String>,
    val clock:String, val moods:List<MoodFilter>, val previewRef:String?,val weather:String?=null,
    val backId:String?=null) {
    val resultKey get()=backId?.let {"back/"+it} ?: record.key
}

internal class RecordSearchIndex(diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>, people: List<Person>) {
    private val records = personRecords(diaries, thoughts + food)
    private val recordsByKey by lazy { records.associateBy { it.key } }
    private val clocks = buildMap {
        val clock=DateTimeFormatter.ofPattern("HH:mm")
        val zone=java.time.ZoneId.systemDefault()
        diaries.forEach {
            val stamp=java.time.Instant.ofEpochMilli(it.createdAt).atZone(zone)
            val nextDay=stamp.toLocalDate().toEpochDay()==it.epochDay+1
            put("diary/"+it.id,(if(nextDay) "次日 " else "")+stamp.format(clock))
        }
        (thoughts+food).forEach { put((if(it.isFood) "food/" else "thought/")+it.id,thoughtTime(it).format(clock)) }
    }
    private val passages = diaries.associate { "diary/" + it.id to diaryPassages(it) }
    private val weatherCodes=diaries.associate { "diary/"+it.id to it.weather }
    private val places = buildMap {
        diaries.forEach { put("diary/" + it.id, it.placeName.orEmpty()) }
        (thoughts + food).forEach { put((if (it.isFood) "food/" else "thought/") + it.id, it.placeName.orEmpty()) }
    }
    private val owners = buildMap<String, MutableList<Person>> {
        for (person in people) for (name in (person.aliases + person.name).map { it.trim().lowercase() }.distinct()) {
            if (name.isNotEmpty()) getOrPut(name) { mutableListOf() }.add(person)
        }
    }
    private val maxNameParts = owners.keys.maxOfOrNull { it.count(Char::isWhitespace) + 1 } ?: 1
    private val links by lazy { groupPersonRecords(people, records).mapValues { (_, matches) -> matches.linked.mapTo(hashSetOf()) { it.key } } }

    private val moods=buildMap {
        diaries.forEach { row -> put("diary/"+row.id,row.moods.map{ MoodFilter(RecordKind.Diary,it) }) }
        thoughts.forEach { row -> put("thought/"+row.id,listOfNotNull(row.mood?.let{ MoodFilter(RecordKind.Thought,it) })) }
    }
    private val comments=buildMap {
        diaries.forEach {put("diary/"+it.id,it.comments)}
        thoughts.forEach { put("thought/"+it.id,it.comments) }
    }
    private val allMedia=buildMap {
        diaries.forEach {put("diary/"+it.id,it.photos)}
        (thoughts+food).forEach {put((if(it.isFood)"food/" else "thought/")+it.id,it.photos)}
    }
    private val beverage=food.associate { "food/"+it.id to if(it.foodDetails.recordedKind==com.localdiary.android.data.FoodKind.Drink)with(it.foodDetails) { listOfNotNull(typeOfDrink.label,drinkTemperature?.label,drinkSugar?.label,nextOrder.takeIf(String::isNotBlank)).joinToString(" · ") } else "" }
    private val mediaCache=java.util.concurrent.ConcurrentHashMap<String,Set<AttachmentFilter>>()
    suspend fun searchIncludingBacks(query:String,filters:SearchFilters,photos:LocalPhotos,
        category:RecordKind?,notes:List<com.localdiary.android.data.Keepsake>):List<RecordHit> {
        val words=tokens(query)
        val ordinary=if(filters.photoBacks)emptyList() else matchingRows(records,words,filters,photos,category)
        if((words.isEmpty() && !filters.photoBacks) || notes.isEmpty())return ordinary
        val hits=mutableListOf<RecordHit>()
        for(note in notes.groupPhotoBacks()) {
            val key=note.recordKeys.singleOrNull() ?: continue
            val record=recordsByKey[key] ?: continue
            val other=words.filterNot { note.note.contains(it,true) }
            if(!filters.photoBacks && other.size==words.size)continue
            // A photo can only complete the search for its own record. Never rescan the
            // full journal for each matching photo back.
            val row=matchingRows(listOf(record),other,filters,photos,category).singleOrNull() ?: continue
            val ref=photos.resolveBookmark(allMedia[key].orEmpty(),note.sourcePhotoKey ?: continue) ?: continue
            val prefix=if(filters.photoBacks)"" else "照片背面 · "
            hits+=row.copy(snippet=prefix+note.note.searchExcerpt(words,before=16,limit=120),
                words=(row.words+words).distinct(),previewRef=ref,backId=note.id,focus=null)
        }
        if(hits.isEmpty())return ordinary
        return (ordinary+hits).sortedWith(compareBy(personRecordOrder.reversed()) { it.record })
    }
    fun search(query: String, filters:SearchFilters=SearchFilters(),photos:LocalPhotos?=null,category:RecordKind?=null):List<RecordHit> =
        if(filters.photoBacks)emptyList() else matchingRows(records,tokens(query),filters,photos,category)

    private fun tokens(query: String): List<String> {
        val terms = recordSearchWords(query)
        // A full name containing spaces should work as a single person filter.
        return buildList {
            var i = 0
            while (i < terms.size) {
                val end = (minOf(terms.size, i + maxNameParts) downTo i + 2).firstOrNull { terms.subList(i, it).joinToString(" ").lowercase() in owners } ?: (i + 1)
                add(terms.subList(i, end).joinToString(" "))
                i = end
            }
        }.distinct()
    }
    private fun matchingRows(records: List<PersonRecord>, tokens: List<String>, filters: SearchFilters,
        photos: LocalPhotos?, category: RecordKind?): List<RecordHit> {
        val literal = tokens.filter { it.lowercase() !in owners }
        val dates = literal.associateWith { DateTerm.parse(it) }
        val names = tokens.mapNotNull { owners[it.lowercase()] }
        return records.mapNotNull { record ->
            if(category!=null && record.type!=category.label)return@mapNotNull null
            val weather=weatherCodes[record.key]
            if(!filters.matchesWeather(weather))return@mapNotNull null
            if(!filters.accepts(record.date))return@mapNotNull null
            if(filters.moods.isNotEmpty() && moods[record.key].orEmpty().none { it in filters.moods })return@mapNotNull null
            val later=comments[record.key].orEmpty()
            val required=filters.required
            if(AttachmentFilter.Comment in required && later.isEmpty())return@mapNotNull null
            if(AttachmentFilter.Chat in required && passages[record.key]?.any{it.message>=0}!=true)return@mapNotNull null
            if(required.any{it!=AttachmentFilter.Chat && it!=AttachmentFilter.Comment}) {
                if(photos==null)return@mapNotNull null
                val types=mediaCache.getOrPut(record.key) {
                    allMedia[record.key].orEmpty().mapNotNull { ref -> runCatching {
                        if(photos.isImage(ref))AttachmentFilter.Photo
                        else when(inspectMedia(photos.readableFile(ref))?.kind) {
                            MediaKind.Audio->AttachmentFilter.Audio
                            MediaKind.Video->AttachmentFilter.Video
                            else->null
                        }
                    }.getOrNull() }.toSet()
                }
                if(required.any{it!=AttachmentFilter.Chat && it!=AttachmentFilter.Comment && it !in types})return@mapNotNull null
            }
            val place = places[record.key].orEmpty()
            if (literal.any { dates[it]?.matches(record.date)!=true && !record.body.contains(it, true) &&
                later.none { c->c.text.contains(it,true) } && !place.contains(it,true) && !record.type.contains(it,true) &&
                !beverage[record.key].orEmpty().contains(it,true) && !DiaryWeather.label(weather).contains(it,true)
            }) return@mapNotNull null
            val linked = names.map { candidates -> candidates.filter { p -> links[p.id]?.contains(record.key) == true || (record.key !in p.excluded && (p.aliases+p.name).any { n-> n.isNotBlank() && owners[n.trim().lowercase()]?.size==1 && later.any{it.text.contains(n,true)} }) } }
            if (linked.any { it.isEmpty() }) return@mapNotNull null
            val people = linked.flatten().distinctBy { it.id }
            val groups = literal.map { listOf(it) } + linked.map { matches ->
                matches.flatMap { listOf(it.name) + it.aliases }.map(String::trim).filter(String::isNotEmpty).distinct()
            }
            val words = groups.flatten().distinct()
            val blocks = (passages[record.key] ?: listOf(Passage(record.body, -1),Passage(beverage[record.key].orEmpty(),-1))) + later.mapIndexed {i,c->Passage(c.text,-2,i)}
            val match = bestExcerpt(blocks, groups, literal.size)
            val associated = people.filter { p -> (p.aliases + p.name).none { record.body.contains(it, true) } }.map { it.name }
            val focus = match?.second?.let { hit ->
                if (hit.piece != -2) hit else later.getOrNull(hit.message)?.let { comment ->
                    hit.copy(commentTarget = CommentTarget(record.key, comment.id))
                }
            } ?: words.firstOrNull { place.contains(it, true) }?.let { SearchFocus(-1, 0, it) }
            val refs=allMedia[record.key].orEmpty()
            val excerpt=if(focus?.piece == -2)"评论 · "+match?.first else match?.first ?: record.body.trim().take(80)
            RecordHit(record, place, excerpt.ifBlank { if(refs.isNotEmpty()) refs.size.toString()+" 个附件" else "" },
                words, focus, associated,clocks.getValue(record.key),moods[record.key].orEmpty(),refs.firstOrNull(),weather)
        }
    }
}

private val sentence = Regex("""[^。！？!?\r\n]+[。！？!?]*""")

private fun bestExcerpt(blocks: List<Passage>, groups: List<List<String>>, literalCount: Int): Pair<String, SearchFocus>? {
    if (groups.isEmpty()) return null
    val words = groups.flatten().distinct()
    val maxScore = groups.size * (literalCount + 1) + literalCount
    var best: Pair<String, SearchFocus>? = null
    var score = 0
    for (block in blocks) {
        for (line in sentence.findAll(block.text)) {
            for (word in words) {
                val at = line.value.indexOf(word, ignoreCase = true)
                if (at < 0) continue
                var start = (at - 12).coerceAtLeast(0)
                var end = (at + maxOf(36, word.length)).coerceAtMost(line.value.length)
                if (start > 0 && line.value[start].isLowSurrogate()) start--
                if (end < line.value.length && line.value[end].isLowSurrogate()) end++
                val excerpt = line.value.substring(start, end)
                var visible = 0
                groups.forEachIndexed { index, alternatives ->
                    if (alternatives.any { excerpt.contains(it, true) }) visible += literalCount + 1 + (if (index < literalCount) 1 else 0)
                }
                if (visible <= score) continue
                score = visible
                val snippet = (if (start > 0) "…" else "") + excerpt.trim() + (if (end < line.value.length) "…" else "")
                best = snippet to SearchFocus(block.piece, line.range.first + at, word, block.message)
                if (score == maxScore) return best
            }
        }
    }
    return best
}
