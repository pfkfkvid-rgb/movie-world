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

/** The fixed list from local_downloads.json. No paging and no auto-loading. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CatalogList(modifier: Modifier, series: Boolean, language: String?, query: String) {
    val type = if (series) MediaType.TV else MediaType.MOVIE
    val list = SourceResolver.catalog()
        .filter { it.mediaType == type }
        .filter { language == null || it.language == language || it.language == "dual" }
        .filter { query.isEmpty() || Fuzzy.matches(query, it.title) }
        .sortedBy { it.title }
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

    if (list.isEmpty()) {
        Text(
            if (series) "No series with direct links yet." else "No movie found.",
            modifier = modifier.padding(top = 16.dp)
        )
        return
    }
    LazyColumn(
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 160.dp)
    ) {
        itemsIndexed(list, key = { _, it -> it.key }) { index, movie ->
            CatalogCard(movie) { center(index) }
        }
    }
}

@Composable
private fun CatalogCard(movie: Movie, onDownload: () -> Unit) {
    val episodes = movie.downloadOptions.groupBy { it.episodeLabel }
    var season by remember { mutableStateOf<String?>(null) }
    val seasons = episodes.keys.filterNotNull().map { it.substringBefore(" E") }.distinct()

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
                }
            }
            if (movie.mediaType == MediaType.MOVIE) {
                if (movie.hasDownloadableFile) DownloadControl(movie.title, episodes[null].orEmpty(), onDownload)
                else CopyLinkButton(movie.copyUrl)
            } else {
                if (!movie.hasDownloadableFile) CopyLinkButton(movie.copyUrl)
                val selected = season ?: seasons.firstOrNull()
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    seasons.forEach { s ->
                        FilterChip(selected = selected == s, onClick = { season = s },
                            label = { Text("Season ${s.removePrefix("S")}") })
                    }
                }
                episodes.filterKeys { it != null && it.substringBefore(" E") == selected }.forEach { (label, options) ->
                    key(label) {
                        Text(label.orEmpty(), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                        DownloadControl("${movie.title} - $label", options, onDownload)
                    }
                }
            }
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
