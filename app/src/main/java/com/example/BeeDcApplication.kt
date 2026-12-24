package com.example

import android.app.Application
import com.example.data.local.ClientPreferences
import com.example.data.local.FakeShareConfig
import com.example.data.local.HubDatabase
import com.example.data.local.HubRepository
import com.example.data.local.ShareCatalog
import com.example.protocol.ConnectionMode
import com.example.protocol.HubSessionManager
import com.example.protocol.PeerServer
import com.example.protocol.TransferManager
import com.example.service.BeeDcService
import com.example.util.AppDebugLog
import com.example.util.BeeSoundEffects
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
        transferManager = TransferManager(this)
        peerServer = PeerServer(this, shareCatalog, transferManager)
        sessionManager = HubSessionManager(
            transferManager = transferManager,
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

        appScope.launch {
            val initial = runCatching { clientPreferences.settingsFlow.first() }
                .onFailure { AppDebugLog.error("Prefs", "Ошибка чтения начальных настроек", it) }
                .getOrNull()
            if (initial != null) {
                pinnedKeyprintsCache.putAll(initial.pinnedKeyprints)
                AppDebugLog.isDebugEnabled = initial.debugModeEnabled
                BeeSoundEffects.enabled = initial.soundEffectsEnabled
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
                    peerServer.start(initial.activePort, initial.nick)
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
                val bgEnabled = runCatching { clientPreferences.settingsFlow.first().backgroundService }
                    .getOrDefault(false)
                if (bgEnabled) {
                    BeeDcService.postAlertNotification(this@BeeDcApplication, alert)
                }
            }
        }
    }
}
