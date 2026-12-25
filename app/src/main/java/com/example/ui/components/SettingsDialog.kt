package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.server.AccessLogEntry
import com.example.ui.SharedScopeMode
import com.example.ui.stringsFor
import com.example.ui.theme.AmberStorage
import com.example.ui.theme.ErrorRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsDialog(
    currentPort: Int,
    isServerRunning: Boolean,
    scopeMode: SharedScopeMode,
    customDirectoryPath: String,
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
    hasStoragePermission: Boolean,
    accessLogs: List<AccessLogEntry>,
    onPortChange: (Int) -> Unit,
    onScopeModeChange: (SharedScopeMode) -> Unit,
    onCustomDirectoryChange: (String) -> Unit,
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
    onOpenFolderPicker: () -> Unit,
    onRequestPermission: () -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val strings = remember(appLanguage) { stringsFor(appLanguage) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .testTag("settings_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Clean native header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.settingsTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isServerRunning) strings.settingsLiveSubtitle else strings.settingsSavedSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_settings_dialog")
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Flat tab switcher
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            height = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                text = strings.tabGeneral,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                text = if (accessLogs.isNotEmpty()) "${strings.tabLogs} (${accessLogs.size})" else strings.tabLogs,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    )
                }

                if (selectedTab == 0) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        if (!hasStoragePermission) {
                            item {
                                StoragePermissionRow(onRequestPermission = onRequestPermission)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }

                        item {
                            ThemeSettingsSection(
                                appThemeMode = appThemeMode,
                                appLanguage = appLanguage,
                                strings = strings,
                                onAppThemeModeChange = onAppThemeModeChange,
                                onAppLanguageChange = onAppLanguageChange
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        item {
                            AccessControlSection(
                                readOnlyMode = readOnlyMode,
                                uploadOnlyMode = uploadOnlyMode,
                                showHiddenFiles = showHiddenFiles,
                                strings = strings,
                                onReadOnlyModeChange = onReadOnlyModeChange,
                                onUploadOnlyModeChange = onUploadOnlyModeChange,
                                onShowHiddenFilesChange = onShowHiddenFilesChange
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        item {
                            SecurityAndLimitsSection(
                                requirePin = requirePin,
                                pinCode = pinCode,
                                maxUploadSizeMb = maxUploadSizeMb,
                                strings = strings,
                                onPinProtectionChange = onPinProtectionChange,
                                onPinCodeChange = onPinCodeChange,
                                onMaxUploadSizeChange = onMaxUploadSizeChange
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        item {
                            PowerAndAutomationSection(
                                idleTimeoutMinutes = idleTimeoutMinutes,
                                smartWakeLock = smartWakeLock,
                                strings = strings,
                                onIdleTimeoutChange = onIdleTimeoutChange,
                                onSmartWakeLockChange = onSmartWakeLockChange
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        item {
                            SharedScopeSection(
                                scopeMode = scopeMode,
                                customDirectoryPath = customDirectoryPath,
                                strings = strings,
                                onScopeModeChange = onScopeModeChange,
                                onCustomDirectoryChange = onCustomDirectoryChange,
                                onOpenFolderPicker = onOpenFolderPicker
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        item {
                            PortSettingsSection(
                                currentPort = currentPort,
                                strings = strings,
                                onPortChange = onPortChange
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                } else {
                    LiveLogsTabContent(
                        accessLogs = accessLogs,
                        onClearLogs = onClearLogs
                    )
                }
            }
        }
    }
}

@Composable
private fun StoragePermissionRow(onRequestPermission: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Storage permission missing",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = AmberStorage
            )
            Text(
                text = "Required for reading and uploading files.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onRequestPermission) {
            Text("Grant", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LiveLogsTabContent(
    accessLogs: List<AccessLogEntry>,
    onClearLogs: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "REQUEST LOG (${accessLogs.size})",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            if (accessLogs.isNotEmpty()) {
                TextButton(onClick = onClearLogs) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (accessLogs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No requests yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Open the server URL in a browser to see traffic.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                itemsIndexed(accessLogs, key = { _, item -> item.id }) { index, entry ->
                    val timeStr = remember(entry.timestamp) { timeFormatter.format(Date(entry.timestamp)) }
                    val statusColor = when (entry.statusCode) {
                        in 200..299 -> MaterialTheme.colorScheme.tertiary
                        in 300..399 -> MaterialTheme.colorScheme.primary
                        in 400..499 -> AmberStorage
                        else -> ErrorRed
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${entry.statusCode}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = entry.method,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = entry.path,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$timeStr  ·  ${entry.durationMs} ms",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        )
                    }

                    if (index < accessLogs.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}
