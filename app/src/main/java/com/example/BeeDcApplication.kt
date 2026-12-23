package com.example

import android.app.Application
import com.example.data.local.ClientPreferences
import com.example.data.local.HubDatabase
import com.example.data.local.HubRepository
import com.example.protocol.HubSessionManager
import com.example.protocol.TransferManager
import com.example.service.BeeDcService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BeeDcApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var hubRepository: HubRepository
        private set
    lateinit var clientPreferences: ClientPreferences
        private set
    lateinit var transferManager: TransferManager
        private set
    lateinit var sessionManager: HubSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        val database = HubDatabase.getInstance(this)
        hubRepository = HubRepository(database.hubDao())
        clientPreferences = ClientPreferences(this)
        transferManager = TransferManager(this)
        sessionManager = HubSessionManager(transferManager)
        BeeDcService.ensureChannels(this)

        appScope.launch {
            sessionManager.alerts.collect { alert ->
                val bgEnabled = runCatching { clientPreferences.settingsFlow.first().backgroundService }
                    .getOrDefault(false)
                if (bgEnabled) {
                    BeeDcService.postAlertNotification(this@BeeDcApplication, alert)
                }
            }
        }
    }
}
