package com.downbound.mobile

import android.Manifest
import android.graphics.BitmapFactory
import android.app.DownloadManager
import android.content.pm.PackageManager
import android.os.Build
import android.content.Context
import android.content.Intent
import android.content.ClipboardManager as AndroidClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.util.Locale
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.AlertDialog
import coil.compose.AsyncImage
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

private enum class AppTab { HOME, BROWSER, QUEUE, TORRENTS, LIBRARY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownboundApp(sharedLink: String?, clipboardLink: Pair<Long,String>? = null,libraryRequest:Pair<Long,Long>?=null,shareEvent:Long=0L) {
    val context = LocalContext.current
    val repository = remember { DownloadRepository(context) }
    val preferences = remember {
        context.getSharedPreferences("downbound_preferences", Context.MODE_PRIVATE)
    }

    var themeMode by rememberSaveable {
        mutableStateOf(
            runCatching { ThemeMode.valueOf(preferences.getString("theme", "DARK") ?: "DARK") }
                .getOrDefault(ThemeMode.DARK)
        )
    }
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    val tabState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var linkText by rememberSaveable { mutableStateOf(sharedLink.orEmpty()) }
    var linkInfo by remember { mutableStateOf<LinkInfo?>(null) }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var openAbout by rememberSaveable { mutableStateOf(false) }
    var recentHidden by rememberSaveable { mutableStateOf(preferences.getBoolean("home_recent_hidden",false)) }
    var showSupport by rememberSaveable { mutableStateOf(false) }
    var supportVisit by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val owner=context.findHostActivity() as? androidx.lifecycle.LifecycleOwner
        if(owner!=null) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            withContext(Dispatchers.IO) { GoSupportUsage.visit(context) }
            supportVisit++
            kotlinx.coroutines.awaitCancellation()
        }
    }
    var mediaLink by remember { mutableStateOf<String?>(null) }
    var recentDetails by remember { mutableStateOf<DownloadItem?>(null) }
    var forgetRecent by remember { mutableStateOf<DownloadItem?>(null) }
    var transfers by remember { mutableStateOf(emptyList<DownloadItem>()) }
    val scope=rememberCoroutineScope()
    val torrentPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri!=null) mediaLink=uri.toString() }
    val refreshSignal=remember { kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val refresh:()->Unit = remember { { refreshSignal.trySend(Unit);Unit } }
    val pendingTransfers=remember(transfers) { transfers.filter { it.status!=DownloadManager.STATUS_SUCCESSFUL } }
    val completedTransfers=remember(transfers) { distinctHistory(transfers.filter { it.status==DownloadManager.STATUS_SUCCESSFUL }) }
    val queueTransfers=remember(pendingTransfers){pendingTransfers.filter{it.provider!="Torrent"}}
    val torrentTransfers=remember(transfers){transfers.filter{it.provider=="Torrent"}}
    // One lifecycle-aware snapshot loop, woken by durable job mutations and explicit refreshes.
    LaunchedEffect(repository) {
        val owner=context.findHostActivity() as? androidx.lifecycle.LifecycleOwner
        suspend fun observe() {
            val subscription=repository.observeJobs { refreshSignal.trySend(Unit) }
            try {
                while(true) {
                    val next=withContext(Dispatchers.IO){repository.snapshot()}
                    if(transfers!=next) transfers=next
                    val interval=if(next.any { GoQueueState.isWorking(it.status) }) 2000L else 30000L
                    // Conflate bursts of notifications so a multi-download session cannot flood the UI.
                    if(kotlinx.coroutines.withTimeoutOrNull(interval){refreshSignal.receive()}!=null)delay(150)
                }
            } finally { subscription.close() }
        }
        if(owner!=null) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED){observe()} else observe()
    }

    // First welcome is immediate on Home, even when clipboard auto-paste fills the field.
    // Later invitations are deferred during active work and never displayed on Queue or Library.
    val busy = pendingTransfers.any { GoQueueState.isWorking(it.status) }
    LaunchedEffect(supportVisit,selectedTab,showSettings,mediaLink,linkText,busy) {
        if(supportVisit>0 && selectedTab==AppTab.HOME && !showSettings && mediaLink==null && !showSupport) {
            if(GoSupportUsage.claim(context,allowRepeat=linkText.isBlank() && !busy)) showSupport=true
        }
    }

    var addingDirect by remember { mutableStateOf(false) }
    val enqueueDownload: () -> Unit = {
        if(!addingDirect) {
            addingDirect=true
            val submittedLink=linkText
            scope.launch {
                try {
                    withContext(Dispatchers.IO){repository.enqueueDirect(submittedLink)}
                    refresh()
                    if(linkText==submittedLink){linkText="";linkInfo=null}
                    feedback="Added to Android Downloads."
                    selectedTab=AppTab.QUEUE
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(e:Exception){feedback=e.message ?: "Could not add this download."}
                finally {addingDirect=false}
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) enqueueDownload()
        else feedback = "Storage permission is needed on Android 7–9 to save into the shared Downloads folder."
    }

    val startDownload: () -> Unit = {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            enqueueDownload()
        }
    }

    var handledLibraryNav by rememberSaveable{mutableStateOf(0L)}
    LaunchedEffect(libraryRequest) {
        if(libraryRequest!=null && libraryRequest.first!=handledLibraryNav) {
            handledLibraryNav=libraryRequest.first
            selectedTab=AppTab.LIBRARY;showSupport=false;showSettings=false;mediaLink=null;refresh()
        }
    }
    LaunchedEffect(sharedLink,shareEvent) {
        if (!sharedLink.isNullOrBlank()) {
            linkText = AVEngine.normalize(sharedLink)
            selectedTab = AppTab.HOME
        }
    }

    LaunchedEffect(clipboardLink) {
        clipboardLink?.second?.let { copied ->
            if(mediaLink==null && !showSettings && selectedTab==AppTab.HOME && linkText.isBlank()) {
                linkText=copied;linkInfo=null;feedback=null
            }
        }
    }
    LaunchedEffect(selectedTab) {
        // Refresh once when entering a live list; the lifecycle loop handles subsequent updates.
        if (selectedTab == AppTab.QUEUE || selectedTab == AppTab.LIBRARY || selectedTab == AppTab.TORRENTS) refresh()
        if (selectedTab == AppTab.BROWSER) selectedTab = AppTab.HOME
    }

    DownboundTheme(themeMode) {
        val dark = themeMode == ThemeMode.DARK ||
            (themeMode == ThemeMode.SYSTEM && androidx.compose.foundation.isSystemInDarkTheme())
        val titleLineHeight=if(selectedTab==AppTab.HOME || selectedTab==AppTab.BROWSER)
            MaterialTheme.typography.titleLarge.lineHeight else MaterialTheme.typography.headlineLarge.lineHeight
        val topBarHeight=with(androidx.compose.ui.platform.LocalDensity.current) { titleLineHeight.toDp()+24.dp }.coerceAtLeast(64.dp)
        val activity = context.findHostActivity()
        LaunchedEffect(dark,activity) {
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars=!dark
                    isAppearanceLightNavigationBars=!dark
                }
            }
        }
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                if(selectedTab==AppTab.HOME || selectedTab==AppTab.BROWSER) TopAppBar(
                    expandedHeight=48.dp,
                    title = {},
                    navigationIcon = { HomeLanguageControl() },
                    actions = {
                        IconButton(onClick={
                            val next=if(dark)ThemeMode.LIGHT else ThemeMode.DARK
                            themeMode=next
                            preferences.edit { putString("theme",next.name) }
                        }) {
                            Icon(if(dark)DownboundIcons.Sun else DownboundIcons.Moon,
                                contentDescription=tr(if(dark)"Light" else "Dark"),modifier=Modifier.size(23.dp))
                        }
                        IconButton(onClick = { openAbout=false;showSettings=true }) {
                            Icon(DownboundIcons.Settings, contentDescription = tr("Settings"), modifier=Modifier.size(23.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                ) else TopAppBar(
                    expandedHeight=topBarHeight,
                    title={Text(tr(when(selectedTab){AppTab.QUEUE->"Queue";AppTab.TORRENTS->"Torrents";AppTab.LIBRARY->"Library";else->"Home"}),style=MaterialTheme.typography.headlineLarge,maxLines=1,overflow=TextOverflow.Ellipsis)},
                    actions={
                        IconButton(onClick={openAbout=false;showSettings=true}){Icon(DownboundIcons.Settings,tr("Settings"),Modifier.size(22.dp))}
                        Spacer(Modifier.width(8.dp))
                    },
                    colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background,titleContentColor=MaterialTheme.colorScheme.onBackground)
                )
            },
            bottomBar = {
                Surface(color=MaterialTheme.colorScheme.surface) {
                    Column {
                        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup().padding(horizontal=12.dp,vertical=8.dp),
                            horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            listOf(Triple(AppTab.HOME,"Home",DownboundIcons.Home),Triple(AppTab.QUEUE,"Queue",DownboundIcons.Download),Triple(AppTab.TORRENTS,"Torrents",DownboundIcons.Link),Triple(AppTab.LIBRARY,"Library",DownboundIcons.Folder)).forEach { (tab,label,icon) ->
                                val active=selectedTab==tab
                                val tabColor by animateColorAsState(if(active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface,animationSpec=tween(160),label="Selected tab")
                                val iconColor by animateColorAsState(if(active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant,animationSpec=tween(160),label="Tab icon")
                                Column(Modifier.weight(1f).heightIn(min=58.dp).clip(RoundedCornerShape(16.dp)).selectable(selected=active,role=Role.Tab,onClick={selectedTab=tab}).padding(vertical=4.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.size(48.dp,30.dp).clip(CircleShape).background(tabColor),contentAlignment=Alignment.Center) {
                                        Icon(icon,contentDescription=null,modifier=Modifier.size(20.dp),tint=iconColor)
                                    }
                                    Text(tr(label),textAlign=TextAlign.Center,style=MaterialTheme.typography.labelMedium,color=if(active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal)

                                }
                            }
                        }
                    }
                }
            }
        ) { padding ->
            tabState.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                AppTab.HOME, AppTab.BROWSER -> HomeScreen(
                    modifier = Modifier.padding(padding),
                    dark = dark,
                    onAbout = { openAbout=true;showSettings=true },
                    linkText = linkText,
                    onLinkChange = { linkText = it; linkInfo = null; feedback = null },
                    linkInfo = linkInfo,
                    feedback = feedback,
                    transfers = transfers,
                    completed = completedTransfers,
                    recentHidden = recentHidden,
                    onToggleRecent = {
                        recentHidden=!recentHidden
                        if(recentHidden){recentDetails=null;forgetRecent=null}
                        preferences.edit { putBoolean("home_recent_hidden",recentHidden) }
                    },
                    onQueue = { selectedTab = AppTab.QUEUE },
                    onLibrary = { selectedTab = AppTab.LIBRARY },
                    onRecent = { recentDetails=it },
                    onRecentOpen = { repository.open(it.id) },
                    onRecentForget = { forgetRecent=it },
                    onTorrentQueue = { selectedTab=AppTab.TORRENTS },
                    onPaste = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as AndroidClipboardManager
                        val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!pasted.isNullOrBlank()) {
                            linkText = AVEngine.normalize(pasted)
                            linkInfo = null
                            feedback = null
                        } else {
                            feedback = "Your clipboard is empty."
                        }
                    },
                    onAnalyze = {
                        linkText = AVEngine.normalize(linkText)
                        val result = classifyLink(linkText)
                        if (result == null) {
                            linkInfo = null
                            feedback = "Enter a valid HTTPS link."
                        } else {
                            linkInfo = result
                            mediaLink = linkText
                            feedback = null
                        }
                    },
                    onDownload = { mediaLink = linkText },
                    onTorrentFile = { torrentPicker.launch(arrayOf("application/x-bittorrent","application/octet-stream")) }
                )

                AppTab.QUEUE -> QueueScreen(
                    modifier = Modifier.padding(padding),
                    items = queueTransfers,
                    onRefresh = { refresh() },
                    onOpen = { repository.open(it) },
                    onRemove = { itemId -> scope.launch { withContext(Dispatchers.IO) { repository.remove(itemId) }; refresh() } },
                    onTorrentPause = { itemId, resume -> scope.launch {
                        val ok=withContext(Dispatchers.IO) { runCatching {
                            if(resume) repository.resumeMedia(itemId) else repository.pauseMedia(itemId)
                        }.getOrDefault(false) }
                        if(!ok)android.widget.Toast.makeText(context,trText(context,"Transfer state changed. Refresh and try again."),android.widget.Toast.LENGTH_SHORT).show()
                        refresh()
                    } }
                )
                AppTab.TORRENTS -> GoTorrentScreen(Modifier.padding(padding),torrentTransfers,repository,refresh,{mediaLink=it},{torrentPicker.launch(arrayOf("application/x-bittorrent","application/octet-stream"))})
                AppTab.LIBRARY -> LibraryScreen(
                    modifier = Modifier.padding(padding),
                    items = completedTransfers,
                    libraryRequest=libraryRequest,
                    onOpen = { repository.open(it) },
                    onForget = { ids -> scope.launch { withContext(Dispatchers.IO) { repository.forgetHistory(ids) }; refresh() } }
                )
            }
        }

        }
        recentDetails?.let { item -> MediaDetailsSheet(item,{recentDetails=null},{recentDetails=null;repository.open(item.id)}) }
        forgetRecent?.let { item -> AlertDialog(onDismissRequest={forgetRecent=null},title={Text(tr("Remove from history?"))},
            text={Text(tr("This removes entries from Downbound only. Your saved files stay on your device."))},
            confirmButton={Button(onClick={forgetRecent=null;scope.launch{withContext(Dispatchers.IO){repository.forgetHistory(setOf(item.id))};refresh()}}){Text(tr("Remove"))}},
            dismissButton={TextButton(onClick={forgetRecent=null}){Text(tr("Cancel"))}}) }
        if(showSupport && selectedTab==AppTab.HOME && !showSettings && mediaLink==null) GoSupportDialog(dark){showSupport=false}
        mediaLink?.let { url -> AVQuickPanel(url, { mediaLink = null }, { mediaLink = null; linkText = ""; linkInfo = null; refresh(); selectedTab = if(TorrentInput.isLink(url)||url.startsWith("content://"))AppTab.TORRENTS else AppTab.QUEUE }) }
        if (showSettings) {
            ModalBottomSheet(
                onDismissRequest = { showSettings=false;openAbout=false },
                containerColor = MaterialTheme.colorScheme.background,
                sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded=true)
            ) {
                SettingsSheet(
                    current = themeMode,
                    startInAbout = openAbout,
                    onClose = { showSettings=false;openAbout=false },
                    onSelect = {
                        themeMode = it
                        preferences.edit { putString("theme", it.name) }
                    }
                )
            }
        }
    }
}

