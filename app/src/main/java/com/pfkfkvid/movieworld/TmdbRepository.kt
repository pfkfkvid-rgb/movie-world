package com.pfkfkvid.movieworld

import android.util.Log
import kotlinx.coroutines.Dispatchers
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

    suspend fun fetchTrending(): FetchResult =
        requestMovies("$BASE_URL/trending/movie/week?language=en-US", "trending")

    suspend fun fetchPopular(): FetchResult =
        requestMovies("$BASE_URL/movie/popular?language=en-US&page=1", "popular")

    suspend fun searchMovies(term: String): FetchResult {
        val encoded = URLEncoder.encode(term.trim(), "UTF-8")
        return requestMovies(
            "$BASE_URL/search/movie?query=$encoded&include_adult=false&language=en-US&page=1",
            "search"
        )
    }

    private suspend fun requestMovies(url: String, label: String): FetchResult =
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
                        val title = item.optString("title", "Untitled")
                        val posterPath = item.optString("poster_path")
                        val legalMatch = LegalMoviesCatalog.findMatchByTitle(title)
                        movies.add(
                            Movie(
                                id = item.optInt("id"),
                                title = title,
                                overview = item.optString("overview")
                                    .ifBlank { "Is movie ki description available nahi hai." },
                                poster = if (posterPath.isNotBlank() && posterPath != "null") {
                                    "$POSTER_BASE$posterPath"
                                } else {
                                    legalMatch?.poster.orEmpty()
                                },
                                year = item.optString("release_date").take(4).ifBlank { "—" },
                                rating = item.optDouble("vote_average", 0.0),
                                isLegalSample = legalMatch != null,
                                licenseNote = legalMatch?.licenseNote,
                                downloadOptions = legalMatch?.downloadOptions
                                    ?: LegalMoviesCatalog.defaultUnavailableOptions
                            )
                        )
                    }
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
