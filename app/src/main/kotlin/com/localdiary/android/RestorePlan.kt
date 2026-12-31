package com.localdiary.android

import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile

internal fun versionOf(text:String)=text.byteInputStream().contentHash()
internal fun restoreCopyId(key: String, seed: String, index: Int) =
    UUID.nameUUIDFromBytes("journal/$key/$seed/$index".toByteArray()).toString()

internal class RestorePlan(
    private val zip:ZipFile, private val photos:LocalPhotos, val applying:Boolean,
    private val choices:Map<String,RestoreDecision>,val differences:MutableList<DiaryConflict>,
    val retired:MutableSet<String>
) {
    private val hashes=mutableMapOf<String,String>()
    val links=mutableMapOf<String,String>()
    var skipped=0
    fun incoming(path:String)=hashes.getOrPut("in/$path"){
        zip.getInputStream(requireNotNull(zip.getEntry(path))).contentHash()
    }
    fun local(ref:String)=hashes.getOrPut("out/$ref"){
        val f=photos.original(ref)
        if(f.isFile) f.inputStream().contentHash() else "missing:$ref"
    }
    fun link(key:String)=links[key]?:key
    fun hasDecision(key: String) = key in choices
    // A deterministic copy id lets a second restore detect the copy, even after an earlier copy was edited.
    suspend fun target(key:String,id:String,label:String,original:String?,incoming:String,localText:String,
        incomingText:String,day:LocalDate?=null,allowCopy:Boolean=true,copyPrefix:String="",
        supplement:Boolean=false,copySeed:()->String={incoming},separateWhenCopied:String?=null,
        reservedIds:Set<String> = emptySet(),linkedReply:Boolean=false,version:suspend (String)->String?):String? {
        if(original==null)return id
        if(original==incoming){skipped++;return null}
        var copy=""
        if(allowCopy){
            // Preserve the sequence of IDs allocated by earlier releases. Compare the
            // full current revision below even when two records share a legacy seed.
            val seed=copySeed()
            var n=0
            while(true){
                copy=copyPrefix+restoreCopyId(key,seed,n++)
                if(copy in reservedIds)continue
                val saved=version(copy)?:break
                if(saved==incoming){links[key]=key.substringBefore('/')+"/"+copy;skipped++;return null}
            }
        }
        // Only fill missing fields if the archive was not already kept as a copy.
        if(supplement)return id
        if(!applying){
            differences+=DiaryConflict(key,original,incoming,localText,incomingText,day?:LocalDate.now(),label,
                caption=listOfNotNull(label.substringBefore(" · "),day?.format(searchDate)).joinToString(" · "),allowCopy=allowCopy,
                separateWhenCopied=separateWhenCopied,linkedReply=linkedReply)
            return null
        }
        val choice=choices[key]
        require(choice!=null && choice.localVersion==original && choice.backupVersion==incoming){"内容已变化，请重新预览备份"}
        return when(choice.choice){
            RestoreChoice.Local->{skipped++;null}
            RestoreChoice.Backup->id
            RestoreChoice.Both->{require(allowCopy);links[key]=key.substringBefore('/')+"/"+copy;copy}
        }
    }
}

internal fun Thought.summaryForRestore()=listOf(thoughtTime(this).format(java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm")),
    foodDetails.shopName,foodDetails.drinkName,foodDetails.drinkTemperature?.label.orEmpty(),foodDetails.drinkSugar?.label.orEmpty(),foodDetails.nextOrder,if(isFood&&foodDetails.recordedKind==FoodKind.Drink)foodDetails.typeOfDrink.label else "",
    text.take(96),placeName.orEmpty(),thoughtMood(mood)?.label.orEmpty(),comments.lastOrNull()?.text?.take(50).orEmpty(),
    if(photos.isEmpty())"" else "${photos.size} 个附件").filter{it.isNotBlank()}.joinToString(" · ")

internal fun Thought.revision(refs:List<String>)=backupSignatures(emptyList(),listOf(copy(photos=refs))).values.single()
internal fun Thought.legacyCopySeed(refs:List<String>)=
    backupSignatures(emptyList(),listOf(copy(photos=refs)),legacyThoughtCopyIds=true).values.single()
internal fun Thought.canSupplement(incoming:Thought):Boolean {
    val d=foodDetails
    val next=incoming.foodDetails
    if(copy(photos=emptyList(),comments=emptyList(),foodDetails=d.copy(nextOrder="",drinkCategory=null,drinkTemperature=null,drinkSugar=null))!=
        incoming.copy(photos=emptyList(),comments=emptyList(),foodDetails=next.copy(nextOrder="",drinkCategory=null,drinkTemperature=null,drinkSugar=null)))return false
    return incoming.comments.containsAll(comments) && (d.nextOrder.isEmpty()||d.nextOrder==next.nextOrder) &&
        (d.drinkCategory==null||d.drinkCategory==next.drinkCategory) &&
        (d.drinkSugar==null||d.drinkSugar==next.drinkSugar) &&
        (d.drinkTemperature==null||d.drinkTemperature==next.drinkTemperature)
}
