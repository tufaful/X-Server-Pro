package com.example.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class FileServerService : Service() {

    private var serverEngine: HttpServerEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val lockSync = Any()

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var idleWatchdogJob: Job? = null
    private var smartWakeReleaseJob: Job? = null

    private val activeTransfers = AtomicInteger(0)
    private val lastActivityMs = AtomicLong(System.currentTimeMillis())
    private val bytesSentCounter = AtomicLong(0L)
    private val bytesReceivedCounter = AtomicLong(0L)

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegistrationListener: NsdManager.RegistrationListener? = null

    @Volatile private var smartWakeLockEnabled: Boolean = true
    @Volatile private var idleTimeoutMinutes: Int = 0
    @Volatile private var currentLanguageCode: String = "en"

    companion object {
        const val ACTION_START = "com.example.server.ACTION_START"
        const val ACTION_STOP = "com.example.server.ACTION_STOP"
        const val ACTION_RESTART = "com.example.server.ACTION_RESTART"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_CUSTOM_PATH = "extra_custom_path"
        const val EXTRA_REQUIRE_PIN = "extra_require_pin"
        const val EXTRA_PIN_CODE = "extra_pin_code"
        const val EXTRA_READ_ONLY = "extra_read_only"
        const val EXTRA_UPLOAD_ONLY = "extra_upload_only"
        const val EXTRA_SHOW_HIDDEN = "extra_show_hidden"
        const val EXTRA_IDLE_TIMEOUT = "extra_idle_timeout"
        const val EXTRA_MAX_UPLOAD_BYTES = "extra_max_upload_bytes"
        const val EXTRA_SMART_WAKE_LOCK = "extra_smart_wake_lock"
        const val EXTRA_LANGUAGE_CODE = "extra_language_code"

        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "file_server_channel"
        private const val SMART_WAKE_COOLDOWN_MS = 120_000L // 2 minutes after transfer completes

        @Volatile
        private var runningInstance: FileServerService? = null

        private val logLock = Any()
        private val logBuffer = ArrayDeque<AccessLogEntry>(201)

        private val _isServerRunning = MutableStateFlow(false)
        val isServerRunning: StateFlow<Boolean> = _isServerRunning.asStateFlow()

        private val _currentPort = MutableStateFlow(8080)
        val currentPort: StateFlow<Int> = _currentPort.asStateFlow()

        private val _sharedDirectoryPath = MutableStateFlow<String?>(null)
        val sharedDirectoryPath: StateFlow<String?> = _sharedDirectoryPath.asStateFlow()

        private val _isCustomScope = MutableStateFlow(false)
        val isCustomScope: StateFlow<Boolean> = _isCustomScope.asStateFlow()

        private val _requirePin = MutableStateFlow(false)
        val requirePin: StateFlow<Boolean> = _requirePin.asStateFlow()

        private val _readOnlyMode = MutableStateFlow(false)
        val readOnlyMode: StateFlow<Boolean> = _readOnlyMode.asStateFlow()

        private val _uploadOnlyMode = MutableStateFlow(false)
        val uploadOnlyMode: StateFlow<Boolean> = _uploadOnlyMode.asStateFlow()

        private val _activeClientCount = MutableStateFlow(0)
        val activeClientCount: StateFlow<Int> = _activeClientCount.asStateFlow()

        private val _bytesSentTotal = MutableStateFlow(0L)
        val bytesSentTotal: StateFlow<Long> = _bytesSentTotal.asStateFlow()

        private val _bytesReceivedTotal = MutableStateFlow(0L)
        val bytesReceivedTotal: StateFlow<Long> = _bytesReceivedTotal.asStateFlow()

        private val _sharedClipboardText = MutableStateFlow("")
        val sharedClipboardText: StateFlow<String> = _sharedClipboardText.asStateFlow()

        private val _nsdServiceName = MutableStateFlow<String?>(null)
        val nsdServiceName: StateFlow<String?> = _nsdServiceName.asStateFlow()

        private val _networkAddresses = MutableStateFlow<List<NetworkAddressItem>>(emptyList())
        val networkAddresses: StateFlow<List<NetworkAddressItem>> = _networkAddresses.asStateFlow()

        private val _accessLogs = MutableStateFlow<List<AccessLogEntry>>(emptyList())
        val accessLogs: StateFlow<List<AccessLogEntry>> = _accessLogs.asStateFlow()

        private val _storageStats = MutableStateFlow<StorageStats?>(null)
        val storageStats: StateFlow<StorageStats?> = _storageStats.asStateFlow()

        private val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

        private val _statusEvent = MutableStateFlow<String?>(null)
        val statusEvent: StateFlow<String?> = _statusEvent.asStateFlow()

        fun clearLogs() {
            synchronized(logLock) {
                logBuffer.clear()
                _accessLogs.value = emptyList()
            }
        }

        fun setSharedClipboard(text: String) {
            val safe = text.take(100_000)
            _sharedClipboardText.value = safe
            runningInstance?.serverEngine?.sharedClipboardText = safe
        }

        fun clearError() {
            _errorMessage.value = null
        }

        fun clearStatusEvent() {
            _statusEvent.value = null
        }

        fun startService(
            context: Context,
            port: Int = 8080,
            customDirectory: String? = null,
            requirePin: Boolean = false,
            pinCode: String = "",
            readOnlyMode: Boolean = false,
            uploadOnlyMode: Boolean = false,
            showHiddenFiles: Boolean = false,
            idleTimeoutMinutes: Int = 0,
            maxUploadBytes: Long = 0L,
            smartWakeLock: Boolean = true,
            languageCode: String = "en"
        ) {
            val intent = buildConfigIntent(
                context = context,
                action = ACTION_START,
                port = port,
                customDirectory = customDirectory,
                requirePin = requirePin,
                pinCode = pinCode,
                readOnlyMode = readOnlyMode,
                uploadOnlyMode = uploadOnlyMode,
                showHiddenFiles = showHiddenFiles,
                idleTimeoutMinutes = idleTimeoutMinutes,
                maxUploadBytes = maxUploadBytes,
                smartWakeLock = smartWakeLock,
                languageCode = languageCode
            )
            launchForeground(context, intent)
        }

        fun restartService(
            context: Context,
            port: Int,
            customDirectory: String?,
            requirePin: Boolean,
            pinCode: String,
            readOnlyMode: Boolean,
            uploadOnlyMode: Boolean = false,
            showHiddenFiles: Boolean,
            idleTimeoutMinutes: Int,
            maxUploadBytes: Long,
            smartWakeLock: Boolean,
            languageCode: String = "en"
        ) {
            val intent = buildConfigIntent(
                context = context,
                action = ACTION_RESTART,
                port = port,
                customDirectory = customDirectory,
                requirePin = requirePin,
                pinCode = pinCode,
                readOnlyMode = readOnlyMode,
                uploadOnlyMode = uploadOnlyMode,
                showHiddenFiles = showHiddenFiles,
                idleTimeoutMinutes = idleTimeoutMinutes,
                maxUploadBytes = maxUploadBytes,
                smartWakeLock = smartWakeLock,
                languageCode = languageCode
            )
            launchForeground(context, intent)
        }

        /**
         * Updates non-socket configuration parameters on the running server instantaneously
         * with zero connection downtime.
         */
        fun updateLiveConfig(
            requirePin: Boolean,
            pinCode: String,
            readOnlyMode: Boolean,
            uploadOnlyMode: Boolean = false,
            showHiddenFiles: Boolean,
            idleTimeoutMinutes: Int,
            maxUploadBytes: Long,
            smartWakeLock: Boolean,
            languageCode: String = "en"
        ) {
            val service = runningInstance ?: return
            service.applyLiveConfigInternal(
                requirePin = requirePin,
                pinCode = pinCode,
                readOnlyMode = readOnlyMode,
                uploadOnlyMode = uploadOnlyMode,
                showHiddenFiles = showHiddenFiles,
                idleTimeoutMinutes = idleTimeoutMinutes,
                maxUploadBytes = maxUploadBytes,
                smartWakeLock = smartWakeLock,
                languageCode = languageCode
            )
        }

        private fun buildConfigIntent(
            context: Context,
            action: String,
            port: Int,
            customDirectory: String?,
            requirePin: Boolean,
            pinCode: String,
            readOnlyMode: Boolean,
            uploadOnlyMode: Boolean,
            showHiddenFiles: Boolean,
            idleTimeoutMinutes: Int,
            maxUploadBytes: Long,
            smartWakeLock: Boolean,
            languageCode: String
        ): Intent {
            return Intent(context, FileServerService::class.java).apply {
                this.action = action
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_CUSTOM_PATH, customDirectory)
                putExtra(EXTRA_REQUIRE_PIN, requirePin)
                putExtra(EXTRA_PIN_CODE, pinCode)
                putExtra(EXTRA_READ_ONLY, readOnlyMode)
                putExtra(EXTRA_UPLOAD_ONLY, uploadOnlyMode)
                putExtra(EXTRA_SHOW_HIDDEN, showHiddenFiles)
                putExtra(EXTRA_IDLE_TIMEOUT, idleTimeoutMinutes)
                putExtra(EXTRA_MAX_UPLOAD_BYTES, maxUploadBytes)
                putExtra(EXTRA_SMART_WAKE_LOCK, smartWakeLock)
                putExtra(EXTRA_LANGUAGE_CODE, languageCode)
            }
        }

        private fun launchForeground(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, FileServerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun refreshNetworkInfo(context: Context, port: Int = _currentPort.value) {
            val addrs = NetworkUtils.getActiveNetworkAddresses(context, port)
            _networkAddresses.value = addrs
        }

        fun refreshStorageStats() {
            val instance = runningInstance ?: return
            val engine = instance.serverEngine ?: return
            _storageStats.value = engine.fileManager.getStorageStats()
        }

        private fun requestTileSync(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    TileService.requestListeningState(
                        context,
                        ComponentName(context, ServerTileService::class.java)
                    )
                } catch (_: Exception) {}
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action

        if (action == ACTION_STOP) {
            stopServerInternal()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, _currentPort.value) ?: _currentPort.value
        val customPath = intent?.getStringExtra(EXTRA_CUSTOM_PATH)
        val reqPin = intent?.getBooleanExtra(EXTRA_REQUIRE_PIN, false) ?: false
        val pin = intent?.getStringExtra(EXTRA_PIN_CODE) ?: ""
        val readOnly = intent?.getBooleanExtra(EXTRA_READ_ONLY, false) ?: false
        val uploadOnly = if (readOnly) false else (intent?.getBooleanExtra(EXTRA_UPLOAD_ONLY, false) ?: false)
        val showHidden = intent?.getBooleanExtra(EXTRA_SHOW_HIDDEN, false) ?: false
        val idleTimeout = intent?.getIntExtra(EXTRA_IDLE_TIMEOUT, 0) ?: 0
        val maxUpload = intent?.getLongExtra(EXTRA_MAX_UPLOAD_BYTES, 0L) ?: 0L
        val smartWake = intent?.getBooleanExtra(EXTRA_SMART_WAKE_LOCK, true) ?: true
        val langCode = intent?.getStringExtra(EXTRA_LANGUAGE_CODE) ?: "en"

        val isRestart = action == ACTION_RESTART
        if (isRestart && _isServerRunning.value) {
            stopServerInternal(keepRunningFlag = false)
        }

        _currentPort.value = port
        _sharedDirectoryPath.value = customPath
        _isCustomScope.value = !customPath.isNullOrBlank()
        _requirePin.value = reqPin
        _readOnlyMode.value = readOnly
        _uploadOnlyMode.value = uploadOnly
        currentLanguageCode = langCode

        startServerInternal(
            port = port,
            customRootDir = if (!customPath.isNullOrBlank()) File(customPath) else null,
            requirePin = reqPin,
            pinCode = pin,
            readOnlyMode = readOnly,
            uploadOnlyMode = uploadOnly,
            showHiddenFiles = showHidden,
            idleTimeoutMinutes = idleTimeout,
            maxUploadBytes = maxUpload,
            smartWakeLock = smartWake,
            languageCode = langCode,
            wasRestarted = isRestart
        )

        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        _statusEvent.value = "Server stopped by Android background time limit"
        stopServerInternal()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    private fun startServerInternal(
        port: Int,
        customRootDir: File? = null,
        requirePin: Boolean = false,
        pinCode: String = "",
        readOnlyMode: Boolean = false,
        uploadOnlyMode: Boolean = false,
        showHiddenFiles: Boolean = false,
        idleTimeoutMinutes: Int = 0,
        maxUploadBytes: Long = 0L,
        smartWakeLock: Boolean = true,
        languageCode: String = "en",
        wasRestarted: Boolean = false
    ) {
        if (_isServerRunning.value) {
            applyLiveConfigInternal(
                requirePin = requirePin,
                pinCode = pinCode,
                readOnlyMode = readOnlyMode,
                uploadOnlyMode = uploadOnlyMode,
                showHiddenFiles = showHiddenFiles,
                idleTimeoutMinutes = idleTimeoutMinutes,
                maxUploadBytes = maxUploadBytes,
                smartWakeLock = smartWakeLock,
                languageCode = languageCode
            )
            return
        }

        try {
            this.smartWakeLockEnabled = smartWakeLock
            this.idleTimeoutMinutes = idleTimeoutMinutes
            this.currentLanguageCode = languageCode
            lastActivityMs.set(System.currentTimeMillis())
            activeTransfers.set(0)
            bytesSentCounter.set(0L)
            bytesReceivedCounter.set(0L)
            _bytesSentTotal.value = 0L
            _bytesReceivedTotal.value = 0L
            _activeClientCount.value = 0

            // Acquire initial wake/wifi locks (smart mode releases after cooldown when idle)
            acquireLocks()
            if (smartWakeLockEnabled) {
                scheduleSmartWakeRelease()
            }

            serverEngine = HttpServerEngine(
                context = applicationContext,
                port = port,
                customRootDir = customRootDir,
                onLogEntry = { entry ->
                    appendLogEntry(entry)
                },
                onActivity = {
                    lastActivityMs.set(System.currentTimeMillis())
                },
                onTransferStateChanged = { delta ->
                    handleTransferStateChange(delta)
                },
                onBytesTransferred = { sentDelta, receivedDelta ->
                    if (sentDelta > 0L) {
                        _bytesSentTotal.value = bytesSentCounter.addAndGet(sentDelta)
                    }
                    if (receivedDelta > 0L) {
                        _bytesReceivedTotal.value = bytesReceivedCounter.addAndGet(receivedDelta)
                    }
                },
                onActiveClientsChanged = { count ->
                    _activeClientCount.value = count
                },
                onClipboardChanged = { text ->
                    _sharedClipboardText.value = text
                },
                initialClipboardText = _sharedClipboardText.value,
                initialLanguage = languageCode
            ).apply {
                this.requirePin = requirePin
                this.pinCode = pinCode
                this.readOnlyMode = readOnlyMode
                this.uploadOnlyMode = uploadOnlyMode
                this.showHiddenFiles = showHiddenFiles
                this.maxUploadBytes = maxUploadBytes
                this.idleTimeoutMinutes = idleTimeoutMinutes
                this.appLanguage = languageCode
            }

            serverEngine?.start()
            _isServerRunning.value = true
            _errorMessage.value = null

            if (wasRestarted) {
                _statusEvent.value = "Server restarted on port $port"
            }

            refreshNetworkInfo(applicationContext, port)
            _storageStats.value = serverEngine?.fileManager?.getStorageStats()

            registerNetworkCallback()
            registerNsdService(port)
            startIdleWatchdog()
            requestTileSync(applicationContext)

            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            _isServerRunning.value = false
            _errorMessage.value = "Failed to bind port $port: ${e.localizedMessage}"
            unregisterNetworkCallback()
            unregisterNsdService()
            releaseLocks()
            requestTileSync(applicationContext)
            stopSelf()
        }
    }

    private fun applyLiveConfigInternal(
        requirePin: Boolean,
        pinCode: String,
        readOnlyMode: Boolean,
        uploadOnlyMode: Boolean,
        showHiddenFiles: Boolean,
        idleTimeoutMinutes: Int,
        maxUploadBytes: Long,
        smartWakeLock: Boolean,
        languageCode: String
    ) {
        val oldPin = serverEngine?.pinCode
        val oldRequirePin = serverEngine?.requirePin
        val safeUploadOnly = if (readOnlyMode) false else uploadOnlyMode

        _requirePin.value = requirePin
        _readOnlyMode.value = readOnlyMode
        _uploadOnlyMode.value = safeUploadOnly
        this.idleTimeoutMinutes = idleTimeoutMinutes
        this.smartWakeLockEnabled = smartWakeLock
        this.currentLanguageCode = languageCode
        lastActivityMs.set(System.currentTimeMillis())

        serverEngine?.apply {
            this.requirePin = requirePin
            this.pinCode = pinCode
            this.readOnlyMode = readOnlyMode
            this.uploadOnlyMode = safeUploadOnly
            this.showHiddenFiles = showHiddenFiles
            this.maxUploadBytes = maxUploadBytes
            this.idleTimeoutMinutes = idleTimeoutMinutes
            this.appLanguage = languageCode
            if (oldPin != pinCode || oldRequirePin != requirePin) {
                clearAllSessions()
            }
        }

        if (smartWakeLock) {
            if (activeTransfers.get() == 0) {
                scheduleSmartWakeRelease()
            }
        } else {
            smartWakeReleaseJob?.cancel()
            acquireLocks()
        }

        startIdleWatchdog()
        if (_isServerRunning.value) {
            updateNotification()
        }
    }

    private fun appendLogEntry(entry: AccessLogEntry) {
        synchronized(logLock) {
            logBuffer.addFirst(entry)
            while (logBuffer.size > 200) {
                logBuffer.removeLast()
            }
            _accessLogs.value = logBuffer.toList()
        }
    }

    private fun handleTransferStateChange(delta: Int) {
        val current = activeTransfers.addAndGet(delta).coerceAtLeast(0)
        if (delta > 0) {
            smartWakeReleaseJob?.cancel()
            acquireLocks()
        } else if (current == 0 && smartWakeLockEnabled) {
            scheduleSmartWakeRelease()
        }
    }

    private fun scheduleSmartWakeRelease() {
        smartWakeReleaseJob?.cancel()
        smartWakeReleaseJob = serviceScope.launch {
            delay(SMART_WAKE_COOLDOWN_MS)
            if (smartWakeLockEnabled && activeTransfers.get() == 0) {
                releaseLocks()
            }
        }
    }

    private fun startIdleWatchdog() {
        idleWatchdogJob?.cancel()
        val timeoutMin = idleTimeoutMinutes
        if (timeoutMin <= 0) return

        idleWatchdogJob = serviceScope.launch {
            val timeoutMs = timeoutMin * 60_000L
            while (isActive && _isServerRunning.value) {
                delay(15_000L)
                if (!_isServerRunning.value) break
                val currentTimeout = idleTimeoutMinutes
                if (currentTimeout <= 0) break

                val idleDuration = System.currentTimeMillis() - lastActivityMs.get()
                if (activeTransfers.get() == 0 && idleDuration >= currentTimeout * 60_000L) {
                    _statusEvent.value = "Server auto-stopped after $currentTimeout min of inactivity"
                    stopServerInternal()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
            }
        }
    }

    private fun stopServerInternal(keepRunningFlag: Boolean = false) {
        idleWatchdogJob?.cancel()
        idleWatchdogJob = null
        smartWakeReleaseJob?.cancel()
        smartWakeReleaseJob = null
        unregisterNetworkCallback()
        unregisterNsdService()
        try {
            serverEngine?.stop()
        } catch (_: Exception) {}
        serverEngine = null
        _activeClientCount.value = 0
        if (!keepRunningFlag) {
            _isServerRunning.value = false
            requestTileSync(applicationContext)
        }
        releaseLocks()
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            connectivityManager = cm
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refreshNetworkAndNotification()
                }
                override fun onLost(network: Network) {
                    refreshNetworkAndNotification()
                }
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    refreshNetworkAndNotification()
                }
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    refreshNetworkAndNotification()
                }
            }
            networkCallback = callback
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, callback)
        } catch (_: Exception) {}
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        try {
            connectivityManager?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {}
        networkCallback = null
    }

    private fun refreshNetworkAndNotification() {
        serviceScope.launch {
            delay(250L)
            refreshNetworkInfo(applicationContext, _currentPort.value)
            if (_isServerRunning.value) {
                updateNotification()
            }
        }
    }

    private fun registerNsdService(port: Int) {
        unregisterNsdService()
        try {
            val manager = getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = manager
            val info = NsdServiceInfo().apply {
                serviceName = "X-Server-Pro"
                serviceType = "_http._tcp."
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
                    _nsdServiceName.value = nsdServiceInfo.serviceName
                }
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    _nsdServiceName.value = null
                }
                override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                    _nsdServiceName.value = null
                }
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    _nsdServiceName.value = null
                }
            }
            nsdRegistrationListener = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            _nsdServiceName.value = null
        }
    }

    private fun unregisterNsdService() {
        val listener = nsdRegistrationListener ?: return
        try {
            nsdManager?.unregisterService(listener)
        } catch (_: Exception) {}
        nsdRegistrationListener = null
        _nsdServiceName.value = null
    }

    private fun acquireLocks() {
        synchronized(lockSync) {
            try {
                if (wakeLock?.isHeld != true) {
                    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                    wakeLock = powerManager.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "WebFileServer::WakeLock"
                    ).apply {
                        setReferenceCounted(false)
                        acquire(4 * 60 * 60 * 1000L) // 4 hours safety cap
                    }
                }
            } catch (_: Exception) {}

            try {
                if (wifiLock?.isHeld != true) {
                    val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    @Suppress("DEPRECATION")
                    wifiLock = wifiManager.createWifiLock(
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                        "WebFileServer::WifiLock"
                    ).apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun releaseLocks() {
        synchronized(lockSync) {
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            } catch (_: Exception) {}
            wakeLock = null

            try {
                if (wifiLock?.isHeld == true) wifiLock?.release()
            } catch (_: Exception) {}
            wifiLock = null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Web File Server Running",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Foreground service notification keeping HTTP File Server alive"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val appIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, appIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FileServerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val addresses = _networkAddresses.value
        val primaryUrl = addresses.firstOrNull { it.type == InterfaceType.WIFI }?.url
            ?: addresses.firstOrNull()?.url
            ?: "http://localhost:${_currentPort.value}"

        val badges = buildList {
            if (_readOnlyMode.value) add("Read-Only")
            if (_uploadOnlyMode.value) add("Upload-Only")
            if (_requirePin.value) add("PIN")
            if (idleTimeoutMinutes > 0) add("Auto-Stop ${idleTimeoutMinutes}m")
        }
        val subtitle = if (badges.isEmpty()) {
            "Accessible at $primaryUrl"
        } else {
            "$primaryUrl • ${badges.joinToString(" · ")}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("X-Server Pro Active")
            .setContentText(subtitle)
            .setSmallIcon(R.drawable.ic_notification_server)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Server", stopPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        if (runningInstance === this) {
            runningInstance = null
        }
        stopServerInternal()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
