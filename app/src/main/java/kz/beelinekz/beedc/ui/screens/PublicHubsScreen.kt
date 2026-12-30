package kz.beelinekz.beedc.ui.screens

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.data.local.PublicHubEntry
import kz.beelinekz.beedc.data.local.PublicHubListLoader
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

private enum class PublicHubSort(val label: String) {
    USERS("Юзеры"),
    SHARE("Шара"),
    NAME("Имя")
}

@Composable
fun PublicHubsScreen(
    hubListUrl: String,
    hubs: List<PublicHubEntry>,
    isLoading: Boolean,
    errorMessage: String?,
    onLoadList: (String) -> Unit,
    onConnectHub: (PublicHubEntry) -> Unit,
    onSaveFavorite: (PublicHubEntry) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var urlInput by rememberSaveable(hubListUrl) { mutableStateOf(hubListUrl) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortMode by rememberSaveable { mutableStateOf(PublicHubSort.USERS) }

    val visibleHubs = remember(hubs, searchQuery, sortMode) {
        val q = searchQuery.trim()
        val filtered = if (q.isEmpty()) hubs
        else hubs.filter { hub ->
            hub.name.contains(q, ignoreCase = true) ||
                hub.description.contains(q, ignoreCase = true) ||
                hub.server.contains(q, ignoreCase = true) ||
                hub.country.contains(q, ignoreCase = true)
        }
        when (sortMode) {
            PublicHubSort.USERS -> filtered.sortedByDescending { it.users }
            PublicHubSort.SHARE -> filtered.sortedByDescending { it.sharedBytes }
            PublicHubSort.NAME -> filtered.sortedBy { it.name.lowercase() }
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
                    IconButton(onClick = onBack, modifier = Modifier.testTag("public_hubs_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                    Column {
                        Text(
                            text = "Публичные хабы",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (hubs.isNotEmpty()) "Показано ${visibleHubs.size} из ${hubs.size}"
                            else "XML / XML.BZ2 списки (как в Android-DC++ 2026)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = { onLoadList(urlInput) },
                    enabled = !isLoading,
                    modifier = Modifier.testTag("public_hubs_refresh_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Обновить список")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("URL списка хабов (HTTPS, .xml / .xml.bz2)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("public_hubs_url_input")
            )

            Spacer(modifier = Modifier.height(6.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PublicHubListLoader.Presets, key = { it.url }) { preset ->
                    FilterChip(
                        selected = urlInput.equals(preset.url, ignoreCase = true),
                        onClick = {
                            urlInput = preset.url
                            onLoadList(preset.url)
                        },
                        label = { Text(preset.label) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = { onLoadList(urlInput) },
                enabled = !isLoading,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("public_hubs_load_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Загрузка списка…")
                } else {
                    Text("Загрузить список хабов")
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (hubs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Поиск по названию, описанию или стране…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PublicHubSort.entries, key = { it.name }) { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (visibleHubs.isEmpty() && !isLoading) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = if (hubs.isEmpty()) "Список хабов не загружен" else "Хабы не найдены",
                        subtitle = if (hubs.isEmpty()) {
                            "Выберите готовый источник выше или вставьте свой HTTPS-адрес XML / XML.BZ2 списка."
                        } else {
                            "Попробуйте изменить поисковый запрос."
                        }
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleHubs, key = { "${it.server}|${it.name}" }) { hub ->
                        PublicHubCard(
                            hub = hub,
                            onConnect = { onConnectHub(hub) },
                            onSaveFavorite = { onSaveFavorite(hub) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicHubCard(
    hub: PublicHubEntry,
    onConnect: () -> Unit,
    onSaveFavorite: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hub.protocol.isTls()) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "TLS",
                                tint = beeColors.online,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = hub.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = hub.server,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hub.country.isNotBlank()) {
                    Text(
                        text = hub.country.take(6).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (hub.description.isNotBlank()) {
                Text(
                    text = hub.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${hub.users} чел. • ${NmdcFormatters.formatBytes(hub.sharedBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSaveFavorite,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "В избранное", modifier = Modifier.size(18.dp))
                    }
                    Button(
                        onClick = onConnect,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Войти")
                    }
                }
            }
        }
    }
}
