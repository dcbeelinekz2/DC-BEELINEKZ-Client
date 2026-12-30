package kz.beelinekz.beedc.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.data.local.FileListDirectory
import kz.beelinekz.beedc.data.local.FileListFile
import kz.beelinekz.beedc.data.local.ParsedFileList
import kz.beelinekz.beedc.protocol.NmdcFormatters
import kz.beelinekz.beedc.ui.components.BeeStripeRibbon
import kz.beelinekz.beedc.ui.components.NetworkEmptyState
import kz.beelinekz.beedc.ui.theme.LocalBeeColors

@Suppress("DEPRECATION")
@Composable
fun FileListScreen(
    fileList: ParsedFileList?,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onEnqueueFile: (peerNick: String, hubKey: String?, file: FileListFile) -> Unit,
    onCopyFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
    loadingText: String = "Распаковка files.xml.bz2…"
) {
    val clipboard = LocalClipboardManager.current
    var currentPath by rememberSaveable(fileList?.title) { mutableStateOf("") }
    var filterQuery by rememberSaveable(fileList?.title) { mutableStateOf("") }

    val navigateUp: () -> Unit = {
        if (currentPath.isNotEmpty() && filterQuery.isBlank()) {
            currentPath = currentPath.substringBeforeLast('/', missingDelimiterValue = "")
        } else if (filterQuery.isNotBlank()) {
            filterQuery = ""
        } else {
            onBack()
        }
    }

    BackHandler(enabled = currentPath.isNotEmpty() || filterQuery.isNotBlank()) {
        navigateUp()
    }

    val currentDir = remember(fileList, currentPath) {
        fileList?.root?.findDirectory(currentPath) ?: fileList?.root
    }

    val searchMatches = remember(fileList, filterQuery) {
        if (fileList == null || filterQuery.isBlank()) emptyList()
        else fileList.root.searchAll(filterQuery)
    }

    val breadcrumbs = remember(currentPath) {
        if (currentPath.isBlank()) emptyList()
        else {
            val parts = currentPath.split('/').filter { it.isNotBlank() }
            parts.mapIndexed { idx, label ->
                label to parts.take(idx + 1).joinToString("/")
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = navigateUp, modifier = Modifier.testTag("filelist_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fileList?.title ?: "Обзор файл-листа",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (fileList != null) {
                        val badge = if (fileList.isLocalOwnShare) "Своя шара • " else ""
                        Text(
                            text = "${badge}${fileList.root.totalFilesCount} файлов • ${NmdcFormatters.formatBytes(fileList.root.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            BeeStripeRibbon(height = 3.dp)
            Spacer(modifier = Modifier.height(10.dp))

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = loadingText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                errorMessage != null || fileList == null -> {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                    ) {
                        NetworkEmptyState(
                            title = "Не удалось открыть файл-лист",
                            subtitle = errorMessage ?: "Файл списка пуст или повреждён.",
                            actionLabel = "Назад",
                            onAction = onBack
                        )
                    }
                }

                else -> {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Поиск по всему файл-листу или TTH…") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = if (filterQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { filterQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search), modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("filelist_search_input")
                    )

                    if (filterQuery.isBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item(key = "root") {
                                FilterChip(
                                    selected = currentPath.isBlank(),
                                    onClick = { currentPath = "" },
                                    label = { Text("Корень") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.height(48.dp)
                                )
                            }
                            items(breadcrumbs, key = { it.second }) { (label, path) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    FilterChip(
                                        selected = currentPath == path,
                                        onClick = { currentPath = path },
                                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Найдено совпадений: ${searchMatches.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (filterQuery.isNotBlank()) {
                        if (searchMatches.isEmpty()) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                            ) {
                                NetworkEmptyState(
                                    title = "Ничего не найдено",
                                    subtitle = "Попробуйте другое слово или часть TTH-хеша."
                                )
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(searchMatches, key = { "${it.fullPath}_${it.sizeBytes}" }) { file ->
                                    FileListFileRow(
                                        file = file,
                                        showPath = true,
                                        canDownload = !fileList.isLocalOwnShare,
                                        onCopyTth = { tth ->
                                            clipboard.setText(AnnotatedString(tth))
                                            onCopyFeedback("TTH скопирован")
                                        },
                                        onCopyMagnet = { magnet ->
                                            clipboard.setText(AnnotatedString(magnet))
                                            onCopyFeedback("Magnet-ссылка скопирована")
                                        },
                                        onDownload = {
                                            onEnqueueFile(fileList.peerNick, fileList.hubKey, file)
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        val dirs = currentDir?.subdirectories.orEmpty()
                        val files = currentDir?.files.orEmpty()
                        if (dirs.isEmpty() && files.isEmpty()) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                            ) {
                                NetworkEmptyState(
                                    title = "Папка пуста",
                                    subtitle = if (fileList.isLocalOwnShare) {
                                        "Выберите папку шары или включите виртуальную шару в настройках."
                                    } else "В этом разделе нет доступных файлов."
                                )
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(dirs, key = { "dir_${it.fullPath}" }) { dir ->
                                    FileListDirRow(
                                        dir = dir,
                                        onClick = { currentPath = dir.fullPath }
                                    )
                                }
                                items(files, key = { "file_${it.fullPath}_${it.sizeBytes}" }) { file ->
                                    FileListFileRow(
                                        file = file,
                                        showPath = false,
                                        canDownload = !fileList.isLocalOwnShare,
                                        onCopyTth = { tth ->
                                            clipboard.setText(AnnotatedString(tth))
                                            onCopyFeedback("TTH скопирован")
                                        },
                                        onCopyMagnet = { magnet ->
                                            clipboard.setText(AnnotatedString(magnet))
                                            onCopyFeedback("Magnet-ссылка скопирована")
                                        },
                                        onDownload = {
                                            onEnqueueFile(fileList.peerNick, fileList.hubKey, file)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileListDirRow(
    dir: FileListDirectory,
    onClick: () -> Unit
) {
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dir.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${dir.totalFilesCount} файлов • ${NmdcFormatters.formatBytes(dir.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FileListFileRow(
    file: FileListFile,
    showPath: Boolean,
    canDownload: Boolean,
    onCopyTth: (String) -> Unit,
    onCopyMagnet: (String) -> Unit,
    onDownload: () -> Unit
) {
    val beeColors = LocalBeeColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (showPath) {
                            "${NmdcFormatters.formatBytes(file.sizeBytes)} • ${file.fullPath}"
                        } else {
                            NmdcFormatters.formatBytes(file.sizeBytes)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (file.tth.isNotBlank()) {
                Text(
                    text = "TTH: ${file.tth}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (file.tth.isNotBlank()) {
                    IconButton(onClick = { onCopyTth(file.tth) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать TTH", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            onCopyMagnet(NmdcFormatters.buildMagnetLink(file.tth, file.sizeBytes, file.name))
                        }
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = "Копировать magnet", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                    }
                }
                if (canDownload) {
                    IconButton(onClick = onDownload) {
                        Icon(Icons.Rounded.Download, contentDescription = "Скачать", tint = beeColors.online, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
