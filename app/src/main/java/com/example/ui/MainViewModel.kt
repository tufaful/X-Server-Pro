package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.data.ServerConfig
import com.example.data.ServerPreferencesRepository
import com.example.server.AccessLogEntry
import com.example.server.FileServerService
import com.example.server.InterfaceType
import com.example.server.NetworkAddressItem
import com.example.server.StorageStats
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class SharedScopeMode {
    FULL_DEVICE,
    CUSTOM_DIRECTORY
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val preferencesRepo = ServerPreferencesRepository(application.applicationContext)

    val isServerRunning: StateFlow<Boolean> = FileServerService.isServerRunning
    val networkAddresses: StateFlow<List<NetworkAddressItem>> = FileServerService.networkAddresses
    val accessLogs: StateFlow<List<AccessLogEntry>> = FileServerService.accessLogs
    val storageStats: StateFlow<StorageStats?> = FileServerService.storageStats
    val errorMessage: StateFlow<String?> = FileServerService.errorMessage
    val statusEvent: StateFlow<String?> = FileServerService.statusEvent
    val isCustomScope: StateFlow<Boolean> = FileServerService.isCustomScope
    val sharedDirectoryPath: StateFlow<String?> = FileServerService.sharedDirectoryPath
    val activeClientCount: StateFlow<Int> = FileServerService.activeClientCount
    val bytesSentTotal: StateFlow<Long> = FileServerService.bytesSentTotal
    val bytesReceivedTotal: StateFlow<Long> = FileServerService.bytesReceivedTotal
    val sharedClipboardText: StateFlow<String> = FileServerService.sharedClipboardText
    val nsdServiceName: StateFlow<String?> = FileServerService.nsdServiceName

    private val _serverConfig = MutableStateFlow(ServerConfig())
    val serverConfig: StateFlow<ServerConfig> = _serverConfig.asStateFlow()

    private val _selectedAddress = MutableStateFlow<NetworkAddressItem?>(null)
    val selectedAddress: StateFlow<NetworkAddressItem?> = _selectedAddress.asStateFlow()

    private val _showQrDialog = MutableStateFlow<String?>(null)
    val showQrDialog: StateFlow<String?> = _showQrDialog.asStateFlow()

    private val _hasStoragePermission = MutableStateFlow(checkStoragePermissionInternal())
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private var restartJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepo.configFlow.collectLatest { saved ->
                val portChanged = _serverConfig.value.port != saved.port
                _serverConfig.value = saved
                if (portChanged || _selectedAddress.value == null) {
                    refreshNetwork(saved.port)
                }
            }
        }
        refreshNetwork(_serverConfig.value.port)
    }

    fun checkPermissionStatus() {
        val granted = checkStoragePermissionInternal()
        _hasStoragePermission.value = granted
        if (granted) {
            FileServerService.refreshStorageStats()
        }
    }

    private fun checkStoragePermissionInternal(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val context = getApplication<Application>()
            val readGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            readGranted && writeGranted
        }
    }

    fun requestStoragePermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        } else {
            openAppSettings(context)
        }
    }

    fun openAppSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    // --- Socket / Root Scope Settings (Persist + Seamless Auto-Restart if Running) ---

    fun setPort(port: Int) {
        if (port !in 1024..65535) return
        if (_serverConfig.value.port == port) return
        val updated = _serverConfig.value.copy(port = port)
        _serverConfig.value = updated
        refreshNetwork(port)
        viewModelScope.launch { preferencesRepo.updatePort(port) }
        scheduleAutoRestartIfRunning(updated)
    }

    fun setScopeMode(mode: SharedScopeMode) {
        if (_serverConfig.value.scopeMode == mode) return
        val updated = _serverConfig.value.copy(scopeMode = mode)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateScopeMode(mode) }
        scheduleAutoRestartIfRunning(updated)
    }

    fun setCustomDirectory(path: String) {
        if (_serverConfig.value.customDirectory == path) return
        val updated = _serverConfig.value.copy(customDirectory = path)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateCustomDirectory(path) }
        if (updated.scopeMode == SharedScopeMode.CUSTOM_DIRECTORY) {
            scheduleAutoRestartIfRunning(updated)
        }
    }

    // --- Live-Update Settings (Persist + Instant Zero-Downtime Apply if Running) ---

    fun setPinProtection(enabled: Boolean) {
        val updated = _serverConfig.value.copy(requirePin = enabled)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updatePinProtection(enabled) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setPinCode(pin: String) {
        val updated = _serverConfig.value.copy(pinCode = pin)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updatePinCode(pin) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setReadOnlyMode(enabled: Boolean) {
        val updated = _serverConfig.value.copy(
            readOnlyMode = enabled,
            uploadOnlyMode = if (enabled) false else _serverConfig.value.uploadOnlyMode
        )
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateReadOnlyMode(enabled) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setUploadOnlyMode(enabled: Boolean) {
        val updated = _serverConfig.value.copy(
            uploadOnlyMode = enabled,
            readOnlyMode = if (enabled) false else _serverConfig.value.readOnlyMode
        )
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateUploadOnlyMode(enabled) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setShowHiddenFiles(enabled: Boolean) {
        val updated = _serverConfig.value.copy(showHiddenFiles = enabled)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateShowHiddenFiles(enabled) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setIdleTimeoutMinutes(minutes: Int) {
        val safe = minutes.coerceAtLeast(0)
        val updated = _serverConfig.value.copy(idleTimeoutMinutes = safe)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateIdleTimeoutMinutes(safe) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setMaxUploadSizeMb(sizeMb: Int) {
        val safe = sizeMb.coerceAtLeast(0)
        val updated = _serverConfig.value.copy(maxUploadSizeMb = safe)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateMaxUploadSizeMb(safe) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setSmartWakeLock(enabled: Boolean) {
        val updated = _serverConfig.value.copy(smartWakeLock = enabled)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateSmartWakeLock(enabled) }
        pushLiveUpdateIfRunning(updated)
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        val updated = _serverConfig.value.copy(appThemeMode = mode)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateAppThemeMode(mode) }
    }

    fun setAppLanguage(language: AppLanguage) {
        val updated = _serverConfig.value.copy(appLanguage = language)
        _serverConfig.value = updated
        viewModelScope.launch { preferencesRepo.updateAppLanguage(language) }
        pushLiveUpdateIfRunning(updated)
    }

    fun updateSharedClipboard(text: String) {
        FileServerService.setSharedClipboard(text)
    }

    private fun pushLiveUpdateIfRunning(config: ServerConfig) {
        if (!isServerRunning.value) return
        FileServerService.updateLiveConfig(
            requirePin = config.requirePin,
            pinCode = config.pinCode,
            readOnlyMode = config.readOnlyMode,
            uploadOnlyMode = config.uploadOnlyMode,
            showHiddenFiles = config.showHiddenFiles,
            idleTimeoutMinutes = config.idleTimeoutMinutes,
            maxUploadBytes = config.maxUploadBytes,
            smartWakeLock = config.smartWakeLock,
            languageCode = config.appLanguage.code
        )
    }

    private fun scheduleAutoRestartIfRunning(config: ServerConfig) {
        if (!isServerRunning.value) return
        restartJob?.cancel()
        restartJob = viewModelScope.launch {
            delay(450L)
            if (isServerRunning.value) {
                FileServerService.restartService(
                    context = getApplication(),
                    port = config.port,
                    customDirectory = config.effectiveCustomDirectory,
                    requirePin = config.requirePin,
                    pinCode = config.pinCode,
                    readOnlyMode = config.readOnlyMode,
                    uploadOnlyMode = config.uploadOnlyMode,
                    showHiddenFiles = config.showHiddenFiles,
                    idleTimeoutMinutes = config.idleTimeoutMinutes,
                    maxUploadBytes = config.maxUploadBytes,
                    smartWakeLock = config.smartWakeLock,
                    languageCode = config.appLanguage.code
                )
            }
        }
    }

    fun toggleServer(context: Context) {
        if (isServerRunning.value) {
            restartJob?.cancel()
            FileServerService.stopService(context)
        } else {
            val config = _serverConfig.value
            FileServerService.startService(
                context = context,
                port = config.port,
                customDirectory = config.effectiveCustomDirectory,
                requirePin = config.requirePin,
                pinCode = config.pinCode,
                readOnlyMode = config.readOnlyMode,
                uploadOnlyMode = config.uploadOnlyMode,
                showHiddenFiles = config.showHiddenFiles,
                idleTimeoutMinutes = config.idleTimeoutMinutes,
                maxUploadBytes = config.maxUploadBytes,
                smartWakeLock = config.smartWakeLock,
                languageCode = config.appLanguage.code
            )
        }
    }

    fun selectAddress(item: NetworkAddressItem) {
        _selectedAddress.value = item
    }

    fun showQrCode(url: String) {
        _showQrDialog.value = url
    }

    fun hideQrCode() {
        _showQrDialog.value = null
    }

    fun clearLogs() {
        FileServerService.clearLogs()
    }

    fun clearStatusEvent() {
        FileServerService.clearStatusEvent()
    }

    fun refreshNetwork(port: Int = _serverConfig.value.port) {
        FileServerService.refreshNetworkInfo(getApplication(), port)
        val list = FileServerService.networkAddresses.value
        val currentSel = _selectedAddress.value
        if (currentSel == null || list.none { it.ipAddress == currentSel.ipAddress && it.port == port }) {
            _selectedAddress.value = list.firstOrNull { it.type == InterfaceType.WIFI } ?: list.firstOrNull()
        } else {
            _selectedAddress.value = list.firstOrNull { it.ipAddress == currentSel.ipAddress } ?: list.firstOrNull()
        }
    }
}
