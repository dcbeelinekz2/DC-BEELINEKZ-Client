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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.protocol.ChatCharset
import kz.beelinekz.beedc.protocol.ChatKind
import kz.beelinekz.beedc.protocol.ChatMessage
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.protocol.LogDirection
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.protocol.RawLogEntry
import kz.beelinekz.beedc.ui.ChatTab
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.ConnectionStatusBadge
import kz.beelinekz.beedc.ui.components.MultiHubTabStrip
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import androidx.compose.ui.platform.LocalUriHandler
import kz.beelinekz.beedc.util.AppDebugLog
import kz.beelinekz.beedc.util.BbCodeParser
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

private val ChatSlashCommands = listOf(
    "/me " to "Действие",
    "/search " to "Поиск файла",
    "/share" to "Моя шара",
    "/reconnect" to "Реконнект",
    "/clear" to "Очистить",
    "/raw " to "Пакет",
    "/help" to "Помощь"
)

@Suppress("DEPRECATION")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    sessions: List<HubSessionSummary>,
    activeSessionKey: String?,
    connectionState: HubConnectionState,
    messages: List<ChatMessage>,
    rawLog: List<RawLogEntry>,
    activeTab: ChatTab,
    activePmPeer: String?,
    unreadPmPeers: Set<String>,
    onSelectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onTabChange: (ChatTab) -> Unit,
    onSelectPmPeer: (String) -> Unit,
    onSendMessage: (String) -> Unit,
    onRequestFileList: (String) -> Unit,
    onClearChat: () -> Unit,
    onClearRawLog: () -> Unit,
    onReconnect: () -> Unit,
    onHubLinkClick: (String) -> Unit,
    onMagnetLinkClick: (String) -> Unit,
    onCopyFeedback: (String) -> Unit,
    onGoToHubs: () -> Unit,
    chatFontSizeSp: Int = 14,
    showTimestamps: Boolean = true,
    showSystemMessages: Boolean = true,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var nickMenu by remember { mutableStateOf<String?>(null) }
    val chatListState = rememberLazyListState()
    val rawListState = rememberLazyListState()

    val publicMessages = remember(messages, showSystemMessages) {
        messages.filter { msg ->
            msg.kind != ChatKind.PRIVATE &&
                (showSystemMessages || (msg.kind != ChatKind.SYSTEM && msg.kind != ChatKind.MOTD))
        }
    }
    val pmPeers = remember(messages, activePmPeer) {
        val peers = messages.filter { it.kind == ChatKind.PRIVATE }.mapNotNull { it.peerNick }.distinct()
        if (activePmPeer != null && activePmPeer !in peers) listOf(activePmPeer) + peers else peers
    }
    val currentPmMessages = remember(messages, activePmPeer) {
        if (activePmPeer == null) emptyList()
        else messages.filter { it.kind == ChatKind.PRIVATE && it.peerNick == activePmPeer }
    }

    val isNearBottom by remember(activeTab) {
        derivedStateOf {
            val state = if (activeTab == ChatTab.RAW) rawListState else chatListState
            val total = state.layoutInfo.totalItemsCount
            val lastVisible = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total == 0 || lastVisible >= total - 3
        }
    }

    fun submit() {
        if (input.isBlank()) return
        val text = if (activeTab == ChatTab.RAW) input
        else ChatCharset.capitalizeMessage(input, messages.mapTo(HashSet()) { it.sender })
        onSendMessage(text)
        input = ""
    }

    nickMenu?.let { nick ->
        AlertDialog(
            onDismissRequest = { nickMenu = null },
            title = { Text(nick, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    TextButton(onClick = {
                        nickMenu = null
                        input = "$nick: " + input
                    }, modifier = Modifier.fillMaxWidth()) { Text("Ответить в чате") }
                    TextButton(onClick = {
                        nickMenu = null
                        onSelectPmPeer(nick)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Личное сообщение") }
                    TextButton(onClick = {
                        nickMenu = null
                        onRequestFileList(nick)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Файл-лист") }
                }
            },
            confirmButton = { TextButton(onClick = { nickMenu = null }) { Text("Отмена") } }
        )
    }

    val matchingCommands = remember(input) {
        if (!input.startsWith("/")) emptyList()
        else {
            val prefix = input.lowercase()
            ChatSlashCommands.filter { (cmd, _) -> cmd.lowercase().startsWith(prefix) || prefix == "/" }
        }
    }

    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    LaunchedEffect(activeSessionKey, activeTab, publicMessages.size, currentPmMessages.size, isImeVisible) {
        if (!isNearBottom && !isImeVisible) return@LaunchedEffect
        when (activeTab) {
            ChatTab.PUBLIC -> if (publicMessages.isNotEmpty()) chatListState.animateScrollToItem(publicMessages.lastIndex)
            ChatTab.PRIVATE -> if (currentPmMessages.isNotEmpty()) chatListState.animateScrollToItem(currentPmMessages.lastIndex)
            ChatTab.RAW -> if (rawLog.isNotEmpty()) rawListState.scrollToItem(rawLog.lastIndex)
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 14.dp, vertical = if (isImeVisible) 6.dp else 10.dp)
        ) {
            if (sessions.isNotEmpty() && !isImeVisible) {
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (connectionState) {
                            is HubConnectionState.Connected -> connectionState.hubName
                            is HubConnectionState.Connecting -> connectionState.address.display
                            else -> "Терминал чата"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectionStatusBadge(state = connectionState)
                        if (connectionState is HubConnectionState.Connected) {
                            Text(
                                text = "${connectionState.address.protocol.label} • ${connectionState.encoding.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (activeSessionKey != null) {
                        IconButton(onClick = onReconnect) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Обновить хаб",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (activeTab == ChatTab.RAW) onClearRawLog() else onClearChat() }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Очистить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isImeVisible) 4.dp else 8.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(if (isImeVisible) 6.dp else 10.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ChatTab.entries.forEachIndexed { index, tab ->
                    val label = if (tab == ChatTab.PRIVATE && unreadPmPeers.isNotEmpty()) {
                        "${tab.label} (${unreadPmPeers.size})"
                    } else tab.label
                    SegmentedButton(
                        selected = activeTab == tab,
                        onClick = { onTabChange(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index, ChatTab.entries.size),
                        modifier = Modifier.height(48.dp).testTag("chat_tab_${tab.name.lowercase()}")
                    ) {
                        Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }

            if (activeTab == ChatTab.PRIVATE && pmPeers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pmPeers, key = { it }) { peer ->
                        val hasUnread = peer in unreadPmPeers
                        FilterChip(
                            selected = activePmPeer == peer,
                            onClick = { onSelectPmPeer(peer) },
                            label = { Text(peer, maxLines = 1) },
                            leadingIcon = if (hasUnread) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            } else null,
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

            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (activeTab) {
                        ChatTab.PUBLIC -> {
                            if (publicMessages.isEmpty()) {
                                NetworkEmptyState(
                                    title = if (connectionState is HubConnectionState.Connected) "Сообщений пока нет" else "Хаб не подключён",
                                    subtitle = if (connectionState is HubConnectionState.Connected) {
                                        "Ожидаем сообщения. Ссылки magnet:, dchub:// и adcs:// кликабельны прямо в чате. Введите / для команд."
                                    } else "Подключитесь к NMDC/ADC/ADCS-хабу на вкладке «Хабы».",
                                    actionLabel = if (connectionState !is HubConnectionState.Connected) "К хабам" else null,
                                    onAction = if (connectionState !is HubConnectionState.Connected) onGoToHubs else null
                                )
                            } else {
                                LazyColumn(
                                    state = chatListState,
                                    contentPadding = PaddingValues(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(publicMessages, key = { it.id }) { msg ->
                                        ChatMessageRow(
                                            msg = msg,
                                            fontSizeSp = chatFontSizeSp,
                                            showTimestamps = showTimestamps,
                                            onNickClick = { nickMenu = it },
                                            onHubLinkClick = onHubLinkClick,
                                            onMagnetLinkClick = onMagnetLinkClick,
                                            onLongCopy = {
                                                clipboard.setText(AnnotatedString(msg.text))
                                                onCopyFeedback("Сообщение скопировано")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        ChatTab.PRIVATE -> {
                            if (activePmPeer == null || currentPmMessages.isEmpty()) {
                                NetworkEmptyState(
                                    title = if (activePmPeer == null) "Нет открытых диалогов" else "Личный чат с $activePmPeer",
                                    subtitle = if (activePmPeer == null) {
                                        "Нажмите на ник в общем чате или в списке пользователей."
                                    } else "Отправьте первое личное сообщение."
                                )
                            } else {
                                LazyColumn(
                                    state = chatListState,
                                    contentPadding = PaddingValues(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(currentPmMessages, key = { it.id }) { msg ->
                                        ChatMessageRow(
                                            msg = msg,
                                            fontSizeSp = chatFontSizeSp,
                                            showTimestamps = showTimestamps,
                                            onNickClick = {},
                                            onHubLinkClick = onHubLinkClick,
                                            onMagnetLinkClick = onMagnetLinkClick,
                                            onLongCopy = {
                                                clipboard.setText(AnnotatedString(msg.text))
                                                onCopyFeedback("Сообщение скопировано")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        ChatTab.RAW -> {
                            if (rawLog.isEmpty()) {
                                NetworkEmptyState(
                                    title = "Журнал протокола пуст",
                                    subtitle = "Здесь видны живые пакеты NMDC/ADC (\$Lock, \$Key, BINF, \$SR, RES)."
                                )
                            } else {
                                LazyColumn(
                                    state = rawListState,
                                    contentPadding = PaddingValues(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(rawLog, key = { it.id }) { entry ->
                                        RawLogRow(entry = entry)
                                    }
                                }
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = !isNearBottom,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                    ) {
                        Surface(
                            onClick = {
                                coroutineScope.launch {
                                    when (activeTab) {
                                        ChatTab.PUBLIC -> if (publicMessages.isNotEmpty()) chatListState.animateScrollToItem(publicMessages.lastIndex)
                                        ChatTab.PRIVATE -> if (currentPmMessages.isNotEmpty()) chatListState.animateScrollToItem(currentPmMessages.lastIndex)
                                        ChatTab.RAW -> if (rawLog.isNotEmpty()) rawListState.animateScrollToItem(rawLog.lastIndex)
                                    }
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            tonalElevation = 4.dp,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Прокрутить вниз",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = matchingCommands.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    items(matchingCommands, key = { it.first }) { (cmd, desc) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                if (cmd.endsWith(" ")) {
                                    input = cmd
                                } else {
                                    onSendMessage(cmd)
                                    input = ""
                                }
                            },
                            label = {
                                Text(
                                    text = "${cmd.trim()} • $desc",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isImeVisible) 6.dp else 10.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = if (isImeVisible) 4.dp else 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (isImeVisible) 1.dp else 0.5.dp,
                        color = if (isImeVisible) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(16.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val placeholder = when (activeTab) {
                        ChatTab.PUBLIC -> "Сообщение или / для команд…"
                        ChatTab.PRIVATE -> if (activePmPeer != null) "ЛС для $activePmPeer…" else "Сначала выберите ник…"
                        ChatTab.RAW -> "Команда NMDC или ADC…"
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                text = placeholder,
                                style = if (activeTab == ChatTab.RAW) MaterialTheme.typography.labelMedium
                                else MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        textStyle = if (activeTab == ChatTab.RAW) {
                            MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                        } else {
                            MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                        },
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(
                            capitalization = if (activeTab == ChatTab.RAW) KeyboardCapitalization.None
                            else KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.weight(1f).testTag("chat_input_field")
                    )
                    Surface(
                        onClick = { submit() },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(50.dp).testTag("chat_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.cd_send_message),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkifiedMessageText(
    text: String,
    fontSizeSp: Int,
    onHubLinkClick: (String) -> Unit,
    onMagnetLinkClick: (String) -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val quoteBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val uriHandler = LocalUriHandler.current

    val annotated = remember(text, primaryColor, quoteBg, codeBg) {
        BbCodeParser.parse(
            input = text,
            linkColor = primaryColor,
            quoteBgColor = quoteBg,
            codeBgColor = codeBg,
            onLinkClick = { url ->
                when {
                    url.startsWith("magnet:", ignoreCase = true) -> onMagnetLinkClick(url)
                    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                        runCatching { uriHandler.openUri(url) }
                            .onFailure { AppDebugLog.warn("Chat", "Не удалось открыть ссылку: $url (${it.message})") }
                    }
                    else -> onHubLinkClick(url)
                }
            }
        )
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp + 6).sp
        ),
        color = MaterialTheme.colorScheme.onSurface
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatMessageRow(
    msg: ChatMessage,
    fontSizeSp: Int,
    showTimestamps: Boolean,
    onNickClick: (String) -> Unit,
    onHubLinkClick: (String) -> Unit,
    onMagnetLinkClick: (String) -> Unit,
    onLongCopy: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    val timeText = NmdcFormatters.formatShortTime(msg.timestampMillis)

    when (msg.kind) {
        ChatKind.SYSTEM -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showTimestamps) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    msg.text,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = (fontSizeSp - 1).coerceAtLeast(11).sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        ChatKind.MOTD -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showTimestamps) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LinkifiedMessageText(msg.text, fontSizeSp, onHubLinkClick, onMagnetLinkClick)
            }
        }
        ChatKind.ACTION -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showTimestamps) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = "* ${msg.sender} ${msg.text}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontStyle = FontStyle.Italic,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp + 6).sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        ChatKind.PUBLIC, ChatKind.PRIVATE -> {
            val container = if (msg.isOutgoing) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(container)
                    .border(
                        width = 1.dp,
                        color = if (msg.isFromOperator) beeColors.operator.copy(alpha = 0.4f)
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .combinedClickable(
                        onClick = {},
                        onLongClick = onLongCopy
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !msg.isOutgoing) { onNickClick(msg.sender) }
                    ) {
                        if (msg.isFromOperator) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.cd_operator),
                                tint = beeColors.operator,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = msg.sender,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                msg.isFromOperator -> beeColors.operator
                                msg.isOutgoing -> MaterialTheme.colorScheme.primary
                                else -> beeColors.passive
                            }
                        )
                    }
                    if (showTimestamps) {
                        Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                LinkifiedMessageText(msg.text, fontSizeSp, onHubLinkClick, onMagnetLinkClick)
            }
        }
    }
}

@Composable
private fun RawLogRow(entry: RawLogEntry) {
    val beeColors = LocalBeeColors.current
    val (prefix, color) = when (entry.direction) {
        LogDirection.IN -> "« IN " to beeColors.online
        LogDirection.OUT -> "» OUT" to MaterialTheme.colorScheme.primary
        LogDirection.INFO -> "• SYS" to beeColors.passive
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(NmdcFormatters.formatTime(entry.timestampMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(prefix, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color)
        Text(entry.line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
