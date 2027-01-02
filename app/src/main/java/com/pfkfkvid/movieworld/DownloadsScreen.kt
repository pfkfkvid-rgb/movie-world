package com.pfkfkvid.movieworld

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "?"
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    else -> "${bytes / 1024} KB"
}

object Watchlist {
    private fun prefs(context: Context) = context.getSharedPreferences("watchlist", Context.MODE_PRIVATE)
    fun titles(context: Context): Set<String> = prefs(context).getStringSet("titles", emptySet()).orEmpty()
    fun toggle(context: Context, title: String): Set<String> {
        val next = titles(context).toMutableSet().apply { if (!remove(title)) add(title) }
        prefs(context).edit().putStringSet("titles", next).apply()
        return next
    }
}

@Composable
fun DownloadsScreen(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    var watchlist by remember { mutableStateOf(Watchlist.titles(context)) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val anyRunning = Downloads.items.any {
        it.status == DownloadStatus.ACTIVE || it.status == DownloadStatus.QUEUED
    }

    LazyColumn(modifier = modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Back") }
                Text("Downloads & Settings", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Setting("Max concurrent downloads", listOf(1 to "1", 2 to "2", 3 to "3", 0 to "Unlimited"),
                Downloads.maxConcurrent.value) { Downloads.setMaxConcurrent(it) }
        }
        item {
            Setting(
                "Speed limit (all downloads)",
                listOf(0L to "Unlimited", 512_000L to "500 KB/s", 1_048_576L to "1 MB/s",
                    2_097_152L to "2 MB/s", 5_242_880L to "5 MB/s"),
                Downloads.speedLimit.value
            ) { Downloads.setSpeedLimit(it) }
        }
        item {
            Button(
                onClick = { if (anyRunning) Downloads.pauseAll() else Downloads.resumeAll() },
                enabled = anyRunning || Downloads.items.any { it.status == DownloadStatus.PAUSED },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (anyRunning) "Pause All" else "Resume All") }
        }
        if (Downloads.items.isEmpty()) {
            item { Text("No downloads yet.", color = muted) }
        }
        items(Downloads.items, key = { it.id }) { item -> DownloadRow(item) }
        if (watchlist.isNotEmpty()) {
            item { Text("Watchlist", fontWeight = FontWeight.Bold) }
            items(watchlist.sorted(), key = { "w_$it" }) { title ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, modifier = Modifier.weight(1f))
                    TextButton(onClick = { watchlist = Watchlist.toggle(context, title) }) { Text("Remove") }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Setting(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(text) })
            }
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadItem) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(item.title, fontWeight = FontWeight.Bold)
            Text("${item.quality} · ${item.status.label}", color = muted, fontSize = 12.sp)
            if (item.status != DownloadStatus.COMPLETED) {
                val fraction = if (item.total > 0) (item.downloaded.toFloat() / item.total).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                val percent = if (item.total > 0) "${(fraction * 100).toInt()}% · " else ""
                val speed = if (item.status == DownloadStatus.ACTIVE) " · ${formatBytes(item.speed)}/s" else ""
                Text("$percent${formatBytes(item.downloaded)} / ${formatBytes(item.total)}$speed", fontSize = 12.sp)
            } else {
                Text(formatBytes(item.total), fontSize = 12.sp)
            }
            item.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            Row {
                when (item.status) {
                    DownloadStatus.ACTIVE, DownloadStatus.QUEUED ->
                        TextButton(onClick = { Downloads.pause(item.id) }) { Text("Pause") }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED ->
                        TextButton(onClick = { Downloads.resume(item.id) }) { Text("Resume") }
                    DownloadStatus.COMPLETED -> TextButton(onClick = {
                        item.localUri?.let { PlayerActivity.open(context, it, item.title) }
                    }) { Text("Play") }
                }
                TextButton(onClick = { Downloads.cancel(item.id) }) {
                    Text(if (item.status == DownloadStatus.COMPLETED) "Delete" else "Cancel")
                }
            }
        }
    }
}
