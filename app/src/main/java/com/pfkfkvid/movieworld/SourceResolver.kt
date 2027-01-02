package com.pfkfkvid.movieworld

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface SourceResult {
    data class Found(val options: List<DownloadOption>) : SourceResult
    data object Missing : SourceResult
    data class AuthError(val code: Int) : SourceResult
    data class Error(val message: String) : SourceResult
}

/**
 * Looks up real file URLs in assets/local_downloads.json and, optionally, a configured endpoint.
 * Uses its own HTTP client: the TMDb token is never sent from here.
 */
object SourceResolver {
    private const val TAG = "MovieWorld"
    private val QUALITIES = listOf("480p", "720p", "1080p", "4K")

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private var local: Map<String, Movie> = emptyMap()
    private val remoteCache = ConcurrentHashMap<String, SourceResult>()

    fun init(context: Context) {
        local = try {
            val text = context.assets.open("local_downloads.json").bufferedReader().use { it.readText() }
            val items = JSONObject(text).optJSONArray("items") ?: JSONArray()
            (0 until items.length()).mapNotNull { parseItem(items.getJSONObject(it)) }
                .associateBy { it.key }
        } catch (e: Exception) {
            Log.e(TAG, "local_downloads.json could not be read", e)
            emptyMap()
        }
    }

    private fun parseItem(item: JSONObject): Movie? {
        val id = item.optInt("tmdbId", 0)
        val title = item.optString("title")
        if (id == 0 || title.isBlank()) return null
        return Movie(
            id = id,
            title = title,
            overview = item.optString("overview"),
            poster = item.optString("poster"),
            year = item.optString("year", "—"),
            mediaType = if (item.optString("type") == "tv") MediaType.TV else MediaType.MOVIE,
            language = item.optString("language"),
            licenseNote = item.optString("licenseNote").ifBlank { null },
            downloadOptions = parseOptions(item),
            copyUrl = item.optString("copyUrl").trim().takeIf { it.startsWith("https://") }
        )
    }

    private fun parseSources(sources: JSONObject?, episode: String?): List<DownloadOption> =
        QUALITIES.mapNotNull { quality ->
            val url = sources?.optString(quality).orEmpty().trim()
            if (!url.startsWith("https://")) null
            else DownloadOption(quality, quality, "", url, episode)
        }

    private fun parseOptions(item: JSONObject): List<DownloadOption> {
        val options = parseSources(item.optJSONObject("sources"), null).toMutableList()
        val episodes = item.optJSONArray("episodes") ?: return options
        for (i in 0 until episodes.length()) {
            val ep = episodes.getJSONObject(i)
            val name = ep.optString("title")
            val label = "S${ep.optInt("season", 1)} E${ep.optInt("episode", i + 1)}" +
                if (name.isBlank()) "" else " · $name"
            options.addAll(parseSources(ep.optJSONObject("sources"), label))
        }
        return options
    }

    /** Catalog entries that can be shown even when TMDb did not return them. */
    fun catalog(): List<Movie> = local.values.filter { it.hasDownloadableFile || it.copyUrl != null }

    /** Instant lookup without network: local file first, then the built-in open films. */
    fun localSources(tmdbId: Int, type: MediaType, title: String, year: String): List<DownloadOption> {
        local["${type.api}_$tmdbId"]?.let { return it.downloadOptions }
        if (type != MediaType.MOVIE) return emptyList()
        return LegalMoviesCatalog.findMatch(tmdbId, title, year)?.downloadOptions
            ?.filter { !it.url.isNullOrBlank() }.orEmpty()
    }

    suspend fun resolveDownloadSources(
        tmdbId: Int,
        type: MediaType = MediaType.MOVIE,
        title: String = "",
        year: String = ""
    ): SourceResult {
        val found = localSources(tmdbId, type, title, year)
        if (found.isNotEmpty()) return SourceResult.Found(found)

        val base = BuildConfig.DOWNLOAD_SOURCES_URL.trim().trimEnd('/')
        if (base.isEmpty() || tmdbId <= 0) return SourceResult.Missing
        val key = "${type.api}_$tmdbId"
        remoteCache[key]?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                // Endpoint contract: GET <base>/<movie|tv>/<tmdbId> returns the same shape as one local item.
                client.newCall(Request.Builder().url("$base/${type.api}/$tmdbId").build())
                    .execute().use { response ->
                        val result = when {
                            response.code == 401 || response.code == 403 -> {
                                Log.e(TAG, "Source endpoint AUTH error HTTP ${response.code} for $key")
                                SourceResult.AuthError(response.code)
                            }
                            response.code == 404 -> SourceResult.Missing
                            !response.isSuccessful -> SourceResult.Error("Source server error (HTTP ${response.code})")
                            else -> {
                                val options = parseOptions(JSONObject(response.body?.string().orEmpty()))
                                if (options.isEmpty()) SourceResult.Missing else SourceResult.Found(options)
                            }
                        }
                        if (result is SourceResult.Missing) Log.i(TAG, "No download source for $key")
                        if (result is SourceResult.Found || result is SourceResult.Missing) remoteCache[key] = result
                        result
                    }
            } catch (e: Exception) {
                Log.w(TAG, "Source lookup failed for $key: ${e.message}")
                SourceResult.Error("Could not reach the source server.")
            }
        }
    }
}
