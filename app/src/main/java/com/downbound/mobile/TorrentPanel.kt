package com.downbound.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TorrentPanel(input:String,dismiss:()->Unit,onQueued:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var preview by remember(input){mutableStateOf<TorrentPreview?>(null)}
    var loading by remember(input){mutableStateOf(true)}
    var submitting by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var priorities by remember(input){mutableStateOf(emptyMap<Int,Int>())}
    var sequential by remember{mutableStateOf(false)}
    var firstLast by remember{mutableStateOf(false)}
    var unmetered by remember{mutableStateOf(GoTorrentPreferences.unmetered(context))}
    var wifiOnly by remember{mutableStateOf(GoTorrentPreferences.wifi(context))}
    var utp by remember{mutableStateOf(true)}
    var seed by remember{mutableStateOf("0")}
    var down by remember{mutableStateOf(GoTorrentPreferences.down(context).toString())}
    var up by remember{mutableStateOf(GoTorrentPreferences.up(context).toString())}
    var adaptiveUpload by remember{mutableStateOf(GoTorrentPreferences.up(context)==256)}
    var advanced by remember{mutableStateOf(false)}
    var retry by remember{mutableIntStateOf(0)}
    val maxHeight=(with(androidx.compose.ui.platform.LocalDensity.current){LocalWindowInfo.current.containerSize.height.toDp()}-76.dp).coerceAtLeast(220.dp)
    val permission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){}
    LaunchedEffect(input,retry) {
        loading=true;error=null
        try {
            val p=kotlinx.coroutines.runInterruptible(Dispatchers.IO){GoTorrent.inspect(context,input)}
            preview=p;priorities=p.files.associate{it.index to 1}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){error=e.message?.replace(Regex("(?:https?://|magnet:)\\S+"),"[link]")?.take(200)?: "Torrent metadata failed."}
        catch(e:LinkageError){error="Torrent engine unavailable on this device."}
        finally{loading=false}
    }
    ModalBottomSheet(onDismissRequest={if(!submitting)dismiss()},containerColor=MaterialTheme.colorScheme.surface,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).navigationBarsPadding().padding(horizontal=20.dp).padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            GoSheetHeader("Add torrent",dismiss,enabled=!submitting)
            if(loading){
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(tr("Resolving torrent metadata"),style=MaterialTheme.typography.bodyMedium)
                Text(tr("Waiting for available peers."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick=dismiss){Text(tr("Cancel"))}
            } else if(preview==null){
                Text(tr(error?:"Torrent metadata failed."),color=MaterialTheme.colorScheme.error)
                OutlinedButton(onClick={retry++},modifier=Modifier.fillMaxWidth()){Text(tr("Retry"))}
            } else {
                val p=preview!!
                val selected=remember(p,priorities){p.files.filter{(priorities[it.index]?:0)>0}}
                val total=remember(selected){selected.sumOf{it.size}}
                val all=selected.size==p.files.size
                LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(7.dp)){
                    item{
                        Text(p.name,style=MaterialTheme.typography.titleMedium.copy(textDirection=TextDirection.Content),maxLines=3,overflow=TextOverflow.Ellipsis)
                        Text(p.files.size.toString()+" "+tr("Files")+" · "+bytes(total)+" · "+p.trackerCount+" "+tr("Trackers"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        if(p.privateTorrent)Text(tr("Private torrent"),style=MaterialTheme.typography.labelSmall)
                    }
                    item{
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(tr("Files to download"),modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            OutlinedButton(onClick={priorities=p.files.associate{it.index to if(all)0 else 1}},contentPadding=PaddingValues(horizontal=10.dp,vertical=5.dp)){
                                Text(tr(if(all)"Deselect all" else "Select all"),style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    items(p.files,key={it.index},contentType={"torrent-file"}){file->
                        val pr=priorities[file.index]?:0
                        Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.background){
                            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                                Checkbox(pr>0,onCheckedChange={priorities=priorities+(file.index to if(it)1 else 0)})
                                Column(Modifier.weight(1f)){
                                    Text(file.path,style=MaterialTheme.typography.bodyMedium.copy(textDirection=TextDirection.Content),maxLines=2,overflow=TextOverflow.Ellipsis)
                                    Text(bytes(file.size),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if(pr>0){
                                    var menu by remember{mutableStateOf(false)}
                                    Box{
                                        TextButton(onClick={menu=true}){Text(tr(when(pr){2->"High";3->"Maximum";else->"Normal"}))}
                                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                                            listOf("Normal","High","Maximum").forEachIndexed{i,label->DropdownMenuItem(text={Text(tr(label))},onClick={priorities=priorities+(file.index to i+1);menu=false})}
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item{
                        OutlinedButton(onClick={advanced=!advanced},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)){
                            Text(tr(if(advanced)"Hide torrent options" else "Torrent options"),modifier=Modifier.weight(1f))
                            DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(18.dp))
                        }
                    }
                    if(advanced){
                        item{TorrentToggle("Sequential download",sequential){sequential=it}}
                        item{TorrentToggle("Prioritize first and last pieces",firstLast){firstLast=it}}
                        item{TorrentToggle("TCP + uTP",utp){utp=it}}
                        item{TorrentNumber("Download limit (KiB/s, 0 = unlimited)",down){down=it}}
                        item{TorrentToggle("Adaptive upload (Wi-Fi, up to 1024 KiB/s)",adaptiveUpload){adaptiveUpload=it}}
                        if(adaptiveUpload) item{Text(tr("Adjusts upload only when the engine detects protocol overhead. Turn off to set a fixed limit."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                        else item{TorrentNumber("Upload limit (KiB/s, 0 = unlimited)",up){up=it}}
                        item{TorrentNumber("Seed after completion (0–60 minutes)",seed){seed=it}}
                    }
                    item{
                        val target=GoTorrentPreferences.folderLabel(context)
                        Text(tr("Save torrents to")+": "+target.ifBlank{"Downloads / Downbound Go / Torrents"},
                            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item{TorrentToggle("Wi-Fi only",wifiOnly){wifiOnly=it}}
                    item{TorrentToggle("Unmetered network only",unmetered){unmetered=it}}
                    if(!unmetered) item{Text(tr("Mobile data may incur charges. Enable unmetered network only to avoid metered transfers."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    item{Text(tr("Torrenting shares data and your IP address with peers. Only download files you have permission to share."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    if(error!=null)item{Text(tr(error!!),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                }
                HorizontalDivider()
                Button(enabled=selected.isNotEmpty() && total>0 && !submitting,onClick={
                    submitting=true;error=null
                    if(android.os.Build.VERSION.SDK_INT>=33 && androidx.core.content.ContextCompat.checkSelfPermission(context,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    scope.launch{
                        try{
                            val options=TorrentOptions(priorities,sequential,firstLast,seed.toIntOrNull()?.coerceIn(0,60)?:0,down.toIntOrNull()?.coerceIn(0,102400)?:0,if(adaptiveUpload)256 else up.toIntOrNull()?.coerceIn(0,102400)?:256,unmetered,utp,wifiOnly=wifiOnly,adaptiveUpload=adaptiveUpload)
                            withContext(Dispatchers.IO){TorrentJobs.enqueue(context,p,input,options)}
                            onQueued()
                        }catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(e:Exception){error=e.message?:"Could not add torrent."}
                        finally{submitting=false}
                    }
                },modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),shape=RoundedCornerShape(12.dp)){
                    Text(if(submitting)tr("Adding to queue") else tr("Download")+" · "+bytes(total))
                }
            }
        }
    }
}
@Composable private fun TorrentToggle(label:String,value:Boolean,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically){
        Text(tr(label),modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(value,change)
    }
}
@Composable private fun TorrentNumber(label:String,value:String,change:(String)->Unit){
    OutlinedTextField(value,{if(it.length<=6 && it.all(Char::isDigit))change(it)},label={Text(tr(label))},modifier=Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
}
private fun bytes(n:Long):String=when{n>=1073741824->String.format(java.util.Locale.US,"%.2f GiB",n/1073741824.0);n>=1048576->String.format(java.util.Locale.US,"%.2f MiB",n/1048576.0);n>=1024->String.format(java.util.Locale.US,"%.1f KiB",n/1024.0);else->"$n B"}
