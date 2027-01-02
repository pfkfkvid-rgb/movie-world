package com.pfkfkvid.movieworld

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class FreeTitle(val identifier: String, val title: String, val year: String) {
    val poster: String get() = "https://archive.org/services/img/$identifier"
}

data class FreeFile(val season: Int?, val episode: Int?, val name: String, val quality: String, val size: Long, val url: String)

/**
 * Free films and classic TV from Internet Archive. Only items marked public domain or Creative Commons, or released before
 * 1932, are listed. The marks come from uploaders, so they are not a legal guarantee.
 */
object ArchiveRepository {
    private const val TAG = "MovieWorld"
    const val PAGE_SIZE = 60

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun get(url: okhttp3.HttpUrl): JSONObject =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
            JSONObject(response.body?.string().orEmpty())
        }

    /** One page, most downloaded first. Returns null on a network error. */
    suspend fun page(page: Int, term: String?, tv: Boolean): List<FreeTitle>? = withContext(Dispatchers.IO) {
        val collection = if (tv) "classic_tv" else "feature_films"
        val open = "licenseurl:(*publicdomain* OR *creativecommons*)"
        val rights = if (tv) open else "($open OR year:[1890 TO 1931])"
        val words = term.orEmpty().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ").trim()
        val query = "collection:($collection) AND mediatype:(movies) AND $rights" +
            if (words.isEmpty()) "" else " AND title:($words)"
        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "year")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", PAGE_SIZE.toString())
            .addQueryParameter("page", page.toString())
            .addQueryParameter("output", "json")
            .build()
        try {
            val docs = get(url).getJSONObject("response").getJSONArray("docs")
            (0 until docs.length()).map {
                val d = docs.getJSONObject(it)
                FreeTitle(d.getString("identifier"), d.optString("title", d.getString("identifier")), d.optString("year"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Archive list failed: ${e.message}")
            null
        }
    }

    /** Playable MP4 files of one item; season and episode are read from file names like S01E02. */
    suspend fun files(identifier: String): List<FreeFile>? = withContext(Dispatchers.IO) {
        try {
            val url = "https://archive.org/metadata".toHttpUrl().newBuilder().addPathSegment(identifier).build()
            val array = get(url).getJSONArray("files")
            val marker = Regex("(?i)s(\\d{1,2})[ ._-]?e(\\d{1,3})")
            (0 until array.length()).mapNotNull { i ->
                val f = array.getJSONObject(i)
                val name = f.optString("name")
                if (!name.endsWith(".mp4", true) || f.optString("private") == "true") return@mapNotNull null
                val height = f.optString("height").toIntOrNull() ?: 0
                val quality = when {
                    height <= 0 -> "MP4"
                    height <= 576 -> "480p"
                    height <= 800 -> "720p"
                    else -> "1080p"
                }
                val match = marker.find(name)
                val link = "https://archive.org/download".toHttpUrl().newBuilder().addPathSegment(identifier)
                name.split("/").forEach { link.addPathSegment(it) }
                FreeFile(
                    match?.groupValues?.get(1)?.toInt(), match?.groupValues?.get(2)?.toInt(),
                    name.substringAfterLast('/').dropLast(4), quality,
                    f.optString("size").toLongOrNull() ?: -1L, link.build().toString()
                )
            }.sortedWith(compareBy<FreeFile>({ it.season ?: 0 }, { it.episode ?: 0 }, { it.name }, { it.size }))
        } catch (e: Exception) {
            Log.e(TAG, "Archive files failed for $identifier: ${e.message}")
            null
        }
    }
}
