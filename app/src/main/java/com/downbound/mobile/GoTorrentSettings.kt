package com.downbound.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun GoTorrentSettings() {
    val c=LocalContext.current
    var wifi by remember { mutableStateOf(GoTorrentPreferences.wifi(c)) }
    var unmetered by remember { mutableStateOf(GoTorrentPreferences.unmetered(c)) }
    var down by remember { mutableIntStateOf(GoTorrentPreferences.down(c)) }
    var up by remember { mutableIntStateOf(GoTorrentPreferences.up(c)) }
    var limit by remember { mutableIntStateOf(GoTorrentPreferences.limit(c)) }
    var port by remember { mutableStateOf(GoTorrentPreferences.port(c).toString()) }
    var portDialog by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    var tree by remember { mutableStateOf(GoTorrentPreferences.downloadTree(c)) }
    var folderLabel by remember { mutableStateOf(GoTorrentPreferences.folderLabel(c)) }
    var folderBusy by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null){
            folderBusy=true;folderError=false
            scope.launch{
                try{
                    val label=withContext(Dispatchers.IO){
                        val name=GoFolderDestination.select(c,uri)
                        GoTorrentPreferences.setFolder(c,uri.toString(),name)
                        name
                    }
                    tree=uri.toString();folderLabel=label
                }catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(e:Exception){folderError=true}
                finally{folderBusy=false}
            }
        }
    }
    GoOptionRow(tr("Save torrents to"),if(tree.isBlank())"Downloads / Downbound Go / Torrents" else folderLabel){if(!folderBusy)picker.launch(null)}
    if(tree.isNotBlank())TextButton(enabled=!folderBusy,onClick={
        folderBusy=true;folderError=false
        scope.launch{
            try{
                withContext(Dispatchers.IO){GoTorrentPreferences.setFolder(c,"","")}
                tree="";folderLabel=""
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){folderError=true}
            finally{folderBusy=false}
        }
    },modifier=Modifier.padding(horizontal=8.dp)){Text(tr("Use default folder"))}
    if(folderError)Text(tr("Could not access the selected folder."),color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(14.dp))
    Text(tr("New torrents only. Verified files are saved here after downloading."),style=MaterialTheme.typography.bodySmall,
        color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(horizontal=14.dp,vertical=8.dp))
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Text(tr("Wi-Fi only"),Modifier.weight(1f)); Switch(wifi,{wifi=it;GoTorrentPreferences.setWifi(c,it)})
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Text(tr("Unmetered network only"),Modifier.weight(1f)); Switch(unmetered,{unmetered=it;GoTorrentPreferences.setUnmetered(c,it)})
    }
    HorizontalDivider()
    TorrentRate("Download limit",down){down=it;GoTorrentPreferences.setDown(c,it)}
    HorizontalDivider()
    TorrentRate("Upload limit",up){up=it;GoTorrentPreferences.setUp(c,it)}
    HorizontalDivider()
    var chooseLimit by remember{mutableStateOf(false)}
    Box {
        GoOptionRow(tr("Active torrent limit"),limit.toString()){chooseLimit=true}
        DropdownMenu(chooseLimit,{chooseLimit=false}){
            listOf(1,2).forEach{n->DropdownMenuItem(text={Text(n.toString())},leadingIcon={RadioButton(n==limit,null)},onClick={limit=n;GoTorrentPreferences.setLimit(c,n);chooseLimit=false})}
        }
    }
    HorizontalDivider()
    GoOptionRow(tr("Incoming port"),if(port=="0")tr("Automatic") else port){portDialog=true}
    Text(tr("Defaults apply to new torrents. The queue limit applies when a transfer starts. A fixed incoming port allows one active torrent; automatic ports allow up to two. Port forwarding is not enabled."),
        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(14.dp))
    if(portDialog) {
        var draft by remember { mutableStateOf(port) }
        val number=draft.toIntOrNull()
        val valid=number==0 || number!=null && number in 1024..65535
        AlertDialog(onDismissRequest={portDialog=false},title={Text(tr("Incoming port"))},
            text={OutlinedTextField(draft,{if(it.length<=5 && it.all(Char::isDigit))draft=it},label={Text(tr("0 = automatic, 1024?65535"))},singleLine=true,isError=!valid,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))},
            confirmButton={TextButton(enabled=valid,onClick={val n=number!!;GoTorrentPreferences.setPort(c,n);port=n.toString();portDialog=false}){Text(tr("Save"))}},
            dismissButton={TextButton(onClick={portDialog=false}){Text(tr("Cancel"))}})
    }
}

@Composable
private fun TorrentRate(label:String,value:Int,change:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    val unlimited=tr("Unlimited")
    fun display(n:Int)=if(n==0)unlimited else "$n KiB/s"
    Box {
        GoOptionRow(tr(label),display(value)){open=true}
        DropdownMenu(open,{open=false}){
            (GoTorrentPreferences.rates+value).distinct().sorted().forEach{n->
                DropdownMenuItem(text={Text(display(n))},leadingIcon={RadioButton(value==n,null)},onClick={change(n);open=false})
            }
        }
    }
}
