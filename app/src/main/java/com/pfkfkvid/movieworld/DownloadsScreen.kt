package com.pfkfkvid.movieworld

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

@Composable
fun DownloadsScreen(modifier: Modifier, onBack: () -> Unit) {
    LazyColumn(modifier = modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Back") }
                Text("Downloads", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (Downloads.items.isEmpty()) {
            item { Text("No downloads yet.") }
        }
        items(Downloads.items, key = { it.id }) { item -> DownloadRow(item) }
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
                if (item.total > 0) {
                    Text("Remaining: ${formatBytes((item.total - item.downloaded).coerceAtLeast(0))}", fontSize = 12.sp)
                }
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
