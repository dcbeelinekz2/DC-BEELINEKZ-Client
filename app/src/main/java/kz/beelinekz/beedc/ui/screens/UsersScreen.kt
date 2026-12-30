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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.protocol.HubUser
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.ui.UserSortMode
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.MultiHubTabStrip
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsersScreen(
    sessions: List<HubSessionSummary>,
    activeSessionKey: String?,
    connectionState: HubConnectionState,
    users: List<HubUser>,
    filterQuery: String,
    sortMode: UserSortMode,
    onSelectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onSortChange: (UserSortMode) -> Unit,
    onOpenPrivateChat: (String) -> Unit,
    onRequestFileList: (String) -> Unit,
    onRefresh: () -> Unit,
    onGoToHubs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedUser by remember { mutableStateOf<HubUser?>(null) }

    val totalShare = remember(users) { users.sumOf { it.shareBytes } }
    val opCount = remember(users) { users.count { it.isOperator } }

    val visibleUsers = remember(users, filterQuery, sortMode) {
        val filtered = if (filterQuery.isBlank()) users else {
            val q = filterQuery.trim().lowercase()
            users.filter {
                it.nick.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.tag.lowercase().contains(q)
            }
        }
        when (sortMode) {
            UserSortMode.STATUS -> filtered.sortedWith(
                compareByDescending<HubUser> { it.isOperator }.thenBy { it.nick.lowercase() }
            )
            UserSortMode.NICK -> filtered.sortedBy { it.nick.lowercase() }
            UserSortMode.SHARE -> filtered.sortedByDescending { it.shareBytes }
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

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Пользователи хаба",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (activeSessionKey != null) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить хаб",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UserStatPill("Онлайн", users.size.toString(), Modifier.weight(1f))
                UserStatPill("Операторы", opCount.toString(), Modifier.weight(1f))
                UserStatPill("Общая шара", NmdcFormatters.formatBytes(totalShare), Modifier.weight(1.4f))
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = filterQuery,
                onValueChange = onFilterChange,
                placeholder = { Text("Фильтр по нику, описанию или тегу…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                trailingIcon = if (filterQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onFilterChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search), modifier = Modifier.size(18.dp))
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("users_filter_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UserSortMode.entries.forEach { mode ->
                    FilterChip(
                        selected = sortMode == mode,
                        onClick = { onSortChange(mode) },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (visibleUsers.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    NetworkEmptyState(
                        title = if (connectionState is HubConnectionState.Connected) "Список пользователей пуст" else "Нет подключения к хабу",
                        subtitle = if (connectionState is HubConnectionState.Connected) {
                            "Хаб ещё не прислал список или фильтр не дал совпадений."
                        } else "Подключитесь к хабу, чтобы увидеть реальный список пользователей и их шару.",
                        actionLabel = if (connectionState !is HubConnectionState.Connected) "К хабам" else null,
                        onAction = if (connectionState !is HubConnectionState.Connected) onGoToHubs else null
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleUsers, key = { it.nick }) { user ->
                        HubUserRow(user = user, onClick = { selectedUser = user })
                    }
                }
            }
        }
    }

    selectedUser?.let { user ->
        ModalBottomSheet(
            onDismissRequest = { selectedUser = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            UserDetailSheet(
                user = user,
                onPm = {
                    selectedUser = null
                    onOpenPrivateChat(user.nick)
                },
                onFileList = {
                    selectedUser = null
                    onRequestFileList(user.nick)
                }
            )
        }
    }
}

@Composable
private fun UserStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(modifier = Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HubUserRow(user: HubUser, onClick: () -> Unit) {
    val beeColors = LocalBeeColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (user.isOperator) beeColors.operator.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (user.isOperator) Icons.Rounded.Shield else Icons.Rounded.Person,
                    contentDescription = null,
                    tint = if (user.isOperator) beeColors.operator else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = user.nick,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (user.isOperator) beeColors.operator else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (user.isPassive) Text("P", style = MaterialTheme.typography.labelSmall, color = beeColors.passive)
                }
                val infoLine = listOf(user.description, user.tag).filter { it.isNotBlank() }.joinToString(" ")
                if (infoLine.isNotBlank()) {
                    Text(infoLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(NmdcFormatters.formatBytes(user.shareBytes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun UserDetailSheet(user: HubUser, onPm: () -> Unit, onFileList: () -> Unit) {
    val beeColors = LocalBeeColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (user.isOperator) Icon(Icons.Rounded.Shield, contentDescription = stringResource(R.string.cd_operator), tint = beeColors.operator)
            Text(user.nick, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        }
        BeeStripeRibbon(height = 3.dp)
        DetailField("Размер шары", NmdcFormatters.formatBytes(user.shareBytes))
        if (user.tag.isNotBlank()) DetailField("Клиент (Tag)", user.tag)
        if (user.description.isNotBlank()) DetailField("Описание", user.description)
        if (user.connectionSpeed.isNotBlank()) DetailField("Скорость / Линия", user.connectionSpeed)
        if (user.email.isNotBlank()) DetailField("E-mail", user.email)
        if (user.ip.isNotBlank()) DetailField("IP-адрес", user.ip)

        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPm, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Личное ЛС")
            }
            OutlinedButton(onClick = onFileList, modifier = Modifier.weight(1f).height(48.dp)) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Файл-лист")
            }
        }
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
