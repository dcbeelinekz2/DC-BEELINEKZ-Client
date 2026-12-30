package kz.beelinekz.beedc.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.protocol.SearchFileType
import kz.beelinekz.beedc.protocol.SearchResult
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.MultiHubTabStrip
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

private val MinSizeOptions = listOf(
    0L to "Любой размер",
    10L to "от 10 МБ",
    100L to "от 100 МБ",
    700L to "от 700 МБ",
    1024L to "от 1 ГБ"
)

private data class GroupedSearchEntry(
    val groupKey: String,
    val primary: SearchResult,
    val sources: List<SearchResult>
)

@Suppress("DEPRECATION")
@Composable
fun SearchScreen(
    sessions: List<HubSessionSummary>,
    activeSessionKey: String?,
    connectionState: HubConnectionState,
    query: String,
    lastQuery: String,
    fileType: SearchFileType,
    minSizeMb: Long,
    groupByTth: Boolean,
    searchAllHubs: Boolean,
    searchHistory: List<String>,
    transferBadgeCount: Int,
    results: List<SearchResult>,
    onSelectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onFileTypeChange: (SearchFileType) -> Unit,
    onMinSizeChange: (Long) -> Unit,
    onGroupByTthChange: (Boolean) -> Unit,
    onSearchAllHubsChange: (Boolean) -> Unit,
    onRunSearch: (String?) -> Unit,
    onClearHistory: () -> Unit,
    onClearResults: () -> Unit,
    onEnqueueDownload: (SearchResult) -> Unit,
    onOpenTransfers: () -> Unit,
    onCopyFeedback: (String) -> Unit,
    onGoToHubs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current

    val groupedEntries = remember(results, groupByTth) {
        if (!groupByTth) {
            results.map { GroupedSearchEntry(it.id.toString(), it, listOf(it)) }
        } else {
            results.groupBy { item -> item.tth ?: "${item.fileName}_${item.sizeBytes}" }
                .map { (key, group) ->
                    val best = group.maxByOrNull { it.freeSlots } ?: group.first()
                    GroupedSearchEntry(key, best, group)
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
            if (sessions.isNotEmpty()) {
                MultiHubTabStrip(
                    sessions = sessions,
                    activeSessionKey = activeSessionKey,
                    onSelect = onSelectSession,
                    onClose = onCloseSession
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Поиск по хабам",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenTransfers) {
                        BadgedBox(
                            badge = {
                                if (transferBadgeCount > 0) Badge { Text(transferBadgeCount.toString()) }
                            }
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Очередь загрузок", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (results.isNotEmpty()) {
                        IconButton(onClick = onClearResults) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить результаты", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Название файла или TTH…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search), modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onRunSearch(null) }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("search_query_input")
                )
                Button(
                    onClick = { onRunSearch(null) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(54.dp).testTag("search_submit_button")
                ) { Text("Найти") }
            }

            if (searchHistory.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    items(searchHistory, key = { it }) { item ->
                        FilterChip(
                            selected = false,
                            onClick = { onRunSearch(item) },
                            leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(15.dp)) },
                            label = { Text(item, maxLines = 1) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                    item(key = "clear_hist") {
                        IconButton(onClick = onClearHistory) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить историю", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchFileType.entries, key = { it.name }) { type ->
                    FilterChip(
                        selected = fileType == type,
                        onClick = { onFileTypeChange(type) },
                        label = { Text(type.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "group_tth") {
                    FilterChip(
                        selected = groupByTth,
                        onClick = { onGroupByTthChange(!groupByTth) },
                        label = { Text("Группировать по TTH") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
                item(key = "all_hubs") {
                    FilterChip(
                        selected = searchAllHubs,
                        onClick = { onSearchAllHubsChange(!searchAllHubs) },
                        label = { Text("По всем хабам") },
                        modifier = Modifier.height(48.dp)
                    )
                }
                items(MinSizeOptions, key = { it.first }) { (mb, label) ->
                    FilterChip(
                        selected = minSizeMb == mb,
                        onClick = { onMinSizeChange(mb) },
                        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            if (lastQuery.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Запрос: «$lastQuery» • записей: ${groupedEntries.size} (источников: ${results.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (groupedEntries.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = if (connectionState is HubConnectionState.Connected || sessions.any { it.state is HubConnectionState.Connected }) {
                            if (lastQuery.isBlank()) "Готов к поиску файлов" else "Пока нет ответов"
                        } else "Нужно подключение к хабу",
                        subtitle = "Поиск рассылается по NMDC (\$Search) и ADC (BSCH). Дубликаты автоматически группируются по TTH.",
                        actionLabel = if (sessions.none { it.state is HubConnectionState.Connected }) "К хабам" else null,
                        onAction = if (sessions.none { it.state is HubConnectionState.Connected }) onGoToHubs else null
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(groupedEntries, key = { it.groupKey }) { entry ->
                        GroupedSearchCard(
                            entry = entry,
                            onCopyTth = { tth ->
                                clipboard.setText(AnnotatedString(tth))
                                onCopyFeedback("TTH скопирован")
                            },
                            onCopyMagnet = { magnet ->
                                clipboard.setText(AnnotatedString(magnet))
                                onCopyFeedback("Magnet-ссылка скопирована")
                            },
                            onDownload = onEnqueueDownload
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupedSearchCard(
    entry: GroupedSearchEntry,
    onCopyTth: (String) -> Unit,
    onCopyMagnet: (String) -> Unit,
    onDownload: (SearchResult) -> Unit
) {
    val item = entry.primary
    val beeColors = LocalBeeColors.current
    var expanded by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = if (entry.sources.size > 1) {
                        "${entry.sources.size} ист. • ${if (item.isDirectory) "Папка" else NmdcFormatters.formatBytes(item.sizeBytes)}"
                    } else {
                        "${item.ownerNick} • ${if (item.isDirectory) "Папка" else NmdcFormatters.formatBytes(item.sizeBytes)}"
                    }
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (item.freeSlots > 0) beeColors.online.copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = "${item.freeSlots}/${item.totalSlots}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (item.freeSlots > 0) beeColors.online else MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (item.tth != null) {
                Text(
                    text = "TTH: ${item.tth}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (entry.sources.size > 1) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (expanded) "Скрыть источники" else "Источники (${entry.sources.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.tth != null) {
                        IconButton(onClick = { onCopyTth(item.tth) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать TTH", modifier = Modifier.size(19.dp))
                        }
                        IconButton(
                            onClick = {
                                onCopyMagnet(NmdcFormatters.buildMagnetLink(item.tth, item.sizeBytes, item.fileName))
                            }
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = "Копировать magnet", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        }
                    }
                    IconButton(onClick = { onDownload(item) }) {
                        Icon(Icons.Rounded.Download, contentDescription = "Скачать", tint = beeColors.online, modifier = Modifier.size(20.dp))
                    }
                }
            }

            if (expanded && entry.sources.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    entry.sources.forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.ownerNick, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text("${src.hubName} • ${src.freeSlots}/${src.totalSlots} сл.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onDownload(src) }) {
                                Icon(Icons.Rounded.Download, contentDescription = "Скачать у ${src.ownerNick}", tint = beeColors.online, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