@Composable
private fun HomeLanguageControl() {
    val context=LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val selected=AppLanguage.current(context)
    Box(Modifier.padding(start=8.dp)) {
        IconButton(onClick={expanded=true}) {
            Icon(DownboundIcons.Translate,tr("Language"),Modifier.size(23.dp))
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            listOf("system" to tr("System"),"en" to "English","fr" to "Fran\u00e7ais","ar" to "\u0627\u0644\u0639\u0631\u0628\u064a\u0629").forEach{(code,label)->
                DropdownMenuItem(
                    text={Text(label,style=MaterialTheme.typography.bodyMedium)},
                    trailingIcon={if(selected==code)Icon(Icons.Filled.CheckCircle,null,Modifier.size(18.dp))},
                    onClick={expanded=false;AppLanguage.select(context,code)}
                )
            }
        }
    }
}
@Composable
private fun HomeScreen(
    modifier: Modifier,
    dark: Boolean,
    onAbout: () -> Unit,
    linkText: String,
    onLinkChange: (String) -> Unit,
    linkInfo: LinkInfo?,
    feedback: String?,
    transfers: List<DownloadItem>,
    completed: List<DownloadItem>,
    recentHidden:Boolean,
    onToggleRecent:()->Unit,
    onQueue: () -> Unit,
    onLibrary: () -> Unit,
    onRecent: (DownloadItem)->Unit,
    onRecentOpen: (DownloadItem)->Unit,
    onRecentForget: (DownloadItem)->Unit,
    onTorrentQueue: ()->Unit,
    onPaste: () -> Unit,
    onAnalyze: () -> Unit,
    onDownload: () -> Unit,
    onTorrentFile: () -> Unit
) {
    val activeCount=remember(transfers){transfers.count { it.provider!="Torrent" && GoQueueState.inQueue(it.status) }}
    val torrentCount=remember(transfers){transfers.count { it.provider=="Torrent" && GoQueueState.inQueue(it.status) }}
    val recent=remember(completed){
        // The Home preview is post-oriented, while Library retains every saved file.
        completed.asSequence().distinctBy { item ->
            val source=item.sourceKey.substringBefore('|')
            if(source.isNotBlank() && item.provider in setOf("Instagram","Facebook","TikTok","X","YouTube"))
                item.provider+":"+source
            else "id:"+item.id
        }.take(3).toList()
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=12.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(20.dp)) {
        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
            Column(
                Modifier.clip(RoundedCornerShape(18.dp))
                    .clickable(role=Role.Button,onClickLabel=tr("About"),onClick=onAbout)
                    .padding(horizontal=24.dp,vertical=10.dp),
                horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(8.dp)
            ) {
                Image(painterResource(if(dark) R.drawable.go_mark_white else R.drawable.go_mark_black),
                    contentDescription=null,modifier=Modifier.size(64.dp),contentScale=ContentScale.Fit)
                Text("Downbound Go",style=MaterialTheme.typography.headlineMedium,
                    textAlign=TextAlign.Center)
            }
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value=linkText,onValueChange=onLinkChange,modifier=Modifier.fillMaxWidth(),
                    placeholder={Text(tr("Paste a URL"),style=MaterialTheme.typography.bodyLarge)},
                    leadingIcon={Icon(DownboundIcons.Link,null,Modifier.size(20.dp))},
                    trailingIcon={
                        if(linkText.isNotBlank()) IconButton(onClick={onLinkChange("")}) {Icon(Icons.Filled.Close,contentDescription=tr("Clear link"))}
                        else TextButton(onClick=onPaste,contentPadding=PaddingValues(horizontal=12.dp)){Text(tr("Paste"),style=MaterialTheme.typography.labelLarge)}
                    },
                    singleLine=true,textStyle=MaterialTheme.typography.bodyLarge.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Ltr),shape=RoundedCornerShape(14.dp),
                    colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=MaterialTheme.colorScheme.surfaceContainerLow,unfocusedContainerColor=MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor=MaterialTheme.colorScheme.outlineVariant,focusedBorderColor=MaterialTheme.colorScheme.onSurface))
                Button(onClick=onAnalyze,enabled=linkText.isNotBlank(),modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),shape=RoundedCornerShape(14.dp),
                    contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp)) {
                    Text(tr("Continue"),style=MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(8.dp))
                    DirectionalIcon(DownboundIcons.ArrowRight,null,Modifier.size(17.dp))
                }
                if(!feedback.isNullOrBlank()) Text(tr(feedback),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(MaterialTheme.shapes.small).clickable(onClick=onTorrentFile).padding(horizontal=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Icon(DownboundIcons.Folder,null,Modifier.size(20.dp))
                    Text(tr("Open torrent file"),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                }
        }
        Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal=14.dp)) {
                HomeCountRow("In queue",activeCount,DownboundIcons.Download,onQueue)
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                HomeCountRow("Completed",completed.size,DownboundIcons.Folder,onLibrary)
                if(torrentCount>0) {
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    HomeCountRow("Torrents",torrentCount,DownboundIcons.Link,onTorrentQueue)
                }
            }
        }
        if(recent.isNotEmpty()) {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().padding(start=2.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(tr("Recent"),style=MaterialTheme.typography.titleMedium,
                        fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                    IconButton(onClick=onToggleRecent) {
                        Icon(if(recentHidden)DownboundIcons.EyeOff else DownboundIcons.Eye,
                            tr(if(recentHidden)"Show recent" else "Hide recent"),Modifier.size(22.dp),
                            tint=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick=onLibrary) {
                        Icon(DownboundIcons.Folder,tr("View library"),Modifier.size(22.dp),
                            tint=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(horizontal=12.dp,vertical=2.dp)) {
                        recent.forEachIndexed { index,item ->
                            androidx.compose.runtime.key(item.id) {
                                if(recentHidden) HiddenRecentRow()
                                else CompletedRow(item,onDetails={onRecent(item)},onOpen={onRecentOpen(item)},
                                    onForget={onRecentForget(item)},compactRecent=true)
                            }
                            if(index<recent.lastIndex) HorizontalDivider(Modifier.padding(start=56.dp),color=MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Privacy mode never composes the original image, filename or metadata. */
@Composable
private fun HiddenRecentRow() {
    Row(Modifier.fillMaxWidth().heightIn(min=72.dp).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment=Alignment.Center) {
            Icon(DownboundIcons.EyeOff,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            // Soft masks are drawn from fixed dimensions, never from sensitive content.
            Box(Modifier.fillMaxWidth(0.78f).height(12.dp).blur(3.dp).clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha=0.19f)))
            Box(Modifier.fillMaxWidth(0.43f).height(8.dp).blur(3.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha=0.12f)))
        }
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun HomeCountRow(title:String,count:Int,icon:androidx.compose.ui.graphics.vector.ImageVector,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick=onClick).padding(vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Icon(icon,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tr(title),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Text(count.toString(),style=MaterialTheme.typography.titleMedium)
        DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(14.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surface).clickable(onClick=onClick)
        .padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(value,style=MaterialTheme.typography.displaySmall)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(tr(title),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(14.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun DownloadThumb(item:DownloadItem) {
    Surface(Modifier.size(44.dp),shape=RoundedCornerShape(8.dp),color=MaterialTheme.colorScheme.surfaceVariant) {
        val ctx=LocalContext.current
        val local=item.localUri?.takeIf { item.status==DownloadManager.STATUS_SUCCESSFUL &&
            item.title.substringAfterLast('.').lowercase() in setOf("jpg","jpeg","png","webp","gif","bmp") }
        val model=local?:item.thumbnail.takeIf{it.isNotBlank()}
        Box(contentAlignment=Alignment.Center) {
            Icon(if(item.provider=="Torrent") DownboundIcons.Folder else DownboundIcons.Download,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
            if(model!=null) {
                val request=remember(model,ctx){coil.request.ImageRequest.Builder(ctx).data(model).size(128).crossfade(false).build()}
                AsyncImage(model=request,contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompletedRow(item:DownloadItem,onDetails:()->Unit,onOpen:()->Unit,onForget:(()->Unit)?=null,selected:Boolean=false,onToggleSelection:(()->Unit)?=null,compactRecent:Boolean=false) {
    var menu by remember(item.id){mutableStateOf(false)}
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().heightIn(min=if(compactRecent)72.dp else 64.dp).clip(RoundedCornerShape(12.dp))
        .then(if(onToggleSelection!=null) Modifier.selectable(selected=selected,role=Role.Checkbox,onClick=onToggleSelection) else Modifier.combinedClickable(onClick=onDetails,onLongClick={menu=true})).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        DownloadThumb(item)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            val displayTitle=if(compactRecent) remember(item.mediaTitle) {
                item.mediaTitle.replace(Regex("\\s+")," ").trim().ifBlank{item.mediaTitle}
            } else item.mediaTitle
            Text(displayTitle,style=if(compactRecent) MaterialTheme.typography.bodyMedium.copy(fontWeight=FontWeight.Medium)
                else MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(tr(item.provider)+"  ·  "+formatBytes(item.totalBytes),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(onToggleSelection!=null) Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){Checkbox(selected,onCheckedChange=null)} else Box {
            IconButton(onClick={menu=true}){Icon(Icons.Filled.MoreVert,tr("More options"),Modifier.size(20.dp))}
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                DropdownMenuItem(text={Text(tr("Open file"))},onClick={menu=false;onOpen()})
                DropdownMenuItem(text={Text(tr("Media details"))},onClick={menu=false;onDetails()})
                DropdownMenuItem(text={Text(tr("Copy title"))},onClick={menu=false;context.getSystemService(Context.CLIPBOARD_SERVICE).let{it as AndroidClipboardManager}.setPrimaryClip(android.content.ClipData.newPlainText("Title",item.mediaTitle))})
                if(onForget!=null) DropdownMenuItem(text={Text(tr("Remove from history?").removeSuffix("?"))},onClick={menu=false;onForget()})
            }
        }
    }
}

@Composable
private fun QueueScreen(
    modifier: Modifier,
    items: List<DownloadItem>,
    onRefresh: () -> Unit,
    onOpen: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onTorrentPause: (Long,Boolean) -> Unit
) {
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        if(items.isNotEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val working=remember(items){items.count{GoQueueState.isWorking(it.status)}}
            val paused=remember(items){items.count{it.status==DownloadManager.STATUS_PAUSED}}
            val failed=remember(items){items.count{it.status==DownloadManager.STATUS_FAILED}}
            val counts=listOfNotNull(
                if(working>0 || paused==0 && failed==0) "$working "+tr("Active") else null,
                if(paused>0) "$paused "+tr("Paused") else null,
                if(failed>0) "$failed "+tr("Failed") else null
            )
            Text(counts.joinToString("  /  "),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick=onRefresh){Text(tr("Refresh"),style=MaterialTheme.typography.labelLarge)}
        }
        if (items.isEmpty()) {
            GoEmptyState("No downloads","Paste a link on Home.",DownboundIcons.Download,Modifier.weight(1f))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=8.dp,bottom=20.dp)) {
                items(items, key = { it.id }, contentType={it.status==DownloadManager.STATUS_SUCCESSFUL}) { item ->
                    DownloadCard(item, onOpen = { onOpen(item.id) }, onRemove = { onRemove(item.id) }, onTorrentPause={onTorrentPause(item.id,item.status==DownloadManager.STATUS_PAUSED || item.status==DownloadManager.STATUS_FAILED)})
                }
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    modifier: Modifier,
    items: List<DownloadItem>,
    onOpen: (Long) -> Unit,
    onForget: (Set<Long>) -> Unit,
    libraryRequest:Pair<Long,Long>?=null
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var details by remember { mutableStateOf<DownloadItem?>(null) }
    var confirmIds by remember { mutableStateOf<Set<Long>?>(null) }
    var libraryMenu by remember { mutableStateOf(false) }
    val allIds = remember(items) { items.map { it.id }.toSet() }
    var handledRequest by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(libraryRequest,allIds) {
        if(libraryRequest!=null && handledRequest!=libraryRequest.first) {
            items.firstOrNull{it.id==libraryRequest.second}?.let { details=it;handledRequest=libraryRequest.first }
            if(libraryRequest.second==0L)handledRequest=libraryRequest.first
        }
    }

    LaunchedEffect(allIds) {
        selectedIds = selectedIds.intersect(allIds)
        if (allIds.isEmpty()) selectionMode = false
    }

    Box(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        if(items.isEmpty()) {
            GoEmptyState("No saved files","Completed downloads appear here.",DownboundIcons.Folder,Modifier.fillMaxSize())
        } else LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=20.dp)) {
            item(key="library-controls") {
                Column {
                    if(items.isNotEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(items.size.toString()+" "+tr("saved files"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        if (items.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    selectionMode = !selectionMode
                                    if (!selectionMode) selectedIds = emptySet()
                                },
                                shape = CircleShape
                            ) { Text(tr(if (selectionMode) "Done" else "Select")) }
                            if(!selectionMode) Box {
                                IconButton(onClick={libraryMenu=true}){Icon(Icons.Filled.MoreVert,tr("More options"))}
                                DropdownMenu(libraryMenu,{libraryMenu=false}){DropdownMenuItem(text={Text(tr("Clear all"))},onClick={libraryMenu=false;confirmIds=allIds})}
                            }
                        }
                    }

                    if (items.isNotEmpty() && selectionMode) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectionMode) {
                                OutlinedButton(
                                    onClick = { selectedIds = if (selectedIds.containsAll(allIds)) emptySet() else allIds },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(tr(if (selectedIds.containsAll(allIds)) "Deselect all" else "Select all"))
                                }
                                Button(
                                    onClick = { confirmIds = selectedIds },
                                    enabled = selectedIds.isNotEmpty(),
                                    modifier = Modifier.weight(1.2f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Text(tr("Remove selected") + if (selectedIds.isEmpty()) "" else " (" + selectedIds.size + ")")
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                                TextButton(
                                    onClick = { confirmIds = allIds },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(DownboundIcons.Trash, null, Modifier.size(17.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text(tr("Clear all"))
                                }
                            }
                        }
                        if (selectionMode && selectedIds.isNotEmpty()) {
                            Text(
                                selectedIds.size.toString() + " " + tr("selected"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    } else {
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
            items(items, key = { it.id }, contentType = { "download" }) { item ->
                Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                    Box(Modifier.padding(horizontal=14.dp,vertical=4.dp)) {
                        CompletedRow(item,onDetails={details=item},onOpen={onOpen(item.id)},onForget={confirmIds=setOf(item.id)},
                            selected=item.id in selectedIds,onToggleSelection=if(selectionMode){{selectedIds=if(item.id in selectedIds)selectedIds-item.id else selectedIds+item.id}}else null)
                    }
                }
            }
        }
    }

    confirmIds?.let { ids ->
        AlertDialog(
            onDismissRequest = { confirmIds = null },
            title = { Text(tr(if (ids.size == allIds.size) "Clear history?" else "Remove from history?")) },
            text = { Text(tr("This removes entries from Downbound only. Your saved files stay on your device.")) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmIds = null
                        selectedIds = emptySet()
                        selectionMode = false
                        onForget(ids)
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.surface)
                ) { Text(tr("Remove")) }
            },
            dismissButton = { TextButton(onClick = { confirmIds = null }) { Text(tr("Cancel")) } }
        )
    }

    details?.let { item ->
        MediaDetailsSheet(
            item = item,
            onDismiss = { details = null },
            onOpen = { details = null; onOpen(item.id) }
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelection: () -> Unit = {},
    onTorrentPause: () -> Unit = {}
) {
    val statusText = when {
        item.isUnavailable -> "No longer available in Android Downloads"
        item.status == DownloadManager.STATUS_PENDING -> "Waiting"
        item.status == DownloadManager.STATUS_RUNNING -> "Downloading"
        item.status == DownloadManager.STATUS_PAUSED -> if(item.mediaControl)"Paused" else "Paused by Android"
        item.status == DownloadManager.STATUS_SUCCESSFUL -> "Complete"
        item.status == DownloadManager.STATUS_FAILED -> "Failed \u00b7 " + (item.detail ?: downloadFailureReason(item.reason))
        else -> "Checking status"
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(
            enabled = selectionMode || item.status == DownloadManager.STATUS_SUCCESSFUL,
            onClick = { if (selectionMode) onToggleSelection() else onOpen() }
        ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.surfaceVariant else if(item.status==DownloadManager.STATUS_SUCCESSFUL) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
                    Spacer(Modifier.width(4.dp))
                }
                DownloadThumb(item)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.mediaTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        PlatformMark(item.provider)
                        Text(
                            if(item.status == DownloadManager.STATUS_SUCCESSFUL) tr(item.provider) + "  \u00B7  " + formatBytes(item.totalBytes) else tr(item.provider) + "  \u00B7  " + tr(statusText),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (item.status == DownloadManager.STATUS_SUCCESSFUL && !selectionMode) {
                    DirectionalIcon(DownboundIcons.Chevron, contentDescription = tr("Completed"), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (item.status == DownloadManager.STATUS_RUNNING ||
                item.status == DownloadManager.STATUS_PENDING ||
                (item.status == DownloadManager.STATUS_PAUSED && (!item.mediaControl || item.downloadedBytes > 0L && item.totalBytes > 0L))
            ) {
                GoTransferProgress(progress=item.progress,
                    active=item.status==DownloadManager.STATUS_RUNNING,determinate=item.totalBytes>0L)
                Text(
                    if (item.totalBytes > 0L) {
                        if (item.id < 0 && item.totalBytes == 10000L) (item.progress * 100).toInt().toString() + "%"
                        else formatBytes(item.downloadedBytes) + " of " + formatBytes(item.totalBytes)
                    } else if (item.downloadedBytes > 0L) formatBytes(item.downloadedBytes) + " downloaded" else "Preparing transfer",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if(item.mediaControl && item.status in listOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING,DownloadManager.STATUS_PAUSED)) {
                if(!item.detail.isNullOrBlank())Text(tr(item.detail),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick=onTorrentPause,shape=RoundedCornerShape(10.dp)) {
                    Text(tr(if(item.status==DownloadManager.STATUS_PAUSED)"Resume" else "Pause"))
                }
            }
            if(item.provider=="Torrent" && item.status!=DownloadManager.STATUS_SUCCESSFUL) {
                if(item.status!=DownloadManager.STATUS_FAILED && !item.detail.isNullOrBlank()) Text(item.detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(item.status in listOf(DownloadManager.STATUS_RUNNING,DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED)) OutlinedButton(onClick=onTorrentPause,shape=RoundedCornerShape(10.dp)) { Text(tr(if(item.status==DownloadManager.STATUS_RUNNING) "Pause" else "Resume")) }
            }
            if (item.status == DownloadManager.STATUS_RUNNING || item.status == DownloadManager.STATUS_PENDING || item.status == DownloadManager.STATUS_PAUSED) {
                TextButton(onClick = onRemove,modifier=Modifier.align(Alignment.End)) { Text(tr("Cancel")) }
            }
            if (item.status == DownloadManager.STATUS_FAILED || item.isUnavailable) {
                TextButton(onClick = onRemove,modifier=Modifier.align(Alignment.End)) { Text(tr("Remove")) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaDetailsSheet(item: DownloadItem, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    var info by remember(item.id) { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(item.id) {
        info = withContext(Dispatchers.IO) { DownloadRepository(context).details(item.id) }
    }

    val caption = info?.optString("description").orEmpty().trim()
    val normalizedCaption = caption.replace(Regex("\\s+"), " ")
    val normalizedTitle = item.mediaTitle.trim().replace(Regex("\\s+"), " ")
    val description = caption.takeIf { it.isNotBlank() && !normalizedCaption.equals(normalizedTitle, ignoreCase = true) && !it.equals(item.title.trim(), ignoreCase = true) }
    val tags = info?.optJSONArray("tags")?.let { array ->
        (0 until array.length()).map { array.optString(it).trim() }.filter { it.isNotBlank() }.distinct()
    }.orEmpty()
    val tagKeys = tags.map { it.removePrefix("#").lowercase() }.toSet()
    val hashtags = Regex("#[\\p{L}\\p{N}_]+").findAll(normalizedCaption).map { it.value }.distinct()
        .filterNot { it.removePrefix("#").lowercase() in tagKeys }.toList()
    val creator = info?.optString("creator").orEmpty().trim()
    val uploadDate = info?.optString("date").orEmpty().trim()
    val engine = info?.optString("engine").orEmpty().ifBlank { item.provider }
    val source = info?.optString("source").orEmpty().ifBlank { info?.optString("url").orEmpty() }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as AndroidClipboardManager

    fun copy(label: String, value: String) {
        if (value.isBlank()) return
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        android.widget.Toast.makeText(context, trText(context, "Copied"), android.widget.Toast.LENGTH_SHORT).show()
    }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = (with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()} - 72.dp).coerceAtLeast(240.dp))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 14.dp)
        ) {
            GoSheetHeader("Media details",onDismiss)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(item.mediaTitle,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                IconButton(onClick={copy("Title",item.mediaTitle)}){Icon(DownboundIcons.Clipboard,tr("Copy title"),Modifier.size(19.dp))}
            }
            LazyColumn(
                Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp)
            ) {
                if (item.thumbnail.isNotBlank()) {
                    item(key = "preview") {
                        AsyncImage(
                            model = item.thumbnail,
                            contentDescription = tr("Media preview"),
                            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                item(key = "title") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                         Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlatformMark(item.provider)
                            Text(engine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("\u00B7", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatBytes(item.totalBytes), style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if(item.provider=="Torrent") {
                    val files=info?.optJSONArray("files")
                    if(files!=null && files.length()>1) {
                        item(key="torrent-files-heading") { Text(tr("Files"),style=MaterialTheme.typography.titleMedium) }
                        items(files.length(),key={"torrent-export-"+it}) { i ->
                            val f=files.getJSONObject(i)
                            val uri=android.net.Uri.parse(f.optString("uri"))
                            Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.background) {
                                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(f.optString("name"),style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                        Text(formatBytes(f.optLong("size")),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    OutlinedButton(onClick={
                                        if(uri.scheme=="content") runCatching {
                                            val type=context.contentResolver.getType(uri) ?: "application/octet-stream"
                                            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                        }.onFailure{android.widget.Toast.makeText(context,trText(context,"No app can open this file."),android.widget.Toast.LENGTH_SHORT).show()}
                                    },shape=RoundedCornerShape(10.dp)) { Text(tr("Open file")) }
                                }
                            }
                        }
                    }
                }
                if (item.title.isNotBlank() && !item.title.equals(item.mediaTitle, true)) {
                    item(key = "filename") {
                        MediaMetadataRow("Saved as", item.title, "Copy file name") { copy("Saved as", item.title) }
                    }
                }
                if (creator.isNotBlank()) {
                    item(key = "creator") {
                        MediaMetadataRow("Creator", creator, "Copy creator") { copy("Creator", creator) }
                    }
                }
                if (uploadDate.isNotBlank()) {
                    item(key = "date") {
                        MediaMetadataRow("Upload date", uploadDate, "Copy upload date") { copy("Upload date", uploadDate) }
                    }
                }
                if (!description.isNullOrBlank()) {
                    item(key = "description") {
                        MediaMetadataRow("Description", description, "Copy description") { copy("Description", description) }
                    }
                }
                if (tags.isNotEmpty()) {
                    item(key = "tags") {
                        MediaMetadataRow("Tags", tags.joinToString(" \u00b7 "), "Copy tags") { copy("Tags", tags.joinToString(", ")) }
                    }
                }
                if (hashtags.isNotEmpty()) {
                    item(key = "hashtags") {
                        MediaMetadataRow("Hashtags", hashtags.joinToString("  "), "Copy hashtags") { copy("Hashtags", hashtags.joinToString(" ")) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (source.isNotBlank()) {
                    OutlinedButton(
                        onClick = { copy("Source link", source) },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        shape = CircleShape
                    ) {
                        Icon(DownboundIcons.Clipboard, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(tr("Copy link"))
                    }
                }
                Button(
                    onClick = if(item.provider=="Torrent" && (info?.optJSONArray("files")?.length()?:0)>1) onDismiss else onOpen,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    shape = CircleShape
                ) {
                    Icon(DownboundIcons.Folder, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr(if(item.provider=="Torrent" && (info?.optJSONArray("files")?.length()?:0)>1) "Done" else "Open file"))
                }
            }
        }
    }
}

@Composable
private fun MediaMetadataRow(label: String, value: String, copyLabel: String, onCopy: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(label), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onCopy) {
                Icon(DownboundIcons.Clipboard, contentDescription = tr(copyLabel), modifier = Modifier.size(19.dp))
            }
        }
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

private fun distinctHistory(items: List<DownloadItem>): List<DownloadItem> =
    items.distinctBy { item ->
        when {
            !item.localUri.isNullOrBlank() -> "uri:" + item.localUri
            else -> "id:" + item.id
        }
    }

private fun downloadFailureReason(reason: Int): String = when (reason) {
    DownloadManager.ERROR_CANNOT_RESUME -> "Server cannot resume this file"
    DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage unavailable"
    DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "File already exists"
    DownloadManager.ERROR_FILE_ERROR -> "Storage or file error"
    DownloadManager.ERROR_HTTP_DATA_ERROR -> "Network transfer error"
    DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage space"
    DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Too many redirects"
    DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server returned an unsupported response"
    DownloadManager.ERROR_UNKNOWN -> "Unknown download error"
    else -> "Download failed (code $reason)"
}
internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KiB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MiB", mb)
    return String.format(Locale.US, "%.2f GiB", mb / 1024.0)
}

private fun Context.findHostActivity():android.app.Activity? {
    var c:Context=this
    while(c is android.content.ContextWrapper) {
        if(c is android.app.Activity) return c
        val next=c.baseContext
        if(next===c) break
        c=next
    }
    return c as? android.app.Activity
}
