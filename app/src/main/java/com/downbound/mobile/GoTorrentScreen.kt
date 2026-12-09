package com.downbound.mobile

import android.app.DownloadManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun GoTorrentScreen(modifier:Modifier,items:List<DownloadItem>,repository:DownloadRepository,refresh:()->Unit,add:(String)->Unit,pick:()->Unit) {
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var link by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
    var error by remember{mutableStateOf<String?>(null)}
    var filter by androidx.compose.runtime.saveable.rememberSaveable{mutableIntStateOf(0)}
    var editId by remember{mutableStateOf<Long?>(null)}
    var removeId by remember{mutableStateOf<Long?>(null)}
    var files by remember{mutableStateOf<List<TorrentFileItem>>(emptyList())}
    var priorities by remember{mutableStateOf<Map<Int,Int>>(emptyMap())}
    var busy by remember{mutableStateOf(false)}
    var completedDetails by remember{mutableStateOf<DownloadItem?>(null)}
    fun act(block:()->Unit) {
        if(busy)return
        busy=true;error=null
        scope.launch {
            try{withContext(Dispatchers.IO){block()};refresh()}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){error=e.message?.take(160)?:"Torrent action failed"}
            finally{busy=false}
        }
    }
    val activeCount=remember(items){items.count{GoQueueState.isWorking(it.status)}}
    val pausedCount=remember(items){items.count{it.status==DownloadManager.STATUS_PAUSED}}
    val completedCount=remember(items){items.count{it.status==DownloadManager.STATUS_SUCCESSFUL}}
    val failedCount=remember(items){items.count{it.status==DownloadManager.STATUS_FAILED}}
    val shown=remember(items,filter){items.filter{when(filter){1->GoQueueState.isWorking(it.status);2->it.status==DownloadManager.STATUS_PAUSED;3->it.status==DownloadManager.STATUS_SUCCESSFUL;4->it.status==DownloadManager.STATUS_FAILED;else->true}}}
    val ratePattern=remember{Regex("Down (\\d+) KiB/s")}
    val rate=remember(items){items.asSequence().filter{it.status==DownloadManager.STATUS_RUNNING}.sumOf{
        it.torrentStats?.downBps ?: ((ratePattern.find(it.detail.orEmpty())?.groupValues?.get(1)?.toLongOrNull()?:0L)*1024)
    }}
    // Let the intake and filters scroll with the list at compact heights / large font scales.
    LazyColumn(modifier.fillMaxSize(),contentPadding=PaddingValues(start=20.dp,end=20.dp,top=12.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item(key="torrent-controls") {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        val notificationManager=c.getSystemService(android.app.NotificationManager::class.java)
        val notificationsEnabled=androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled() &&
            (android.os.Build.VERSION.SDK_INT<26 || notificationManager.getNotificationChannel("torrent_transfer")?.importance!=android.app.NotificationManager.IMPORTANCE_NONE)
        if(activeCount>0 && !notificationsEnabled){
            Text(tr("Torrent progress notifications are disabled."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick={c.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,c.packageName))}){Text(tr("Enable notifications"))}
        }
        if(items.isNotEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(activeCount.toString()+" "+tr("Active")+"  /  "+pausedCount+" "+tr("Paused"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(activeCount>0)TextButton(enabled=!busy,onClick={act{TorrentJobs.pauseAll(c)}}){Text(tr("Pause all"))}
            else if(pausedCount>0 || failedCount>0)TextButton(enabled=!busy,onClick={act{TorrentJobs.resumeAll(c)}}){Text(tr("Resume all"))}
            else TextButton(onClick=refresh){Text(tr("Refresh"))}
        }
        if(activeCount>0) Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(GoTorrentStats.rate(rate),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Text(completedCount.toString()+" "+tr("Completed"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(link,{link=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text(tr("Magnet or torrent link"))},shape=MaterialTheme.shapes.medium,trailingIcon={IconButton(onClick={
            val clipboard=c.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()?.let{link=TorrentInput.findMagnet(it)?:it.trim()}
        }){Icon(DownboundIcons.Clipboard,tr("Paste"),Modifier.size(20.dp))}})
        GoAdaptivePair(first={ actionModifier ->
            OutlinedButton(onClick=pick,modifier=actionModifier.heightIn(min=50.dp),shape=MaterialTheme.shapes.medium,contentPadding=PaddingValues(horizontal=10.dp,vertical=12.dp)){Text(tr("Open torrent file"))}
        },second={ actionModifier ->
            Button(onClick={add(TorrentInput.findMagnet(link)?:link.trim());link=""},enabled=TorrentInput.isLink(link.trim())||TorrentInput.findMagnet(link)!=null,modifier=actionModifier.heightIn(min=50.dp),shape=MaterialTheme.shapes.medium,contentPadding=PaddingValues(horizontal=10.dp,vertical=12.dp)){Text(tr("Add torrent"))}
        })
        }
        }
        if(items.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("All","Active","Paused","Completed","Failed").forEachIndexed{i,label->
                if(i!=4 || failedCount>0)FilterChip(filter==i,{filter=i},label={Text(tr(label))},shape=CircleShape)
            }
        }
        error?.let{Text(tr(it),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
        }
        }
        if(shown.isEmpty()) {
            item(key="torrent-empty") {
            GoEmptyState(if(items.isEmpty())"No torrents" else "No matching torrents",
                if(items.isEmpty())"Add a magnet link or open a torrent file." else "",DownboundIcons.Link,scrollable=false)
            }
        } else {
            items(shown,key={it.id},contentType={it.status==DownloadManager.STATUS_SUCCESSFUL}){item->
                val complete=item.status==DownloadManager.STATUS_SUCCESSFUL
                val paused=item.status in listOf(DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED)
                if(complete) {
                    CompletedRow(item,onDetails={completedDetails=item},onOpen={repository.open(item.id)})
                    HorizontalDivider(Modifier.padding(start=56.dp),color=MaterialTheme.colorScheme.outlineVariant)
                } else Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        val stats=item.torrentStats
                        Text(item.mediaTitle,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                        val phase=stats?.phase ?: if(paused)tr(if(item.status==DownloadManager.STATUS_FAILED)"Failed" else "Paused") else tr(if(item.status==DownloadManager.STATUS_PENDING)"Waiting" else "Downloading")
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(tr(phase),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            if(item.totalBytes>0L)Text(GoTorrentStats.percent(item.downloadedBytes,item.totalBytes),style=MaterialTheme.typography.titleMedium)
                        }
                        GoTransferProgress(progress=item.progress,active=item.status==DownloadManager.STATUS_RUNNING,determinate=item.totalBytes>0L)
                        Text(formatBytes(item.downloadedBytes)+" / "+formatBytes(item.totalBytes),style=MaterialTheme.typography.bodySmall)
                        if(item.status==DownloadManager.STATUS_RUNNING && (stats?.receivedBytes?:0L)>item.downloadedBytes && item.totalBytes>0L){
                            Text(tr("Received, including unfinished pieces")+": "+formatBytes(GoTorrentPolicy.receivedProgress(item.downloadedBytes,stats?.receivedBytes?:0L,item.totalBytes)),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if(stats!=null){
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                            GoAdaptivePair(first={m->TorrentMetric(tr("Download speed"),GoTorrentStats.rate(stats.downBps),m)},
                                second={m->TorrentMetric(tr("Upload speed"),GoTorrentStats.rate(stats.upBps),m)})
                            GoAdaptivePair(first={m->TorrentMetric(tr("Connected seeders"),stats.seeds.toString(),m)},
                                second={m->TorrentMetric(tr("Connected peers"),stats.peers.toString(),m)})
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(tr("Estimated time"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(stats.eta?.let{GoTorrentPolicy.etaLabel(it)}?:"?",style=MaterialTheme.typography.bodyMedium)
                            }
                            if(stats.swarmSeeds!=null || stats.swarmLeechers!=null)Text(
                                tr("Tracker estimate")+": "+(stats.swarmSeeds?.toString()?:"?")+" "+tr("Seeders")+" \u00b7 "+(stats.swarmLeechers?.toString()?:"?")+" "+tr("Leechers"),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            var showDiscovery by remember(item.id){mutableStateOf(false)}
                            TextButton(onClick={showDiscovery=!showDiscovery}){Text(tr(if(showDiscovery)"Hide discovery details" else "Discovery details"))}
                            if(showDiscovery){
                                GoAdaptivePair(first={m->TorrentMetric(tr("Known peers"),stats.knownPeers.toString(),m)},
                                    second={m->TorrentMetric(tr("Connection candidates"),stats.candidates.toString(),m)})
                                stats.dhtNodes?.let{Text(tr("DHT nodes")+": "+it,style=MaterialTheme.typography.bodySmall)}
                                stats.incoming?.let{Text(tr(if(it)"Incoming peer connection observed" else "No incoming peer connection observed"),style=MaterialTheme.typography.bodySmall)}
                            }
                        }else if(!item.detail.isNullOrBlank() && item.detail!=phase)Text(tr(item.detail),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                            TextButton(enabled=!busy,onClick={act{if(paused)TorrentJobs.resume(c,item.id)else TorrentJobs.pause(c,item.id)}}){Text(tr(if(paused)"Resume" else "Pause"))}
                            var menu by remember(item.id){mutableStateOf(false)}
                            Box {
                                IconButton(enabled=!busy,onClick={menu=true}){Icon(Icons.Filled.MoreVert,tr("More options"),Modifier.size(20.dp))}
                                DropdownMenu(menu,{menu=false}) {
                                    DropdownMenuItem(text={Text(tr("Copy title"))},onClick={
                                        menu=false
                                        c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(
                                            android.content.ClipData.newPlainText("Torrent",item.mediaTitle))
                                    })
                                    if(paused) DropdownMenuItem(text={Text(tr("Recheck"))},onClick={menu=false;act{TorrentJobs.recheck(c,item.id)}})
                                    if(paused) DropdownMenuItem(text={Text(tr("Files"))},onClick={
                                        menu=false;busy=true;scope.launch {
                                            try {
                                                val result=withContext(Dispatchers.IO){
                                                    val preview=GoTorrent.parse(File(TorrentJobs.root(c,item.id),"metadata.torrent").readBytes())
                                                    val j=repository.details(item.id)?.getJSONObject("priorities")?:error("Torrent unavailable")
                                                    preview.files to preview.files.associate{it.index to j.optInt(it.index.toString())}
                                                }
                                                files=result.first;priorities=result.second;editId=item.id
                                            } catch(e:kotlinx.coroutines.CancellationException){throw e}
                                            catch(e:Exception){error="Could not load torrent files."}finally{busy=false}
                                        }
                                    })
                                    DropdownMenuItem(text={Text(tr("Remove"))},onClick={menu=false;removeId=item.id})
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    completedDetails?.let{item->MediaDetailsSheet(item,{completedDetails=null},{completedDetails=null;repository.open(item.id)})}
    removeId?.let{id->AlertDialog(onDismissRequest={removeId=null},title={Text(tr("Remove torrent?"))},text={Text(tr("Incomplete files will be deleted. Saved downloads are kept."))},confirmButton={TextButton(onClick={removeId=null;act{repository.remove(id)}}){Text(tr("Remove"))}},dismissButton={TextButton(onClick={removeId=null}){Text(tr("Cancel"))}})}
    editId?.let{id->
        AlertDialog(onDismissRequest={editId=null},title={Text(tr("Files to download"))},text={
            LazyColumn(Modifier.heightIn(max=320.dp)){
                items(files,key={it.index}){f->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox((priorities[f.index]?:0)>0,{yes->priorities=priorities+(f.index to if(yes)1 else 0)})
                        Column(Modifier.weight(1f)){Text(f.path,maxLines=2,overflow=TextOverflow.Ellipsis);Text(android.text.format.Formatter.formatShortFileSize(c,f.size),style=MaterialTheme.typography.bodySmall)}
                    }
                }
            }
        },confirmButton={TextButton(enabled=priorities.values.any{it>0},onClick={editId=null;val next=priorities;act{TorrentJobs.changeFiles(c,id,next)}}){Text(tr("Save"))}},dismissButton={TextButton(onClick={editId=null}){Text(tr("Cancel"))}})
    }
}


@Composable
private fun TorrentMetric(label:String,value:String,modifier:Modifier=Modifier){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,style=MaterialTheme.typography.titleMedium)
    }
}
