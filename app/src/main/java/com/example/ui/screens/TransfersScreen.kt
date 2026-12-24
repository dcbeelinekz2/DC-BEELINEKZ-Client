package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.protocol.NmdcFormatters
import com.example.protocol.TransferItem
import com.example.protocol.TransferStatus
import com.example.ui.components.BeeStripeRibbon
import com.example.ui.components.NetworkEmptyState
import com.example.ui.theme.LocalBeeColors
import com.example.util.AppDebugLog
import java.io.File

private enum class TransferFilter(val label: String) {
    ALL("Все"),
    ACTIVE("Активные"),
    COMPLETED("Готовые"),
    FAILED("Ошибки")
}

@Composable
fun TransfersScreen(
    transfers: List<TransferItem>,
    onBack: () -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRetryAllFailed: () -> Unit,
    onRemove: (Long) -> Unit,
    onClearCompleted: () -> Unit,
    onOpenFileList: (TransferItem) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var activeFilter by rememberSaveable { mutableStateOf(TransferFilter.ALL) }

    val activeCount = remember(transfers) {
        transfers.count {
            it.status == TransferStatus.DOWNLOADING || it.status == TransferStatus.CONNECTING || it.status == TransferStatus.QUEUED
        }
    }
    val completedCount = remember(transfers) { transfers.count { it.status == TransferStatus.COMPLETED } }
    val failedCount = remember(transfers) { transfers.count { it.status == TransferStatus.FAILED } }
    val totalSpeed = remember(transfers) {
        transfers.sumOf {
            if (it.status == TransferStatus.DOWNLOADING) it.speedBytesPerSec else 0L
        }
    }

    val visibleTransfers = remember(transfers, activeFilter) {
        when (activeFilter) {
            TransferFilter.ALL -> transfers
            TransferFilter.ACTIVE -> transfers.filter {
                it.status == TransferStatus.DOWNLOADING ||
                    it.status == TransferStatus.CONNECTING ||
                    it.status == TransferStatus.QUEUED
            }
            TransferFilter.COMPLETED -> transfers.filter { it.status == TransferStatus.COMPLETED }
            TransferFilter.FAILED -> transfers.filter {
                it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELLED
            }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("transfers_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                    Column {
                        Text(
                            text = "Очередь загрузок",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Активно: $activeCount • Готово: $completedCount • Всего: ${transfers.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (failedCount > 0) {
                        IconButton(onClick = onRetryAllFailed, modifier = Modifier.testTag("retry_all_failed_button")) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Повторить все ошибки",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (transfers.any { it.status == TransferStatus.COMPLETED || it.status == TransferStatus.CANCELLED }) {
                        IconButton(onClick = onClearCompleted) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Очистить завершённые",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(10.dp))

            if (transfers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TransferStatPill(
                        label = "Скорость",
                        value = if (totalSpeed > 0L) "${NmdcFormatters.formatBytes(totalSpeed)}/с" else "0 Б/с",
                        modifier = Modifier.weight(1.2f)
                    )
                    TransferStatPill(
                        label = "В работе",
                        value = activeCount.toString(),
                        modifier = Modifier.weight(0.9f)
                    )
                    TransferStatPill(
                        label = "Ошибки",
                        value = failedCount.toString(),
                        modifier = Modifier.weight(0.9f)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TransferFilter.entries, key = { it.name }) { filter ->
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            if (visibleTransfers.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = if (transfers.isEmpty()) "Очередь загрузок пуста" else "В этом фильтре пусто",
                        subtitle = if (transfers.isEmpty()) {
                            "Нажмите на значок загрузки в результатах поиска или запросите файл-лист у пользователя — прямые C2C-передачи появятся здесь."
                        } else {
                            "Переключите фильтр на «Все», чтобы увидеть остальные передачи."
                        }
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleTransfers, key = { it.id }) { item ->
                        TransferCard(
                            item = item,
                            onCancel = { onCancel(item.id) },
                            onRetry = { onRetry(item.id) },
                            onRemove = { onRemove(item.id) },
                            onOpenFileList = { onOpenFileList(item) },
                            onShare = {
                                val path = item.localPath
                                if (path.isNullOrBlank()) {
                                    onToast("Локальный файл не найден")
                                } else {
                                    runCatching {
                                        val file = File(path)
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "*/*"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, item.fileName))
                                    }.onFailure { err ->
                                        AppDebugLog.error(
                                            tag = "TransferShare",
                                            message = "Не удалось открыть файл ${item.fileName}",
                                            throwable = err,
                                            context = mapOf("path" to path)
                                        )
                                        onToast("Не удалось открыть файл: ${err.message}")
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TransferCard(
    item: TransferItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onOpenFileList: () -> Unit,
    onShare: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    val (icon, tint) = when (item.status) {
        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle to beeColors.online
        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline to MaterialTheme.colorScheme.error
        TransferStatus.DOWNLOADING, TransferStatus.CONNECTING -> Icons.Rounded.Download to MaterialTheme.colorScheme.primary
        TransferStatus.QUEUED -> Icons.Rounded.Schedule to beeColors.passive
        TransferStatus.CANCELLED -> Icons.Rounded.Close to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isFileList = item.fileName.endsWith(".xml.bz2", ignoreCase = true) ||
        item.fileName.endsWith(".xml", ignoreCase = true) ||
        item.remotePath.equals("files.xml.bz2", ignoreCase = true)

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.peerNick} • ${item.status.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tint
                    )
                }
                when (item.status) {
                    TransferStatus.QUEUED, TransferStatus.CONNECTING, TransferStatus.DOWNLOADING -> {
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Rounded.Close, contentDescription = "Отменить", modifier = Modifier.size(20.dp))
                        }
                    }
                    TransferStatus.FAILED, TransferStatus.CANCELLED -> {
                        IconButton(onClick = onRetry) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Повторить",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить", modifier = Modifier.size(19.dp))
                        }
                    }
                    TransferStatus.COMPLETED -> {
                        if (isFileList && !item.localPath.isNullOrBlank()) {
                            IconButton(onClick = onOpenFileList) {
                                Icon(
                                    Icons.Rounded.FolderOpen,
                                    contentDescription = "Открыть файл-лист",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (!item.localPath.isNullOrBlank()) {
                            IconButton(onClick = onShare) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = "Поделиться файлом",
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить", modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }

            if (item.status == TransferStatus.DOWNLOADING || item.status == TransferStatus.CONNECTING) {
                if (item.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val bytesText = if (item.totalBytes > 0L) {
                    "${NmdcFormatters.formatBytes(item.downloadedBytes)} / ${NmdcFormatters.formatBytes(item.totalBytes)}"
                } else {
                    NmdcFormatters.formatBytes(item.downloadedBytes)
                }
                Text(
                    text = bytesText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.speedBytesPerSec > 0L) {
                    val eta = if (item.totalBytes > item.downloadedBytes) {
                        val secs = (item.totalBytes - item.downloadedBytes) / item.speedBytesPerSec
                        " • ~${formatEta(secs)}"
                    } else ""
                    Text(
                        text = "${NmdcFormatters.formatBytes(item.speedBytesPerSec)}/с$eta",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (!item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun formatEta(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    return when {
        s < 60L -> "${s}с"
        s < 3600L -> "%d:%02d".format(s / 60L, s % 60L)
        else -> "%dч %02dм".format(s / 3600L, (s % 3600L) / 60L)
    }
}
