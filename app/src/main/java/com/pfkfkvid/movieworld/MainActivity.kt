package com.pfkfkvid.movieworld

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

data class Movie(
    val id: Int,
    val title: String,
    val overview: String,
    val poster: String,
    val year: String
)

private val bg = Color(0xFF101116)
private val panel = Color(0xFF1B1D25)
private val accent = Color(0xFFE50938)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MovieWorldApp() }
    }
}

@Composable
fun MovieWorldApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var status by remember { mutableStateOf("Search a movie to get started.") }
    var selected by remember { mutableStateOf<Movie?>(null) }
    var videoUrl by remember { mutableStateOf("") }
    var playingUrl by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = darkColorScheme(
        background = bg, surface = panel, primary = accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(bg).statusBarsPadding().padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            Text("MOVIE WORLD", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
            Text("Discover movies • Play legal videos", color = Color.LightGray, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search movies") },
                trailingIcon = {
                    Text("SEARCH", color = accent, modifier = Modifier.clickable {
                        if (query.isNotBlank()) {
                            loading = true
                            status = "Searching TMDB…"
                            scope.launch {
                                val result = searchMovies(query)
                                movies = result
                                status = if (result.isEmpty()) "No results. Check your token or internet." else "${result.size} movies found."
                                loading = false
                            }
                        }
                    }.padding(8.dp))
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent, unfocusedBorderColor = Color.Gray,
                    focusedLabelColor = accent, cursorColor = accent
                )
            )
            Spacer(Modifier.height(10.dp))
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent)
            Text(status, color = Color.LightGray, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))

            selected?.let { movie ->
                Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(model = movie.poster, contentDescription = movie.title,
                                modifier = Modifier.width(92.dp).height(132.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(movie.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text(movie.year, color = Color.LightGray)
                                Spacer(Modifier.height(6.dp))
                                Text(movie.overview, color = Color.LightGray, fontSize = 12.sp, maxLines = 5)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Legal video URL", color = Color.White, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = videoUrl, onValueChange = { videoUrl = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("Paste a video URL you are allowed to use") }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (videoUrl.startsWith("https://") || videoUrl.startsWith("http://")) {
                                    playingUrl = videoUrl
                                }
                            }, colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                                Text("Play")
                            }
                            OutlinedButton(onClick = {
                                if (videoUrl.startsWith("https://") || videoUrl.startsWith("http://")) {
                                    scope.launch {
                                        status = "Download started…"
                                        val message = downloadToDownloads(context, videoUrl)
                                        status = message
                                    }
                                } else status = "Paste a valid legal video URL first."
                            }) { Text("Download") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            playingUrl?.let { url ->
                Text("PLAYER", color = accent, fontWeight = FontWeight.Bold)
                VideoPlayer(url = url, modifier = Modifier.fillMaxWidth().height(220.dp))
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(movies) { movie ->
                    Row(
                        Modifier.fillMaxWidth().background(panel, RoundedCornerShape(12.dp))
                            .clickable { selected = movie }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(model = movie.poster, contentDescription = movie.title,
                            modifier = Modifier.width(70.dp).height(100.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(movie.title, fontWeight = FontWeight.Bold)
                            Text(movie.year, color = Color.LightGray, fontSize = 12.sp)
                            Text(movie.overview, color = Color.LightGray, fontSize = 12.sp, maxLines = 3)
                            Text("Tap for details", color = accent, fontSize = 11.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Movie information powered by TMDB. This app does not host or provide copyrighted movie files.",
                color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
    }
}

suspend fun searchMovies(term: String): List<Movie> = withContext(Dispatchers.IO) {
    if (BuildConfig.TMDB_TOKEN.isBlank()) return@withContext emptyList()
    try {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val request = Request.Builder()
            .url("https://api.themoviedb.org/3/search/movie?query=$encoded&include_adult=false&language=en-US&page=1")
            .addHeader("Authorization", "Bearer ${BuildConfig.TMDB_TOKEN}")
            .addHeader("accept", "application/json")
            .build()
        OkHttpClient().newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val json = JSONObject(response.body?.string() ?: "{}")
            val array = json.optJSONArray("results") ?: return@withContext emptyList()
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                val path = item.optString("poster_path")
                Movie(
                    id = item.optInt("id"),
                    title = item.optString("title", "Untitled"),
                    overview = item.optString("overview", "No description available."),
                    poster = if (path.isNotBlank() && path != "null") "https://image.tmdb.org/t/p/w500$path" else "",
                    year = item.optString("release_date").take(4)
                )
            }
        }
    } catch (_: Exception) { emptyList() }
}

@Composable
fun VideoPlayer(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        modifier = modifier,
        factory = { ctx -> PlayerView(ctx).apply { this.player = player } },
        update = { it.player = player }
    )
}

suspend fun downloadToDownloads(context: android.content.Context, url: String): String =
    withContext(Dispatchers.IO) {
        try {
            val connection = java.net.URL(url).openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.getInputStream().use { input ->
                val name = url.substringAfterLast('/').substringBefore('?').ifBlank { "movie-video.mp4" }
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext "Could not create download file."
                context.contentResolver.openOutputStream(uri)?.use { output -> input.copyTo(output) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
            "Download saved in your phone's Downloads folder."
        } catch (e: Exception) {
            "Download failed: ${e.message ?: "Please check the URL."}"
        }
    }
