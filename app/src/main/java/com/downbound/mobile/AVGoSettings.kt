package com.downbound.mobile

import androidx.core.content.edit
import android.content.Context
internal object AVGoSettings {
    private fun prefs(c:Context)=c.getSharedPreferences("downbound_preferences",0)
    fun autoPaste(c:Context)=prefs(c).getBoolean("auto_paste",false)
    fun setAutoPaste(c:Context,value:Boolean){prefs(c).edit { putBoolean("auto_paste",value) }}
    fun clipboardUrl(raw:String?):String? {
        val s=raw?.trim()?.takeIf { it.length in 8..8192 } ?: return null
        // Only a copied URL, never passwords, arbitrary text, or content URIs.
        return s.takeIf { !it.any(Char::isWhitespace) && (AVEngine.valid(it) || TorrentInput.isMagnet(it)) }
    }
    fun downloadTree(c:Context)=prefs(c).getString("media_download_tree","").orEmpty()
    fun downloadFolderLabel(c:Context)=prefs(c).getString("media_download_folder_name","").orEmpty()
    fun setDownloadFolder(c:Context,tree:String,label:String){
        check(prefs(c).edit().putString("media_download_tree",tree).putString("media_download_folder_name",label).commit()){"Could not save download folder"}
    }
    fun rateLimit(c:Context)=GoRateLimit.normalize(prefs(c).getInt("media_rate_limit_kib",0))
    fun setRateLimit(c:Context,kib:Int){require(kib in GoRateLimit.presets);prefs(c).edit { putInt("media_rate_limit_kib",kib) }}
    fun preferredHeight(c:Context)=prefs(c).getInt("preferred_height",0).takeIf{it in listOf(0,480,720,1080,1440,2160)}?:0
    fun setPreferredHeight(c:Context,height:Int){require(height in listOf(0,480,720,1080,1440,2160));prefs(c).edit { putInt("preferred_height",height) }}
    fun saveThumbnail(c:Context)=prefs(c).getBoolean("save_thumbnail_default",false)
    fun setSaveThumbnail(c:Context,value:Boolean){prefs(c).edit { putBoolean("save_thumbnail_default",value) }}
    fun audioDefault(c:Context)=prefs(c).getBoolean("audio_default",false)
    fun setAudioDefault(c:Context,value:Boolean){prefs(c).edit { putBoolean("audio_default",value) }}
    fun nightly(c:Context)=prefs(c).getBoolean("ytdlp_nightly",false)
    fun setNightly(c:Context,value:Boolean){check(prefs(c).edit().putBoolean("ytdlp_nightly",value).commit())}
    fun autoUpdate(c:Context)=prefs(c).getBoolean("ytdlp_auto_update",true)
    fun setAutoUpdate(c:Context,value:Boolean){prefs(c).edit { putBoolean("ytdlp_auto_update",value) }}
}