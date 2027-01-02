package com.pfkfkvid.movieworld

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A link that points straight at a video file can be downloaded; anything else is only copied. */
private fun isDirect(url: String): Boolean {
    val path = Uri.parse(url).path.orEmpty().lowercase()
    return listOf(".mp4", ".mkv", ".webm", ".m4v", ".mov").any { path.endsWith(it) }
}

private val cartoonTitles = setOf("big buck bunny", "sintel", "elephants dream", "spring", "coffee run", "hero",
    "the daily dweebs", "glass half", "cosmos laundromat", "sita sings the blues")

/** Same film from TMDb and from the local list must appear once. */
private fun sameTitle(movie: Movie) = "${movie.mediaType}|${Fuzzy.normalize(movie.title)}|${movie.year}"

/** One page of TMDb titles (information only unless a direct link is configured). Null on failure. */
private suspend fun onlinePage(
    page: Int, series: Boolean, language: String?, cartoons: Boolean, query: String,
    onSuggestion: (String?) -> Unit
): List<Movie>? {
    if (query.isNotEmpty()) {
        if (page > 1) return emptyList()
        val type = if (series) TypeFilter.DRAMAS else TypeFilter.MOVIES
        val lang = LangFilter.entries.firstOrNull { it.code == language }
        val result = TmdbRepository.searchMovies(query, type, lang) as? FetchResult.Success ?: return null
        onSuggestion(result.suggestion)
        return result.movies
    }
    val codes = language?.let { listOf(it) } ?: listOf("ur", "en")
    val pages = codes.map {
        if (series) TmdbRepository.dramas(page, it, null) else TmdbRepository.movies(page, it, cartoons)
    }
    if (pages.all { it == null }) return null
    val lists = pages.filterNotNull()
    val longest = lists.maxOfOrNull { it.size } ?: 0
    return (0 until longest).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
}

