package com.localdiary.android

import android.os.Bundle
import android.webkit.*
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*

// Only this one in-memory route has a response. No file access, scripts or network.
private const val previewUrl="https://diary.invalid/preview.html"
@Composable private fun StoryView(story:StoryFile) {
    AndroidView(factory={ctx->
        WebView(ctx).apply {
            contentDescription="网页正文"
            settings.apply {
                javaScriptEnabled=false
                allowFileAccess=false
                allowContentAccess=false
                blockNetworkLoads=true
                cacheMode=WebSettings.LOAD_NO_CACHE
            }
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=
                    request.url.toString().substringBefore('#')!=previewUrl
                override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse {
                    if(request.isForMainFrame && request.url.toString()==previewUrl && story.available())
                        return WebResourceResponse("text/html","utf-8",200,"OK",mapOf("Cache-Control" to "no-store"),
                            runCatching{story.file.inputStream()}.getOrNull())
                    return WebResourceResponse("text/plain","utf-8",null)
                }
            }
            loadUrl(previewUrl)
        }
    // WebView's background can otherwise cover the surrounding toolbar,
    // leaving invisible Back, Save and Share actions above the document.
    },modifier=Modifier.fillMaxSize().clipToBounds(),onRelease={it.stopLoading();it.destroy()})
}

@Composable private fun StoryPreview(story:StoryFile,source:StorySource?,changed:()->Unit,back:()->Unit) {
    DisposableEffect(story.file){
        val claim=CacheUse(story.file)
        onDispose{claim.close()}
    }
    val ctx=LocalContext.current
    val app=ctx.applicationContext as DiaryApplication
    val export=LocalDocumentExport.current
    val busy=export.busy
    val scope=rememberCoroutineScope()
    val latest by rememberUpdatedState(source)
    var checked by remember(story){mutableStateOf<StorySource?>(null)}
    var sending by remember(story){mutableStateOf(false)}
    // The selection can change while HTML is being generated or while a
    // restored preview is open. Keep both actions disabled during a rescan.
    LaunchedEffect(story,source){
        if(source!=null){
            if(source.matches(story,app.photos))checked=source else changed()
        }
    }
    val ready=!busy && !sending && source!=null && checked===source
    fun publish(action:()->Unit){
        if(!ready || sending)return
        sending=true
        scope.launch {
            try {
                val valid=source.matches(story,app.photos)
                if(latest===source && !export.busy){
                    if(valid)action() else changed()
                }
            } finally {sending=false}
        }
    }
    fun notice(message:String)=android.widget.Toast.makeText(ctx,message,android.widget.Toast.LENGTH_SHORT).show()
    JournalPage("网页预览",back,actions={
        Row {
            IconButton({publish{export.saveFile("小记.html","text/html",story.file)}},
                enabled=ready){JournalIcon(JournalIcons.Download,"保存 HTML 文件")}
            IconButton({publish{
                try{ctx.startActivity(app.sendStory(story));story.shared=true}
                catch(_:Exception){notice("请先保存网页，再从文件管理器发送")}
            }},enabled=ready){JournalIcon(JournalIcons.Share,"分享 HTML 文件")}
        }
    },canDismiss=!busy) {
        if(source==null || checked!==source){
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
            return@JournalPage
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
            QuietText("${story.records} 条记录　·　${story.photos} 张照片　·　${story.bytes.space()}")
            val skipped=story.skipped
            if(story.missing>0 || skipped>0)Text(listOfNotNull(
                if(story.missing>0)"已略过 ${story.missing} 个非图片或不可用附件" else null,
                if(skipped>0)"$skipped 条记录没有可分享内容" else null).joinToString("，"),
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
        }
        StoryView(story)
    }
}

@Composable private fun StorySwitch(label:String,on:Boolean,count:String?=null,set:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clickable{set(!on)}.padding(horizontal=16.dp,vertical=3.dp),
        verticalAlignment=Alignment.CenterVertically){
        FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(label,Modifier.align(Alignment.CenterVertically),style=MaterialTheme.typography.bodyLarge)
            if(count!=null)Text(count,Modifier.align(Alignment.CenterVertically),
                style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        }
        JournalToggle(on,set)
    }
}

