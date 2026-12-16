package com.fullscreen.tube.browser.download

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import io.braveo.media.download.AdaptiveDownloadRequest
import io.braveo.media.download.MediaDownloadCoordinator
import io.braveo.vpn.WireGuardTunnelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class LongPressTarget(
    val imageUrl: String? = null,
    val linkUrl: String? = null
)

internal class BlobTransferSession(
    val transferId: String,
    val ownerKey: Int,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long?,
    val tempFile: File
) {
    val canceled = AtomicBoolean(false)
    var writtenBytes: Long = 0L
        private set
    private val outputLock = Any()
    private var output: FileOutputStream? = FileOutputStream(tempFile)

    fun appendChunk(bytes: ByteArray): Boolean {
        if (canceled.get()) return false
        if (bytes.size > MAX_BLOB_CHUNK_BYTES) {
            throw IllegalArgumentException("Blob chunk exceeded max size (${bytes.size})")
        }
        synchronized(outputLock) {
            if (canceled.get()) return false
            val stream = output ?: return false
            stream.write(bytes)
            writtenBytes += bytes.size
            return true
        }
    }

    fun finishAndClose(): Long {
        synchronized(outputLock) {
            runCatching { output?.flush() }
            runCatching { output?.close() }
            output = null
            return writtenBytes
        }
    }

    fun abortAndDelete() {
        canceled.set(true)
        synchronized(outputLock) {
            runCatching { output?.close() }
            output = null
        }
        runCatching { tempFile.delete() }
    }

    companion object {
        const val MAX_BLOB_CHUNK_BYTES = 256 * 1024
    }
}

