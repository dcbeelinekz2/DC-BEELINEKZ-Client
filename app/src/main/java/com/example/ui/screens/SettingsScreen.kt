package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.ClientSettings
import com.example.protocol.ConnectionMode
import com.example.protocol.HubEncoding
import com.example.protocol.NmdcFormatters
import com.example.ui.components.BeeStripeRibbon
import com.example.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    settings: ClientSettings,
    isIndexingShare: Boolean,
    onSaveProfile: (nick: String, desc: String, email: String, speed: String, shareGb: Long) -> Unit,
    onModeChange: (ConnectionMode) -> Unit,
    onSaveActiveEndpoint: (ip: String, portText: String) -> Unit,
    onDefaultEncodingChange: (HubEncoding) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onKeepAliveChange: (Boolean) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onBackgroundServiceChange: (Boolean) -> Unit,
    onAllowSelfSignedTlsChange: (Boolean) -> Unit,
    onPickShareFolder: (android.net.Uri) -> Unit,
    onClearShareIndex: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var nick by rememberSaveable { mutableStateOf(settings.nick) }
    var description by rememberSaveable { mutableStateOf(settings.description) }
    var email by rememberSaveable { mutableStateOf(settings.email) }
    var speed by rememberSaveable { mutableStateOf(settings.connectionSpeed) }
    var shareGb by rememberSaveable { mutableStateOf(settings.shareGb.toString()) }
    var activeIp by rememberSaveable { mutableStateOf(settings.activeIp) }
    var activePort by rememberSaveable { mutableStateOf(settings.activePort.toString()) }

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

    LaunchedEffect(settings.nick, settings.description, settings.shareGb, settings.activeIp, settings.activePort) {
        nick = settings.nick
        description = settings.description
        email = settings.email
        speed = settings.connectionSpeed
        shareGb = settings.shareGb.toString()
        activeIp = settings.activeIp
        activePort = settings.activePort.toString()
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
                    ) { Text("Применить IP/порт") }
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
                    title = "Самоподписанный TLS (только LAN ADCS)",
                    subtitle = "Для домашних/локальных хабов без публичного сертификата",
                    checked = settings.allowSelfSignedTls,
                    onCheckedChange = onAllowSelfSignedTlsChange
                )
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
                    text = "• Поддерживаются ссылки dchub:// (411), adc:// (2780) и adcs:// (2781).\n" +
                        "• Режим «Авто» сам определяет UTF-8 или Windows-1251.\n" +
                        "• Импортируйте готовый Favorites.xml из FlylinkDC++ / ApexDC++.\n" +
                        "• Команды в чате: /me <действие>, /raw <команда>, /clear, /reconnect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