@Composable private fun StoryExcerptRow(row:RevisitRecord,cut:StoryExcerpt?,set:(StoryExcerpt?)->Unit){
    var picking by rememberSaveable(row.source.key){mutableStateOf(false)}
    val text by key(row) { produceState<String?>(null) {
        value=withContext(Dispatchers.Default){row.storyProse()}
    } }
    val original=text ?: return
    if(original.isBlank() && cut==null)return
    val changed=remember(original,cut){cut!=null && cut.version!=versionOf(original)}
    PanelRule()
    FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp),
        verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.SpaceBetween){
        if(cut!=null)Text(if(changed)"原文已变" else "仅分享所选正文",
            Modifier.align(Alignment.CenterVertically),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        FlowRow(verticalArrangement=Arrangement.Center){
            if(original.isNotBlank())TextButton({picking=true}){
                JournalIcon(JournalIcons.Pencil,null,Modifier.size(16.dp),tint=DateAccent)
                Spacer(Modifier.width(6.dp))
                Text(if(cut==null)"选句选段" else "重选摘录",color=DateAccent)
            }
            if(cut!=null)TextButton({set(null)}){Text("恢复全文")}
        }
    }
    if(picking && original.isNotBlank())ExcerptPicker(original,
        if(changed)emptyList() else cut?.ranges.orEmpty(),{picking=false}) { ranges->
        set(original.storyExcerpt(ranges))
        picking=false
    }
}

