package com.pfkfkvid.movieworld

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        SourceResolver.init(applicationContext)
        Downloads.init(applicationContext)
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

@Composable
fun MovieWorldApp() {
    val focus = LocalFocusManager.current
    var series by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf(Section.URDU) }
    var query by remember { mutableStateOf("") }
    var term by remember { mutableStateOf<String?>(null) }
    var showDownloads by remember { mutableStateOf(false) }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun search() {
        focus.clearFocus()
        term = query.trim().ifEmpty { null }
    }

    Scaffold(containerColor = BgDeep) { padding ->
        val page = Modifier.fillMaxSize().background(BgDeep).padding(padding)
        if (showDownloads) {
            BackHandler { showDownloads = false }
            DownloadsScreen(page) { showDownloads = false }
            return@Scaffold
        }
        Column(page.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MOVIE WORLD", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { showDownloads = true }) { Text("Downloads") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; if (it.isEmpty()) term = null },
                singleLine = true,
                placeholder = { Text("Search", color = TextMuted) },
                trailingIcon = { TextButton(onClick = { search() }) { Text("Go") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.fillMaxWidth()
            )
            TabRow(selectedTabIndex = if (series) 1 else 0, containerColor = BgDeep) {
                Tab(selected = !series, onClick = { series = false }, text = { Text("Movies") })
                Tab(selected = series, onClick = {
                    series = true
                    if (section != Section.ENGLISH) section = Section.URDU
                }, text = { Text("Series") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Section.entries.filter { !series || it.language != null }.forEach {
                    FilterChip(selected = section == it, onClick = { section = it }, label = { Text(it.label) })
                }
            }
            val heading = if (series) "${section.label} Language Series" else when (section) {
                Section.URDU, Section.ENGLISH -> "${section.label} Language Movies"
                else -> "Free ${section.label}"
            }
            Text(heading, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp))
            if (series) {
                SeriesBrowser(Modifier.weight(1f), section.language ?: "ur", term) { query = it; term = it }
            } else if (section.language != null) {
                MovieBrowser(Modifier.weight(1f), section.language!!, term) { query = it; term = it }
            } else {
                FreePage(Modifier.weight(1f), term, cartoons = section == Section.CARTOONS)
            }
        }
    }
}
