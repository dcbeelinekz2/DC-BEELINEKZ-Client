package kz.beelinekz.beedc

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kz.beelinekz.beedc.protocol.SearchFileType
import kz.beelinekz.beedc.service.BeeDcService
import kz.beelinekz.beedc.ui.BeeDcViewModel
import kz.beelinekz.beedc.ui.screens.ChatScreen
import kz.beelinekz.beedc.ui.screens.DebugLogScreen
import kz.beelinekz.beedc.ui.screens.FileListScreen
import kz.beelinekz.beedc.ui.screens.HubsScreen
import kz.beelinekz.beedc.ui.screens.PublicHubsScreen
import kz.beelinekz.beedc.ui.screens.SearchScreen
import kz.beelinekz.beedc.ui.screens.SettingsScreen
import kz.beelinekz.beedc.ui.screens.TransfersScreen
import kz.beelinekz.beedc.ui.screens.UsersScreen
import kz.beelinekz.beedc.ui.theme.BeeDcTheme
import kotlinx.coroutines.flow.first

const val ROUTE_HUBS = "hubs"
const val ROUTE_CHAT = "chat"
const val ROUTE_USERS = "users"
const val ROUTE_SEARCH = "search"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_TRANSFERS = "transfers"
const val ROUTE_FILE_LIST = "file_list"
const val ROUTE_DEBUG_LOG = "debug_log"
const val ROUTE_PUBLIC_HUBS = "public_hubs"

