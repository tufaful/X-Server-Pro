package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.data.ServerConfig
import com.example.server.AccessLogEntry
import com.example.server.NetworkAddressItem
import com.example.server.StorageStats
import com.example.ui.components.FolderPickerDialog
import com.example.ui.components.NetworkInterfacesCard
import com.example.ui.components.PermissionCard
import com.example.ui.components.QrCodeDialog
import com.example.ui.components.ServerHeroCard
import com.example.ui.components.SettingsDialog
import com.example.ui.components.SharedClipboardDialog
import java.util.Locale

@Composable
fun MainScreen(
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isRunning by viewModel.isServerRunning.collectAsStateWithLifecycle()
    val addresses by viewModel.networkAddresses.collectAsStateWithLifecycle()
    val selectedAddress by viewModel.selectedAddress.collectAsStateWithLifecycle()
    val config by viewModel.serverConfig.collectAsStateWithLifecycle()
    val accessLogs by viewModel.accessLogs.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val statusEvent by viewModel.statusEvent.collectAsStateWithLifecycle()
    val qrUrl by viewModel.showQrDialog.collectAsStateWithLifecycle()
    val hasStoragePermission by viewModel.hasStoragePermission.collectAsStateWithLifecycle()
    val activeClientCount by viewModel.activeClientCount.collectAsStateWithLifecycle()
    val bytesSentTotal by viewModel.bytesSentTotal.collectAsStateWithLifecycle()
    val bytesReceivedTotal by viewModel.bytesReceivedTotal.collectAsStateWithLifecycle()
    val sharedClipboardText by viewModel.sharedClipboardText.collectAsStateWithLifecycle()
    val nsdServiceName by viewModel.nsdServiceName.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    var storagePermissionPermanentlyDenied by remember { mutableStateOf(false) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.checkPermissionStatus()
        if (!viewModel.hasStoragePermission.value && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val activity = context.findActivity()
            val canAskRead = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.READ_EXTERNAL_STORAGE
            )
            val canAskWrite = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
            if (activity != null && !canAskRead && !canAskWrite) {
                storagePermissionPermanentlyDenied = true
                Toast.makeText(
                    context,
                    "Please allow Storage permission in App Settings.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            storagePermissionPermanentlyDenied = false
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(statusEvent) {
        statusEvent?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearStatusEvent()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkPermissionStatus()
                viewModel.refreshNetwork()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    MainScreenContent(
        isRunning = isRunning,
        addresses = addresses,
        selectedAddress = selectedAddress,
        selectedPort = config.port,
        scopeMode = config.scopeMode,
        customDirectory = config.customDirectory,
        requirePin = config.requirePin,
        pinCode = config.pinCode,
        readOnlyMode = config.readOnlyMode,
        uploadOnlyMode = config.uploadOnlyMode,
        showHiddenFiles = config.showHiddenFiles,
        idleTimeoutMinutes = config.idleTimeoutMinutes,
        maxUploadSizeMb = config.maxUploadSizeMb,
        smartWakeLock = config.smartWakeLock,
        appThemeMode = config.appThemeMode,
        appLanguage = config.appLanguage,
        activeClientCount = activeClientCount,
        bytesSentTotal = bytesSentTotal,
        bytesReceivedTotal = bytesReceivedTotal,
        sharedClipboardText = sharedClipboardText,
        nsdServiceName = nsdServiceName,
        accessLogs = accessLogs,
        storageStats = storageStats,
        errorMessage = errorMessage,
        qrUrl = qrUrl,
        hasStoragePermission = hasStoragePermission,
        onToggleServer = { viewModel.toggleServer(context) },
        onRefreshNetwork = { viewModel.refreshNetwork() },
        onSelectAddress = { viewModel.selectAddress(it) },
        onPortChange = { viewModel.setPort(it) },
        onScopeModeChange = { viewModel.setScopeMode(it) },
        onCustomDirectoryChange = { viewModel.setCustomDirectory(it) },
        onPinProtectionChange = { viewModel.setPinProtection(it) },
        onPinCodeChange = { viewModel.setPinCode(it) },
        onReadOnlyModeChange = { viewModel.setReadOnlyMode(it) },
        onUploadOnlyModeChange = { viewModel.setUploadOnlyMode(it) },
        onShowHiddenFilesChange = { viewModel.setShowHiddenFiles(it) },
        onIdleTimeoutChange = { viewModel.setIdleTimeoutMinutes(it) },
        onMaxUploadSizeChange = { viewModel.setMaxUploadSizeMb(it) },
        onSmartWakeLockChange = { viewModel.setSmartWakeLock(it) },
        onAppThemeModeChange = { viewModel.setAppThemeMode(it) },
        onAppLanguageChange = { viewModel.setAppLanguage(it) },
        onSharedClipboardChange = { viewModel.updateSharedClipboard(it) },
        onShowQr = { viewModel.showQrCode(it) },
        onDismissQr = { viewModel.hideQrCode() },
        onClearLogs = { viewModel.clearLogs() },
        onRequestPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                viewModel.requestStoragePermission(context)
            } else if (storagePermissionPermanentlyDenied) {
                viewModel.openAppSettings(context)
            } else {
                try {
                    storagePermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE
                        )
                    )
                } catch (_: Exception) {
                    viewModel.openAppSettings(context)
                }
            }
        }
    )
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreenContent(
    isRunning: Boolean,
    addresses: List<NetworkAddressItem>,
    selectedAddress: NetworkAddressItem?,
    selectedPort: Int,
    scopeMode: SharedScopeMode = SharedScopeMode.FULL_DEVICE,
    customDirectory: String = ServerConfig.defaultDownloadsPath(),
    requirePin: Boolean = false,
    pinCode: String = "1234",
    readOnlyMode: Boolean = false,
    uploadOnlyMode: Boolean = false,
    showHiddenFiles: Boolean = false,
    idleTimeoutMinutes: Int = 0,
    maxUploadSizeMb: Int = 0,
    smartWakeLock: Boolean = true,
    appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    appLanguage: AppLanguage = AppLanguage.EN,
    activeClientCount: Int = 0,
    bytesSentTotal: Long = 0L,
    bytesReceivedTotal: Long = 0L,
    sharedClipboardText: String = "",
    nsdServiceName: String? = null,
    accessLogs: List<AccessLogEntry>,
    storageStats: StorageStats?,
    errorMessage: String?,
    qrUrl: String?,
    hasStoragePermission: Boolean,
    onToggleServer: () -> Unit,
    onRefreshNetwork: () -> Unit,
    onSelectAddress: (NetworkAddressItem) -> Unit,
    onPortChange: (Int) -> Unit,
    onScopeModeChange: (SharedScopeMode) -> Unit = {},
    onCustomDirectoryChange: (String) -> Unit = {},
    onPinProtectionChange: (Boolean) -> Unit = {},
    onPinCodeChange: (String) -> Unit = {},
    onReadOnlyModeChange: (Boolean) -> Unit = {},
    onUploadOnlyModeChange: (Boolean) -> Unit = {},
    onShowHiddenFilesChange: (Boolean) -> Unit = {},
    onIdleTimeoutChange: (Int) -> Unit = {},
    onMaxUploadSizeChange: (Int) -> Unit = {},
    onSmartWakeLockChange: (Boolean) -> Unit = {},
    onAppThemeModeChange: (AppThemeMode) -> Unit = {},
    onAppLanguageChange: (AppLanguage) -> Unit = {},
    onSharedClipboardChange: (String) -> Unit = {},
    onShowQr: (String) -> Unit,
    onDismissQr: () -> Unit,
    onClearLogs: () -> Unit,
    onRequestPermission: () -> Unit
) {
    var showFolderPicker by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showClipboardDialog by remember { mutableStateOf(false) }
    val strings = remember(appLanguage) { stringsFor(appLanguage) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "X-Server Pro",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = { showClipboardDialog = true },
                            modifier = Modifier.testTag("menu_item_clipboard")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = strings.quickTextTitle,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onRefreshNetwork,
                            modifier = Modifier.testTag("menu_item_refresh")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh interfaces",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = { showSettingsDialog = true },
                            modifier = Modifier.testTag("three_dot_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = strings.settingsTitle,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (errorMessage != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.ErrorOutline,
                                contentDescription = "Error",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            if (!hasStoragePermission) {
                item {
                    PermissionCard(
                        hasStoragePermission = hasStoragePermission,
                        onRequestPermission = onRequestPermission,
                        modifier = Modifier.widthIn(max = 640.dp)
                    )
                }
            }

            // Primary server control panel
            item {
                ServerHeroCard(
                    isRunning = isRunning,
                    port = selectedPort,
                    activeAddress = selectedAddress,
                    activeClientCount = activeClientCount,
                    bytesSent = bytesSentTotal,
                    bytesReceived = bytesReceivedTotal,
                    nsdServiceName = nsdServiceName,
                    strings = strings,
                    onToggleServer = onToggleServer,
                    onShowQr = onShowQr,
                    modifier = Modifier.widthIn(max = 640.dp)
                )
            }

            // Network interfaces flat list
            item {
                NetworkInterfacesCard(
                    addresses = addresses,
                    selectedAddress = selectedAddress,
                    onSelectAddress = onSelectAddress,
                    onRefresh = onRefreshNetwork,
                    onShowQr = onShowQr,
                    modifier = Modifier.widthIn(max = 640.dp)
                )
            }

            // Compact native configuration & storage summary block
            item {
                ServerSummaryBlock(
                    scopeMode = scopeMode,
                    customDirectory = customDirectory,
                    readOnlyMode = readOnlyMode,
                    uploadOnlyMode = uploadOnlyMode,
                    requirePin = requirePin,
                    showHiddenFiles = showHiddenFiles,
                    idleTimeoutMinutes = idleTimeoutMinutes,
                    maxUploadSizeMb = maxUploadSizeMb,
                    storageStats = storageStats,
                    logCount = accessLogs.size,
                    strings = strings,
                    onOpenSettings = { showSettingsDialog = true },
                    modifier = Modifier.widthIn(max = 640.dp)
                )
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        if (showSettingsDialog) {
            SettingsDialog(
                currentPort = selectedPort,
                isServerRunning = isRunning,
                scopeMode = scopeMode,
                customDirectoryPath = customDirectory,
                requirePin = requirePin,
                pinCode = pinCode,
                readOnlyMode = readOnlyMode,
                uploadOnlyMode = uploadOnlyMode,
                showHiddenFiles = showHiddenFiles,
                idleTimeoutMinutes = idleTimeoutMinutes,
                maxUploadSizeMb = maxUploadSizeMb,
                smartWakeLock = smartWakeLock,
                appThemeMode = appThemeMode,
                appLanguage = appLanguage,
                hasStoragePermission = hasStoragePermission,
                accessLogs = accessLogs,
                onPortChange = onPortChange,
                onScopeModeChange = { mode ->
                    onScopeModeChange(mode)
                    if (mode == SharedScopeMode.CUSTOM_DIRECTORY) {
                        showFolderPicker = true
                    }
                },
                onCustomDirectoryChange = onCustomDirectoryChange,
                onPinProtectionChange = onPinProtectionChange,
                onPinCodeChange = onPinCodeChange,
                onReadOnlyModeChange = onReadOnlyModeChange,
                onUploadOnlyModeChange = onUploadOnlyModeChange,
                onShowHiddenFilesChange = onShowHiddenFilesChange,
                onIdleTimeoutChange = onIdleTimeoutChange,
                onMaxUploadSizeChange = onMaxUploadSizeChange,
                onSmartWakeLockChange = onSmartWakeLockChange,
                onAppThemeModeChange = onAppThemeModeChange,
                onAppLanguageChange = onAppLanguageChange,
                onOpenFolderPicker = { showFolderPicker = true },
                onRequestPermission = onRequestPermission,
                onClearLogs = onClearLogs,
                onDismiss = { showSettingsDialog = false }
            )
        }

        if (showClipboardDialog) {
            SharedClipboardDialog(
                initialText = sharedClipboardText,
                strings = strings,
                onSaveText = onSharedClipboardChange,
                onDismiss = { showClipboardDialog = false }
            )
        }

        if (showFolderPicker) {
            FolderPickerDialog(
                initialPath = customDirectory,
                onDismiss = { showFolderPicker = false },
                onFolderSelected = { selectedPath ->
                    onScopeModeChange(SharedScopeMode.CUSTOM_DIRECTORY)
                    onCustomDirectoryChange(selectedPath)
                }
            )
        }

        if (qrUrl != null) {
            QrCodeDialog(
                url = qrUrl,
                onDismiss = onDismissQr
            )
        }
    }
}

@Composable
private fun ServerSummaryBlock(
    scopeMode: SharedScopeMode,
    customDirectory: String,
    readOnlyMode: Boolean,
    uploadOnlyMode: Boolean,
    requirePin: Boolean,
    showHiddenFiles: Boolean,
    idleTimeoutMinutes: Int,
    maxUploadSizeMb: Int,
    storageStats: StorageStats?,
    logCount: Int,
    strings: UiStrings,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeOptions = buildList {
        add(
            when {
                readOnlyMode -> strings.readOnly
                uploadOnlyMode -> strings.uploadOnly
                else -> strings.readWrite
            }
        )
        if (requirePin) add("PIN")
        if (showHiddenFiles) add(strings.hiddenFiles)
        if (idleTimeoutMinutes > 0) add("${strings.autoStop} ${idleTimeoutMinutes}m")
        if (maxUploadSizeMb > 0) {
            val sizeLabel = if (maxUploadSizeMb >= 1024) "${maxUploadSizeMb / 1024} GB" else "$maxUploadSizeMb MB"
            add("Max $sizeLabel")
        }
    }.joinToString(" · ")

    val rootLabel = if (scopeMode == SharedScopeMode.CUSTOM_DIRECTORY) {
        customDirectory
    } else {
        strings.fullDeviceStorage
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.configurationHeader,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            if (logCount > 0) {
                Text(
                    text = "$logCount ${strings.loggedCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("active_config_badges_row"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.sharedFolder,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = rootLabel,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = if (scopeMode == SharedScopeMode.CUSTOM_DIRECTORY) FontFamily.Monospace else FontFamily.SansSerif
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Open settings",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSettings)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.accessAndLimits,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = activeOptions,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Open settings",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (storageStats != null && storageStats.totalBytes > 0) {
                    val usedFraction = (storageStats.usedPercent / 100f).coerceIn(0f, 1f)
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = strings.deviceStorage,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${formatBytesShort(storageStats.freeBytes)} ${strings.freeOf} / ${formatBytesShort(storageStats.totalBytes)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LinearProgressIndicator(
                            progress = { usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = if (storageStats.usedPercent >= 90) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun formatBytesShort(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(Locale.US, "%.1f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return String.format(Locale.US, "%.0f MB", mb)
    return String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}
