package moe.antimony.hoshi.features.watch

import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.antimony.hoshi.R

/**
 * The download state of one video as an icon; tapping it opens a menu with the one action that
 * makes sense: download, cancel, remove or retry. For a failed download it also says what went wrong.
 */
@Composable
internal fun WatchDownloadButton(
    status: WatchDownloadStatus?,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(onClick = { menuOpen = true }) {
            when (status) {
                null -> Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.action_download))
                WatchDownloadStatus.Queued -> Icon(
                    Icons.Rounded.Schedule,
                    contentDescription = stringResource(R.string.watch_download_queued),
                )
                is WatchDownloadStatus.Downloading -> {
                    val progress = status.progress
                    if (progress != null) {
                        CircularProgressIndicator(progress = { progress }, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                }
                is WatchDownloadStatus.Completed -> Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = stringResource(R.string.watch_downloaded),
                    tint = MaterialTheme.colorScheme.primary,
                )
                is WatchDownloadStatus.Failed -> Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = stringResource(R.string.watch_download_failed),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            val (label, action) = when (status) {
                null -> R.string.action_download to onDownload
                is WatchDownloadStatus.Failed -> R.string.watch_download_retry to onRetry
                WatchDownloadStatus.Queued, is WatchDownloadStatus.Downloading -> R.string.watch_download_cancel to onRemove
                is WatchDownloadStatus.Completed -> R.string.watch_download_remove to onRemove
            }
            if (status is WatchDownloadStatus.Failed) {
                Text(
                    text = watchDownloadStatusText(status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                onClick = {
                    menuOpen = false
                    action()
                },
            )
        }
    }
}

/** Asks before downloading several videos, with their total size next to the free space. */
@Composable
internal fun WatchDownloadConfirmDialog(
    request: WatchDownloadRequest,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val count = pluralStringResource(R.plurals.watch_download_confirm_count, request.items.size, request.items.size)
    val free = Formatter.formatFileSize(context, request.freeBytes)
    val message = request.totalBytes?.let { total ->
        stringResource(R.string.watch_download_confirm_message, count, Formatter.formatFileSize(context, total), free)
    } ?: stringResource(R.string.watch_download_confirm_message_unknown_size, count, free)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.watch_download_confirm_title)) },
        text = {
            Column {
                Text(message)
                if (!request.fitsOnDevice) {
                    Text(
                        text = stringResource(R.string.watch_download_not_enough_space),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = request.fitsOnDevice) {
                Text(stringResource(R.string.action_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** The text under a download's title: its size, progress, or what went wrong. */
@Composable
internal fun watchDownloadStatusText(status: WatchDownloadStatus): String {
    val context = LocalContext.current
    return when (status) {
        WatchDownloadStatus.Queued -> stringResource(R.string.watch_download_queued)
        is WatchDownloadStatus.Downloading -> status.totalBytes?.let { total ->
            stringResource(
                R.string.audio_copied_size_format,
                Formatter.formatFileSize(context, status.downloadedBytes),
                Formatter.formatFileSize(context, total),
            )
        } ?: Formatter.formatFileSize(context, status.downloadedBytes)
        is WatchDownloadStatus.Completed -> status.sizeBytes?.let { Formatter.formatFileSize(context, it) }
            ?: stringResource(R.string.watch_downloaded)
        is WatchDownloadStatus.Failed -> stringResource(
            when (status.failure) {
                WatchDownloadFailure.NeedsTranscoding -> R.string.watch_download_failed_needs_transcoding
                WatchDownloadFailure.NoSpace -> R.string.watch_download_failed_no_space
                WatchDownloadFailure.Network -> R.string.watch_download_failed_network
                WatchDownloadFailure.SessionExpired -> R.string.watch_error_session_expired
                WatchDownloadFailure.Unknown -> R.string.watch_download_failed_unknown
            },
        )
    }
}
