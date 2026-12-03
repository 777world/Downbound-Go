package com.downbound.mobile

import androidx.core.content.edit

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AVQuickPanel(raw: String, dismiss: () -> Unit, onQueued: () -> Unit) {
    if(TorrentInput.isLink(raw) || raw.startsWith("content://")) { TorrentPanel(raw,dismiss,onQueued);return }
    val context = LocalContext.current
    val density=androidx.compose.ui.platform.LocalDensity.current
    val windowHeight=with(density){LocalWindowInfo.current.containerSize.height.toDp()}
    val compact=windowHeight<540.dp || density.fontScale>=1.5f
    val panelMaxHeight = (windowHeight - 88.dp).coerceAtLeast(200.dp)
    val repo = remember { DownloadRepository(context) }
    var analysis by remember(raw) { mutableStateOf<AVAnalysis?>(null) }
    var error by remember(raw) { mutableStateOf<String?>(null) }
    var loading by remember(raw) { mutableStateOf(true) }
    var activeEngine by remember(raw) { mutableStateOf("AV Engine") }
    val provider = remember(raw) { classifyLink(AVEngine.normalize(raw))?.provider }
    var pageImages by remember(raw) { mutableStateOf(false) }
    var mode by remember(raw) { mutableStateOf(AVEnginePolicy.effective(AVPreferences.mode(context),provider)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var filter by remember { mutableStateOf("All") }
    var selected by remember(raw) { mutableStateOf(setOf<Int>()) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var requestNumber by remember(raw) { mutableIntStateOf(0) }
    var lastNative by remember(raw) { mutableStateOf<AVAnalysis?>(null) }
    val currentMode by rememberUpdatedState(mode)
    val currentPageImages by rememberUpdatedState(pageImages)
    val currentRequest by rememberUpdatedState(requestNumber)
    fun switchTo(choice:EngineMode) {
        if(submitting || choice==mode)return
        loading=true;error=null;analysis=null;selected=emptySet()
        activeEngine=if(choice==EngineMode.YTDLP)"yt-dlp" else "AV Engine"
        mode=choice;requestNumber++
    }
    LaunchedEffect(Unit) {
        if(android.os.Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
           !context.getSharedPreferences("downbound_preferences",0).getBoolean("notification_prompted",false)) {
            context.getSharedPreferences("downbound_preferences",0).edit { putBoolean("notification_prompted",true) }
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(raw,mode,requestNumber,pageImages) {
        loading=true; error=null; analysis=null; selected=emptySet(); filter="All"; activeEngine=when(mode){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine";EngineMode.YTDLP->"yt-dlp"}
        val requestedMode = mode
        val requestedImages = pageImages
        if(requestedImages)activeEngine="AV Engine"
        val requestedNumber = requestNumber
        val handoff = lastNative
        try {
            val result = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                if(requestedImages) AVPageImages.inspect(AVEngine.normalize(raw))
                else AVEngine.inspect(context.applicationContext,raw,requestedMode,handoff,requestedNumber>0) { engine ->
                    scope.launch { if(currentMode==requestedMode && currentRequest==requestedNumber && currentPageImages==requestedImages) activeEngine=engine }
                }
            }
            if(currentMode!=requestedMode || currentRequest!=requestedNumber || currentPageImages!=requestedImages)return@LaunchedEffect
            if(!requestedImages && result.engine=="AV Engine")lastNative=result
            analysis = result
            selected = if((requestedImages || provider=="Direct link") && result.items.size>1)emptySet() else result.items.indices.toSet()

        } catch(e: kotlinx.coroutines.CancellationException) { throw e }
        catch(e: LinkageError) {
            android.util.Log.e("AVEngine","Extractor runtime linkage failure",e)
            if(currentMode==requestedMode && currentRequest==requestedNumber && currentPageImages==requestedImages) error="The selected engine could not start on this device."
        }
        catch(e: Exception) {
            android.util.Log.w("AVEngine","Analysis failed: "+e.javaClass.simpleName+" / "+AVFailure.message(e))
            if(currentMode==requestedMode && currentRequest==requestedNumber && currentPageImages==requestedImages) error=AVFailure.message(e)
        }
        finally { if(currentMode==requestedMode && currentRequest==requestedNumber && currentPageImages==requestedImages) loading = false }
    }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = MaterialTheme.colorScheme.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max=panelMaxHeight).padding(horizontal=20.dp).navigationBarsPadding().padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            val headerContent: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            GoSheetHeader("Quick download",dismiss,enabled=!submitting)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                PlatformMark(provider ?: "Direct link")
                Spacer(Modifier.width(6.dp))
                Text(analysis?.engine ?: activeEngine,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                EngineModeChoice(tr("Video & media"),!pageImages,Modifier.weight(1f),!submitting) {
                    if(pageImages){analysis=null;error=null;loading=true;selected=emptySet();pageImages=false;requestNumber++}
                }
                EngineModeChoice(tr("Page images"),pageImages,Modifier.weight(1f),!submitting) {
                    if(!pageImages){analysis=null;error=null;loading=true;selected=emptySet();pageImages=true;requestNumber++}
                }
            }
            if(pageImages) Text(tr("Supported images published on this page. Select what to save; files are checked during download."),
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(!pageImages) {
                var engineMenu by remember { mutableStateOf(false) }
                val modeLabel=when(mode){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine";EngineMode.YTDLP->"yt-dlp"}
                Box {
                    Surface(onClick={engineMenu=true},enabled=!submitting,shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.background) {
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(tr("Engine"),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            Text(tr(modeLabel),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    DropdownMenu(expanded=engineMenu,onDismissRequest={engineMenu=false}) {
                        EngineMode.values().filter{provider!="YouTube" || it!=EngineMode.NATIVE}.forEach { choice ->
                            val label=when(choice){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine";EngineMode.YTDLP->"yt-dlp"}
                            DropdownMenuItem(text={Text(tr(label))},leadingIcon={RadioButton(selected=choice==mode,onClick=null)},
                                onClick={engineMenu=false;switchTo(choice)})
                        }
                    }
                }
                if(provider=="YouTube" && mode==EngineMode.AUTO)Text(tr("yt-dlp finds formats; AV Transfer accelerates eligible files."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (loading) {
                Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                    Column(Modifier.weight(1f)) {
                        Text(tr("Finding available media"),style=MaterialTheme.typography.titleMedium)
                        Text(tr(if(pageImages)"Scanning page images" else "Reading video information"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick=dismiss) { Text(tr("Cancel")) }
                }
            }
            error?.let {
                Text(tr(it),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick={loading=true;error=null;requestNumber++},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)) { Text(tr("Retry")) }
                if(it.startsWith("yt-dlp runtime")) TextButton(onClick={
                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Engine diagnostic",GoRuntime.report(context)))
                }){Text(tr("Copy engine diagnostic"))}
                if(classifyLink(AVEngine.normalize(raw))?.provider=="Facebook") {
                    TextButton(onClick={
                        val clipboard=context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Source link",AVEngine.normalize(raw)))
                    }) { Text(tr("Copy source link")) }
                }
                if(!pageImages) AVEnginePolicy.alternate(mode,classifyLink(AVEngine.normalize(raw))?.provider,activeEngine,it)?.let { alternate ->
                    if(provider!="YouTube" || alternate==EngineMode.YTDLP) TextButton(onClick={switchTo(alternate)}) { Text(tr(if(alternate==EngineMode.NATIVE) "Try AV Engine" else "Try yt-dlp")) }
                }
            }
                }
            }
            if(analysis==null) Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState())) { headerContent() }
            analysis?.let { result ->
                val shown = remember(result,filter) { result.items.withIndex().filter { (_,v) ->
                    filter=="All" || (filter=="Images" && v.kind=="Image") || (filter=="Videos" && v.kind=="Video")
                } }
                val visibleIndices=remember(shown){shown.map{it.index}.toSet()}
                var showMeta by remember(result.source) { mutableStateOf(false) }
                var thumbnailMode by remember(result) { mutableStateOf(if(AVGoSettings.saveThumbnail(context))"both" else "media") }
                var audioOnly by remember(result) { mutableStateOf(AVGoSettings.audioDefault(context) && result.items.all{it.kind=="Video"}) }
                var quality by remember(result) { mutableIntStateOf(GoMediaSelection.preferredHeight(AVGoSettings.preferredHeight(context),result.qualities)) }
                var exactFormat by remember(result) { mutableStateOf<GoMediaFormat?>(null) }
                var selectedSubs by remember(result) { mutableStateOf(setOf<GoSubtitle>()) }
                var showSubtitlePicker by remember(result) { mutableStateOf(false) }
                var showQuality by remember(result) { mutableStateOf(false) }
                val hasVideo=selected.any{result.items.getOrNull(it)?.kind=="Video"}
                val thumbnails=remember(result,selected){GoThumbnail.forSelection(result,selected)}
                val effectiveThumbnailMode=if(thumbnails.isEmpty()) "media" else thumbnailMode
                var accepted by remember(result){mutableStateOf(setOf<AVMedia>())}
                var queueError by remember(result){mutableStateOf(false)}
                val downloadItems=remember(result,selected,effectiveThumbnailMode,audioOnly,quality,exactFormat,selectedSubs,accepted) {
                    GoMediaSelection.jobs(result,selected,effectiveThumbnailMode,audioOnly,quality,exactFormat,selectedSubs).filterNot{it in accepted}
                }
                val listState=rememberLazyListState()
                val hasMeta=result.tags.isNotEmpty() || result.description.isNotBlank() || result.creator.isNotBlank() || result.date.isNotBlank()
                val downloadAction: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                HorizontalDivider()
                if(queueError)Text(tr("Some items could not be queued. Retry remaining items."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                Button(enabled=downloadItems.isNotEmpty() && !submitting,onClick={

                    submitting=true;queueError=false
                    scope.launch {
                        try {
                            downloadItems.forEach{item->
                                withContext(Dispatchers.IO){repo.enqueue(item,result)}
                                accepted=accepted+item
                            }
                            onQueued()
                        } catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(e: Exception) { queueError=true }
                        finally { submitting=false }
                    }
                },modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(12.dp)) {
                    if(submitting) Text(tr("Adding to queue")) else Text(tr(if(effectiveThumbnailMode=="thumb") "Download thumbnail" else if(downloadItems.isNotEmpty() && downloadItems.all{it.kind=="Subtitle"}) "Download subtitles" else if(downloadItems.isNotEmpty() && downloadItems.all{it.audioOnly}) "Download audio" else "Download selected") + " (" + downloadItems.size + ")")
                } 
                    }
                }
                LazyColumn(
                    modifier=Modifier.fillMaxWidth().weight(1f,fill=false),
                    state=listState,
                    verticalArrangement=Arrangement.spacedBy(10.dp),
                    contentPadding=PaddingValues(bottom=12.dp)
                ) {
                    item(key="controls") { headerContent() }
                    item(key="title") {
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            val single=result.items.singleOrNull()
                            val cover=single?.thumbnail?.takeIf{!pageImages && single.kind=="Video" && AVEngine.valid(it)}
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                if(cover!=null) AsyncImage(model=remember(cover){coil.request.ImageRequest.Builder(context).data(cover).size(256,256).crossfade(false).build()},contentDescription=null,
                                    modifier=Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                    Text(result.title,style=MaterialTheme.typography.titleMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
                                    val info=listOf(result.creator.trim(),GoMediaFormats.duration(single?.durationMs?:0L)).filter{it.isNotBlank()}.joinToString(" · ")
                                    if(info.isNotBlank())Text(info,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                                }
                                IconButton(onClick={context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Title",result.title))}) {
                                    Icon(DownboundIcons.Clipboard,contentDescription=tr("Copy title"),modifier=Modifier.size(19.dp))
                                }
                            }
                            if(pageImages) {
                                Text(tr("Images found")+" Â· "+result.items.size,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(result.description.isNotBlank())Text(tr(result.description),style=MaterialTheme.typography.bodySmall)
                            }
                            if(result.items.size>1 && !pageImages) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                listOf("All","Images","Videos").filter { f -> f=="All" || result.items.any { it.kind==if(f=="Images") "Image" else "Video" } }.forEach { f ->
                                    val count=result.items.count { f=="All" || (f=="Images" && it.kind=="Image") || (f=="Videos" && it.kind=="Video") }
                                    FilterChip(selected=filter==f,onClick={filter=f},label={Text(tr(f)+" ("+count+")",style=MaterialTheme.typography.labelMedium)})
                                }
                            }
                        }
                    }
                    if(result.items.size>1) item(key="selection") {
                        Column {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(tr("Select media"),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                                TextButton(onClick={
                                    val indices=visibleIndices
                                    selected=if(selected.containsAll(indices)) selected-indices else selected+indices
                                },enabled=shown.isNotEmpty()) {
                                    Text(tr(if(selected.containsAll(visibleIndices)) "Deselect all" else "Select all"))
                                }
                            }
                            if(shown.isEmpty()) Text(tr("No items in this filter."))
                            if(selected.any { it !in visibleIndices }) Text(tr("Selection also includes items in other filters."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(if(!pageImages && result.items.singleOrNull()?.kind=="Video" && selected==setOf(0))0 else shown.size,key={pos->shown[pos].index},contentType={"media"}) { pos ->
                        val (index,item)=shown[pos]
                        Surface(modifier=Modifier.toggleable(value=index in selected,role=Role.Checkbox,enabled=!submitting,onValueChange={checked->selected=if(checked)selected+index else selected-index}),shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.background) {
                            Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(checked=index in selected,onCheckedChange=null)
                                if(item.thumbnail!=null) AsyncImage(model=remember(item.thumbnail){coil.request.ImageRequest.Builder(context).data(item.thumbnail).size(160,120).crossfade(false).build()},contentDescription=null,modifier=Modifier.size(56.dp,42.dp).clip(RoundedCornerShape(6.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(start=8.dp)) {
                                    Text(if(pageImages)item.title else if(result.items.size>1) tr(item.kind)+" "+(index+1) else tr(if(item.kind=="Video")"Video" else item.kind),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                                    if(pageImages && result.items.size>1) Text(tr(item.kind),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if(hasVideo && effectiveThumbnailMode!="thumb") {
                        item(key="output-options") {
                            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text(tr("Output"),style=MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    FilterChip(selected=!audioOnly,onClick={audioOnly=false},label={Text(tr("Video"))})
                                    FilterChip(selected=audioOnly,onClick={audioOnly=true},label={Text(tr("Audio only"))})
                                }
                                if(audioOnly)Text("M4A",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(!audioOnly && (result.qualities.isNotEmpty() || result.formats.isNotEmpty())) {
                                    GoOptionRow(tr("Quality"),exactFormat?.let{it.dimensions+" · "+it.container.uppercase(java.util.Locale.ROOT)+" · "+GoMediaFormats.codecLabel(it.videoCodec)}?:if(quality==0)tr("Best available") else goQualityLabel(quality)){showQuality=true}
                                }
                            }
                        }
                    }
                    if(hasVideo && effectiveThumbnailMode!="thumb" && result.subtitles.isNotEmpty()) {
                        item(key="subtitle-options") {
                            GoOptionRow(tr("Subtitles"),if(selectedSubs.isEmpty())tr("None") else selectedSubs.size.toString()+" "+tr("Selected")){showSubtitlePicker=true}
                        }
                    }
                    if(thumbnails.isNotEmpty()) {
                        item(key="thumbnail-options") {
                            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text(tr("Thumbnail"),style=MaterialTheme.typography.labelLarge)
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    listOf("media" to "Media only","both" to "Media + thumbnail","thumb" to "Thumbnail only").forEach { (value,label) ->
                                        FilterChip(selected=thumbnailMode==value,onClick={thumbnailMode=value},label={Text(tr(label),style=MaterialTheme.typography.labelMedium)})
                                    }
                                }
                                if(effectiveThumbnailMode!="media")Text(tr("Save original thumbnail image"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if(hasMeta) {
                        item(key="metadata-toggle") {
                            OutlinedButton(onClick={showMeta=!showMeta},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)) {
                                Text(tr(if(showMeta) "Hide details" else "Media details"),modifier=Modifier.weight(1f))
                                DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(17.dp))
                            }
                        }
                        if(showMeta) {
                            val fields=listOf(
                                Triple("Creator",result.creator,"Copy creator"),
                                Triple("Upload date",result.date,"Copy upload date"),
                                Triple("Description",result.description,"Copy description"),
                                Triple("Tags",result.tags.distinct().joinToString(", "),"Copy tags")
                            ).filter { it.second.isNotBlank() }
                            items(fields.size,key={i->"metadata-"+fields[i].first},contentType={"metadata"}) { index ->
                                val (label,value,copyLabel)=fields[index]
                                Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.background) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment=Alignment.CenterVertically) {
                                            Text(tr(label),modifier=Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                                            OutlinedButton(onClick={
                                                context.getSystemService(android.content.ClipboardManager::class.java)
                                                    .setPrimaryClip(android.content.ClipData.newPlainText(label,value))
                                                android.widget.Toast.makeText(context,trText(context,"Copied"),android.widget.Toast.LENGTH_SHORT).show()
                                            },contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp),shape=RoundedCornerShape(10.dp)) {
                                                Icon(DownboundIcons.Clipboard,contentDescription=tr(copyLabel),modifier=Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(tr("Copy"))
                                            }
                                        }
                                        Text(value,style=MaterialTheme.typography.bodyMedium.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content))
                                    }
                                }
                            }
                        }
                    }
                    if(compact) item(key="download-action"){downloadAction()}
                }
                if(showQuality) GoQualityPicker(result.qualities,result.formats,quality,exactFormat,{h,f->quality=h;exactFormat=f;showQuality=false},{showQuality=false})
                if(showSubtitlePicker) GoSubtitlePicker(result.subtitles,selectedSubs,{selectedSubs=it},{showSubtitlePicker=false})
                if(!compact) downloadAction()

            }
            if(analysis==null) Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EngineModeChoice(label:String,selected:Boolean,modifier:Modifier=Modifier,enabled:Boolean=true,onClick:()->Unit) {
    Surface(
        modifier=modifier.heightIn(min=48.dp).selectable(selected=selected,enabled=enabled,role=Role.RadioButton,onClick=onClick),
        shape=RoundedCornerShape(11.dp),
        color=if(selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background,
        contentColor=if(enabled && selected)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        border=androidx.compose.foundation.BorderStroke(1.dp,if(selected)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=10.dp),contentAlignment=Alignment.Center) {
            Text(tr(label),style=MaterialTheme.typography.labelMedium,maxLines=2,overflow=TextOverflow.Ellipsis,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

class QuickDownloadActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) { super.attachBaseContext(AppLanguage.wrap(newBase)) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text=when {
            intent.action==Intent.ACTION_VIEW && intent.data?.scheme=="content" && intent.type=="application/x-bittorrent" -> intent.dataString.orEmpty()
            intent.action==Intent.ACTION_SEND && intent.type=="application/x-bittorrent" -> {
                val uri=if(android.os.Build.VERSION.SDK_INT>=33)intent.getParcelableExtra(Intent.EXTRA_STREAM,android.net.Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                uri?.takeIf{it.scheme=="content"}?.toString().orEmpty()
            }
            intent.action==Intent.ACTION_VIEW && intent.data?.scheme=="magnet" -> intent.dataString.orEmpty()
            else -> GoShareInput.read(intent).orEmpty()
        }
        val savedTheme=runCatching {
            ThemeMode.valueOf(getSharedPreferences("downbound_preferences",MODE_PRIVATE).getString("theme","DARK") ?: "DARK")
        }.getOrDefault(ThemeMode.DARK)
        setContent {
            LiveLanguage { DownboundTheme(savedTheme) {
                AVQuickPanel(text,{finish()},{
                    android.widget.Toast.makeText(this,trText(this,"Added to queue"),android.widget.Toast.LENGTH_SHORT).show()
                    finish()
                })
            } }
        }
    }
}