@Composable private fun StoryPhotoStrip(
    app:DiaryApplication,strip:LazyListState,index:StoryChoiceIndex,
    selection:StoryPhotoSelection,form:StoryChoices,update:(StoryChoices)->Unit
) {
    val choices=selection.choices
    val byRef=remember(choices){choices.associateBy{it.ref}}
    // A swipe only changes the page. Keep undo for this scan, not for a
    // particular slide. Any manual edit supersedes the single-photo action.
    var undo by remember(index){mutableStateOf<StoryPhotoUndo?>(null)}
    fun toggle(choice:StoryPhotoChoice){
        undo=null
        update(form.toggle(choice,selected=choice.ref in selection.hidden))
    }
    val peek=rememberPhotoPreview(app.photos,control={ref->
        val choice=byRef[ref]
        PreviewCheck(choice!=null && ref !in selection.hidden,enabled=choice!=null){
            if(choice!=null)toggle(choice)
        }
    },footer={ref->
        val choice=byRef[ref]
        val restore=undo?.restore(form)
        val onlyHere=selection.includedCount==1 && ref !in selection.hidden
        FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp).heightIn(min=56.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.Center) {
            Text("已选 ${selection.includedCount} 张",Modifier.align(Alignment.CenterVertically).padding(horizontal=4.dp),
                style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
            if(restore!=null) {
                TextButton({
                    undo=null
                    update(restore)
                },modifier=Modifier.align(Alignment.CenterVertically)){
                    JournalIcon(JournalIcons.Undo,null,Modifier.size(16.dp),tint=DateAccent)
                    Spacer(Modifier.width(5.dp))
                    Text("撤销单选")
                }
            }
            if(choice!=null && choice.uncertainSources.isEmpty() && choices.size>1 && !onlyHere) {
                TextButton({
                    val next=form.onlyPhoto(index,choice)
                    undo=StoryPhotoUndo(form,next)
                    update(next)
                },modifier=Modifier.align(Alignment.CenterVertically)){Text("只选这张")}
            }
        }
    },available={it in byRef}){choices.map{it.ref}}
    LazyRow(state=strip,contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
        itemsIndexed(choices,key={_,choice->choice.ref}){i,choice->
            val active=choice.ref !in selection.hidden
            val label="照片 ${i+1}"
            Box(Modifier.size(88.dp).clip(RoundedCornerShape(14.dp))
                .semantics {contentDescription=label;selected=active}
                .clickable{toggle(choice)}){
                PhotoThumbnail(app.photos,choice.ref,Modifier.fillMaxSize())
                if(!active)Box(Modifier.fillMaxSize().background(Paper.copy(alpha=.75f)))
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)){JournalSelectionMark(active)}
                PhotoPreviewButton(label){peek(choice.ref)}
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun StoryShare(rows:List<RevisitRecord>,topic:String?=null,topicId:String?=topic,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val scope=rememberCoroutineScope()
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val index=remember(rows,topicId){StoryChoiceIndex(rows,topicId)}
    var form by rememberStoryChoices(index)
    val reviewed=form
    // Own both positions outside the dialog so a temporarily removed page
    // keeps its place, including while the photo strip is being rescanned.
    val list=rememberLazyListState()
    val photoStrip=rememberLazyListState()
    var busy by remember {mutableStateOf(false)}
    val activity=LocalActivity.current
    val storySaver=remember(app){Saver<StoryFile?,Bundle>(
        save={it?.previewState()}, restore={app.restoreStory(it)}
    )}
    var preview by rememberSaveable(stateSaver=storySaver){mutableStateOf<StoryFile?>(null)}
    var problem by remember {mutableStateOf<String?>(null)}
    val excluded=remember(rows,form.picked){form.picked.storyExclusions(rows)}
    val filter=remember(excluded,form.quotes,form.excerpts){
        StoryOptions(quotes=form.quotes,excluded=excluded,excerpts=form.excerpts)
    }
    val selected=remember(rows,excluded){ rows.filterNot{it.source.key in excluded} }
    val full=remember(selected,form.excerpts){selected.filterNot{it.source.key in form.excerpts}}
    fun setCut(id:String,cut:StoryExcerpt?){
        if(busy)return
        form=form.copy(excerpts=if(cut==null)form.excerpts-id else form.excerpts+(id to cut))
        problem=null
    }
    val unavailable=form.unavailable || (topic==null && selected.isEmpty())
    val containsChats=remember(full){full.any{it.chats.isNotEmpty()}}
    val containsQuotes=remember(full,filter){
        val allowed=filter.copy(quotes=true)
        full.any { row->
            val diary=row.diary ?: return@any false
            if("<!-- diary-moment:" !in diary.markdown)return@any false
            val layout=diary.storyLayout() ?: return@any false
            layout.pieces().any{it is DiaryPiece.Moment && allowed.includes(it)}
        }
    }
    val scan=remember(rows,filter){Any()}
    val pictures by key(scan){produceState<List<StoryPhotoChoice>?>(null) {
        val available=app.photos.storyPhotoChoices(rows,filter)
        form=form.afterPhotoScan(available)
        value=available
    }}
    val selection=remember(pictures,index,form.omitted,form.knownPhotos){
        StoryPhotoSelection(pictures.orEmpty(),form.hidden(index,pictures.orEmpty()))
    }
    val choices=selection.choices
    DisposableEffect(activity){
        onDispose { if(activity?.isChangingConfigurations!=true)preview?.discard() }
    }
    val review=remember(filter,form.chats,form.words){
        StoryRowReview(filter.copy(chats=form.chats,maskedWords=form.words))
    }
    fun currentSource()=StorySource(rows,reviewed.options(excluded,selection),
        if(topic==null)null else reviewed.title.trim(),index.owner)
    fun build(){
        // A just-tapped checkbox may have changed before the new scan starts.
        if(busy || unavailable || form!==reviewed || pictures==null || selected.isEmpty())return
        focus.clearFocus()
        problem=null
        busy=true
        val source=currentSource()
        scope.launch {
            try{preview=app.storyHtml(source)}
            catch(e:CancellationException){throw e}
            catch(_:StaleStoryExcerpt){problem="摘录对应的原文已变化，请重新选段"}
            catch(_:EmptyStory){problem="没有可分享的内容，请换一下选择"}
            catch(_:LargeStory){problem="文件超过 18 MB，请选轻量画质或减少照片"}
            catch(_:Exception){problem="暂时无法生成网页，请重试"}
            finally{busy=false}
        }
    }
    PanelPage("分享网页",close,actions={
        RaisedIconAction({build()},enabled=!unavailable && selected.isNotEmpty() && !busy && pictures!=null){
            JournalIcon(JournalIcons.Preview,"预览",Modifier.size(22.dp))
        }
    }) {
        if(unavailable){
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("未能恢复分享选择",style=MaterialTheme.typography.titleMedium)
                QuietText("请重新核对要分享的内容和需要遮住的文字。")
                TextButton({
                    preview?.discard()
                    preview=null
                    form=index.review()
                    scope.launch{list.scrollToItem(0)}
                },enabled=rows.isNotEmpty()){Text(if(topic==null)"重新核对这条记录" else "重新选择")}
            }
            return@PanelPage
        }
        if(busy){
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
            return@PanelPage
        }
        problem?.let{ Text(it,Modifier.padding(10.dp),color=MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.fillMaxSize(),state=list,verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(vertical=10.dp)){
            item {
                PanelCard {
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        Image(painterResource(R.drawable.drink_booth_mail),null,Modifier.size(60.dp))
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text("离线网页",style=MaterialTheme.typography.titleMedium)
                            QuietText("本机生成 HTML 文件，用浏览器打开")
                        }
                    }
                    if(topic==null)selected.singleOrNull()?.let { row->
                        val id=row.source.key
                        StoryExcerptRow(row,form.excerpts[id]){setCut(id,it)}
                    }
                    if(topic!=null) {
                        PanelRule()
                        Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                            RecordInput(form.title,{form=form.copy(title=it)},"网页标题（选填）",Modifier.weight(1f).padding(vertical=16.dp),maxLines=1)
                            TextButton({form=form.copy(title=topic)}){Text("用专题名")}
                        }
                    }
                }
            }
            item {
                PanelCard {
                    StorySwitch("显示日期",form.dates){form=form.copy(dates=it)}
                    if(containsChats)StorySwitch("附上对话",form.chats){form=form.copy(chats=it)}
                    if(containsQuotes)StorySwitch("附上插入的记录",form.quotes){form=form.copy(quotes=it)}
                    if(choices.isNotEmpty()) {
                        val count=if(form.images)"${selection.includedCount} / ${choices.size} 张" else null
                        StorySwitch("附上照片",form.images,count){form=form.copy(images=it)}
                        if(form.images){
                            key(scan){
                                StoryPhotoStrip(app,photoStrip,index,selection,reviewed) {
                                    if(!busy && form===reviewed)form=it
                                }
                            }
                            StorySwitch("轻量画质",form.compact){form=form.copy(compact=it)}
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                PanelCard {
                    ShareWordsField(form.words){form=form.copy(words=it)}
                }
                Text("不附带定位、拍摄信息、评论、录音和视频。正文和引用中的地名会保留，遮字不会修改照片。",
                    Modifier.padding(horizontal=12.dp,vertical=10.dp),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
            }
            if(topic!=null) {
                stickyHeader(key="story-selection") {
                    val pinned by remember(list){derivedStateOf{list.firstVisibleItemIndex>=2}}
                    Row(Modifier.fillMaxWidth().background(Paper),verticalAlignment=Alignment.CenterVertically){
                        Row(Modifier.weight(1f).clip(personalCard)
                            .clickable(enabled=pinned,role=Role.Button,onClickLabel="回到分享设置"){scope.launch{list.scrollToItem(0)}}
                            .heightIn(min=48.dp).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically){
                            Text("已选 ${selected.size} / ${rows.size} 条",Modifier.weight(1f,fill=false),style=MaterialTheme.typography.titleSmall)
                            if(pinned)JournalIcon(JournalIcons.Chevron,"回到分享设置",Modifier.padding(start=6.dp).size(16.dp).rotate(180f))
                        }
                        TextButton({form=form.copy(picked=form.picked.setStoryRows(index.records,selected=selected.size!=rows.size))}){
                            Text(if(selected.size==rows.size)"全不选" else "全选")
                        }
                    }
                }
                items(rows,key={it.source.key}){record->
                    val id=record.source.key
                    val active=id !in excluded
                    PanelCard(Modifier.clip(personalCard).semantics{this.selected=active}
                        .clickable{form=form.copy(picked=form.picked.setStoryRows(listOf(id),selected=!active))}) {
                        // Never flash the last unmasked result while a long entry
                        // is being read again. Only visible rows are projected.
                        val request=remember(review,record){Any()}
                        val excerpt by key(request){
                            produceState("…"){
                                value=withContext(Dispatchers.Default){review.body(record)}
                            }
                        }
                        val cut=form.excerpts[id]
                        val covers=remember(record.photos,active,selection,form.images,cut){
                            if(active && form.images && cut==null)record.photos.filter{it in selection.included} else emptyList()
                        }
                        val body=excerpt.ifBlank {
                            when {
                                covers.isNotEmpty() -> "照片记录"
                                !active && record.photos.isNotEmpty() -> "照片记录"
                                !active -> "未选择"
                                pictures==null -> "…"
                                else -> "没有可分享的内容"
                            }
                        }
                        val summary=record.copy(source=record.source.copy(body=body),photos=covers)
                        TopicRecordPreview(summary,showDate=form.dates) {
                            JournalSelectionMark(active)
                        }
                        if(active)StoryExcerptRow(record,cut){setCut(id,it)}
                    }
                }
            }
        }
        preview?.let { story ->
            val current=remember(index,reviewed,selection,pictures==null){
                if(pictures==null)null else currentSource()
            }
            fun dismissPreview(){
                story.discard()
                preview=null
            }
            StoryPreview(story,current,changed={
                problem=if(story.available())"分享内容已变化，请核对后重新预览" else "网页预览已失效，请重新预览"
                dismissPreview()
            },back=::dismissPreview)
        }
    }
}
