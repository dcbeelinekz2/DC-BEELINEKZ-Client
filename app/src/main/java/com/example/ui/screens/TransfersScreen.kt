package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.protocol.NmdcFormatters
import com.example.protocol.TransferItem
import com.example.protocol.TransferStatus
import com.example.ui.components.BeeStripeRibbon
import com.example.ui.components.NetworkEmptyState
import com.example.ui.theme.LocalBeeColors

@Composable
fun TransfersScreen(
    transfers: List<TransferItem>,
    onBack: () -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onClearCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeCount = transfers.count {
        it.status == TransferStatus.DOWNLOADING || it.status == TransferStatus.CONNECTING
    }
    val completedCount = transfers.count { it.status == TransferStatus.COMPLETED }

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

            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(12.dp))

            if (transfers.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = "Очередь загрузок пуста",
                        subtitle = "Нажмите на значок загрузки в результатах поиска или запросите файл-лист у пользователя — прямые C2C-передачи появятся здесь."
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(transfers, key = { it.id }) { item ->
                        TransferCard(
                            item = item,
                            onCancel = { onCancel(item.id) },
                            onRetry = { onRetry(item.id) },
                            onRemove = { onRemove(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferCard(
    item: TransferItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    val (icon, tint) = when (item.status) {
        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle to beeColors.online
        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline to MaterialTheme.colorScheme.error
        TransferStatus.DOWNLOADING, TransferStatus.CONNECTING -> Icons.Rounded.Download to MaterialTheme.colorScheme.primary
        TransferStatus.QUEUED -> Icons.Rounded.Schedule to beeColors.passive
        TransferStatus.CANCELLED -> Icons.Rounded.Close to MaterialTheme.colorScheme.onSurfaceVariant
    }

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
                    Text(
                        text = "${NmdcFormatters.formatBytes(item.speedBytesPerSec)}/с",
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
