package com.downbound.mobile

import org.json.JSONObject

/** Persisted before the first byte is copied to a MediaStore row. */
internal data class GoExportRecord(val uri:String,val bytes:Long,val mime:String,val sha256:String?=null) {
    init {
        require(isDownloadsUri(uri) && bytes>0 && mime.length in 3..128 &&
            mime.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) &&
            (sha256==null || sha256.matches(Regex("[0-9a-f]{64}"))))
    }
    fun encode()=JSONObject().put("uri",uri).put("bytes",bytes).put("mime",mime).put("sha256",sha256).toString()
    companion object {
        private val downloads=Regex("content://media/(?:external|external_primary)/downloads/[1-9][0-9]{0,18}")
        fun isDownloadsUri(value:String)=downloads.matches(value)
        fun decode(value:String):GoExportRecord {
            require(value.length in 1..4096)
            val j=JSONObject(value)
            return GoExportRecord(j.getString("uri"),j.getLong("bytes"),j.getString("mime"),j.optString("sha256").takeIf{it.isNotBlank() && it!="null"})
        }
    }
}

internal enum class GoExportAction { CLEAR_MISSING, DELETE_PENDING, RECOVER_PUBLISHED, PRESERVE_PUBLISHED, BLOCK }
internal object GoExportPolicy {
    fun decide(owned:Boolean,exists:Boolean,pending:Boolean,actualBytes:Long,expectedBytes:Long,
               mimeMatches:Boolean,abandoned:Boolean):GoExportAction {
        if(!exists)return GoExportAction.CLEAR_MISSING
        if(!owned)return GoExportAction.BLOCK
        if(pending)return GoExportAction.DELETE_PENDING
        if(abandoned)return GoExportAction.PRESERVE_PUBLISHED
        return if(actualBytes==expectedBytes && expectedBytes>0 && mimeMatches)
            GoExportAction.RECOVER_PUBLISHED else GoExportAction.BLOCK
    }
}
