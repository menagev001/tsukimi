package moe.antimony.hoshi.features.watch

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.antimony.hoshi.R
import moe.antimony.hoshi.features.settings.SettingsDetailScaffold

/** The videos saved on this device, playable without a connection, grouped by series. */
@Composable
internal fun WatchDownloadsView(
    onOpenItem: (WatchItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: WatchDownloadsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SettingsDetailScaffold(
        title = stringResource(R.string.watch_downloads),
        onClose = onClose,
        modifier = modifier,
    ) { innerPadding ->
        val contentModifier = Modifier.padding(innerPadding)
        val entries = uiState.entries
        when {
            entries == null -> WatchLoading(contentModifier)
            entries.isEmpty() -> WatchCenteredMessage(
                message = stringResource(R.string.watch_downloads_empty),
                modifier = contentModifier,
            )
            else -> LazyColumn(
                modifier = contentModifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                item {
                    Text(
                        text = stringResource(
                            R.string.watch_downloads_storage_format,
                            Formatter.formatFileSize(context, uiState.usedBytes),
                            Formatter.formatFileSize(context, uiState.freeBytes),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                val groups = entries.groupBy { it.item.seriesName }
                groups.forEach { (seriesName, group) ->
                    item(key = "header-${seriesName.orEmpty()}") {
                        Text(
                            text = seriesName ?: stringResource(R.string.watch_downloads_films),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(group, key = { it.item.id }) { entry ->
                        WatchDownloadRow(
                            entry = entry,
                            onClick = { if (entry.status is WatchDownloadStatus.Completed) onOpenItem(entry.item) },
                            onRetry = { viewModel.retry(entry.item.id) },
                            onRemove = { viewModel.remove(entry.item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchDownloadRow(
    entry: WatchDownloadEntry,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val item = entry.item
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Box(modifier = Modifier.widthIn(min = 120.dp, max = 160.dp).aspectRatio(16f / 9f)) {
            WatchImage(url = item.thumbUrl ?: item.posterUrl, modifier = Modifier.fillMaxSize())
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
            Text(
                text = item.episodeNumber?.let { stringResource(R.string.watch_episode_title_format, it, item.name) }
                    ?: item.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            (entry.status as? WatchDownloadStatus.Downloading)?.progress?.let { progress ->
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            Text(
                text = watchDownloadStatusText(entry.status),
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.status is WatchDownloadStatus.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        WatchDownloadButton(
            status = entry.status,
            onDownload = {},
            onRetry = onRetry,
            onRemove = onRemove,
        )
    }
}
