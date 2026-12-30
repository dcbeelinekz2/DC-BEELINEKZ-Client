package kz.beelinekz.beedc.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.data.local.FavoriteHubEntity
import kz.beelinekz.beedc.protocol.HubConnectionState
import kz.beelinekz.beedc.protocol.HubEncoding
import kz.beelinekz.beedc.protocol.HubSessionSummary
import kz.beelinekz.beedc.ui.components.ActiveHubStrip
import kz.beelinekz.beedc.ui.components.BeeHexDot
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.ConnectionStatusBadge
import kz.beelinekz.beedc.ui.components.MultiHubTabStrip
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.BeeGold
import kz.beelinekz.beedc.ui.theme.BeeInk
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubsScreen(
    favoriteHubs: List<FavoriteHubEntity>,
    sessions: List<HubSessionSummary>,
    activeSessionKey: String?,
    transferBadgeCount: Int,
    quickAddress: String,
    connectionState: HubConnectionState,
    userCount: Int,
    defaultEncoding: HubEncoding,
    onQuickAddressChange: (String) -> Unit,
    onQuickConnect: () -> Unit,
    onConnectFavorite: (FavoriteHubEntity) -> Unit,
    onSelectSession: (String) -> Unit,
    onCloseSession: (String) -> Unit,
    onDisconnect: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenPublicHubs: () -> Unit,
    onImportHubs: (String) -> Unit,
    onExportJsonProvider: () -> String,
    onExportXmlProvider: () -> String,
    onToast: (String) -> Unit,
    onSaveHub: (
        id: Long,
        name: String,
        address: String,
        city: String,
        description: String,
        encoding: HubEncoding,
        nickOverride: String,
        password: String
    ) -> Boolean,
    onDeleteHub: (FavoriteHubEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showEditor by remember { mutableStateOf(false) }
    var editingHub by remember { mutableStateOf<FavoriteHubEntity?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let(onImportHubs) ?: onToast("Не удалось прочитать файл")
        }
    }

    val exportXmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(onExportXmlProvider())
                }
            }.onSuccess { onToast("Favorites.xml сохранён") }
                .onFailure { onToast("Ошибка сохранения: ${it.message}") }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(onExportJsonProvider())
                }
            }.onSuccess { onToast("JSON-бэкап хабов сохранён") }
                .onFailure { onToast("Ошибка сохранения: ${it.message}") }
        }
    }


    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingHub = null
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("add_hub_fab")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.cd_add_hub)
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero_banner") {
                    BeeHeroBanner(
                        connectionState = connectionState,
                        userCount = userCount,
                        transferBadgeCount = transferBadgeCount,
                        onOpenChat = onOpenChat,
                        onOpenTransfers = onOpenTransfers
                    )
                }

                if (sessions.isNotEmpty()) {
                    item(key = "multi_hub_tabs") {
                        MultiHubTabStrip(
                            sessions = sessions,
                            activeSessionKey = activeSessionKey,
                            onSelect = onSelectSession,
                            onClose = onCloseSession
                        )
                    }
                }

                item(key = "active_strip") {
                    ActiveHubStrip(
                        state = connectionState,
                        userCount = userCount,
                        onActionClick = onDisconnect
                    )
                }

                item(key = "quick_connect") {
                    QuickConnectCard(
                        address = quickAddress,
                        onAddressChange = onQuickAddressChange,
                        onConnect = onQuickConnect
                    )
                }

                item(key = "import_export_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/xml", "application/xml", "application/json", "*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Импорт", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { exportXmlLauncher.launch("Favorites.xml") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("XML", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { exportJsonLauncher.launch("beedc_hubs.json") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("JSON", maxLines = 1)
                        }
                    }
                }

                item(key = "public_hubs_entry") {
                    OutlinedButton(
                        onClick = onOpenPublicHubs,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_public_hubs_button")
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Публичные хабы (XML / XML.BZ2)")
                    }
                }

                item(key = "favorites_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Избранные хабы",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${favoriteHubs.size} шт.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (favoriteHubs.isEmpty()) {
                    item(key = "empty_hubs") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                        ) {
                            NetworkEmptyState(
                                title = "Добавьте избранный хаб",
                                subtitle = "Поддерживаются dchub://, nmdcs://, adc:// и adcs:// (TLS). Описание каждого хаба можно указать вручную или импортировать Favorites.xml.",
                                actionLabel = "Добавить хаб",
                                onAction = {
                                    editingHub = null
                                    showEditor = true
                                }
                            )
                        }
                    }
                } else {
                    items(favoriteHubs, key = { it.id }) { hub ->
                        val isActiveHub = sessions.any {
                            it.state is HubConnectionState.Connected &&
                                it.state.address.dchubUri.equals(hub.address, ignoreCase = true)
                        }
                        FavoriteHubCard(
                            hub = hub,
                            isConnected = isActiveHub,
                            onConnect = {
                                if (isActiveHub) onOpenChat() else onConnectFavorite(hub)
                            },
                            onEdit = {
                                editingHub = hub
                                showEditor = true
                            },
                            onDelete = { onDeleteHub(hub) }
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditor = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            HubEditorSheet(
                initial = editingHub,
                defaultEncoding = defaultEncoding,
                onDismiss = { showEditor = false },
                onSave = { name, addr, desc, enc, nick, pass ->
                    val ok = onSaveHub(editingHub?.id ?: 0L, name, addr, "", desc, enc, nick, pass)
                    if (ok) showEditor = false
                }
            )
        }
    }
}

