package com.downbound.mobile

import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A visible, user-controlled browser. No background interception or account-cookie export. */
@Composable
internal fun AVBrowser(modifier:Modifier,onAnalyze:(String)->Unit,onQueued:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var detected by remember { mutableStateOf<AVAnalysis?>(null) }
    var detecting by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(setOf<Int>()) }
    val browser=remember {
        WebView(context).apply {
            settings.javaScriptEnabled=true
            settings.domStorageEnabled=true
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.javaScriptCanOpenWindowsAutomatically=false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
            webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                    !AVEngine.valid(request.url.toString())
                override fun onPageStarted(view:WebView,url:String,favicon:android.graphics.Bitmap?) {
                    current=url;address=url;failure=null
                }
                override fun onPageFinished(view:WebView,url:String) {
                    current=url;address=url
                }
            }
            webChromeClient=object:WebChromeClient() {
                override fun onProgressChanged(view:WebView,newProgress:Int) { progress=newProgress }
            }
            setDownloadListener { url,_,_,_,_ ->
                if(AVEngine.valid(url)) pending=url
                else failure="This download is not a public HTTPS file."
            }
        }
    }
    DisposableEffect(browser) { onDispose { browser.stopLoading();browser.destroy() } }
    BackHandler(enabled=browser.canGoBack()) { browser.goBack() }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value=address,onValueChange={address=it},singleLine=true,modifier=Modifier.weight(1f),placeholder={Text(tr("Enter website address"))})
            TextButton(onClick={
                val url=if(address.startsWith("https://",true)) address.trim() else "https://"+address.trim()
                if(AVEngine.valid(url)) {failure=null;browser.loadUrl(url)} else failure="Enter a valid HTTPS link."
            },enabled=address.isNotBlank()) {Text(tr("Go"))}
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp)) {
            TextButton(onClick={browser.goBack()},enabled=browser.canGoBack()) {Text(tr("Back"))}
            TextButton(onClick={browser.reload()},enabled=current.isNotBlank()) {Text(tr("Refresh"))}
            Spacer(Modifier.weight(1f))
            TextButton(onClick={
                val page=current
                detecting=true
                browser.evaluateJavascript(AVBrowserMedia.SCRIPT) { raw ->
                    if(current!=page) { detecting=false }
                    else {
                        val found=AVBrowserMedia.parse(raw.orEmpty(),page)
                        if(found==null) { detecting=false;onAnalyze(page) }
                        else scope.launch {
                            try {
                                val result=withContext(Dispatchers.IO) { AVPublicProvider.validateBrowser(found) }
                                if(current==page) { detected=result;chosen=result.items.indices.toSet() }
                            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
                            catch(e:Exception) { if(current==page) failure="The public media could not be downloaded." }
                            finally { detecting=false }
                        }
                    }
                }
            },enabled=AVEngine.valid(current) && !detecting) {Text(tr(if(detecting) "Finding media" else "Find media"))}
        }
        if(progress in 1..99) LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth())
        failure?.let { Text(tr(it),color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(12.dp)) }
        AndroidView(factory={browser},modifier=Modifier.weight(1f).fillMaxWidth())
    }
    detected?.let { result ->
        AlertDialog(onDismissRequest={detected=null},title={Text(tr("Detected videos"))},
            text={Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(result.title,style=MaterialTheme.typography.bodyMedium,maxLines=2)
                result.items.forEachIndexed { i,_ ->
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked=i in chosen,onCheckedChange={checked -> chosen=if(checked) chosen+i else chosen-i})
                        Text(tr("Video")+" "+(i+1))
                    }
                }
            }},
            confirmButton={TextButton(enabled=chosen.isNotEmpty(),onClick={
                val selection=chosen.sorted().map { result.items[it] }
                detected=null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { selection.forEach { DownloadRepository(context).enqueue(it,result) } }
                        onQueued()
                    } catch(e:kotlinx.coroutines.CancellationException) { throw e }
                    catch(e:Exception) { failure="Could not queue download." }
                }
            }) { Text(tr("Download selected")+" ("+chosen.size+")") }},
            dismissButton={TextButton(onClick={detected=null}) { Text(tr("Cancel")) }})
    }
    pending?.let { url ->
        AlertDialog(onDismissRequest={pending=null},title={Text(tr("Download file"))},
            text={Text(tr("Only publicly accessible files can be saved here."))},
            confirmButton={TextButton(onClick={
                pending=null
                scope.launch {
                    try {withContext(Dispatchers.IO) {DownloadRepository(context).enqueueDirect(url)};onQueued()}
                    catch(e:Exception) {failure=e.message ?: "Could not queue download."}
                }
            }) {Text(tr("Download"))}},
            dismissButton={TextButton(onClick={pending=null}) {Text(tr("Cancel"))}})
    }
}
