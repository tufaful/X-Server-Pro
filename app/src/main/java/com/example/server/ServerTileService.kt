package com.example.server

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.R
import com.example.data.ServerPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ServerTileService : TileService() {

    private val tileScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val running = FileServerService.isServerRunning.value
        if (running) {
            FileServerService.stopService(applicationContext)
            updateTileState(forceRunning = false)
        } else {
            tileScope.launch {
                val repo = ServerPreferencesRepository(applicationContext)
                val cfg = repo.configFlow.first()
                FileServerService.startService(
                    context = applicationContext,
                    port = cfg.port,
                    customDirectory = cfg.effectiveCustomDirectory,
                    requirePin = cfg.requirePin,
                    pinCode = cfg.pinCode,
                    readOnlyMode = cfg.readOnlyMode,
                    uploadOnlyMode = cfg.uploadOnlyMode,
                    showHiddenFiles = cfg.showHiddenFiles,
                    idleTimeoutMinutes = cfg.idleTimeoutMinutes,
                    maxUploadBytes = cfg.maxUploadBytes,
                    smartWakeLock = cfg.smartWakeLock,
                    languageCode = cfg.appLanguage.code
                )
                updateTileState(forceRunning = true, portOverride = cfg.port)
            }
        }
    }

    private fun updateTileState(forceRunning: Boolean? = null, portOverride: Int? = null) {
        val tile = qsTile ?: return
        val running = forceRunning ?: FileServerService.isServerRunning.value
        val port = portOverride ?: FileServerService.currentPort.value

        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification_server)
        tile.label = "X-Server Pro"
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "Running :$port" else "Stopped"
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }
}
