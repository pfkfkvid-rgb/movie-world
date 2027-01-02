package com.pfkfkvid.movieworld

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private data class Poster(val key: String, val title: String, val year: String, val image: String)

/** Poster grid that asks for the next page when the user scrolls to the end. */
@Composable
private fun <T> EndlessGrid(
    modifier: Modifier,
    resetKey: Any,
    load: suspend (Int) -> List<T>?,
    poster: (T) -> Poster,
    onClick: (T) -> Unit,
    action: (T) -> String
) {
    key(resetKey) {
        val items = remember { mutableStateListOf<T>() }
        var page by remember { mutableStateOf(1) }
        var loadedPage by remember { mutableStateOf(0) }
        var attempt by remember { mutableStateOf(0) }
        var finished by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }

        LaunchedEffect(page, attempt) {
            failed = false
            val next = load(page)
            if (next == null) {
                failed = true
            } else {
                val known = items.map { poster(it).key }.toHashSet()
                val fresh = next.filter { poster(it).key !in known }
                items.addAll(fresh)
                if (fresh.isEmpty()) finished = true
                loadedPage = page
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            items(items, key = { poster(it).key }) { item ->
                val p = poster(item)
                Card(Modifier.clickable { onClick(item) }) {
                    AsyncImage(
                        model = p.image,
                        contentDescription = p.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                    )
                    Column(Modifier.padding(8.dp)) {
                        Text(p.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.year, fontSize = 11.sp)
                        Button(
                            onClick = { onClick(item) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(action(item)) }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                when {
                    failed -> TextButton(onClick = { attempt++ }) { Text("Could not load. Tap to retry") }
                    finished -> Text(if (items.isEmpty()) "Nothing found." else "End of list.")
                    else -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        // Composed only when scrolled into view.
                        // Move on only after the current page has arrived, so no page is skipped.
                        LaunchedEffect(loadedPage) { if (loadedPage == page) page++ }
                    }
                }
            }
        }
    }
}

@Composable
fun FreePage(modifier: Modifier, term: String?, cartoons: Boolean) {
    var open by remember { mutableStateOf<FreeTitle?>(null) }
    EndlessGrid(
        modifier, "$term|$cartoons",
        load = { page ->
            val online = ArchiveRepository.page(page, term, cartoons)
            // The three built-in open cartoons lead the Cartoons list.
            if (cartoons && term == null && page == 1 && online != null) builtInCartoons + online else online
        },
        poster = { Poster(it.identifier, it.title, it.year, it.poster) },
        onClick = { open = it },
        action = { "Download" }
    )
    open?.let { FreeDialog(it) { open = null } }
}

private val builtInCartoons = listOf(
    FreeTitle("Sintel", "Sintel", "2010"),
    FreeTitle("BigBuckBunny_124", "Big Buck Bunny", "2008"),
    FreeTitle("ElephantsDream", "Elephants Dream", "2006")
)

@Composable
private fun FreeDialog(title: FreeTitle, onClose: () -> Unit) {
    val context = LocalContext.current
    var files by remember { mutableStateOf<List<FreeFile>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var season by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(title.identifier) {
        files = ArchiveRepository.files(title.identifier)
        season = files?.firstNotNullOfOrNull { it.season }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(title.title, maxLines = 2) },
        text = {
            val all = files
            Column {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (all == null) Text("Could not load files. Check your internet.")
                else if (all.isEmpty()) Text("No playable file for this title.")
                message?.let { Text(it) }
                val seasons = all.orEmpty().mapNotNull { it.season }.distinct()
                if (seasons.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        seasons.forEach { n ->
                            FilterChip(selected = season == n, onClick = { season = n }, label = { Text("Season $n") })
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(all.orEmpty().filter { seasons.isEmpty() || it.season == season || it.season == null }) { f ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(f.episode?.let { "Episode $it" } ?: f.name, fontSize = 13.sp, maxLines = 2)
                            Text("${f.quality} · ${formatBytes(f.size)}", fontSize = 11.sp)
                            Row {
                                TextButton(onClick = { PlayerActivity.open(context, f.url, title.title) }) { Text("Play") }
                                TextButton(onClick = {
                                    val name = if (f.episode != null) "${title.title} - S${f.season} E${f.episode}" else title.title
                                    message = if (Downloads.add(name, f.quality, f.url)) "Added to Downloads" else "Already in Downloads"
                                }) { Text("Download") }
                            }
                        }
                    }
                }
            }
        }
    )
}

/** Typo-tolerant search returns one page of matches. */
private suspend fun searchPage(
    page: Int,
    term: String,
    type: TypeFilter,
    language: String,
    onSuggestion: (String?) -> Unit
): List<Movie>? {
    if (page > 1) return emptyList()
    val lang = LangFilter.entries.first { it.code == language }
    val result = TmdbRepository.searchMovies(term, type, lang) as? FetchResult.Success ?: return null
    onSuggestion(result.suggestion)
    return result.movies.filter {
        type != TypeFilter.MOVIES || (it.year.toIntOrNull() ?: 0) in 2002..2020
    }
}

@Composable
fun MovieBrowser(modifier: Modifier, language: String, term: String?, onSearch: (String) -> Unit) {
    var open by remember { mutableStateOf<Movie?>(null) }
    var suggestion by remember(term, language) { mutableStateOf<String?>(null) }
    Column(modifier) {
        suggestion?.let { SuggestionChip(onClick = { onSearch(it) }, label = { Text("Did you mean: $it?") }) }
        EndlessGrid(
            Modifier.weight(1f), "$term|$language",
            load = { page ->
                if (term == null) TmdbRepository.movies(page, language)
                else searchPage(page, term, TypeFilter.MOVIES, language) { suggestion = it }
            },
            poster = { Poster(it.key, it.title, it.year, it.poster) },
            onClick = { open = it },
            action = { if (it.hasDownloadableFile) "Download" else "Details" }
        )
    }
    open?.let { MovieDialog(it) { open = null } }
}

@Composable
private fun MovieDialog(movie: Movie, onClose: () -> Unit) {
    val context = LocalContext.current
    var options by remember { mutableStateOf(movie.downloadOptions) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(movie.key) {
        if (options.isEmpty()) {
            when (val r = SourceResolver.resolveDownloadSources(movie.id, movie.mediaType, movie.title, movie.year)) {
                is SourceResult.Found -> options = r.options
                SourceResult.Missing -> message = "Info only: no download link for this movie."
                is SourceResult.AuthError -> message = "Source server refused access (HTTP ${r.code})."
                is SourceResult.Error -> message = r.message
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(movie.title, maxLines = 2) },
        text = {
            Column {
                Text(movie.overview, fontSize = 12.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                message?.let { Text(it, fontSize = 12.sp) }
                options.forEach { option ->
                    val url = option.url ?: return@forEach
                    Row {
                        TextButton(onClick = { PlayerActivity.open(context, url, movie.title) }) {
                            Text("Play ${option.quality}")
                        }
                        TextButton(onClick = {
                            message = if (Downloads.add(movie.title, option.quality, url)) "Added to Downloads"
                            else "Already in Downloads"
                        }) { Text("Download") }
                    }
                }
            }
        }
    )
}

/** Drama serials only, Urdu or English; tapping one shows its seasons. */
@Composable
fun SeriesBrowser(modifier: Modifier, language: String, term: String?, onSearch: (String) -> Unit) {
    var open by remember(term, language) { mutableStateOf<Movie?>(null) }
    var suggestion by remember(term, language) { mutableStateOf<String?>(null) }

    open?.let { show ->
        BackHandler { open = null }
        SeriesPage(modifier, show) { open = null }
        return
    }
    Column(modifier) {
        suggestion?.let { SuggestionChip(onClick = { onSearch(it) }, label = { Text("Did you mean: $it?") }) }
        EndlessGrid(
            Modifier.weight(1f), "$term|$language",
            load = { page ->
                if (term == null) TmdbRepository.dramas(page, language, null)
                else searchPage(page, term, TypeFilter.DRAMAS, language) { suggestion = it }
            },
            poster = { Poster(it.key, it.title, it.year, it.poster) },
            onClick = { open = it },
            action = { "Seasons" }
        )
    }
}

@Composable
private fun SeriesPage(modifier: Modifier, show: Movie, onBack: () -> Unit) {
    val context = LocalContext.current
    var seasons by remember { mutableStateOf<List<Int>?>(null) }
    var season by remember { mutableStateOf(1) }
    var episodes by remember { mutableStateOf<List<Pair<Int, String>>?>(null) }
    var sources by remember { mutableStateOf<List<DownloadOption>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(show.id) {
        val result = SourceResolver.resolveDownloadSources(show.id, MediaType.TV)
        if (result is SourceResult.Found) sources = result.options
        seasons = TmdbRepository.seasons(show.id)
        season = seasons?.firstOrNull() ?: 1
    }
    LaunchedEffect(show.id, season) {
        loading = true
        episodes = TmdbRepository.episodes(show.id, season)
        loading = false
    }

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back to Series") }
            Text(show.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(show.overview, fontSize = 12.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                seasons.orEmpty().forEach { n ->
                    FilterChip(selected = season == n, onClick = { season = n }, label = { Text("Season $n") })
                    Spacer(Modifier.width(6.dp))
                }
            }
            // Download button for the selected season, directly under it.
            val seasonFiles = sources.filter { it.episodeLabel?.startsWith("S$season E") == true }
                .distinctBy { it.episodeLabel?.substringBefore(" ·") }
            Button(
                onClick = {
                    seasonFiles.forEach { o ->
                        o.url?.let { Downloads.add("${show.title} - ${o.episodeLabel}", o.quality, it) }
                    }
                },
                enabled = seasonFiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (seasonFiles.isEmpty()) "Season $season: no download link" else "Download Season $season")
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (episodes == null) Text("Episode list is not available.")
        }
        items(episodes.orEmpty()) { (number, name) ->
            val label = "S$season E$number"
            val files = sources.filter { it.episodeLabel?.substringBefore(" ·") == label }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("Episode $number · $name", fontSize = 13.sp)
                    if (files.isEmpty()) Text("Info only", fontSize = 11.sp)
                    files.forEach { option ->
                        val url = option.url ?: return@forEach
                        Row {
                            TextButton(onClick = { PlayerActivity.open(context, url, "${show.title} $label") }) {
                                Text("Play ${option.quality}")
                            }
                            TextButton(onClick = { Downloads.add("${show.title} - $label", option.quality, url) }) {
                                Text("Download")
                            }
                        }
                    }
                }
            }
        }
    }
}
