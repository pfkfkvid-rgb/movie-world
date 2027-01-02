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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import kotlinx.coroutines.launch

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
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(applicationContext).okHttpClient {
                okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("User-Agent", Downloads.USER_AGENT).build())
                }.build()
            }.build()
        )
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
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var series by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var cartoons by remember { mutableStateOf(false) }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = BgDeep) {
                DownloadsScreen(Modifier.fillMaxSize()) { scope.launch { drawer.close() } }
            }
        }
    ) {
        Scaffold(containerColor = BgDeep) { padding ->
            Column(Modifier.fillMaxSize().background(BgDeep).padding(padding).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { scope.launch { drawer.open() } }) { Text("Downloads", maxLines = 1, softWrap = false) }
                    Text("MOVIE WORLD", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search", color = TextMuted) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth()
                )
                TabRow(selectedTabIndex = if (series) 1 else 0, containerColor = BgDeep) {
                    Tab(selected = !series, onClick = { series = false }, text = { Text("Movies") })
                    Tab(selected = series, onClick = { series = true }, text = { Text("Series") })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "All", "ur" to "Urdu", "en" to "English").forEach { (code, label) ->
                        FilterChip(selected = language == code, onClick = { language = code },
                            label = { Text(label, maxLines = 1, softWrap = false) })
                    }
                    if (!series) {
                        FilterChip(selected = cartoons, onClick = { cartoons = !cartoons },
                            label = { Text("Cartoons", maxLines = 1, softWrap = false) })
                    }
                }
                CatalogList(Modifier.weight(1f), series, language, cartoons && !series, query.trim()) { query = it }
            }
        }
    }
}
