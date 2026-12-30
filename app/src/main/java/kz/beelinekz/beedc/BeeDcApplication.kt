package kz.beelinekz.beedc

import android.app.Application
import kz.beelinekz.beedc.data.local.ClientPreferences
import kz.beelinekz.beedc.data.local.FakeShareConfig
import kz.beelinekz.beedc.data.local.HubDatabase
import kz.beelinekz.beedc.data.local.HubRepository
import kz.beelinekz.beedc.data.local.ShareCatalog
import kz.beelinekz.beedc.protocol.ConnectionMode
import kz.beelinekz.beedc.protocol.HubSessionManager
import kz.beelinekz.beedc.protocol.PeerServer
import kz.beelinekz.beedc.protocol.TransferManager
import kz.beelinekz.beedc.service.BeeDcService
import kz.beelinekz.beedc.util.AppDebugLog
import kz.beelinekz.beedc.util.BeeSoundEffects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class BeeDcApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pinnedKeyprintsCache = ConcurrentHashMap<String, String>()

    lateinit var hubRepository: HubRepository
        private set
    lateinit var clientPreferences: ClientPreferences
        private set
    lateinit var shareCatalog: ShareCatalog
        private set
    lateinit var transferManager: TransferManager
        private set
    lateinit var peerServer: PeerServer
        private set
    lateinit var sessionManager: HubSessionManager
        private set

    private companion object {
        const val QUEUE_TICK_MS = 3_000L
    }

    fun clearPinnedKeyprintsCache() {
        pinnedKeyprintsCache.clear()
    }

    override fun onCreate() {
        super.onCreate()
        AppDebugLog.initRuntimeDiagnostics(
            context = this,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE
        ) {
            val activeHubs = sessionManager.activeConnectedCount.value
            val port = peerServer.listeningPort.value
            val share = shareCatalog.snapshot.value
            mapOf(
                "hubsOnline" to activeHubs.toString(),
                "peerServer" to if (peerServer.isRunning.value && port != null) "listening:$port" else "stopped",
                "shareFiles" to share.effectiveFileCount.toString(),
                "transfers" to transferManager.items.value.size.toString()
            )
        }
        AppDebugLog.installCrashHandler()
        val database = HubDatabase.getInstance(this)
        hubRepository = HubRepository(database.hubDao())
        clientPreferences = ClientPreferences(this)
        shareCatalog = ShareCatalog(this)
        transferManager = TransferManager(File(filesDir, "downloads"))
        peerServer = PeerServer(transferManager, shareCatalog)
        sessionManager = HubSessionManager(
            transferManager = transferManager,
            peerServer = peerServer,
            shareCatalog = shareCatalog,
            getPinnedKeyprint = { key -> pinnedKeyprintsCache[key] },
            onKeyprintPinned = { key, fp ->
                pinnedKeyprintsCache[key] = fp
                appScope.launch {
                    runCatching {
                        clientPreferences.update { current ->
                            current.copy(pinnedKeyprints = current.pinnedKeyprints + (key to fp))
                        }
                    }.onFailure {
                        AppDebugLog.error("TLS", "Не удалось сохранить keyprint для $key", it)
                    }
                }
            }
        )
        BeeDcService.ensureChannels(this)

        transferManager.requestConnection = sessionManager::requestConnection
        appScope.launch(Dispatchers.Main) {
            while (true) {
                transferManager.pump()
                delay(QUEUE_TICK_MS)
            }
        }

        appScope.launch {
            val initial = runCatching { clientPreferences.settingsFlow.first() }
                .onFailure { AppDebugLog.error("Prefs", "Ошибка чтения начальных настроек", it) }
                .getOrNull()
            if (initial != null) {
                pinnedKeyprintsCache.putAll(initial.pinnedKeyprints)
                AppDebugLog.isDebugEnabled = initial.debugModeEnabled
                BeeSoundEffects.enabled = initial.soundEffectsEnabled
                BeeSoundEffects.muted = initial.doNotDisturb
                BeeSoundEffects.volumePercent = initial.soundVolumePercent
                shareCatalog.loadInitial(
                    FakeShareConfig(
                        enabled = initial.fakeShareEnabled,
                        sizeGb = initial.fakeShareGb,
                        fileCount = initial.fakeShareFileCount,
                        folderName = initial.fakeShareFolderName
                    )
                )
                if (initial.connectionMode == ConnectionMode.ACTIVE) {
                    peerServer.start(initial.activePort)
                }
            }
        }

        appScope.launch {
            sessionManager.connectedEvents.collect { hubName ->
                AppDebugLog.info("Hub", "Успешный вход на хаб: $hubName")
                BeeSoundEffects.playHubConnected()
            }
        }

        appScope.launch {
            sessionManager.alerts.collect { alert ->
                BeeSoundEffects.playMessageAlert()
                val current = runCatching { clientPreferences.settingsFlow.first() }.getOrNull()
                if (current?.doNotDisturb != true && current?.backgroundService != false) {
                    BeeDcService.postAlertNotification(this@BeeDcApplication, alert)
                }
            }
        }
    }
}