internal class BrowserDownloadEngine(
    context: Context,
    val repository: DownloadRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadManager = appContext.getSystemService(DownloadManager::class.java)
    private val dmIdToItemId = ConcurrentHashMap<Long, String>()
    private val itemIdToDmId = ConcurrentHashMap<String, Long>()
    private val activeBlobSessions = ConcurrentHashMap<String, BlobTransferSession>()
    private var pollingJob: Job? = null

    fun enqueueHttpDownload(
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        qualityLabel: String? = null,
        totalBytes: Long? = null
    ): DownloadItem? {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        repository.findActiveDuplicate(url, qualityLabel)?.let { existing ->
            return existing
        }
        val resolvedMime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMimeFromUrl(url)
            ?: "application/octet-stream"
        val guessed = URLUtil.guessFileName(url, contentDisposition, resolvedMime)
        val safeName = sanitizeDownloadFileName(guessed)
        val category = categorizeDownload(resolvedMime, safeName)
        val item = DownloadItem(
            fileName = safeName,
            sourceUrl = url,
            mimeType = resolvedMime,
            category = category,
            qualityLabel = qualityLabel,
            totalBytes = totalBytes?.takeIf { it > 0L },
            status = DownloadStatus.QUEUED
        )

        // When BraveO VPN is active, route downloads in-process so they never leak via system DownloadManager UID.
        val vpnActive = runCatching { WireGuardTunnelManager.getInstance(appContext).isVpnActiveForApp() }.getOrDefault(false)
        if (vpnActive) {
            scope.launch {
                MediaDownloadCoordinator.enqueue(
                    context = appContext,
                    request = AdaptiveDownloadRequest(
                        fileName = safeName,
                        videoUrl = url,
                        mimeType = resolvedMime,
                        qualityLabel = qualityLabel,
                        totalBytes = totalBytes?.takeIf { it > 0L }
                    )
                )
            }
            return item
        }

        repository.upsert(item)

        val dm = downloadManager
        if (dm == null) {
            repository.markFailed(item.id, "System DownloadManager is unavailable")
            return item
        }

        return try {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(safeName)
                setDescription("BraveO download")
                setMimeType(resolvedMime)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "BraveO/$safeName")
            }
            val dmId = dm.enqueue(request)
            dmIdToItemId[dmId] = item.id
            itemIdToDmId[item.id] = dmId
            ensurePolling()
            item
        } catch (exception: Exception) {
            repository.markFailed(item.id, exception.message ?: "Could not start download")
            item
        }
    }

    fun cancel(itemId: String) {
        activeBlobSessions.remove(itemId)?.abortAndDelete()
        itemIdToDmId.remove(itemId)?.let { dmId ->
            dmIdToItemId.remove(dmId)
            runCatching { downloadManager?.remove(dmId) }
        }
        repository.cancel(itemId)
    }

    fun retry(itemId: String) {
        val retried = repository.retry(itemId) ?: return
        if (retried.sourceUrl.startsWith("http://", ignoreCase = true) ||
            retried.sourceUrl.startsWith("https://", ignoreCase = true)
        ) {
            repository.delete(retried.id, deleteLocalFile = false)
            enqueueHttpDownload(
                url = retried.sourceUrl,
                mimeType = retried.mimeType
            )
        } else {
            repository.markFailed(itemId, "Original blob URL expired; please re-trigger download from page")
        }
    }

    fun delete(itemId: String, deleteLocalFile: Boolean = true) {
        activeBlobSessions.remove(itemId)?.abortAndDelete()
        itemIdToDmId.remove(itemId)?.let { dmId ->
            dmIdToItemId.remove(dmId)
            runCatching { downloadManager?.remove(dmId) }
        }
        repository.delete(itemId, deleteLocalFile = deleteLocalFile, context = appContext)
    }

    fun attachBlobBridge(webView: WebView) {
        val ownerKey = System.identityHashCode(webView)
        webView.addJavascriptInterface(
            BlobDownloadBridge(ownerKey),
            BLOB_BRIDGE_NAME
        )
    }

    fun triggerBlobDownload(
        webView: WebView,
        blobUrl: String,
        contentDisposition: String? = null,
        mimeType: String? = null
    ) {
        if (!blobUrl.startsWith("blob:", ignoreCase = true)) return
        val guessed = URLUtil.guessFileName(blobUrl, contentDisposition, mimeType)
        val safeName = sanitizeDownloadFileName(guessed, fallback = "download")
        val blobLit = JSONObject.quote(blobUrl)
        val nameLit = JSONObject.quote(safeName)
        val mimeLit = JSONObject.quote(mimeType ?: "application/octet-stream")
        val js = """
            (function(){'use strict';
              var bridge=window.$BLOB_BRIDGE_NAME;
              if(!bridge)return;
              var blobUrl=$blobLit,fileName=$nameLit,mimeType=$mimeLit;
              var CHUNK=262144;
              fetch(blobUrl).then(function(res){return res.blob();}).then(function(blob){
                var actualMime=blob.type||mimeType||'application/octet-stream';
                var tid=bridge.start(fileName,actualMime,blob.size||0);
                if(!tid)return;
                var offset=0,seq=0;
                function nextSlice(){
                  if(offset>=blob.size){bridge.finish(tid);return;}
                  var slice=blob.slice(offset,Math.min(offset+CHUNK,blob.size));
                  var reader=new FileReader();
                  reader.onload=function(){
                    var res=String(reader.result||'');
                    var idx=res.indexOf(',');
                    var b64=idx>=0?res.substring(idx+1):res;
                    if(!bridge.chunk(tid,seq,b64))return;
                    offset+=slice.size;seq++;
                    nextSlice();
                  };
                  reader.onerror=function(){bridge.error(tid,'Failed reading blob slice');};
                  reader.readAsDataURL(slice);
                }
                nextSlice();
              }).catch(function(e){
                try{var tid=bridge.start(fileName,mimeType,0);if(tid)bridge.error(tid,String(e&&e.message||'Blob fetch failed'));}catch(_){}
              });
            })();
        """.trimIndent()
        webView.post {
            webView.evaluateJavascript(js, null)
        }
    }

    fun cancelBlobTransfersForWebView(webView: WebView) {
        val ownerKey = System.identityHashCode(webView)
        val toCancel = activeBlobSessions.values.filter { it.ownerKey == ownerKey }
        toCancel.forEach { session ->
            activeBlobSessions.remove(session.transferId)
            session.abortAndDelete()
            repository.cancel(session.transferId)
        }
        runCatching { webView.removeJavascriptInterface(BLOB_BRIDGE_NAME) }
    }

    private fun ensurePolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive && dmIdToItemId.isNotEmpty()) {
                pollDownloadManagerOnce()
                delay(500L)
            }
        }
    }

    private fun pollDownloadManagerOnce() {
        val dm = downloadManager ?: return
        val dmIds = dmIdToItemId.keys.toLongArray()
        if (dmIds.isEmpty()) return
        val query = DownloadManager.Query().setFilterById(*dmIds)
        var cursor: Cursor? = null
        try {
            cursor = dm.query(query) ?: return
            val idCol = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
            val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val reasonCol = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
            val uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

            while (cursor.moveToNext()) {
                val dmId = cursor.getLong(idCol)
                val itemId = dmIdToItemId[dmId] ?: continue
                val status = cursor.getInt(statusCol)
                val downloaded = cursor.getLong(downloadedCol).coerceAtLeast(0L)
                val total = cursor.getLong(totalCol).takeIf { it > 0L }

                when (status) {
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> {
                        repository.updateProgress(itemId, downloaded, total)
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val contentUri = runCatching { dm.getUriForDownloadedFile(dmId)?.toString() }.getOrNull()
                            ?: cursor.getString(uriCol)
                            ?: ""
                        repository.markCompleted(itemId, contentUri)
                        dmIdToItemId.remove(dmId)
                        itemIdToDmId.remove(itemId)
                    }
                    DownloadManager.STATUS_FAILED -> {
                        val reason = cursor.getInt(reasonCol)
                        repository.markFailed(itemId, "Download failed (code $reason)")
                        dmIdToItemId.remove(dmId)
                        itemIdToDmId.remove(itemId)
                    }
                }
            }
        } finally {
            cursor?.close()
        }
    }

    private fun publishTempFileToMediaStore(session: BlobTransferSession): String? {
        val resolver = appContext.contentResolver
        val category = categorizeDownload(session.mimeType, session.fileName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = when (category) {
                DownloadCategory.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                DownloadCategory.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                DownloadCategory.FILE -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relPath = when (category) {
                DownloadCategory.VIDEO -> "${Environment.DIRECTORY_MOVIES}/BraveO"
                DownloadCategory.AUDIO -> "${Environment.DIRECTORY_MUSIC}/BraveO"
                DownloadCategory.FILE -> "${Environment.DIRECTORY_DOWNLOADS}/BraveO"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, session.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, session.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(session.tempFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: return null
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri.toString()
            } catch (_: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                return null
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "BraveO"
            ).apply { mkdirs() }
            val dest = File(dir, session.fileName)
            FileInputStream(session.tempFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            return Uri.fromFile(dest).toString()
        }
    }

    private fun guessMimeFromUrl(url: String): String? {
        val ext = MimeTypeMap.getFileExtensionFromUrl(url)?.lowercase() ?: return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private inner class BlobDownloadBridge(private val ownerKey: Int) {
        @JavascriptInterface
        fun start(fileName: String?, mimeType: String?, totalBytes: Long): String {
            val id = UUID.randomUUID().toString()
            val safeName = sanitizeDownloadFileName(fileName)
            val safeMime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            val dir = File(appContext.cacheDir, "blob_dl").apply { mkdirs() }
            val tempFile = File(dir, "$id.part")
            val session = BlobTransferSession(
                transferId = id,
                ownerKey = ownerKey,
                fileName = safeName,
                mimeType = safeMime,
                totalBytes = totalBytes.takeIf { it > 0L },
                tempFile = tempFile
            )
            activeBlobSessions[id] = session
            repository.upsert(
                DownloadItem(
                    id = id,
                    fileName = safeName,
                    sourceUrl = "blob:$safeName",
                    mimeType = safeMime,
                    category = categorizeDownload(safeMime, safeName),
                    downloadedBytes = 0L,
                    totalBytes = session.totalBytes,
                    status = DownloadStatus.DOWNLOADING
                )
            )
            return id
        }

        @JavascriptInterface
        fun chunk(transferId: String?, seq: Int, base64Data: String?): Boolean {
            if (transferId.isNullOrBlank() || base64Data == null || seq < 0) return false
            val session = activeBlobSessions[transferId] ?: return false
            if (session.ownerKey != ownerKey || session.canceled.get()) return false
            return try {
                val decoded = Base64.decode(base64Data, Base64.DEFAULT)
                val ok = session.appendChunk(decoded)
                if (ok) {
                    repository.updateProgress(transferId, session.writtenBytes, session.totalBytes)
                }
                ok
            } catch (exception: Exception) {
                activeBlobSessions.remove(transferId)?.abortAndDelete()
                repository.markFailed(transferId, exception.message ?: "Blob chunk error")
                false
            }
        }

        @JavascriptInterface
        fun finish(transferId: String?) {
            if (transferId.isNullOrBlank()) return
            val session = activeBlobSessions.remove(transferId) ?: return
            if (session.ownerKey != ownerKey || session.canceled.get()) {
                session.abortAndDelete()
                return
            }
            scope.launch {
                try {
                    session.finishAndClose()
                    val uri = publishTempFileToMediaStore(session)
                    if (uri != null) {
                        repository.markCompleted(transferId, uri)
                    } else {
                        repository.markFailed(transferId, "Failed to save downloaded file")
                    }
                } catch (exception: Exception) {
                    repository.markFailed(transferId, exception.message ?: "Failed to save downloaded file")
                } finally {
                    runCatching { session.tempFile.delete() }
                }
            }
        }

        @JavascriptInterface
        fun error(transferId: String?, message: String?) {
            if (transferId.isNullOrBlank()) return
            activeBlobSessions.remove(transferId)?.abortAndDelete()
            repository.markFailed(transferId, message ?: "Blob download failed")
        }
    }

    companion object {
        const val BLOB_BRIDGE_NAME = "__braveoBlobDl"
    }
}
