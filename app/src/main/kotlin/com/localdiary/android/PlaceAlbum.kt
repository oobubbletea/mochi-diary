package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import com.localdiary.android.data.Person
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.*

internal fun metAt(rows:List<MapRecord>,people:List<Person>):List<Person> {
    val keys=rows.mapTo(hashSetOf()) { it.kind.name.lowercase()+"/"+it.id }
    return people.filter { person -> person.meetings.any {it in keys} }
}
internal data class PlacePrint(val ref:String,val source:MapRecord)
internal suspend fun placePrints(rows:List<MapRecord>,photos:LocalPhotos)=withContext(Dispatchers.IO) {
    val seen=hashSetOf<String>()
    buildList {
        for(row in rows.sortedWith(compareBy<MapRecord>{it.date}.thenBy{it.createdAt}))
            for(ref in row.photos) {
                ensureActive()
                if(seen.add(ref) && photos.hasAlbumImage(ref))add(PlacePrint(ref,row))
            }
    }
}

@Composable internal fun PlaceAlbum(rows:List<MapRecord>,photos:LocalPhotos,close:()->Unit,open:(MapRecord)->Unit) {
    val prints by produceState<List<PlacePrint>?>(null,rows){value=placePrints(rows,photos)}
    var viewing by rememberSaveable {mutableStateOf<String?>(null)}
    val jump=LocalOpenPhotoSource.current
    fun visit(photo:PlacePrint) {
        if(jump==null)open(photo.source) else jump(photo.source.id,photo.source.kind==MapKind.Diary,photo.ref)
    }
    val dao=annualDateDao()
    val people by remember(dao){dao.people()}.collectAsState(initial=emptyList())
    val friends=remember(rows,people){metAt(rows,people)}
    val earliest=remember(rows){rows.minWithOrNull(compareBy<MapRecord>{it.date}.thenBy{it.createdAt})} ?: return
    val count=remember(rows){rows.distinctBy {it.date}.size}
    var compare by rememberSaveable { mutableStateOf(false) }
    JournalPage("地点回顾",close,{if(!prints.isNullOrEmpty())TextButton({compare=true}){Text("今昔对比")}}) {
        val all=prints
        if(all==null)LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            LazyVerticalGrid(GridCells.Fixed(2),horizontalArrangement=Arrangement.spacedBy(12.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=20.dp)) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    Column(Modifier.clip(personalCard).background(Paper)) {
                        PaperScene(Stationery.Album,rows.firstNotNullOfOrNull{it.point.name.takeIf(String::isNotBlank)}?:"在这里",
                            "${count} 个记录日  ·  ${rows.size} 条记录  ·  ${all.size} 张照片")
                        Row(Modifier.fillMaxWidth().clickable {open(earliest)}.padding(16.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("第一次记录",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            Text(earliest.date.format(fullDateFormat),style=MaterialTheme.typography.labelLarge)
                            JournalIcon(JournalIcons.Forward,"查看第一次记录",Modifier.padding(start=6.dp).size(16.dp))
                        }
                    }
                }
                if(friends.isNotEmpty())item(span={GridItemSpan(maxLineSpan)}) {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("一起到过这里",style=MaterialTheme.typography.titleSmall,modifier=Modifier.padding(top=10.dp))
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            items(friends.size,key={friends[it].id}) { i ->
                                val person=friends[i]
                                Column(Modifier.width(66.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                    MochiAvatar(AvatarLook.decode(person.avatar),Modifier.size(58.dp))
                                    Text(person.name,style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                if(all.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {
                    JournalEmptyState("还没有照片","",JournalIcons.Photo)
                }
                else item(span={GridItemSpan(maxLineSpan)}) {
                    Text("在这里拍过",style=MaterialTheme.typography.titleSmall,modifier=Modifier.padding(top=10.dp))
                }
                items(all,key={ it.ref }){photo->
                        Column {
                            Box(Modifier.fillMaxWidth().aspectRatio(.8f).clip(personalCard).background(Paper).clickable {viewing=photo.ref},contentAlignment=Alignment.Center) {
                                PhotoThumbnail(photos,photo.ref,Modifier.fillMaxSize(),usePhotoAspect=true)
                            }
                            Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { visit(photo) }.padding(horizontal=6.dp,vertical=10.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                JournalIcon(photo.source.kind.icon,photo.source.kind.label,Modifier.size(16.dp))
                                Text(photo.source.date.compactDate(),Modifier.weight(1f).padding(start=6.dp),style=MaterialTheme.typography.labelMedium)
                                JournalIcon(JournalIcons.Forward,"打开原记录",Modifier.size(16.dp),tint=SecondaryInk)
                            }
                        }
                }
            }
            if(compare)PhotoCompare(photos,preferred=all.map {it.ref},
                owners=all.associate { it.ref to it.source.kind.name.lowercase()+"/"+it.source.id }){compare=false}
            viewing?.let{ref->PhotoViewer(photos,ref,all.map{it.ref},
                ownerOf={selected->all.find{it.ref==selected}?.source?.let{it.kind.name.lowercase()+"/"+it.id}},
                onSource={ selected->
                viewing=null
                all.find { it.ref==selected }?.let(::visit)
            }){viewing=null}}
        }
    }
}
