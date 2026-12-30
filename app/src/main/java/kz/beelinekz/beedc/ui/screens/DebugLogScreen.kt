package kz.beelinekz.beedc.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.BuildConfig
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.LocalBeeColors
import kz.beelinekz.beedc.util.AppDebugLog
import kz.beelinekz.beedc.util.DebugLevel
import kz.beelinekz.beedc.util.DebugLogEntry

private enum class DebugFilter(val label: String) {
    ERRORS("Ошибки"),
    CRASHES("Сбои"),
    WARNINGS("Предупр."),
    INFO("Инфо"),
    ALL("Все")
}

@Suppress("DEPRECATION")
@Composable
fun DebugLogScreen(
    debugEnabled: Boolean,
    entries: List<DebugLogEntry>,
    onToggleDebug: (Boolean) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val errorCount = remember(entries) { entries.count { it.isErrorOrCrash } }
    val crashCount = remember(entries) { entries.count { it.level == DebugLevel.CRASH } }
    val warnCount = remember(entries) { entries.count { it.level == DebugLevel.WARN } }
    val infoCount = remember(entries) { entries.count { it.level == DebugLevel.INFO } }
    val totalOccurrences = remember(entries) { entries.sumOf { if (it.isErrorOrCrash) it.occurrences else 0 } }

    var filter by rememberSaveable {
        mutableStateOf(if (errorCount > 0) DebugFilter.ERRORS else DebugFilter.ALL)
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val visibleEntries = remember(entries, filter, searchQuery) {
        val byLevel = when (filter) {
            DebugFilter.ALL -> entries
            DebugFilter.ERRORS -> entries.filter { it.isErrorOrCrash }
            DebugFilter.CRASHES -> entries.filter { it.level == DebugLevel.CRASH }
            DebugFilter.WARNINGS -> entries.filter { it.level == DebugLevel.WARN }
            DebugFilter.INFO -> entries.filter { it.level == DebugLevel.INFO }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) byLevel
        else byLevel.filter { e ->
            e.tag.contains(q, ignoreCase = true) ||
                e.message.contains(q, ignoreCase = true) ||
                e.exceptionClass.orEmpty().contains(q, ignoreCase = true) ||
                e.details.orEmpty().contains(q, ignoreCase = true) ||
                e.context.entries.any { (k, v) -> k.contains(q, true) || v.contains(q, true) }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("debug_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                    Column {
                        Text(
                            text = "Диагностика и ошибки",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "BeeDC v${BuildConfig.VERSION_NAME} • Ошибок: $errorCount (повторов: $totalOccurrences) • Предупр.: $warnCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (errorCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val report = AppDebugLog.exportText(errorsOnly = false)
                            runCatching {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "BeeDC Diagnostic Report")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                context.startActivity(Intent.createChooser(intent, "Отправить диагностический отчёт"))
                            }.onFailure {
                                onToast("Не удалось поделиться логом")
                            }
                        },
                        modifier = Modifier.testTag("debug_share_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Поделиться отчётом", modifier = Modifier.size(19.dp))
                    }
                    if (entries.isNotEmpty()) {
                        IconButton(onClick = onClear, modifier = Modifier.testTag("debug_clear_button")) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить лог", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(10.dp))

            // Quick export actions for exact error reporting
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(AppDebugLog.exportText(errorsOnly = true)))
                        onToast("Отчёт об ошибках скопирован ($errorCount)")
                    },
                    enabled = errorCount > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("debug_copy_errors_button")
                ) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ошибки ($errorCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(AppDebugLog.exportText(errorsOnly = false)))
                        onToast("Полный отчёт скопирован (${entries.size})")
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("debug_copy_all_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Весь лог", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Подробная трассировка (INFO)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Ошибки, сбои, причины, стек и контекст пишутся всегда.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = debugEnabled, onCheckedChange = onToggleDebug)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Фильтр по тегу, классу, стеку или пиру…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить поиск", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("debug_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(DebugFilter.entries, key = { it.name }) { item ->
                    val count = when (item) {
                        DebugFilter.ERRORS -> errorCount
                        DebugFilter.CRASHES -> crashCount
                        DebugFilter.WARNINGS -> warnCount
                        DebugFilter.INFO -> infoCount
                        DebugFilter.ALL -> entries.size
                    }
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text("${item.label} ($count)", maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (item == DebugFilter.ERRORS || item == DebugFilter.CRASHES) {
                                MaterialTheme.colorScheme.errorContainer
                            } else MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = if (item == DebugFilter.ERRORS || item == DebugFilter.CRASHES) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (visibleEntries.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = if (searchQuery.isNotBlank()) "Ничего не найдено" else "Записей пока нет",
                        subtitle = "Здесь подробно фиксируются исключения, цепочка причин (Caused by), поток, контекст хаба/пира, полный стек-трейс и прошлые сбои после перезапуска."
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleEntries, key = { it.id }) { entry ->
                        DebugEntryCard(
                            entry = entry,
                            defaultExpanded = entry.isErrorOrCrash && visibleEntries.size <= 3,
                            onCopyEntry = {
                                clipboard.setText(AnnotatedString(AppDebugLog.exportEntry(entry)))
                                onToast("Запись #${entry.id} скопирована")
                            }
                        )
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DebugEntryCard(
    entry: DebugLogEntry,
    defaultExpanded: Boolean,
    onCopyEntry: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    var expanded by remember(entry.id) { mutableStateOf(defaultExpanded) }

    val levelColor = when (entry.level) {
        DebugLevel.CRASH, DebugLevel.ERROR -> MaterialTheme.colorScheme.error
        DebugLevel.WARN -> beeColors.passive
        DebugLevel.INFO -> beeColors.online
    }
    val hasExtra = !entry.details.isNullOrBlank() || entry.causeChain.isNotEmpty()

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, levelColor.copy(alpha = 0.42f), MaterialTheme.shapes.medium)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = hasExtra) { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = entry.level.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = levelColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(levelColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    if (entry.occurrences > 1) {
                        Text(
                            text = "×${entry.occurrences}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = entry.tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = NmdcFormatters.formatTime(entry.lastSeenMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = onCopyEntry) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Копировать запись",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Text(
                text = entry.message,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (entry.isErrorOrCrash) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Поток: ${entry.threadName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!entry.exceptionClass.isNullOrBlank()) {
                    Text(
                        text = entry.exceptionClass.substringAfterLast('.'),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = levelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (entry.context.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    entry.context.forEach { (key, value) ->
                        Text(
                            text = "$key: $value",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (hasExtra) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (expanded) "Скрыть причины и стек" else "Показать причины и стек-трейс",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                AnimatedVisibility(visible = expanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        if (entry.causeChain.isNotEmpty()) {
                            Text(
                                text = "Причины (Caused by):",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = levelColor
                            )
                            entry.causeChain.forEachIndexed { i, cause ->
                                Text(
                                    text = "${i + 1}. $cause",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (!entry.details.isNullOrBlank()) {
                            Text(
                                text = entry.details,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
