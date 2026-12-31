package kz.beelinekz.beedc.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.data.local.ClientSettings
import kz.beelinekz.beedc.data.local.ShareCatalogSnapshot
import kz.beelinekz.beedc.protocol.ConnectionMode
import kz.beelinekz.beedc.protocol.HubEncoding
import kz.beelinekz.beedc.protocol.NmdcFormatters
import androidx.compose.ui.platform.LocalUriHandler
import kz.beelinekz.beedc.BuildConfig
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.theme.LocalBeeColors
import kz.beelinekz.beedc.ui.theme.ThemeMode
import kz.beelinekz.beedc.util.AppDebugLog
import kz.beelinekz.beedc.util.UpdateCheckResult

private val FakeSharePresetsGb = listOf(50L to "50 ГБ", 250L to "250 ГБ", 1024L to "1 ТБ", 5120L to "5 ТБ")

@Composable
fun SettingsScreen(
    settings: ClientSettings,
    shareSnapshot: ShareCatalogSnapshot,
    peerServerRunning: Boolean,
    peerServerPort: Int?,
    isIndexingShare: Boolean,
    debugErrorCount: Int,
    updateCheckResult: UpdateCheckResult,
    onSaveProfile: (nick: String, desc: String, email: String, speed: String, shareGb: Long) -> Unit,
    onModeChange: (ConnectionMode) -> Unit,
    onSaveActiveEndpoint: (ip: String, portText: String) -> Unit,
    onDefaultEncodingChange: (HubEncoding) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onKeepAliveChange: (Boolean) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onBackgroundServiceChange: (Boolean) -> Unit,
    onAllowSelfSignedTlsChange: (Boolean) -> Unit,
    onSoundEffectsChange: (Boolean) -> Unit,
    onDoNotDisturbChange: (Boolean) -> Unit,
    onSoundVolumeChange: (Int) -> Unit,
    onTestSound: () -> Unit,
    onChatFontSizeChange: (Int) -> Unit,
    onShowChatTimestampsChange: (Boolean) -> Unit,
    onShowSystemMessagesChange: (Boolean) -> Unit,
    onAutoOpenChatChange: (Boolean) -> Unit,
    onClearPinnedKeyprints: () -> Unit,
    onClearSearchHistory: () -> Unit,
    onDebugModeChange: (Boolean) -> Unit,
    onOpenDebugLog: () -> Unit,
    onCheckUpdates: (repo: String) -> Unit,
    updateProgress: Int?,
    onInstallUpdate: () -> Unit,
    onPickShareFolder: (android.net.Uri) -> Unit,
    onClearShareIndex: () -> Unit,
    onPreviewOwnShare: () -> Unit,
    onUpdateFakeShare: (enabled: Boolean, sizeGb: Long, fileCount: Int, folderName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val beeColors = LocalBeeColors.current
    var nick by rememberSaveable { mutableStateOf(settings.nick) }
    var description by rememberSaveable { mutableStateOf(settings.description) }
    var email by rememberSaveable { mutableStateOf(settings.email) }
    var speed by rememberSaveable { mutableStateOf(settings.connectionSpeed) }
    var shareGb by rememberSaveable { mutableStateOf(settings.shareGb.toString()) }
    var activeIp by rememberSaveable { mutableStateOf(settings.activeIp) }
    var activePort by rememberSaveable { mutableStateOf(settings.activePort.toString()) }
    var fakeGb by rememberSaveable { mutableStateOf(settings.fakeShareGb.toString()) }
    var fakeCount by rememberSaveable { mutableStateOf(settings.fakeShareFileCount.toString()) }
    var fakeFolder by rememberSaveable { mutableStateOf(settings.fakeShareFolderName) }
    var updateRepo by rememberSaveable { mutableStateOf(settings.updateRepo) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onPickShareFolder(uri)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onBackgroundServiceChange(true)
    }

    LaunchedEffect(
        settings.nick,
        settings.description,
        settings.email,
        settings.connectionSpeed,
        settings.shareGb,
        settings.activeIp,
        settings.activePort,
        settings.fakeShareGb,
        settings.fakeShareFileCount,
        settings.fakeShareFolderName,
        settings.updateRepo
    ) {
        nick = settings.nick
        description = settings.description
        email = settings.email
        speed = settings.connectionSpeed
        shareGb = settings.shareGb.toString()
        activeIp = settings.activeIp
        activePort = settings.activePort.toString()
        fakeGb = settings.fakeShareGb.toString()
        fakeCount = settings.fakeShareFileCount.toString()
        fakeFolder = settings.fakeShareFolderName
        updateRepo = settings.updateRepo
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Настройки BeeDC",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            BeeStripeRibbon(height = 3.dp)

            SettingsCard(title = "Профиль в хабе (\$MyINFO / BINF)") {
                OutlinedTextField(
                    value = nick,
                    onValueChange = { nick = it },
                    label = { Text("Никнейм") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_nick_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Описание / Город") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = speed,
                        onValueChange = { speed = it },
                        label = { Text("Канал (Мбит/с)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = shareGb,
                        onValueChange = { shareGb = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Шара (ГБ)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("E-mail (необязательно)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onSaveProfile(nick, description, email, speed, shareGb.toLongOrNull() ?: 0L) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.End).height(48.dp).testTag("settings_save_profile_button")
                ) { Text("Сохранить профиль") }
            }

            // Local SAF Share Folder Indexing
            SettingsCard(title = "Локальная папка шары (SAF)") {
                if (settings.shareFolderLabel.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = settings.shareFolderLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${settings.indexedFileCount} файлов • ${NmdcFormatters.formatBytes(settings.indexedBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onClearShareIndex) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Сбросить папку")
                        }
                    }
                } else {
                    Text(
                        text = "Выберите папку на устройстве — BeeDC автоматически посчитает реальный объём шары без широких разрешений хранилища.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    enabled = !isIndexingShare,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (isIndexingShare) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Индексация…")
                    } else {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (settings.shareFolderLabel.isBlank()) "Выбрать папку шары" else "Пересканировать папку")
                    }
                }
                if (shareSnapshot.fileListBz2Bytes > 0) {
                    Text(
                        text = "Сформированы списки: files.xml (${NmdcFormatters.formatBytes(shareSnapshot.fileListXmlBytes.toLong())}) • files.xml.bz2 (${NmdcFormatters.formatBytes(shareSnapshot.fileListBz2Bytes.toLong())})",
                        style = MaterialTheme.typography.labelSmall,
                        color = beeColors.online
                    )
                    OutlinedButton(
                        onClick = onPreviewOwnShare,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("preview_own_share_button")
                    ) {
                        Text("Открыть свой files.xml.bz2")
                    }
                }
            }

            // Virtual / Fake Share Card
            SettingsCard(title = "Виртуальная (фейковая) шара") {
                ToggleRow(
                    title = "Включить виртуальную шару",
                    subtitle = if (settings.fakeShareEnabled) {
                        "Активен режим симуляции • +${settings.fakeShareGb} ГБ (${settings.fakeShareFileCount} виртуальных файлов)"
                    } else {
                        "Добавляет указанный объём в \$MyINFO / BINF и список files.xml.bz2"
                    },
                    checked = settings.fakeShareEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateFakeShare(
                            enabled,
                            fakeGb.toLongOrNull() ?: 100L,
                            fakeCount.toIntOrNull() ?: 120,
                            fakeFolder
                        )
                    }
                )
                if (settings.fakeShareEnabled) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Режим виртуальной шары: файлы отображаются в списке, но реальные байты отдаются только из выбранной SAF-папки.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FakeSharePresetsGb, key = { it.first }) { (gb, label) ->
                        FilterChip(
                            selected = settings.fakeShareGb == gb,
                            onClick = {
                                fakeGb = gb.toString()
                                onUpdateFakeShare(
                                    settings.fakeShareEnabled,
                                    gb,
                                    fakeCount.toIntOrNull() ?: 120,
                                    fakeFolder
                                )
                            },
                            label = { Text(label) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = fakeGb,
                        onValueChange = { fakeGb = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Объём (ГБ)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("fake_share_gb_input")
                    )
                    OutlinedTextField(
                        value = fakeCount,
                        onValueChange = { fakeCount = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Файлов") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = fakeFolder,
                    onValueChange = { fakeFolder = it },
                    label = { Text("Название виртуальной папки") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onUpdateFakeShare(
                            true,
                            fakeGb.toLongOrNull() ?: 100L,
                            fakeCount.toIntOrNull() ?: 120,
                            fakeFolder
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.align(Alignment.End).height(48.dp).testTag("apply_fake_share_button")
                ) {
                    Text("Применить и пересобрать bz2")
                }
            }

            SettingsCard(title = "Сеть, TLS и фоновый режим") {
                Text("Режим подключения", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.connectionMode == mode,
                            onClick = { onModeChange(mode) },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                if (settings.connectionMode == ConnectionMode.ACTIVE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = activeIp,
                            onValueChange = { activeIp = it },
                            label = { Text("Внешний IP") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.weight(1.6f)
                        )
                        OutlinedTextField(
                            value = activePort,
                            onValueChange = { activePort = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Порт") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = { onSaveActiveEndpoint(activeIp, activePort) },
                        modifier = Modifier.align(Alignment.End).height(48.dp)
                    ) { Text("Применить и запустить порт") }
                    Text(
                        text = if (peerServerRunning && peerServerPort != null) {
                            "C2C TCP-слушатель активен на порту $peerServerPort (NMDC + ADC)"
                        } else {
                            "C2C TCP-слушатель остановлен"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (peerServerRunning) beeColors.online else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text("Кодировка по умолчанию", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HubEncoding.entries, key = { it.name }) { enc ->
                        FilterChip(
                            selected = settings.defaultEncoding == enc,
                            onClick = { onDefaultEncodingChange(enc) },
                            label = { Text(enc.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                ToggleRow(
                    title = "Фоновая служба и уведомления",
                    subtitle = "Держит хабы онлайн при сворачивании, шлёт ЛС и упоминания",
                    checked = settings.backgroundService,
                    onCheckedChange = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onBackgroundServiceChange(true)
                            }
                        } else {
                            onBackgroundServiceChange(enable)
                        }
                    }
                )
                ToggleRow(
                    title = "Автопереподключение",
                    subtitle = "Повторяет подключение с паузой 3 → 6 → 12 → 24 → 45 сек",
                    checked = settings.autoReconnect,
                    onCheckedChange = onAutoReconnectChange
                )
                ToggleRow(
                    title = "Keep-Alive пинг (каждые 60 сек)",
                    subtitle = "Удерживает TCP-сессию активной за NAT",
                    checked = settings.keepAlive,
                    onCheckedChange = onKeepAliveChange
                )
                ToggleRow(
                    title = "Самоподписанный TLS (публичные ADCS/NMDCS)",
                    subtitle = "Локальные LAN-хабы (192.168.x.x, 10.x.x.x) работают автоматически по SHA-256 Keyprint; включите для публичных хабов без CA-сертификата",
                    checked = settings.allowSelfSignedTls,
                    onCheckedChange = onAllowSelfSignedTlsChange
                )
                OutlinedButton(
                    onClick = onClearPinnedKeyprints,
                    enabled = settings.pinnedKeyprints.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_keyprints_button")
                ) {
                    Text(
                        if (settings.pinnedKeyprints.isNotEmpty())
                            "Сбросить TLS Keyprint (${settings.pinnedKeyprints.size} шт.)"
                        else "Сохранённых TLS Keyprint нет"
                    )
                }
            }

            SettingsCard(title = "Чат и отображение") {
                Text(
                    text = "Размер шрифта чата: ${settings.chatFontSizeSp} sp",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(12, 14, 16, 18).forEach { sp ->
                        FilterChip(
                            selected = settings.chatFontSizeSp == sp,
                            onClick = { onChatFontSizeChange(sp) },
                            label = { Text("$sp sp", maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp).testTag("chat_font_chip_$sp")
                        )
                    }
                }
                ToggleRow(
                    title = "Показывать время сообщений",
                    subtitle = "Отключите для более компактного чата на узком экране",
                    checked = settings.showChatTimestamps,
                    onCheckedChange = onShowChatTimestampsChange
                )
                ToggleRow(
                    title = "Системные сообщения и MOTD",
                    subtitle = "Показывать приветствия и служебные уведомления хаба",
                    checked = settings.showSystemMessages,
                    onCheckedChange = onShowSystemMessagesChange
                )
                ToggleRow(
                    title = "Открывать чат при подключении",
                    subtitle = "Автоматически переключаться на вкладку чата после старта подключения",
                    checked = settings.autoOpenChatOnConnect,
                    onCheckedChange = onAutoOpenChatChange
                )
                OutlinedButton(
                    onClick = onClearSearchHistory,
                    enabled = settings.searchHistory.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_search_history_button")
                ) {
                    Text(
                        if (settings.searchHistory.isNotEmpty())
                            "Очистить историю поиска (${settings.searchHistory.size})"
                        else "История поиска пуста"
                    )
                }
            }

            SettingsCard(title = "Звук и режим отладки") {
                ToggleRow(
                    title = "Не беспокоить",
                    subtitle = "Без звуков и уведомлений о сообщениях и упоминаниях",
                    checked = settings.doNotDisturb,
                    onCheckedChange = onDoNotDisturbChange
                )
                ToggleRow(
                    title = "Звуковые сигналы",
                    subtitle = "Короткий звук при входе на хаб, открытии шары и ЛС/упоминаниях в чате",
                    checked = settings.soundEffectsEnabled,
                    onCheckedChange = onSoundEffectsChange
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Громкость сигналов",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${settings.soundVolumePercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = settings.soundVolumePercent.toFloat(),
                        onValueChange = { onSoundVolumeChange(it.toInt()) },
                        valueRange = 15f..100f,
                        enabled = settings.soundEffectsEnabled,
                        modifier = Modifier.fillMaxWidth().testTag("sound_volume_slider")
                    )
                }
                OutlinedButton(
                    onClick = onTestSound,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("test_sound_button")
                ) {
                    Text("Проверить звуковой сигнал")
                }
                ToggleRow(
                    title = "Режим отладки (журнал ошибок)",
                    subtitle = "Включает подробную запись INFO-событий; ошибки и сбои пишутся всегда",
                    checked = settings.debugModeEnabled,
                    onCheckedChange = onDebugModeChange
                )
                Button(
                    onClick = onOpenDebugLog,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_debug_log_button")
                ) {
                    Text(
                        if (debugErrorCount > 0) "Открыть журнал ошибок ($debugErrorCount)"
                        else "Открыть журнал отладки"
                    )
                }
            }

            SettingsCard(title = "Оформление") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
            }

            SettingsCard(title = "Памятка dcbeelinekz") {
                Text(
                    text = "• Поддерживаются ссылки dchub:// (411), nmdcs:// (TLS 411), adc:// (2780) и adcs:// (TLS 2781).\n" +
                        "• Для TLS-хабов сохраняется и проверяется SHA-256 Keyprint.\n" +
                        "• Публичные списки хабов (XML / XML.BZ2) доступны на экране «Хабы».\n" +
                        "• Режим «Авто» сам определяет UTF-8 или Windows-1251.\n" +
                        "• Импортируйте готовый Favorites.xml из FlylinkDC++ / ApexDC++.\n" +
                        "• BBCode в чате: [b], [i], [u], [s], [color=#hex], [size], [code], [quote], [url].\n" +
                        "• Команды в чате: /me, /search <запрос>, /share, /raw, /clear, /reconnect, /help.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AuthorHeroCard(
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE
            )

            SettingsCard(title = "Проверка обновлений") {
                OutlinedTextField(
                    value = updateRepo,
                    onValueChange = { updateRepo = it },
                    label = { Text("GitHub репозиторий (owner/repo)") },
                    placeholder = { Text("например, username/BeeDC") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("update_repo_input")
                )
                Button(
                    onClick = { onCheckUpdates(updateRepo) },
                    enabled = updateCheckResult !is UpdateCheckResult.Checking,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("check_updates_button")
                ) {
                    if (updateCheckResult is UpdateCheckResult.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Проверка обновлений…")
                    } else {
                        Text("Проверить обновления")
                    }
                }
                when (updateCheckResult) {
                    is UpdateCheckResult.UpToDate -> {
                        Text(
                            text = "У вас установлена актуальная версия (${updateCheckResult.currentVersion}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = beeColors.online
                        )
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Доступна версия ${updateCheckResult.latestTag}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (updateCheckResult.notes.isNotBlank()) {
                                    Text(
                                        text = updateCheckResult.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                if (updateCheckResult.apkDownloadUrl != null) {
                                    Button(
                                        onClick = onInstallUpdate,
                                        enabled = updateProgress == null,
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (updateProgress == null) "Обновить" else "Загрузка… $updateProgress%")
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val target = updateCheckResult.releaseUrl
                                        runCatching { uriHandler.openUri(target) }.onFailure { err ->
                                            AppDebugLog.error(
                                                tag = "Update",
                                                message = "Не удалось открыть ссылку обновления",
                                                throwable = err,
                                                context = mapOf("url" to target)
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("Открыть релиз на GitHub")
                                }
                            }
                        }
                    }
                    is UpdateCheckResult.NeedsRepo -> {
                        Text(
                            text = updateCheckResult.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = beeColors.passive
                        )
                    }
                    is UpdateCheckResult.Error -> {
                        Text(
                            text = updateCheckResult.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> Unit
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                content()
            }
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AuthorHeroCard(
    versionName: String,
    versionCode: Int
) {
    val goldBrush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        )
    )

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.5.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        MaterialTheme.colorScheme.primary
                    )
                ),
                shape = MaterialTheme.shapes.large
            )
            .testTag("author_hero_card")
    ) {
        Column(modifier = Modifier.background(goldBrush)) {
            BeeStripeRibbon(height = 4.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.author_rafa_avatar),
                        contentDescription = "Иконка автора Rafa Центравой",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .testTag("author_avatar_image")
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "АВТОР ПРОЕКТА",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Автор BeeDC",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Rafa Центравой",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "BeeDC • v$versionName (сборка $versionCode) • dcbeelinekz edition",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

