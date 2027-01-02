package com.pfkfkvid.movieworld

import android.util.Log
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

object TmdbRepository {
    private const val TAG = "MovieWorld"
    private const val BASE_URL = "https://api.themoviedb.org/3"
    private const val POSTER_BASE = "https://image.tmdb.org/t/p/w500"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val seen = java.util.concurrent.ConcurrentHashMap<String, Movie>()

    suspend fun fetchTrending(type: TypeFilter, lang: LangFilter?): FetchResult =
        browse(type, lang, "trending/movie/week?", "trending/tv/week?", "trending")

    suspend fun fetchPopular(type: TypeFilter, lang: LangFilter?): FetchResult =
        browse(type, lang, "movie/popular?page=1&", "tv/popular?page=1&", "popular")

    private suspend fun browse(
        type: TypeFilter,
        lang: LangFilter?,
        moviePath: String,
        tvPath: String,
        label: String
    ): FetchResult = coroutineScope {
        // Trending/popular cannot filter by language, so a language chip uses discover.
        val movie = if (lang == null) moviePath else
            "discover/movie?sort_by=popularity.desc&with_original_language=${lang.code}&include_adult=false&"
        val tv = if (lang == null) tvPath else
            "discover/tv?sort_by=popularity.desc&with_genres=18&with_original_language=${lang.code}&"
        val jobs = mutableListOf<Deferred<FetchResult>>()
        if (type != TypeFilter.DRAMAS) {
            jobs += async { requestMovies("$BASE_URL/${movie}language=en-US", label, MediaType.MOVIE) }
        }
        if (type != TypeFilter.MOVIES) {
            jobs += async { requestMovies("$BASE_URL/${tv}language=en-US", label, MediaType.TV) }
        }
        merge(jobs.awaitAll())
    }

    private fun merge(results: List<FetchResult>): FetchResult {
        val ok = results.filterIsInstance<FetchResult.Success>()
        if (ok.isEmpty()) return results.first()
        // Interleave movies and dramas so both are visible at the top.
        val longest = ok.maxOf { it.movies.size }
        val mixed = (0 until longest).flatMap { i -> ok.mapNotNull { it.movies.getOrNull(i) } }
        return FetchResult.Success(mixed.distinctBy { it.key })
    }

    private suspend fun searchOnce(term: String): FetchResult = coroutineScope {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val query = "query=$encoded&include_adult=false&language=en-US&page=1"
        merge(
            listOf(
                async { requestMovies("$BASE_URL/search/movie?$query", "search", MediaType.MOVIE) },
                async { requestMovies("$BASE_URL/search/tv?$query", "search", MediaType.TV) }
            ).awaitAll()
        )
    }

