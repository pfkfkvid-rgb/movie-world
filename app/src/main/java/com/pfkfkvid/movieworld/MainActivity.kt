package com.pfkfkvid.movieworld

import android.Manifest
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale

private val BgDeep = Color(0xFF0B0D14)
private val SurfaceCard = Color(0xFF151925)
private val SurfaceElevated = Color(0xFF1F2436)
private val AccentCrimson = Color(0xFFFF2E5B)
private val AccentGold = Color(0xFFFFB020)
private val AccentGreen = Color(0xFF22C55E)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)
private val BorderSubtle = Color(0xFF262C40)

private val MovieWorldColors = darkColorScheme(
    primary = AccentCrimson,
    onPrimary = Color.White,
    secondary = AccentGold,
    onSecondary = Color.Black,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted,
    outline = BorderSubtle
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0B0D14")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0B0D14"))
        )
        setContent {
            MaterialTheme(colorScheme = MovieWorldColors) {
                MovieWorldApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieWorldApp() {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableStateOf(HomeTab.TRENDING) }
    var searchQuery by remember { mutableStateOf("") }
    var activeSearchTerm by remember { mutableStateOf<String?>(null) }

    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isMissingToken by remember { mutableStateOf(false) }

    var selectedMovie by remember { mutableStateOf<Movie?>(null) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var downloadingOptionKey by remember { mutableStateOf<String?>(null) }
    var sheetMessage by remember { mutableStateOf<String?>(null) }
    var sheetMessageIsError by remember { mutableStateOf(false) }

    val activeDownloadIds = remember { mutableStateListOf<Long>() }
    var pendingDownloadPair by remember { mutableStateOf<Pair<Movie, DownloadOption>?>(null) }

    fun executeDownload(movie: Movie, option: DownloadOption) {
        val key = "${movie.id}_${option.quality}"
        downloadingOptionKey = key
        sheetMessage = null
        scope.launch {
            val result = DownloadHelper.startDownload(context, movie, option)
            downloadingOptionKey = null
            when (result) {
                is DownloadStartResult.Enqueued -> {
                    activeDownloadIds.add(result.downloadId)
                    sheetMessage = null
                    selectedMovie = null
                    showQualitySheet = false
                    snackbarHostState.showSnackbar(
                        "Download shuru ho gaya: ${result.fileName} (Downloads folder)",
                        duration = SnackbarDuration.Long
                    )
                }
                is DownloadStartResult.Unavailable -> {
                    sheetMessageIsError = false
                    sheetMessage = result.message
                }
                is DownloadStartResult.Failed -> {
                    sheetMessageIsError = true
                    sheetMessage = result.message
                }
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownloadPair
        pendingDownloadPair = null
        if (granted && pending != null) {
            executeDownload(pending.first, pending.second)
        } else {
            sheetMessageIsError = true
            sheetMessage = "File save karne ke liye storage permission zaroori hai."
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val pending = pendingDownloadPair
        pendingDownloadPair = null
        if (pending != null) {
            executeDownload(pending.first, pending.second)
        }
    }

    fun requestAndStartDownload(movie: Movie, option: DownloadOption) {
        if (option.url.isNullOrBlank()) {
            sheetMessageIsError = false
            sheetMessage = "Is movie ki downloadable file available nahi hai. (TMDB sirf movie details aur posters deta hai, movie files nahi.)"
            return
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingDownloadPair = movie to option
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingDownloadPair = movie to option
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        executeDownload(movie, option)
    }

    // Listen for Android DownloadManager completion / failure broadcasts
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
                if (id != -1L && activeDownloadIds.contains(id)) {
                    activeDownloadIds.remove(id)
                    val message = DownloadHelper.getStatusMessage(context, id)
                    if (!message.isNullOrBlank()) {
                        scope.launch {
                            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun applyResult(result: FetchResult) {
        loading = false
        when (result) {
            is FetchResult.Success -> {
                movies = result.movies
                errorMessage = if (result.movies.isEmpty()) "Koi movie nahi mili. Dusra naam try karein." else null
                isMissingToken = false
            }
            FetchResult.MissingToken -> {
                movies = emptyList()
                isMissingToken = true
                errorMessage = "TMDB token build mein set nahi hai. GitHub Secret MOVIEWORLD_TMDB_TOKEN add karke rebuild karein."
            }
            FetchResult.InvalidToken -> {
                movies = emptyList()
                isMissingToken = false
                errorMessage = "TMDB token valid nahi lag raha (HTTP 401/403). Apna API Read Access Token check karein."
            }
            is FetchResult.HttpError -> {
                movies = emptyList()
                isMissingToken = false
                errorMessage = result.message
            }
            is FetchResult.NetworkError -> {
                movies = emptyList()
                isMissingToken = false
                errorMessage = result.message
            }
        }
    }

    fun loadTab(tab: HomeTab) {
        activeTab = tab
        activeSearchTerm = null
        errorMessage = null
        isMissingToken = false
        if (tab == HomeTab.LEGAL) {
            loading = false
            movies = LegalMoviesCatalog.movies
            return
        }
        loading = true
        scope.launch {
            val result = when (tab) {
                HomeTab.TRENDING -> TmdbRepository.fetchTrending()
                HomeTab.POPULAR -> TmdbRepository.fetchPopular()
                HomeTab.LEGAL -> FetchResult.Success(LegalMoviesCatalog.movies)
            }
            applyResult(result)
        }
    }

    fun runSearch() {
        val term = searchQuery.trim()
        if (term.isEmpty()) {
            loadTab(activeTab)
            return
        }
        focusManager.clearFocus()
        activeSearchTerm = term
        loading = true
        errorMessage = null
        isMissingToken = false
        scope.launch {
            val result = TmdbRepository.searchMovies(term)
            applyResult(result)
        }
    }

    LaunchedEffect(Unit) {
        loadTab(HomeTab.TRENDING)
    }

    Scaffold(
        containerColor = BgDeep,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = SurfaceElevated,
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            // Brand header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(listOf(AccentCrimson, Color(0xFFB31243)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(40.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MOVIE WORLD",
                        color = TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Trending movies • Easy downloads",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (BuildConfig.HAS_TMDB_TOKEN) AccentGreen.copy(alpha = 0.16f) else AccentCrimson.copy(alpha = 0.18f),
                    border = BorderStroke(
                        1.dp,
                        if (BuildConfig.HAS_TMDB_TOKEN) AccentGreen.copy(alpha = 0.45f) else AccentCrimson.copy(alpha = 0.5f)
                    )
                ) {
                    Text(
                        text = if (BuildConfig.HAS_TMDB_TOKEN) "TMDB LIVE" else "NO TOKEN",
                        color = if (BuildConfig.HAS_TMDB_TOKEN) AccentGreen else AccentCrimson,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Top Search Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("Search movies…", color = TextMuted) },
                    leadingIcon = {
                        Image(
                            painter = painterResource(id = R.drawable.ic_search),
                            contentDescription = "Search",
                            colorFilter = ColorFilter.tint(TextMuted),
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                searchQuery = ""
                                loadTab(activeTab)
                            }) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_close),
                                    contentDescription = "Clear",
                                    colorFilter = ColorFilter.tint(TextMuted),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SurfaceCard,
                        unfocusedContainerColor = SurfaceCard,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentCrimson,
                        unfocusedBorderColor = BorderSubtle,
                        cursorColor = AccentCrimson
                    )
                )

                Button(
                    onClick = { runSearch() },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentCrimson,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp)
                ) {
                    Text("Go", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            // Category Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HomeTab.entries.forEach { tab ->
                    val selected = activeSearchTerm == null && activeTab == tab
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) AccentCrimson else SurfaceCard,
                        border = BorderStroke(
                            1.dp,
                            if (selected) AccentCrimson else BorderSubtle
                        ),
                        modifier = Modifier.clickable {
                            searchQuery = ""
                            loadTab(tab)
                        }
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) Color.White else TextMuted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Section Title
            val sectionTitle = when {
                activeSearchTerm != null -> "Results for \"$activeSearchTerm\""
                activeTab == HomeTab.TRENDING -> "Trending This Week"
                activeTab == HomeTab.POPULAR -> "Popular Movies"
                else -> "Free Legal Open Movies"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = sectionTitle,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!loading && movies.isNotEmpty()) {
                    Text(
                        text = "${movies.size} movies",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Content Area
            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AccentCrimson)
                            Spacer(Modifier.height(12.dp))
                            Text("Movies load ho rahi hain…", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }

                errorMessage != null && movies.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_info),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(AccentCrimson),
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            if (activeSearchTerm != null) runSearch() else loadTab(activeTab)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentCrimson),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Retry", fontWeight = FontWeight.Bold)
                                    }
                                    if (isMissingToken || activeTab != HomeTab.LEGAL) {
                                        OutlinedButton(
                                            onClick = {
                                                searchQuery = ""
                                                loadTab(HomeTab.LEGAL)
                                            },
                                            border = BorderStroke(1.dp, AccentGreen.copy(alpha = 0.7f)),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("Free Legal", color = AccentGreen, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 20.dp)
                    ) {
                        items(movies, key = { it.id }) { movie ->
                            MoviePosterCard(
                                movie = movie,
                                onClick = {
                                    selectedMovie = movie
                                    showQualitySheet = false
                                    sheetMessage = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Movie Details + Download Quality ModalBottomSheet
    selectedMovie?.let { movie ->
        ModalBottomSheet(
            onDismissRequest = {
                selectedMovie = null
                showQualitySheet = false
                sheetMessage = null
            },
            containerColor = SurfaceCard,
            contentColor = TextPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = BorderSubtle) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    AsyncImage(
                        model = movie.poster,
                        contentDescription = movie.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(96.dp)
                            .height(142.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceElevated)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = movie.title,
                            color = TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(movie.year, color = TextMuted, fontSize = 13.sp)
                            if (movie.rating > 0.0) {
                                Surface(
                                    color = AccentGold.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_star),
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = String.format(Locale.US, "%.1f", movie.rating),
                                            color = AccentGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            if (movie.hasDownloadableFile) {
                                Surface(
                                    color = AccentGreen.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "LEGAL",
                                        color = AccentGreen,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = movie.overview,
                            color = TextMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!movie.licenseNote.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = movie.licenseNote,
                        color = AccentGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(Modifier.height(18.dp))

                if (!showQualitySheet) {
                    // Clean Details View: ONLY the Download button (no URL input, no Play button)
                    Button(
                        onClick = {
                            showQualitySheet = true
                            sheetMessage = if (!movie.hasDownloadableFile) {
                                "Is movie ki legal downloadable file available nahi hai. (TMDB sirf movie info aur posters deta hai.)"
                            } else {
                                null
                            }
                            sheetMessageIsError = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCrimson,
                            contentColor = Color.White
                        )
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_download),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Download",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    // Quality / Size Selection View
                    Text(
                        text = "Select Quality",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))

                    movie.downloadOptions.forEach { option ->
                        val available = !option.url.isNullOrBlank()
                        val key = "${movie.id}_${option.quality}"
                        val busy = downloadingOptionKey == key

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (available) BorderSubtle else BorderSubtle.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable(enabled = !busy && downloadingOptionKey == null) {
                                    requestAndStartDownload(movie, option)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (available) AccentCrimson.copy(alpha = 0.18f) else BorderSubtle.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = option.quality,
                                        color = if (available) AccentCrimson else TextMuted,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.resolution,
                                        color = if (available) TextPrimary else TextMuted,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = option.sizeLabel,
                                        color = TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                if (busy) {
                                    CircularProgressIndicator(
                                        color = AccentCrimson,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(
                                            id = if (available) R.drawable.ic_download else R.drawable.ic_info
                                        ),
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(
                                            if (available) AccentCrimson else TextMuted
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    sheetMessage?.let { msg ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = if (sheetMessageIsError) AccentCrimson.copy(alpha = 0.14f) else SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (sheetMessageIsError) AccentCrimson.copy(alpha = 0.45f) else AccentGold.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_info),
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(
                                        if (sheetMessageIsError) AccentCrimson else AccentGold
                                    ),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = msg,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }

                    if (!movie.hasDownloadableFile) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                selectedMovie = null
                                showQualitySheet = false
                                sheetMessage = null
                                searchQuery = ""
                                loadTab(HomeTab.LEGAL)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AccentGreen.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "Free Legal Movies Dekhein",
                                color = AccentGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoviePosterCard(
    movie: Movie,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(SurfaceElevated)
            ) {
                AsyncImage(
                    model = movie.poster,
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Dark bottom scrim for clean legibility
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC0B0D14))
                            )
                        )
                )

                // Top-left LEGAL badge for genuinely downloadable open films
                if (movie.hasDownloadableFile) {
                    Surface(
                        color = AccentGreen,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_check),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(Color.Black),
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "FREE",
                                color = Color.Black,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }

                // Top-right rating pill
                if (movie.rating > 0.0) {
                    Surface(
                        color = Color(0xCC0B0D14),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_star),
                                contentDescription = null,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f", movie.rating),
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Year pill bottom-left
                Surface(
                    color = Color(0xAA151925),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = movie.year,
                        color = TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                Text(
                    text = movie.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (movie.hasDownloadableFile) "Tap to download" else "Tap for details",
                    color = if (movie.hasDownloadableFile) AccentGreen else AccentCrimson,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
