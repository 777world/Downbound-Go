package com.downbound.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

private enum class SettingsPage(val label:String) {
    OVERVIEW("Settings"), DOWNLOADS("Downloads"), ENGINE("Engine & updates"), APPEARANCE("Appearance"), ABOUT("About")
}
private const val REPOSITORY="https://github.com/777world/Downbound"
private const val DESKTOP_WEBSITE="https://777world.github.io/Downbound/"
private fun openExternal(context:android.content.Context,url:String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
        .onFailure { android.widget.Toast.makeText(context,trText(context,"No browser available"),android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
fun SettingsSheet(current:ThemeMode,onClose:()->Unit,onSelect:(ThemeMode)->Unit) {
    val context=LocalContext.current
    val dark = when(current) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    var page by rememberSaveable { mutableStateOf(SettingsPage.OVERVIEW) }
    val pageState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var engine by remember { mutableStateOf(AVPreferences.mode(context)) }
    var rateLimit by remember { mutableIntStateOf(AVGoSettings.rateLimit(context)) }
    var connections by remember { mutableStateOf(AVPreferences.connections(context)) }
    var autoPaste by remember { mutableStateOf(AVGoSettings.autoPaste(context)) }
    var preferredHeight by remember { mutableIntStateOf(AVGoSettings.preferredHeight(context)) }
    var saveThumbnail by remember { mutableStateOf(AVGoSettings.saveThumbnail(context)) }
    var audioDefault by remember { mutableStateOf(AVGoSettings.audioDefault(context)) }
    var nightly by remember { mutableStateOf(AVGoSettings.nightly(context)) }
    var autoUpdate by remember { mutableStateOf(AVGoSettings.autoUpdate(context)) }
    var updating by remember { mutableStateOf(false) }
    var supportReminders by remember { mutableStateOf(GoSupportUsage.enabled(context)) }
    var status by remember { mutableStateOf("") }
    var installed by remember { mutableStateOf("") }
    val version=remember { context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty() }
    val scope=rememberCoroutineScope()
    var folderLabel by remember { mutableStateOf(AVGoSettings.downloadFolderLabel(context)) }
    var folderTree by remember { mutableStateOf(AVGoSettings.downloadTree(context)) }
    var folderBusy by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf(false) }
    val folderPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null){
            folderBusy=true;folderError=false
            scope.launch{
                try{
                    val label=withContext(Dispatchers.IO){
                        val name=GoFolderDestination.select(context,uri)
                        AVGoSettings.setDownloadFolder(context,uri.toString(),name)
                        name
                    }
                    folderLabel=label;folderTree=uri.toString()
                }catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(e:Exception){folderError=true}
                finally{folderBusy=false}
            }
        }
    }
    val notifications=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    BackHandler(enabled=page!=SettingsPage.OVERVIEW){page=SettingsPage.OVERVIEW}
    DisposableEffect(page) {
        val prefs=context.getSharedPreferences("av_runtime",0)
        fun refreshEngine(){
            scope.launch {
                val values=withContext(Dispatchers.IO){AVYtdlpUpdates.status(context) to AVYtdlpUpdates.version(context)}
                status=values.first;installed=values.second
            }
        }
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key in setOf("update_status","installed_version"))refreshEngine()
        }
        if(page==SettingsPage.ENGINE){prefs.registerOnSharedPreferenceChangeListener(listener);refreshEngine()}
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val engineLabel=when(engine){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine only";EngineMode.YTDLP->"yt-dlp"}
    Column(Modifier.fillMaxWidth().heightIn(max=(with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}-64.dp).coerceAtLeast(180.dp)).navigationBarsPadding().padding(horizontal=20.dp)) {
        GoSheetHeader(page.label,onClose,if(page!=SettingsPage.OVERVIEW) {{page=SettingsPage.OVERVIEW}} else null)
        pageState.SaveableStateProvider(page.name) {
            Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(top=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(24.dp)) {
                when(page) {
                    SettingsPage.OVERVIEW -> {
                        SettingsGroup("Preferences") {
                            SettingLink("Downloads","Clipboard, quick downloads, connections",DownboundIcons.Download){page=SettingsPage.DOWNLOADS}
                            SettingsDivider()
                            SettingLink("Engine & updates",engineLabel,DownboundIcons.Settings){page=SettingsPage.ENGINE}
                            SettingsDivider()
                            SettingLink("Appearance","Theme and language",DownboundIcons.Home){page=SettingsPage.APPEARANCE}
                        }
                        SettingsGroup("Application") {
                            SettingLink("Notification settings","Manage Android notifications",DownboundIcons.Settings) {
                                if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else runCatching {
                                    val intent=if(Build.VERSION.SDK_INT>=26)
                                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName)
                                    else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.fromParts("package",context.packageName,null))
                                    context.startActivity(intent)
                                }
                            }
                            SettingsDivider()
                            SettingToggle("Support reminders","Show occasional support invitations. Turn off to hide them permanently.",supportReminders){supportReminders=it;GoSupportUsage.setEnabled(context,it)}
                            SettingsDivider()
                            SettingLink("About","Downbound Go  "+version,DownboundIcons.Link){page=SettingsPage.ABOUT}
                        }
                    }
                    SettingsPage.DOWNLOADS -> {
                        SettingsGroup("Behavior") {
                            SettingToggle("Auto-paste links","Fill an empty link field when you open Home.",autoPaste){autoPaste=it;AVGoSettings.setAutoPaste(context,it)}
                            SettingsDivider()
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text(tr("Go \u00b7 Quick download"),style=MaterialTheme.typography.titleMedium)
                                Text(tr("Use Go \u00b7 Quick download in the Android share menu to save all available media without opening a panel."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        SettingsGroup("Download location") {
                            SettingLink("Save media to",if(folderTree.isBlank())"Downloads / Downbound Go" else folderLabel,DownboundIcons.Folder){
                                if(!folderBusy)folderPicker.launch(null)
                            }
                            if(folderTree.isNotBlank()){
                                SettingsDivider()
                                TextButton(enabled=!folderBusy,onClick={
                                    folderBusy=true;folderError=false
                                    scope.launch{
                                        try{
                                            withContext(Dispatchers.IO){AVGoSettings.setDownloadFolder(context,"","")}
                                            folderTree="";folderLabel=""
                                        }catch(e:kotlinx.coroutines.CancellationException){throw e}
                                        catch(e:Exception){folderError=true}finally{folderBusy=false}
                                    }
                                },modifier=Modifier.padding(horizontal=8.dp)){Text(tr("Use default folder"))}
                            }
                            Text(tr("Applies to new media and file downloads. Torrents keep their own folder."),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(horizontal=14.dp,vertical=8.dp))
                            if(folderError)Text(tr("Could not access the selected folder."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(14.dp))
                        }
                        SettingsGroup("Media defaults") {
                            var chooseHeight by remember{mutableStateOf(false)}
                            Box {
                                GoOptionRow(tr("Preferred resolution"),if(preferredHeight==0)tr("Best available") else goQualityLabel(preferredHeight)){chooseHeight=true}
                                DropdownMenu(chooseHeight,{chooseHeight=false}){
                                    listOf(0,480,720,1080,1440,2160).forEach{height->
                                        DropdownMenuItem(text={Text(if(height==0)tr("Best available") else goQualityLabel(height))},
                                            leadingIcon={RadioButton(selected=height==preferredHeight,onClick=null)},
                                            onClick={chooseHeight=false;preferredHeight=height;AVGoSettings.setPreferredHeight(context,height)})
                                    }
                                }
                            }
                            SettingsDivider()
                            SettingToggle("Audio only","Preselect audio in the media picker.",audioDefault){audioDefault=it;AVGoSettings.setAudioDefault(context,it)}
                            SettingsDivider()
                            SettingToggle("Save thumbnail","Preselect saving the original image with media.",saveThumbnail){saveThumbnail=it;AVGoSettings.setSaveThumbnail(context,it)}
                        }
                        SettingsGroup("Transfer performance") {
                            var rateMenu by remember{mutableStateOf(false)}
                            Box {
                                GoOptionRow(tr("Speed limit"),tr(GoRateLimit.label(rateLimit))){rateMenu=true}
                                DropdownMenu(rateMenu,{rateMenu=false}){
                                    GoRateLimit.presets.forEach{kib->
                                        DropdownMenuItem(text={Text(tr(GoRateLimit.label(kib)))},
                                            leadingIcon={RadioButton(selected=rateLimit==kib,onClick=null)},
                                            onClick={rateMenu=false;rateLimit=kib;AVGoSettings.setRateLimit(context,kib)})
                                    }
                                }
                            }
                            Text(tr("Per new media download. yt-dlp support depends on the protocol. Torrents are separate."),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier=Modifier.padding(horizontal=14.dp,vertical=8.dp))
                            SettingsDivider()
                            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically){Text(tr("Connection ceiling"),modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium);Text(connections.toString(),style=MaterialTheme.typography.titleMedium)}
                                Slider(value=connections.toFloat(),onValueChange={connections=(it+0.5f).toInt().coerceIn(1,60)},onValueChangeFinished={AVPreferences.setConnections(context,connections)},valueRange=1f..60f)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    listOf(4,8,16,60).forEach{value ->
                                        FilterChip(selected=connections==value,onClick={connections=value;AVPreferences.setConnections(context,value)},label={Text(value.toString(),Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)},modifier=Modifier.weight(1f))
                                    }
                                }
                                Text(tr("8 recommended for everyday downloads. Higher values may increase battery use."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(tr("Up to 16 connections per host, 60 globally. yt-dlp uses up to 8 fragments."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    SettingsPage.ENGINE -> {
                        SettingsGroup("Download engine") {
                            Column(Modifier.selectableGroup()) {
                                EngineMode.values().forEachIndexed { i,mode ->
                                    if(i>0) SettingsDivider()
                                    val title=when(mode){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine only";EngineMode.YTDLP->"yt-dlp"}
                                    val description=when(mode){EngineMode.AUTO->"Automatic tries AV Engine first for social media. YouTube uses yt-dlp.";EngineMode.NATIVE->"AV Engine for social media. No automatic fallback.";EngineMode.YTDLP->"Use yt-dlp for extraction."}
                                    Row(Modifier.fillMaxWidth().selectable(engine==mode,role=Role.RadioButton,onClick={engine=mode;AVPreferences.setMode(context,mode)}).padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(tr(title),style=MaterialTheme.typography.titleMedium);Text(tr(description),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                                        RadioButton(selected=engine==mode,onClick=null)
                                    }
                                }
                            }
                        }
                        SettingsGroup("yt-dlp updates") {
                            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(installed,style=MaterialTheme.typography.titleLarge)
                                Text(tr(if(AVYtdlpUpdates.isNightly(installed))"Installed: Nightly" else "Installed: Stable"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            SettingsDivider()
                            var channelMenu by remember { mutableStateOf(false) }
                            Box {
                                GoOptionRow(tr("Update channel"),tr(if(nightly)"Nightly" else "Stable")){if(!updating)channelMenu=true}
                                DropdownMenu(channelMenu,{channelMenu=false}){
                                    listOf(false,true).forEach{choice->
                                        DropdownMenuItem(text={Text(tr(if(choice)"Nightly" else "Stable"))},
                                            leadingIcon={RadioButton(selected=nightly==choice,onClick=null)},
                                            onClick={channelMenu=false;scope.launch{
                                                withContext(Dispatchers.IO){AVGoSettings.setNightly(context,choice)}
                                                nightly=choice
                                            }})
                                    }
                                }
                            }
                            Text(tr("Nightly receives upstream changes sooner and may be less stable. Check for updates to install the selected channel."),
                                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(horizontal=14.dp,vertical=8.dp))
                            SettingsDivider()
                            SettingToggle("Automatic updates","Check verified releases on launch and periodically.",autoUpdate){autoUpdate=it;AVGoSettings.setAutoUpdate(context,it);AVYtdlpUpdates.schedule(context)}
                            SettingsDivider()
                            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                Text(localizedStatus(status),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(enabled=!updating,onClick={updating=true;scope.launch {try {status=withContext(Dispatchers.IO){AVYtdlpUpdates.check(context)};installed=AVYtdlpUpdates.version(context)}finally{updating=false}}},shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {Text(tr(if(updating) "Checking..." else "Check for updates"))}
                                var runtimeTesting by remember { mutableStateOf(false) }
                                var runtimeResult by remember { mutableStateOf(GoRuntime.report(context)) }
                                OutlinedButton(enabled=!runtimeTesting && !updating,onClick={
                                    runtimeTesting=true
                                    scope.launch {
                                        try {
                                            runtimeResult=withContext(Dispatchers.IO) {
                                                try { AVYtdlpUpdates.withRuntime { AVEngine.initialize(context) };GoRuntime.report(context) }
                                                catch(e:Exception){GoRuntime.failure(context,e);GoRuntime.report(context)}
                                                catch(e:LinkageError){GoRuntime.failure(context,e);GoRuntime.report(context)}
                                            }
                                        } finally {runtimeTesting=false}
                                    }
                                },modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)) {
                                    Text(tr(if(runtimeTesting)"Testing engine..." else "Test yt-dlp engine"))
                                }
                                Text(runtimeResult,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick={
                                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Engine diagnostic",runtimeResult))
                                }){Text(tr("Copy engine diagnostic"))}
                            }
                        }
                    }
                    SettingsPage.APPEARANCE -> {
                        SettingsGroup("Theme") {
                            Column(Modifier.selectableGroup()) {
                                ThemeMode.values().forEachIndexed { i,mode ->
                                    if(i>0) SettingsDivider()
                                    Row(Modifier.fillMaxWidth().selectable(current==mode,role=Role.RadioButton,onClick={onSelect(mode)}).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Text(tr(mode.name.lowercase().replaceFirstChar{it.uppercase()}),modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                        RadioButton(selected=current==mode,onClick=null)
                                    }
                                }
                            }
                        }
                        SettingsGroup("Language") {
                            val language=AppLanguage.current(context)
                            Column(Modifier.selectableGroup()) {
                                listOf("system" to "System","en" to "English","fr" to "Fran\u00e7ais","ar" to "\u0627\u0644\u0639\u0631\u0628\u064a\u0629").forEachIndexed { i,(code,label) ->
                                    if(i>0) SettingsDivider()
                                    Row(Modifier.fillMaxWidth().selectable(language==code,role=Role.RadioButton,onClick={AppLanguage.select(context,code)}).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Text(tr(label),modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                        RadioButton(selected=language==code,onClick=null)
                                    }
                                }
                            }
                        }
                    }
                    SettingsPage.ABOUT -> {
                        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal=24.dp,vertical=28.dp),
                                horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(12.dp)
                            ) {
                                Image(
                                    painterResource(if(dark) R.drawable.go_mark_white else R.drawable.go_mark_black),
                                    contentDescription=null,
                                    modifier=Modifier.size(96.dp),
                                    contentScale=androidx.compose.ui.layout.ContentScale.Fit
                                )
                                Text("Downbound Go",style=MaterialTheme.typography.headlineLarge,
                                    textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                                Text(tr("Version")+" "+version+" · Android",style=MaterialTheme.typography.bodyMedium,
                                    color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                                Text(tr("Developer")+" · "+tr("Acev Dev Co."),style=MaterialTheme.typography.bodySmall,
                                    color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                            Column {
                                AboutAction(tr("Windows"),icon={Icon(DownboundIcons.Windows,null,Modifier.size(22.dp))}) {
                                    openExternal(context,DESKTOP_WEBSITE)
                                }
                                SettingsDivider()
                                AboutAction("PayPal",icon={Icon(painterResource(R.drawable.ic_paypal_monochrome),null,Modifier.size(22.dp))}) {
                                    GoSupportUsage.open(context)
                                }
                                SettingsDivider()
                                AboutAction("GitHub",icon={Icon(painterResource(R.drawable.ic_github),null,Modifier.size(22.dp))}) {
                                    openExternal(context,REPOSITORY)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(tr(title),modifier=Modifier.padding(start=16.dp),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {Column(content=content)}
    }
}
@Composable private fun SettingsDivider(){HorizontalDivider(Modifier.padding(start=16.dp,end=16.dp),color=MaterialTheme.colorScheme.outlineVariant)}
@Composable
private fun SettingLink(title:String,summary:String,icon:ImageVector,action:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=action).heightIn(min=72.dp).padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Icon(icon,null,Modifier.size(22.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(tr(title),style=MaterialTheme.typography.titleMedium);Text(tr(summary),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun SettingToggle(title:String,summary:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=72.dp).then(Modifier.toggleable(value=checked,role=Role.Switch,onValueChange=onChange)).padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(tr(title),style=MaterialTheme.typography.titleMedium);Text(tr(summary),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        Switch(checked=checked,onCheckedChange=null)
    }
}
@Composable
private fun AboutAction(label:String,modifier:Modifier=Modifier,icon:@Composable ()->Unit,onClick:()->Unit) {
    Row(modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick)
        .heightIn(min=60.dp).padding(horizontal=16.dp,vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { icon() }
        Text(label,modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