private data class BeeDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val BeeDestinations = listOf(
    BeeDestination(ROUTE_HUBS, R.string.nav_hubs, Icons.Rounded.Hub, Icons.Outlined.Hub),
    BeeDestination(ROUTE_CHAT, R.string.nav_chat, Icons.AutoMirrored.Rounded.Chat, Icons.AutoMirrored.Outlined.Chat),
    BeeDestination(ROUTE_USERS, R.string.nav_users, Icons.Rounded.Groups, Icons.Outlined.Groups),
    BeeDestination(ROUTE_SEARCH, R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search),
    BeeDestination(ROUTE_SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
)

class MainActivity : ComponentActivity() {
    private val viewModel: BeeDcViewModel by viewModels {
        val app = application as BeeDcApplication
        BeeDcViewModel.Factory(
            hubRepository = app.hubRepository,
            clientPreferences = app.clientPreferences,
            sessionManager = app.sessionManager,
            transferManager = app.transferManager,
            shareCatalog = app.shareCatalog,
            peerServer = app.peerServer
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentUri(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            BeeDcTheme(themeMode = settings.themeMode) {
                BeeDcAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentUri(intent)
    }

    private fun handleIntentUri(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("dchub://", ignoreCase = true) ||
            data.startsWith("nmdcs://", ignoreCase = true) ||
            data.startsWith("adc://", ignoreCase = true) ||
            data.startsWith("adcs://", ignoreCase = true)
        ) {
            viewModel.handleIncomingHubUri(data)
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun BeeDcAppRoot(viewModel: BeeDcViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_HUBS
    val snackbarHostState = remember { SnackbarHostState() }

    val favoriteHubs by viewModel.favoriteHubs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionKey by viewModel.activeSessionKey.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val users by viewModel.users.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val rawLog by viewModel.rawLog.collectAsStateWithLifecycle()
    val quickAddress by viewModel.quickAddressInput.collectAsStateWithLifecycle()
    val activeChatTab by viewModel.activeChatTab.collectAsStateWithLifecycle()
    val activePmPeer by viewModel.activePmPeer.collectAsStateWithLifecycle()
    val unreadPmPeers by viewModel.unreadPmPeers.collectAsStateWithLifecycle()
    val userFilter by viewModel.userFilter.collectAsStateWithLifecycle()
    val userSort by viewModel.userSort.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val lastSearchQuery by viewModel.lastSearchQuery.collectAsStateWithLifecycle()
    val searchFileType by viewModel.searchFileType.collectAsStateWithLifecycle()
    val searchMinSizeMb by viewModel.searchMinSizeMb.collectAsStateWithLifecycle()
    val groupByTth by viewModel.groupSearchByTth.collectAsStateWithLifecycle()
    val searchAllHubs by viewModel.searchAllHubs.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val isIndexingShare by viewModel.isIndexingShare.collectAsStateWithLifecycle()
    val shareSnapshot by viewModel.shareSnapshot.collectAsStateWithLifecycle()
    val peerServerRunning by viewModel.peerServerRunning.collectAsStateWithLifecycle()
    val peerServerPort by viewModel.peerServerPort.collectAsStateWithLifecycle()
    val openedFileList by viewModel.openedFileList.collectAsStateWithLifecycle()
    val isLoadingFileList by viewModel.isLoadingFileList.collectAsStateWithLifecycle()
    val fileListError by viewModel.fileListError.collectAsStateWithLifecycle()
    val debugLogs by viewModel.debugLogs.collectAsStateWithLifecycle()
    val debugErrorCount = remember(debugLogs) { debugLogs.count { it.isErrorOrCrash } }
    val updateCheckResult by viewModel.updateCheckResult.collectAsStateWithLifecycle()
    val updateProgress by viewModel.updateProgress.collectAsStateWithLifecycle()
    val fileListStatus by viewModel.fileListStatus.collectAsStateWithLifecycle()
    val publicHubs by viewModel.publicHubs.collectAsStateWithLifecycle()
    val isLoadingPublicHubs by viewModel.isLoadingPublicHubs.collectAsStateWithLifecycle()
    val publicHubsError by viewModel.publicHubsError.collectAsStateWithLifecycle()

    val activeTransferCount = remember(transfers) {
        transfers.count { it.status.isPending }
    }

    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    var askedNotifOnStart by rememberSaveable { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        if (settings.backgroundService) {
            BeeDcService.start(context)
        }
    }

    LaunchedEffect(Unit) {
        val app = context.applicationContext as? BeeDcApplication ?: return@LaunchedEffect
        val shouldRun = runCatching {
            app.clientPreferences.settingsFlow.first().backgroundService
        }.getOrDefault(true)
        if (shouldRun) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifOnStart) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                askedNotifOnStart = true
                if (!granted) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            BeeDcService.start(context)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg -> snackbarHostState.showSnackbar(msg) }
    }

    val navigateTo: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.surfaceContainerLowest
        )
    )

    val scaffoldInsets = if (isImeVisible) {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    } else {
        WindowInsets.safeDrawing
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .imePadding()
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = scaffoldInsets,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail &&
                    !isImeVisible &&
                    currentRoute != ROUTE_TRANSFERS &&
                    currentRoute != ROUTE_FILE_LIST &&
                    currentRoute != ROUTE_DEBUG_LOG &&
                    currentRoute != ROUTE_PUBLIC_HUBS
                ) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp
                    ) {
                        BeeDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val badgeCount = if (dest.route == ROUTE_CHAT) {
                                sessions.sumOf { it.unreadPmCount }
                            } else 0
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) Badge { Text(badgeCount.toString()) }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding()
                    ) {
                        BeeDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val badgeCount = if (dest.route == ROUTE_CHAT) sessions.sumOf { it.unreadPmCount } else 0
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) Badge { Text(badgeCount.toString()) }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    NavHost(navController = navController, startDestination = ROUTE_HUBS) {
                        composable(ROUTE_HUBS) {
                            HubsScreen(
                                favoriteHubs = favoriteHubs,
                                sessions = sessions,
                                activeSessionKey = activeSessionKey,
                                transferBadgeCount = activeTransferCount,
                                quickAddress = quickAddress,
                                connectionState = connectionState,
                                userCount = users.size,
                                defaultEncoding = settings.defaultEncoding,
                                onQuickAddressChange = viewModel::setQuickAddressInput,
                                onQuickConnect = {
                                    if (viewModel.connectQuick() && settings.autoOpenChatOnConnect) {
                                        navigateTo(ROUTE_CHAT)
                                    }
                                },
                                onConnectFavorite = { hub ->
                                    if (viewModel.connectToFavorite(hub) && settings.autoOpenChatOnConnect) {
                                        navigateTo(ROUTE_CHAT)
                                    }
                                },
                                onSelectSession = viewModel::selectSession,
                                onCloseSession = viewModel::closeSession,
                                onDisconnect = viewModel::disconnect,
                                onOpenChat = { navigateTo(ROUTE_CHAT) },
                                onOpenTransfers = { navController.navigate(ROUTE_TRANSFERS) },
                                onOpenPublicHubs = { navController.navigate(ROUTE_PUBLIC_HUBS) },
                                onImportHubs = viewModel::importHubsContent,
                                onExportJsonProvider = viewModel::exportHubsJson,
                                onExportXmlProvider = viewModel::exportHubsXml,
                                onToast = viewModel::emitToast,
                                onSaveHub = viewModel::saveFavoriteHub,
                                onDeleteHub = viewModel::deleteFavoriteHub
                            )
                        }

                        composable(ROUTE_CHAT) {
                            ChatScreen(
                                sessions = sessions,
                                activeSessionKey = activeSessionKey,
                                connectionState = connectionState,
                                messages = messages,
                                rawLog = rawLog,
                                activeTab = activeChatTab,
                                activePmPeer = activePmPeer,
                                unreadPmPeers = unreadPmPeers,
                                onSelectSession = viewModel::selectSession,
                                onCloseSession = viewModel::closeSession,
                                onTabChange = viewModel::setActiveChatTab,
                                onSelectPmPeer = viewModel::openPrivateChat,
                                onSendMessage = { msg ->
                                    if (viewModel.sendChatMessage(msg) == "open_search") {
                                        navigateTo(ROUTE_SEARCH)
                                    }
                                },
                                onRequestFileList = { nick ->
                                    if (viewModel.requestFileList(nick)) navController.navigate(ROUTE_FILE_LIST)
                                },
                                onClearChat = viewModel::clearChat,
                                onClearRawLog = viewModel::clearRawLog,
                                onReconnect = viewModel::reconnect,
                                onHubLinkClick = { url ->
                                    viewModel.handleIncomingHubUri(url)
                                    if (viewModel.connectQuick(url)) {
                                        viewModel.emitToast("Подключение к $url")
                                    }
                                },
                                onMagnetLinkClick = { magnet ->
                                    clipboard.setText(AnnotatedString(magnet))
                                    val tth = Regex("urn:tree:tiger:([A-Z2-7]+)", RegexOption.IGNORE_CASE)
                                        .find(magnet)?.groupValues?.getOrNull(1)
                                    if (tth != null) {
                                        viewModel.emitToast("Magnet скопирован • поиск TTH")
                                        viewModel.runSearch(customQuery = tth, customType = SearchFileType.TTH)
                                        navigateTo(ROUTE_SEARCH)
                                    } else {
                                        viewModel.emitToast("Magnet-ссылка скопирована")
                                    }
                                },
                                onCopyFeedback = viewModel::emitToast,
                                onGoToHubs = { navigateTo(ROUTE_HUBS) },
                                chatFontSizeSp = settings.chatFontSizeSp,
                                showTimestamps = settings.showChatTimestamps,
                                showSystemMessages = settings.showSystemMessages
                            )
                        }

                        composable(ROUTE_USERS) {
                            UsersScreen(
                                sessions = sessions,
                                activeSessionKey = activeSessionKey,
                                connectionState = connectionState,
                                users = users,
                                filterQuery = userFilter,
                                sortMode = userSort,
                                onSelectSession = viewModel::selectSession,
                                onCloseSession = viewModel::closeSession,
                                onFilterChange = viewModel::setUserFilter,
                                onSortChange = viewModel::setUserSort,
                                onOpenPrivateChat = { nick ->
                                    viewModel.openPrivateChat(nick)
                                    navigateTo(ROUTE_CHAT)
                                },
                                onRequestFileList = { nick ->
                                    if (viewModel.requestFileList(nick)) navController.navigate(ROUTE_FILE_LIST)
                                },
                                onRefresh = viewModel::reconnect,
                                onGoToHubs = { navigateTo(ROUTE_HUBS) }
                            )
                        }

                        composable(ROUTE_SEARCH) {
                            SearchScreen(
                                sessions = sessions,
                                activeSessionKey = activeSessionKey,
                                connectionState = connectionState,
                                query = searchQuery,
                                lastQuery = lastSearchQuery,
                                fileType = searchFileType,
                                minSizeMb = searchMinSizeMb,
                                groupByTth = groupByTth,
                                searchAllHubs = searchAllHubs,
                                searchHistory = settings.searchHistory,
                                transferBadgeCount = activeTransferCount,
                                results = searchResults,
                                onSelectSession = viewModel::selectSession,
                                onCloseSession = viewModel::closeSession,
                                onQueryChange = viewModel::setSearchQuery,
                                onFileTypeChange = viewModel::setSearchFileType,
                                onMinSizeChange = viewModel::setSearchMinSizeMb,
                                onGroupByTthChange = viewModel::setGroupSearchByTth,
                                onSearchAllHubsChange = viewModel::setSearchAllHubs,
                                onRunSearch = { q -> viewModel.runSearch(customQuery = q) },
                                onClearHistory = viewModel::clearSearchHistory,
                                onClearResults = viewModel::clearSearchResults,
                                onEnqueueDownload = { item ->
                                    if (!item.isDirectory) {
                                        viewModel.enqueueSearchDownload(item)
                                    } else if (viewModel.requestFileList(item.ownerNick)) {
                                        viewModel.emitToast("Это папка: выберите файлы в списке пользователя")
                                        navController.navigate(ROUTE_FILE_LIST)
                                    }
                                },
                                onOpenTransfers = { navController.navigate(ROUTE_TRANSFERS) },
                                onCopyFeedback = viewModel::emitToast,
                                onGoToHubs = { navigateTo(ROUTE_HUBS) }
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                shareSnapshot = shareSnapshot,
                                peerServerRunning = peerServerRunning,
                                peerServerPort = peerServerPort,
                                isIndexingShare = isIndexingShare,
                                debugErrorCount = debugErrorCount,
                                updateCheckResult = updateCheckResult,
                                onSaveProfile = viewModel::updateProfileSettings,
                                onModeChange = viewModel::updateConnectionMode,
                                onSaveActiveEndpoint = viewModel::updateActiveEndpoint,
                                onDefaultEncodingChange = viewModel::updateDefaultEncoding,
                                onThemeModeChange = viewModel::updateThemeMode,
                                onKeepAliveChange = viewModel::updateKeepAlive,
                                onAutoReconnectChange = viewModel::updateAutoReconnect,
                                onBackgroundServiceChange = { enabled ->
                                    viewModel.updateBackgroundService(context, enabled)
                                },
                                onAllowSelfSignedTlsChange = viewModel::updateAllowSelfSignedTls,
                                onSoundEffectsChange = viewModel::updateSoundEffects,
                                onDoNotDisturbChange = viewModel::updateDoNotDisturb,
                                onSoundVolumeChange = viewModel::updateSoundVolume,
                                onTestSound = viewModel::testSoundEffects,
                                onChatFontSizeChange = viewModel::updateChatFontSize,
                                onShowChatTimestampsChange = viewModel::updateShowChatTimestamps,
                                onShowSystemMessagesChange = viewModel::updateShowSystemMessages,
                                onAutoOpenChatChange = viewModel::updateAutoOpenChat,
                                onClearPinnedKeyprints = {
                                    val app = context.applicationContext as? BeeDcApplication
                                    viewModel.clearPinnedKeyprints { app?.clearPinnedKeyprintsCache() }
                                },
                                onClearSearchHistory = viewModel::clearSearchHistory,
                                onDebugModeChange = viewModel::updateDebugMode,
                                onOpenDebugLog = { navController.navigate(ROUTE_DEBUG_LOG) },
                                onCheckUpdates = viewModel::checkForUpdates,
                                updateProgress = updateProgress,
                                onInstallUpdate = { viewModel.installUpdate(context) },
                                onPickShareFolder = { uri -> viewModel.indexShareFolder(context, uri) },
                                onClearShareIndex = viewModel::clearShareIndex,
                                onPreviewOwnShare = {
                                    viewModel.openOwnFileList()
                                    navController.navigate(ROUTE_FILE_LIST)
                                },
                                onUpdateFakeShare = viewModel::updateFakeShare
                            )
                        }

                        composable(ROUTE_TRANSFERS) {
                            TransfersScreen(
                                transfers = transfers,
                                onBack = { navController.popBackStack() },
                                onCancel = viewModel::cancelTransfer,
                                onRetry = viewModel::retryTransfer,
                                onRetryAllFailed = viewModel::retryAllFailedTransfers,
                                onRemove = viewModel::removeTransfer,
                                onClearCompleted = viewModel::clearCompletedTransfers,
                                onOpenFileList = { item ->
                                    viewModel.openRemoteFileList(item)
                                    navController.navigate(ROUTE_FILE_LIST)
                                },
                                onToast = viewModel::emitToast
                            )
                        }

                        composable(ROUTE_FILE_LIST) {
                            FileListScreen(
                                fileList = openedFileList,
                                isLoading = isLoadingFileList,
                                errorMessage = fileListError,
                                loadingText = fileListStatus,
                                onBack = { navController.popBackStack() },
                                onEnqueueFile = { peer, hubKey, file ->
                                    viewModel.enqueueFileListEntry(peer, hubKey, file)
                                },
                                onCopyFeedback = viewModel::emitToast
                            )
                        }

                        composable(ROUTE_DEBUG_LOG) {
                            DebugLogScreen(
                                debugEnabled = settings.debugModeEnabled,
                                entries = debugLogs,
                                onToggleDebug = viewModel::updateDebugMode,
                                onClear = viewModel::clearDebugLogs,
                                onBack = { navController.popBackStack() },
                                onToast = viewModel::emitToast
                            )
                        }

                        composable(ROUTE_PUBLIC_HUBS) {
                            PublicHubsScreen(
                                hubListUrl = settings.publicHubListUrl,
                                hubs = publicHubs,
                                isLoading = isLoadingPublicHubs,
                                errorMessage = publicHubsError,
                                onLoadList = viewModel::loadPublicHubList,
                                onConnectHub = { entry ->
                                    if (viewModel.connectQuick(entry.server)) {
                                        navigateTo(ROUTE_CHAT)
                                    }
                                },
                                onSaveFavorite = viewModel::savePublicHubToFavorites,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
