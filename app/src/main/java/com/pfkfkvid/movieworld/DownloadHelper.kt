package com.pfkfkvid.movieworld

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

sealed interface DownloadStartResult {
    data class Enqueued(val downloadId: Long, val fileName: String) : DownloadStartResult
    data class Unavailable(val message: String) : DownloadStartResult
    data class Failed(val message: String) : DownloadStartResult
}

object DownloadHelper {
    private const val TAG = "MovieWorld"

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun isOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            Log.w(TAG, "Connectivity check failed: ${e.message}")
            true
        }
    }

    suspend fun startDownload(
        context: Context,
        movie: Movie,
        option: DownloadOption
    ): DownloadStartResult = withContext(Dispatchers.IO) {
        val url = option.url?.trim()
        if (url.isNullOrBlank()) {
            Log.i(TAG, "No legal direct file for movie='${movie.title}' quality='${option.quality}'")
            return@withContext DownloadStartResult.Unavailable(
                "Is movie ki downloadable file available nahi hai."
            )
        }

        if (!isOnline(context)) {
            Log.w(TAG, "Download blocked: device offline")
            return@withContext DownloadStartResult.Failed(
                "Internet connection nahi hai. Pehle Wi-Fi ya mobile data on karein."
            )
        }

        // Preflight check catches 403/404 links cleanly before handing off to DownloadManager
        try {
            val headRequest = Request.Builder()
                .url(url)
                .head()
                .build()
            probeClient.newCall(headRequest).execute().use { response ->
                val code = response.code
                Log.d(TAG, "Preflight HEAD HTTP $code for ${movie.title} (${option.quality})")
                if (code == 403 || code == 404 || code == 410) {
                    return@withContext DownloadStartResult.Unavailable(
                        "Is movie ki file abhi server par available nahi hai (HTTP $code)."
                    )
                }
                if (code >= 500) {
                    return@withContext DownloadStartResult.Failed(
                        "Video server abhi busy hai (HTTP $code). Thori der baad try karein."
                    )
                }
            }
        } catch (e: Exception) {
            // Some servers reject HEAD or time out briefly; let DownloadManager try directly
            Log.w(TAG, "Preflight check warning (continuing with DownloadManager): ${e.message}")
        }

        val safeTitle = movie.title
            .replace(Regex("[^a-zA-Z0-9]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "Movie" }
        val safeQuality = option.quality.replace(Regex("[^a-zA-Z0-9]+"), "")
        val fileName = "${safeTitle}_${safeQuality}.mp4"

        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return@withContext DownloadStartResult.Failed(
                    "Is phone par Download Manager available nahi hai."
                )

            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("${movie.title} (${option.quality} • ${option.resolution})")
                .setDescription("Movie World se download ho raha hai…")
                .setMimeType("video/mp4")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)

            val id = dm.enqueue(request)
            Log.i(TAG, "DownloadManager enqueued id=$id file=$fileName")
            DownloadStartResult.Enqueued(downloadId = id, fileName = fileName)
        } catch (e: SecurityException) {
            Log.e(TAG, "Storage permission error enqueueing download", e)
            DownloadStartResult.Failed(
                "Storage permission nahi mili. Settings se permission allow karke dobara try karein."
            )
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Invalid download URI or destination", e)
            DownloadStartResult.Failed("Download link valid nahi hai.")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected DownloadManager failure", e)
            DownloadStartResult.Failed(
                "Download start nahi ho saka. Storage aur internet check karke dobara try karein."
            )
        }
    }

    fun getStatusMessage(context: Context, downloadId: Long): String? {
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return null
            val query = DownloadManager.Query().setFilterById(downloadId)
            dm.query(query)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                val titleIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val status = if (statusIndex >= 0) cursor.getInt(statusIndex) else -1
                val reason = if (reasonIndex >= 0) cursor.getInt(reasonIndex) else -1
                val title = if (titleIndex >= 0) cursor.getString(titleIndex) else "Video"

                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        Log.i(TAG, "Download completed id=$downloadId title='$title'")
                        "Download complete! '$title' phone ke Downloads folder mein save ho gaya."
                    }
                    DownloadManager.STATUS_FAILED -> {
                        val reasonText = reasonToMessage(reason)
                        Log.e(TAG, "Download failed id=$downloadId reason=$reason ($reasonText)")
                        "Download complete nahi ho saka: $reasonText"
                    }
                    else -> null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying download status id=$downloadId", e)
            null
        }
    }

    private fun reasonToMessage(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Phone storage full hai."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage available nahi hai."
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "File pehle se Downloads folder mein maujood hai."
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "Server se data receive nahi ho saka."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Download link mein zyada redirects hain."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server ne download allow nahi kiya."
        DownloadManager.ERROR_CANNOT_RESUME -> "Download resume nahi ho saka, dobara try karein."
        DownloadManager.ERROR_FILE_ERROR -> "File save karne mein storage error aaya."
        403, 404 -> "File server par available nahi hai (HTTP $reason)."
        else -> "Network ya server error (code $reason)."
    }
}
