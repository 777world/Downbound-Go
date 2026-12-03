package com.downbound.mobile

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.os.Environment
import androidx.core.content.edit
import androidx.core.net.toUri

data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val localUri: String?,
    val reason: Int,
    val isUnavailable: Boolean = false,
    val detail: String? = null,
    val provider: String = "Direct link",
    val thumbnail: String = "",
    val mediaTitle: String = title,
    val sourceKey: String = "",
    val mediaControl: Boolean = false,
    val torrentStats: GoTorrentStats? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

class LegacyDownloadRepository(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val preferences = appContext.getSharedPreferences("downbound_downloads", Context.MODE_PRIVATE)

    fun enqueueDirect(url: String): Long {
        val uri = url.trim().toUri()
        require(uri.scheme == "https") { "Use a secure HTTPS direct file link." }
        require(!uri.host.isNullOrBlank()) { "The link is missing a valid host." }

        val originalName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "downbound-download"
        val safeName = originalName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "downbound-download" }
        val uniqueName = withUniqueSuffix(safeName)
        val request = DownloadManager.Request(uri)
            .setTitle(uniqueName)
            .setDescription("Downloading with Downbound")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, GoDownloadDestination.FOLDER+"/$uniqueName")

        val pending = preferences.getStringSet(KEY_PENDING_NAMES, emptySet()).orEmpty().toMutableSet()
        pending.add(uniqueName)
        preferences.edit { putStringSet(KEY_PENDING_NAMES, pending) }

        val id = try {
            manager.enqueue(request)
        } catch (error: Exception) {
            pending.remove(uniqueName)
            preferences.edit { putStringSet(KEY_PENDING_NAMES, pending) }
            throw error
        }

        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        ids.add(id.toString())
        pending.remove(uniqueName)
        preferences.edit {
            putStringSet(KEY_IDS, ids)
            putStringSet(KEY_PENDING_NAMES, pending)
        }
        return id
    }

    /**
     * Read all tracked downloads in one DownloadManager query.
     * The previous implementation issued one Binder query per history row on every refresh.
     */
    fun snapshot(): List<DownloadItem> {
        reconcilePendingEnqueues()
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toLongOrNull() }.distinct()
        if (ids.isEmpty()) return emptyList()

        val found = HashMap<Long, DownloadItem>(ids.size)
        val cursor = manager.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))
        if (cursor != null) cursor.use { rows ->
            val idCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val titleCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val statusCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val bytesCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val uriCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            val reasonCol = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
            while (rows.moveToNext()) {
                val id = rows.getLong(idCol)
                found[id] = DownloadItem(
                    id = id,
                    title = rows.getString(titleCol) ?: "Download",
                    status = rows.getInt(statusCol),
                    downloadedBytes = rows.getLong(bytesCol),
                    totalBytes = rows.getLong(totalCol),
                    localUri = rows.getString(uriCol),
                    reason = rows.getInt(reasonCol)
                )
            }
        }
        return ids.map { id ->
            found[id] ?: DownloadItem(
                id = id,
                title = "Download #$id",
                status = DownloadManager.STATUS_FAILED,
                downloadedBytes = 0L,
                totalBytes = -1L,
                localUri = null,
                reason = 0,
                isUnavailable = true
            )
        }.sortedByDescending { it.id }
    }

    /** Hide a completed item from Downbound without deleting its downloaded file. */
    fun forget(idsToRemove: Collection<Long>) {
        if (idsToRemove.isEmpty()) return
        val completed = snapshot().filter { it.status == DownloadManager.STATUS_SUCCESSFUL }
        val chosen = idsToRemove.toSet()
        val uris = completed.filter { it.id in chosen }.mapNotNull { it.localUri }.toSet()
        val remove = completed.filter { it.id in chosen || it.localUri in uris }.map { it.id.toString() }.toSet()
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        if (ids.removeAll(remove)) preferences.edit { putStringSet(KEY_IDS, ids) }
    }

    private fun reconcilePendingEnqueues() {
        val pending = preferences.getStringSet(KEY_PENDING_NAMES, emptySet()).orEmpty().toMutableSet()
        if (pending.isEmpty()) return
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        val cursor = manager.query(DownloadManager.Query()) ?: return
        cursor.use {
            val titleColumn = it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val idColumn = it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            while (it.moveToNext()) {
                val title = it.getString(titleColumn) ?: continue
                if (pending.remove(title)) ids.add(it.getLong(idColumn).toString())
            }
        }
        preferences.edit {
            putStringSet(KEY_IDS, ids)
            putStringSet(KEY_PENDING_NAMES, pending)
        }
    }


    fun open(id: Long) {
        val uri = manager.getUriForDownloadedFile(id) ?: return
        val mime = manager.getMimeTypeForDownloadedFile(id) ?: "*/*"
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    fun remove(id: Long) {
        manager.remove(id)
        val ids = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(id.toString())
        preferences.edit { putStringSet(KEY_IDS, ids) }
    }

    private fun withUniqueSuffix(name: String): String {
        val suffix = System.currentTimeMillis().toString(36)
        val dot = name.lastIndexOf('.')
        return if (dot > 0) {
            name.substring(0, dot) + "-" + suffix + name.substring(dot)
        } else {
            name + "-" + suffix
        }
    }

    companion object {
        private const val KEY_IDS = "download_ids"
        private const val KEY_PENDING_NAMES = "pending_names"
    }
}