@Composable
private fun BeeHeroBanner(
    connectionState: HubConnectionState,
    userCount: Int,
    transferBadgeCount: Int,
    onOpenChat: () -> Unit,
    onOpenTransfers: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = BeeInk,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, BeeGold.copy(alpha = 0.28f), MaterialTheme.shapes.extraLarge)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_hub_banner_1798041852199),
                contentDescription = stringResource(R.string.cd_hub_banner),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.78f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                BeeInk.copy(alpha = 0.35f),
                                BeeInk.copy(alpha = 0.78f),
                                BeeInk.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BeeHexDot(color = BeeGold, size = 14.dp)
                        Text(
                            text = "DCBEELINE.KZ • PRO",
                            style = MaterialTheme.typography.labelSmall,
                            color = BeeGold
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ConnectionStatusBadge(state = connectionState)
                        IconButton(onClick = onOpenTransfers, modifier = Modifier.testTag("open_transfers_button")) {
                            BadgedBox(
                                badge = {
                                    if (transferBadgeCount > 0) {
                                        Badge { Text(transferBadgeCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Загрузки",
                                    tint = BeeGold
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "BeeDC Local Hub",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White
                            )
                            Text(
                                text = if (connectionState is HubConnectionState.Connected) {
                                    "${connectionState.hubName} • в сети $userCount"
                                } else {
                                    "NMDC / ADC / ADCS • Мульти-хаб и C2C"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD2D6E0),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (connectionState is HubConnectionState.Connected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                onClick = onOpenChat,
                                shape = RoundedCornerShape(12.dp),
                                color = BeeGold,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hero_open_chat_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Чат",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BeeInk
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        tint = BeeInk,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                    BeeStripeRibbon(height = 4.dp)
                }
            }
        }
    }
}

@Composable
private fun QuickConnectCard(
    address: String,
    onAddressChange: (String) -> Unit,
    onConnect: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Подключение (NMDC / ADC / ADCS)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = onAddressChange,
                    placeholder = {
                        Text(
                            text = "dchub:// или adcs://хост:порт",
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    textStyle = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    singleLine = true,
                    trailingIcon = if (address.isNotEmpty()) {
                        {
                            IconButton(onClick = { onAddressChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onConnect() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_connect_input")
                )
                Button(
                    onClick = onConnect,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("quick_connect_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = stringResource(R.string.cd_connect),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteHubCard(
    hub: FavoriteHubEntity,
    isConnected: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isConnected) 1.5.dp else 1.dp,
                color = if (isConnected) beeColors.online.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = MaterialTheme.shapes.large
            )
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onConnect)
            .testTag("favorite_hub_card_${hub.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isConnected) beeColors.online.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = if (isConnected) beeColors.online
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = hub.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = hub.address,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cd_edit_hub),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.cd_delete_hub),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (hub.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hub.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = hub.encoding.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = if (isConnected) "Открыть чат →" else "Подключить →",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isConnected) beeColors.online else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun HubEditorSheet(
    initial: FavoriteHubEntity?,
    defaultEncoding: HubEncoding,
    onDismiss: () -> Unit,
    onSave: (String, String, String, HubEncoding, String, String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(initial?.address.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initial?.description.orEmpty()) }
    var encoding by remember { mutableStateOf(initial?.encoding ?: defaultEncoding) }
    var nickOverride by rememberSaveable { mutableStateOf(initial?.nickOverride.orEmpty()) }
    var password by rememberSaveable { mutableStateOf(initial?.password.orEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (initial == null) "Новый избранный хаб" else "Редактировать хаб",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        BeeStripeRibbon(height = 3.dp)

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Название хаба") },
            placeholder = { Text("Например: BeeDC Local Hub") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hub_editor_name")
        )
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("Адрес (dchub://, nmdcs://, adc://, adcs://)") },
            placeholder = { Text("dchub://host:411") },
            singleLine = true,
            textStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hub_editor_address")
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Описание хаба") },
            placeholder = { Text("Введите описание вручную…") },
            minLines = 2,
            maxLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hub_editor_description")
        )
        Text("Кодировка", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HubEncoding.entries, key = { it.name }) { enc ->
                FilterChip(
                    selected = encoding == enc,
                    onClick = { encoding = enc },
                    label = { Text(enc.label) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
        OutlinedTextField(
            value = nickOverride,
            onValueChange = { nickOverride = it },
            label = { Text("Отдельный ник для хаба") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Пароль (если требуется)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Отмена") }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { onSave(name, address, description, encoding, nickOverride, password) },
                modifier = Modifier.height(48.dp).testTag("hub_editor_save_button")
            ) {
                Text("Сохранить")
            }
        }
    }
}
