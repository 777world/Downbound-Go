package com.downbound.mobile

import android.content.Intent
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private var sharedLink by mutableStateOf<String?>(null)
    private var libraryRequest by mutableStateOf<Pair<Long,Long>?>(null)
    private var shareEvent by mutableStateOf(0L)
    private fun dispatch(intent:Intent) {
        if(intent.action=="com.downbound.mobile.LIBRARY") {
            libraryRequest=android.os.SystemClock.elapsedRealtimeNanos() to intent.getLongExtra(GoCompletionNotice.EXTRA_ID,0)
        } else incomingLink(intent)?.let{link->
            sharedLink=link;shareEvent=android.os.SystemClock.elapsedRealtimeNanos()
        }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        libraryRequest?.let{outState.putLong("library_event",it.first);outState.putLong("library_id",it.second)}
        super.onSaveInstanceState(outState)
    }
    private var clipboardLink by mutableStateOf<Pair<Long,String>?>(null)
    private var lastClipboard:String?=null
    private var clipEvent=0L
    private val clipboard by lazy { getSystemService(android.content.ClipboardManager::class.java) }
    private val listener=android.content.ClipboardManager.OnPrimaryClipChangedListener { importClipboard() }
    private fun importClipboard() {
        if(!hasWindowFocus() || !AVGoSettings.autoPaste(this)) return
        val raw=runCatching {
            val description=clipboard.primaryClipDescription
            if(description?.hasMimeType("text/plain")!=true) null
            else clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        }.getOrNull()
        val url=AVGoSettings.clipboardUrl(raw) ?: return
        if(url==lastClipboard) return
        lastClipboard=url
        clipboardLink=(++clipEvent) to url
    }
    override fun onStart() { super.onStart();clipboard.addPrimaryClipChangedListener(listener);lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { AVYtdlpUpdates.schedule(applicationContext);TorrentJobs.reconcile(applicationContext);val store=AVStore(applicationContext);store.abandonedSaf().forEach{job->GoStageFiles.withJobLock(job){GoFolderDestination.cleanup(applicationContext,store,job)}};store.abandonedMedia().forEach{job->GoStageFiles.withJobLock(job){GoMediaExportJournal.cleanupAbandoned(applicationContext,store,job)}} } }
    override fun onStop() { clipboard.removePrimaryClipChangedListener(listener);super.onStop() }
    override fun onWindowFocusChanged(hasFocus:Boolean) { super.onWindowFocusChanged(hasFocus);if(hasFocus) importClipboard() }

    override fun attachBaseContext(newBase: android.content.Context) { super.attachBaseContext(AppLanguage.wrap(newBase)) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(savedInstanceState==null)dispatch(intent)
        else if(savedInstanceState.containsKey("library_event")) libraryRequest=savedInstanceState.getLong("library_event") to savedInstanceState.getLong("library_id")
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.delay(1500); AVEngine.warm(applicationContext) }
        setContent {
            LiveLanguage { DownboundApp(sharedLink = sharedLink, clipboardLink=clipboardLink,libraryRequest=libraryRequest,shareEvent=shareEvent) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatch(intent)
    }

    private fun incomingLink(intent: Intent?): String? {
        if(intent?.action=="com.downbound.mobile.LIBRARY")return null
        return intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.dataString
    }
}
