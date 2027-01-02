package com.pfkfkvid.movieworld

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class DownloadStatus(val label: String) {
    QUEUED("Queued"), ACTIVE("Downloading"), PAUSED("Paused"), COMPLETED("Completed"), FAILED("Failed")
}

data class DownloadItem(
    val id: Long,
    val title: String,
    val quality: String,
    val url: String,
    val fileName: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloaded: Long = 0,
    val total: Long = -1,
    val speed: Long = 0,
    val validator: String? = null,
    val localUri: String? = null,
    val error: String? = null
)

/** Own downloader (Android's DownloadManager cannot pause or limit speed). All state changes happen on Main. */
object Downloads {
    private const val TAG = "MovieWorld"
    const val USER_AGENT = "MovieWorld/3.0 (https://github.com/pfkfkvid-rgb/movie-world)"
    val items = mutableStateListOf<DownloadItem>()
    val maxConcurrent = mutableStateOf(2)          // 0 = unlimited
    val speedLimit = mutableStateOf(0L)            // bytes per second for all downloads together, 0 = unlimited

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = HashMap<Long, Job>()
    private val calls = HashMap<Long, Call>()
    private lateinit var app: Context

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()

    private val prefs get() = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        maxConcurrent.value = prefs.getInt("max", 2)
        speedLimit.value = prefs.getLong("limit", 0L)
        val saved = JSONArray(prefs.getString("items", "[]"))
        for (i in 0 until saved.length()) {
            val o = saved.getJSONObject(i)
            var status = DownloadStatus.valueOf(o.getString("status"))
            // Anything that was running when the app was closed comes back as paused.
            if (status == DownloadStatus.ACTIVE || status == DownloadStatus.QUEUED) status = DownloadStatus.PAUSED
            val fileName = o.getString("fileName")
            items.add(
                DownloadItem(
                    id = o.getLong("id"),
                    title = o.getString("title"),
                    quality = o.getString("quality"),
                    url = o.getString("url"),
                    fileName = fileName,
                    status = status,
                    downloaded = if (status == DownloadStatus.COMPLETED) o.getLong("downloaded")
                    else partFile(fileName).length(),
                    total = o.getLong("total"),
                    validator = o.optString("validator").ifBlank { null },
                    localUri = o.optString("localUri").ifBlank { null }
                )
            )
        }
    }

    private fun save() {
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id).put("title", it.title).put("quality", it.quality)
                    .put("url", it.url).put("fileName", it.fileName).put("status", it.status.name)
                    .put("downloaded", it.downloaded).put("total", it.total)
                    .put("validator", it.validator.orEmpty()).put("localUri", it.localUri.orEmpty())
            )
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    private fun dir(): File =
        (app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir).apply { mkdirs() }

    private fun partFile(fileName: String) = File(dir(), "$fileName.part")

    private fun update(id: Long, change: (DownloadItem) -> DownloadItem) {
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) items[index] = change(items[index])
    }

    fun add(title: String, quality: String, url: String): Boolean {
        if (items.any { it.url == url && it.status != DownloadStatus.FAILED }) return false
        val id = System.currentTimeMillis()
        val safe = title.replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "_").trim('_').take(40).ifBlank { "Video" }
        items.add(0, DownloadItem(id, title, quality, url, "${safe}_${quality}_$id.${extension(url)}"))
        schedule()
        return true
    }

    private fun extension(url: String): String =
        Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
            .takeIf { it in listOf("mp4", "webm", "mkv", "mov", "m4v") } ?: "mp4"

    private fun mimeType(fileName: String): String = when (fileName.substringAfterLast('.')) {
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        else -> "video/mp4"
    }

    fun pause(id: Long) {
        stop(id)
        update(id) { it.copy(status = DownloadStatus.PAUSED, speed = 0) }
        schedule()
    }

    fun resume(id: Long) {
        update(id) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        schedule()
    }

    fun pauseAll() {
        items.filter { it.status == DownloadStatus.ACTIVE || it.status == DownloadStatus.QUEUED }
            .forEach { stop(it.id); update(it.id) { x -> x.copy(status = DownloadStatus.PAUSED, speed = 0) } }
        schedule()
    }

    fun resumeAll() {
        items.filter { it.status == DownloadStatus.PAUSED }
            .forEach { update(it.id) { x -> x.copy(status = DownloadStatus.QUEUED) } }
        schedule()
    }

    /** Cancels a running download, or removes a finished one together with its file. */
    fun cancel(id: Long) {
        val item = items.firstOrNull { it.id == id } ?: return
        stop(id)
        partFile(item.fileName).delete()
        File(dir(), item.fileName).delete()
        item.localUri?.takeIf { it.startsWith("content:") }?.let {
            runCatching { app.contentResolver.delete(Uri.parse(it), null, null) }
        }
        items.removeAll { it.id == id }
        schedule()
    }

    fun setMaxConcurrent(value: Int) {
        maxConcurrent.value = value
        prefs.edit().putInt("max", value).apply()
        // Push the newest extra downloads back to the queue when the limit is lowered.
        if (value > 0) {
            items.filter { it.status == DownloadStatus.ACTIVE }.sortedBy { it.id }.drop(value).forEach {
                stop(it.id)
                update(it.id) { x -> x.copy(status = DownloadStatus.QUEUED, speed = 0) }
            }
        }
        schedule()
    }

    fun setSpeedLimit(value: Long) {
        speedLimit.value = value
        prefs.edit().putLong("limit", value).apply()
    }

    private fun stop(id: Long) {
        jobs.remove(id)?.cancel()
        calls.remove(id)?.cancel()
    }

    private fun schedule() {
        val max = maxConcurrent.value
        var running = items.count { it.status == DownloadStatus.ACTIVE }
        items.filter { it.status == DownloadStatus.QUEUED }.sortedBy { it.id }.forEach { item ->
            if (max == 0 || running < max) {
                running++
                update(item.id) { it.copy(status = DownloadStatus.ACTIVE) }
                jobs[item.id] = scope.launch { run(item.id) }
            }
        }
        save()
        if (running > 0) {
            try {
                ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Could not start download service: ${e.message}")
            }
        }
    }

    private suspend fun run(id: Long) {
        val item = items.firstOrNull { it.id == id } ?: return
        try {
            val uri = withContext(Dispatchers.IO) { transfer(item) }
            update(id) {
                it.copy(status = DownloadStatus.COMPLETED, speed = 0, localUri = uri,
                    downloaded = maxOf(it.downloaded, it.total), total = maxOf(it.downloaded, it.total))
            }
        } catch (e: Exception) {
            // A paused or cancelled job is already handled by the caller.
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Download failed: ${item.title}", e)
            update(id) { it.copy(status = DownloadStatus.FAILED, speed = 0, error = e.message ?: "Network error") }
        }
        jobs.remove(id)
        calls.remove(id)
        schedule()
    }

    /** Runs on IO. Resumes with a Range request; no TMDb header is ever attached. */
    private suspend fun transfer(item: DownloadItem): String {
        val part = partFile(item.fileName)
        var have = part.length()
        val request = Request.Builder().url(item.url).apply {
            if (have > 0) {
                header("Range", "bytes=$have-")
                item.validator?.let { header("If-Range", it) }
            }
        }.build()
        val call = client.newCall(request)
        withContext(Dispatchers.Main) { calls[item.id] = call }
        currentCoroutineContext().ensureActive()

        call.execute().use { response ->
            if (response.code == 416 && have == item.total) return publish(part, item.fileName)
            if (response.code == 401 || response.code == 403) {
                Log.e(TAG, "Media server AUTH error HTTP ${response.code}")
                throw IOException("Access denied by server (HTTP ${response.code})")
            }
            if (!response.isSuccessful) {
                if (response.code == 416) part.delete()
                throw IOException("Server returned HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty response")
            if (body.contentType()?.type == "text") throw IOException("Link is a web page, not a video file")
            if (response.code != 206) have = 0
            val total = if (body.contentLength() >= 0) have + body.contentLength() else -1L
            val validator = response.header("ETag")?.takeUnless { it.startsWith("W/") }
                ?: response.header("Last-Modified")
            withContext(Dispatchers.Main) {
                update(item.id) { it.copy(total = total, downloaded = have, validator = validator) }
                save()
            }

            FileOutputStream(part, have > 0).use { out ->
                val buffer = ByteArray(16 * 1024)
                val input = body.byteStream()
                var windowStart = System.nanoTime()
                var windowBytes = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    currentCoroutineContext().ensureActive()
                    out.write(buffer, 0, read)
                    have += read
                    windowBytes += read
                    val limit = speedLimit.value
                    if (limit > 0) {
                        // Share the global limit between the active downloads.
                        val active = items.count { it.status == DownloadStatus.ACTIVE }.coerceAtLeast(1)
                        delay(read * 1000L * active / limit)
                    }
                    val elapsed = System.nanoTime() - windowStart
                    if (elapsed >= 700_000_000L) {
                        val speed = windowBytes * 1_000_000_000L / elapsed
                        val done = have
                        withContext(Dispatchers.Main) {
                            update(item.id) { it.copy(downloaded = done, speed = speed) }
                        }
                        windowStart = System.nanoTime()
                        windowBytes = 0
                    }
                }
            }
            if (total >= 0 && have != total) throw IOException("Connection lost, press Resume")
            val done = have
            withContext(Dispatchers.Main) { update(item.id) { it.copy(downloaded = done, total = done) } }
        }
        return publish(part, item.fileName)
    }

    /** Android 10+: copy into the public Downloads folder. Older phones keep the file in app storage. */
    private fun publish(part: File, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType(fileName))
                }
                val resolver = app.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    try {
                        resolver.openOutputStream(uri)!!.use { out -> part.inputStream().use { it.copyTo(out) } }
                        part.delete()
                        return uri.toString()
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not copy to Downloads, keeping app copy: ${e.message}")
            }
        }
        val target = File(dir(), fileName)
        if (!part.renameTo(target)) throw IOException("Could not save the file")
        return Uri.fromFile(target).toString()
    }
}

/** Keeps the process alive while downloads run. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Downloads.init(this)
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
        ServiceCompat.startForeground(
            this, 1, notification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        watcher?.cancel()
        watcher = scope.launch {
            while (Downloads.items.any { it.status == DownloadStatus.ACTIVE }) {
                manager.notify(1, notification())
                delay(1000)
            }
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val active = Downloads.items.count { it.status == DownloadStatus.ACTIVE }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, "downloads")
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Movie World")
            .setContentText("Downloading $active file(s)")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    // Android 15 limits dataSync services; pause cleanly instead of crashing.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.pauseAll()
        stopSelf()
    }

    override fun onDestroy() {
        watcher?.cancel()
        super.onDestroy()
    }
}