    private suspend fun getJson(path: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("$BASE_URL/$path")
                .addHeader("Authorization", "Bearer ${BuildConfig.TMDB_TOKEN.trim()}").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "TMDB HTTP ${response.code}")
                    null
                } else JSONObject(response.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            Log.e(TAG, "TMDB request failed: ${e.message}")
            null
        }
    }

    /** Drama serials for the Dramas page, one TMDb page at a time. */
    suspend fun dramas(page: Int, lang: String, term: String?): List<Movie>? {
        val path = if (term == null) {
            "discover/tv?sort_by=popularity.desc&with_genres=18&with_original_language=$lang&page=$page"
        } else {
            "search/tv?query=${URLEncoder.encode(term, "UTF-8")}&page=$page"
        }
        val results = getJson(path)?.optJSONArray("results") ?: return null
        return (0 until results.length()).map { i ->
            val item = results.getJSONObject(i)
            val poster = item.optString("poster_path")
            Movie(
                id = item.optInt("id"),
                title = item.optString("name"),
                overview = item.optString("overview"),
                poster = if (poster.isBlank() || poster == "null") "" else "$POSTER_BASE$poster",
                year = item.optString("first_air_date").take(4),
                mediaType = MediaType.TV,
                language = item.optString("original_language")
            )
        }
    }

    /** Movies of one language released 2002-2020, one TMDb page at a time. */
    suspend fun movies(page: Int, lang: String, cartoons: Boolean = false): List<Movie>? {
        val genre = if (cartoons) "&with_genres=16" else ""
        val results = getJson(
            "discover/movie?with_original_language=$lang&primary_release_date.gte=2002-01-01" +
                "&primary_release_date.lte=2020-12-31&sort_by=popularity.desc&include_adult=false&page=$page$genre"
        )?.optJSONArray("results") ?: return null
        return (0 until results.length()).map { i ->
            val item = results.getJSONObject(i)
            val id = item.optInt("id")
            val title = item.optString("title")
            val year = item.optString("release_date").take(4)
            val poster = item.optString("poster_path")
            Movie(
                id = id,
                title = title,
                overview = item.optString("overview"),
                poster = if (poster.isBlank() || poster == "null") "" else "$POSTER_BASE$poster",
                year = year,
                language = lang,
                downloadOptions = SourceResolver.localSources(id, MediaType.MOVIE, title, year)
            )
        }
    }

    suspend fun seasons(tvId: Int): List<Int>? {
        val seasons = getJson("tv/$tvId")?.optJSONArray("seasons") ?: return null
        return (0 until seasons.length()).map { seasons.getJSONObject(it).optInt("season_number") }.filter { it > 0 }
    }

    /** Episode number to name. */
    suspend fun episodes(tvId: Int, season: Int): List<Pair<Int, String>>? {
        val list = getJson("tv/$tvId/season/$season")?.optJSONArray("episodes") ?: return null
        return (0 until list.length()).map {
            val e = list.getJSONObject(it)
            e.optInt("episode_number") to e.optString("name")
        }
    }

    fun passes(movie: Movie, type: TypeFilter, lang: LangFilter?): Boolean =
        (type == TypeFilter.ALL ||
            (type == TypeFilter.MOVIES && movie.mediaType == MediaType.MOVIE) ||
            (type == TypeFilter.DRAMAS && movie.mediaType == MediaType.TV)) &&
            (lang == null || movie.language == lang.code)

    /** Typo-tolerant search: direct results, then variant queries and already-seen titles ranked by edit distance. */
    suspend fun searchMovies(term: String, type: TypeFilter, lang: LangFilter?): FetchResult {
        val query = term.trim()
        val first = searchOnce(query)
        if (first !is FetchResult.Success) return first

        val wanted = Fuzzy.normalize(query)
        val exact = first.movies.any { Fuzzy.normalize(it.title) == wanted }
        val pool = LinkedHashMap<String, Movie>()
        first.movies.forEach { pool[it.key] = it }
        if (!exact) {
            coroutineScope {
                Fuzzy.queryVariants(query).map { async { searchOnce(it) } }.awaitAll()
            }.filterIsInstance<FetchResult.Success>()
                .forEach { result -> result.movies.forEach { pool.putIfAbsent(it.key, it) } }
            seen.values.forEach { pool.putIfAbsent(it.key, it) }
            SourceResolver.catalog().forEach { pool.putIfAbsent(it.key, it) }
        }

        val directKeys = first.movies.map { it.key }.toSet()
        val filtered = pool.values
            .filter { passes(it, type, lang) }
            .filter { it.key in directKeys || Fuzzy.matches(query, it.title) }
        val ranked = filtered.sortedBy { Fuzzy.titleDistance(query, it.title) }
        val suggestion = if (exact) null else ranked.firstOrNull {
            Fuzzy.titleDistance(query, it.title) in 1..Fuzzy.allowedTypos(query)
        }?.title
        return FetchResult.Success(ranked, suggestion)
    }

    private fun isDrama(item: JSONObject): Boolean {
        val genres = item.optJSONArray("genre_ids") ?: return false
        return (0 until genres.length()).any { genres.optInt(it) == 18 }
    }

    private suspend fun requestMovies(url: String, label: String, type: MediaType): FetchResult =
        withContext(Dispatchers.IO) {
            val token = BuildConfig.TMDB_TOKEN.trim()
            if (token.isBlank()) {
                Log.w(TAG, "TMDB $label skipped: BuildConfig.TMDB_TOKEN is blank")
                return@withContext FetchResult.MissingToken
            }

            try {
                val request = Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Bearer $token")
                    .addHeader("accept", "application/json")
                    .build()

                Log.d(TAG, "TMDB $label request started")
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 401 || code == 403) {
                        Log.e(TAG, "TMDB $label auth error HTTP $code")
                        return@withContext FetchResult.InvalidToken
                    }
                    if (!response.isSuccessful) {
                        Log.e(TAG, "TMDB $label HTTP error $code")
                        return@withContext FetchResult.HttpError(
                            code = code,
                            message = "Server ne error diya (HTTP $code). Dobara try karein."
                        )
                    }

                    val body = response.body?.string().orEmpty()
                    val json = JSONObject(body.ifBlank { "{}" })
                    val array = json.optJSONArray("results")
                        ?: return@withContext FetchResult.Success(emptyList())

                    val movies = ArrayList<Movie>(array.length())
                    for (i in 0 until array.length()) {
                        val item = array.getJSONObject(i)
                        val title = item.optString(if (type == MediaType.TV) "name" else "title", "Untitled")
                        val posterPath = item.optString("poster_path")
                        // Trending/popular TV includes talk shows etc.; keep drama serials only.
                        if (type == MediaType.TV && !isDrama(item)) continue
                        val id = item.optInt("id")
                        val year = item.optString(if (type == MediaType.TV) "first_air_date" else "release_date")
                            .take(4).ifBlank { "—" }
                        val legalMatch = if (type == MediaType.MOVIE) {
                            LegalMoviesCatalog.findMatch(id, title, year)
                        } else null
                        movies.add(
                            Movie(
                                id = id,
                                title = title,
                                overview = item.optString("overview")
                                    .ifBlank { "Is movie ki description available nahi hai." },
                                poster = if (posterPath.isNotBlank() && posterPath != "null") {
                                    "$POSTER_BASE$posterPath"
                                } else {
                                    legalMatch?.poster.orEmpty()
                                },
                                year = year,
                                rating = item.optDouble("vote_average", 0.0),
                                isLegalSample = legalMatch != null,
                                licenseNote = legalMatch?.licenseNote,
                                downloadOptions = SourceResolver.localSources(id, type, title, year),
                                mediaType = type,
                                language = item.optString("original_language")
                            )
                        )
                    }
                    movies.forEach { seen[it.key] = it }
                    Log.d(TAG, "TMDB $label loaded ${movies.size} movies")
                    FetchResult.Success(movies)
                }
            } catch (e: UnknownHostException) {
                Log.e(TAG, "TMDB $label UnknownHostException: ${e.message}")
                FetchResult.NetworkError("Internet ya TMDB server reachable nahi hai. Wi-Fi ya network check karein.")
            } catch (e: SocketTimeoutException) {
                Log.e(TAG, "TMDB $label SocketTimeoutException: ${e.message}")
                FetchResult.NetworkError("Connection timeout ho gaya. Internet speed check karke dobara try karein.")
            } catch (e: IOException) {
                Log.e(TAG, "TMDB $label IOException: ${e.message}")
                FetchResult.NetworkError("Network error aa gaya. Internet check karke dobara try karein.")
            } catch (e: Exception) {
                Log.e(TAG, "TMDB $label unexpected error", e)
                FetchResult.NetworkError("Movies load karne mein masla aaya. Dobara try karein.")
            }
        }
}