/** Local list first, then the TMDb catalog, loaded page by page while scrolling. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CatalogList(
    modifier: Modifier, series: Boolean, language: String?, cartoons: Boolean, query: String,
    onSearch: (String) -> Unit
) {
    key(series, language, cartoons, query) {
        val type = if (series) MediaType.TV else MediaType.MOVIE
        val local = remember {
            SourceResolver.catalog()
                .filter { it.mediaType == type }
                .filter { language == null || it.language == language || it.language == "dual" }
                .filter { !cartoons || it.title.lowercase() in cartoonTitles }
                .filter { query.isEmpty() || Fuzzy.matches(query, it.title) }
                .sortedBy { it.title }
        }
        val online = remember { mutableStateListOf<Movie>() }
        var page by remember { mutableStateOf(1) }
        var loadedPage by remember { mutableStateOf(0) }
        var attempt by remember { mutableStateOf(0) }
        var finished by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var suggestion by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(page, attempt) {
            // Wait a moment while the user is still typing.
            if (query.isNotEmpty()) delay(500)
            failed = false
            val next = onlinePage(page, series, language, cartoons, query) { suggestion = it }
            if (next == null) {
                failed = true
            } else {
                val ids = (local + online).map { it.key }.toHashSet()
                val titles = (local + online).map(::sameTitle).toHashSet()
                val fresh = next.filter { it.key !in ids && sameTitle(it) !in titles }.distinctBy { it.key }
                online.addAll(fresh)
                if (next.isEmpty()) finished = true
                loadedPage = page
            }
        }

        val state = rememberLazyListState()
        val scope = rememberCoroutineScope()
        // Move the card being downloaded to the middle of the screen.
        fun center(index: Int) {
            scope.launch {
                val info = state.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@launch
                val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
                state.animateScrollBy((item.offset + item.size / 2 - middle).toFloat())
            }
        }

        val all = local + online
        LazyColumn(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 160.dp)
        ) {
            itemsIndexed(all, key = { _, it -> it.key }) { index, movie ->
                CatalogCard(movie) { center(index) }
            }
            item(key = "footer") {
                Column {
                    suggestion?.let { SuggestionChip(onClick = { onSearch(it) }, label = { Text("Did you mean: $it?") }) }
                    when {
                        failed -> TextButton(onClick = { attempt++ }) {
                            Text("Could not load more (check internet). Tap to retry")
                        }
                        finished -> Text(if (all.isEmpty()) "Nothing found." else "End of list.")
                        else -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            // Runs only when the end of the list is on screen.
                            LaunchedEffect(loadedPage) { if (loadedPage == page) page++ }
                        }
                    }
                }
            }
        }
    }
}

private fun referenceLink(movie: Movie): String? =
    movie.copyUrl ?: if (movie.id > 0) "https://www.themoviedb.org/${movie.mediaType.api}/${movie.id}" else null

@Composable
private fun CatalogCard(movie: Movie, onDownload: () -> Unit) {
    // Also ask the configured source endpoint, if there is one.
    var options by remember(movie.key) { mutableStateOf(movie.downloadOptions) }
    LaunchedEffect(movie.key) {
        if (options.isEmpty() && movie.mediaType == MediaType.MOVIE) {
            val result = SourceResolver.resolveDownloadSources(movie.id, movie.mediaType, movie.title, movie.year)
            if (result is SourceResult.Found) options = result.options
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row {
                AsyncImage(
                    model = movie.poster,
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(96.dp).height(140.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(movie.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(languageLabel(movie.language), fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    Text(movie.year, fontSize = 12.sp)
                    movie.licenseNote?.let { Text(it, fontSize = 11.sp) }
                    if (options.isEmpty()) Text("Info only: no direct download link", fontSize = 11.sp)
                }
            }
            if (movie.mediaType == MediaType.TV) {
                SeasonsSection(movie, onDownload)
            } else if (options.isNotEmpty()) {
                DownloadControl(movie.title, options, onDownload)
            } else {
                CopyLinkButton(referenceLink(movie))
            }
        }
    }
}

/** Seasons and episodes: TMDb supplies the structure, direct links come only from the local list or endpoint. */
@Composable
private fun SeasonsSection(show: Movie, onDownload: () -> Unit) {
    var expanded by rememberSaveable(show.key) { mutableStateOf(false) }
    var season by rememberSaveable(show.key) { mutableStateOf(1) }
    var seasons by remember(show.key) { mutableStateOf<List<Int>>(emptyList()) }
    var episodes by remember(show.key) { mutableStateOf<List<Pair<Int, String>>?>(null) }
    var options by remember(show.key) { mutableStateOf(show.downloadOptions) }
    var loading by remember(show.key) { mutableStateOf(false) }
    val online = show.id > 0

    // Local series without a TMDb id list their own seasons.
    val localSeasons = options.mapNotNull { it.episodeLabel?.substringBefore(" E")?.removePrefix("S")?.toIntOrNull() }

    LaunchedEffect(expanded) {
        if (!expanded || !online) return@LaunchedEffect
        if (options.isEmpty()) {
            val result = SourceResolver.resolveDownloadSources(show.id, MediaType.TV)
            if (result is SourceResult.Found) options = result.options
        }
        seasons = TmdbRepository.seasons(show.id).orEmpty()
    }
    val allSeasons = (seasons + localSeasons).distinct().sorted()
    val selected = if (season in allSeasons) season else allSeasons.firstOrNull() ?: season

    LaunchedEffect(expanded, selected, seasons) {
        if (!expanded || !online) return@LaunchedEffect
        loading = true
        episodes = TmdbRepository.episodes(show.id, selected)
        loading = false
    }

    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide Seasons" else "Show Seasons & Episodes")
    }
    if (!expanded) {
        if (options.isEmpty()) CopyLinkButton(referenceLink(show))
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        allSeasons.forEach { n ->
            FilterChip(selected = selected == n, onClick = { season = n }, label = { Text("Season $n") })
        }
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

    val byEpisode = options.filter { it.episodeLabel?.startsWith("S$selected E") == true }
        .groupBy { it.episodeLabel!!.substringAfter(" E").substringBefore(" ·").toInt() }
    val names = LinkedHashMap<Int, String>()
    episodes.orEmpty().forEach { names[it.first] = it.second }
    byEpisode.forEach { (n, o) -> names.getOrPut(n) { o.first().episodeLabel!!.substringAfter("· ", "") } }
    if (!loading && names.isEmpty()) Text("Episode list is not available.", fontSize = 12.sp)

    names.toSortedMap().forEach { (number, name) ->
        key(selected, number) {
            Text("S$selected E$number · $name", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            val files = byEpisode[number]
            if (files != null) DownloadControl("${show.title} - S$selected E$number", files, onDownload)
            else CopyLinkButton(referenceLink(show)?.let { link ->
                if (online) "$link/season/$selected/episode/$number" else link
            })
        }
    }
}

/** For items that only have a reference link: copies it, never starts a download. */
@Composable
private fun CopyLinkButton(url: String?) {
    if (url == null) return
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Button(
        onClick = { clipboard.setText(AnnotatedString(url)); copied = true },
        modifier = Modifier.fillMaxWidth().height(50.dp)
    ) { Text("Copy Link", maxLines = 1, softWrap = false) }
    if (copied) Text("Link copied", fontSize = 12.sp)
}

/** Quality choice, the Copy & Download button and the live tracker attached under it. */
@Composable
private fun DownloadControl(title: String, options: List<DownloadOption>, onDownload: () -> Unit) {
    if (options.isEmpty()) return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var quality by remember { mutableStateOf(options.last().quality) }
    var message by remember { mutableStateOf<String?>(null) }
    val url = (options.firstOrNull { it.quality == quality } ?: options.last()).url ?: return
    val item = Downloads.items.firstOrNull { it.url == url }

    LaunchedEffect(message) {
        if (message != null) { delay(3000); message = null }
    }

    Column(Modifier.fillMaxWidth()) {
        if (options.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { o ->
                    FilterChip(selected = o.quality == quality, onClick = { quality = o.quality; message = null },
                        label = { Text(o.quality) })
                }
            }
        }
        Button(
            onClick = {
                clipboard.setText(AnnotatedString(url))
                message = when {
                    !isDirect(url) -> "Link copied (external link, not downloaded)"
                    item?.status == DownloadStatus.FAILED || item?.status == DownloadStatus.PAUSED -> {
                        Downloads.resume(item.id)
                        "Link copied & download started"
                    }
                    Downloads.add(title, quality, url) -> "Link copied & download started"
                    else -> "Link copied. Already in Downloads"
                }
                onDownload()
            },
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) { Text(if (isDirect(url)) "Copy & Download" else "Copy Link", fontWeight = FontWeight.Bold) }
        message?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }

        if (item != null) {
            val fraction = if (item.total > 0) (item.downloaded.toFloat() / item.total).coerceIn(0f, 1f) else 0f
            Text(item.status.label, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (item.status != DownloadStatus.COMPLETED) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text("Speed: " + if (item.status == DownloadStatus.ACTIVE) "${formatBytes(item.speed)}/s" else "-",
                    fontSize = 12.sp)
                val percent = if (item.total > 0) " (${(fraction * 100).toInt()}%)" else ""
                Text("Downloaded: ${formatBytes(item.downloaded)}$percent", fontSize = 12.sp)
                Text("Remaining: " + if (item.total > 0) formatBytes(item.total - item.downloaded) else "unknown",
                    fontSize = 12.sp)
            } else {
                Text("Downloaded: ${formatBytes(item.total)}", fontSize = 12.sp)
            }
            item.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            Row {
                when (item.status) {
                    DownloadStatus.ACTIVE, DownloadStatus.QUEUED ->
                        TextButton(onClick = { Downloads.pause(item.id) }) { Text("Pause") }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED ->
                        TextButton(onClick = { Downloads.resume(item.id) }) { Text("Resume") }
                    DownloadStatus.COMPLETED -> TextButton(onClick = {
                        item.localUri?.let { PlayerActivity.open(context, it, title) }
                    }) { Text("Play") }
                }
                TextButton(onClick = { Downloads.cancel(item.id) }) {
                    Text(if (item.status == DownloadStatus.COMPLETED) "Delete" else "Cancel")
                }
            }
        } else {
            TextButton(onClick = { PlayerActivity.open(context, url, title) }) { Text("Play online") }
        }
    }
}
