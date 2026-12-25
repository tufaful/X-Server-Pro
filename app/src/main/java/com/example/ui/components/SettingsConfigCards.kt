package com.example.ui.components

import android.os.Environment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppLanguage
import com.example.data.AppThemeMode
import com.example.ui.SharedScopeMode
import com.example.ui.UiStrings
import com.example.ui.stringsFor

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = MaterialTheme.colorScheme.primary
        ),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTagName: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTagName)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThemeSettingsSection(
    appThemeMode: AppThemeMode,
    appLanguage: AppLanguage = AppLanguage.EN,
    strings: UiStrings = stringsFor(appLanguage),
    onAppThemeModeChange: (AppThemeMode) -> Unit,
    onAppLanguageChange: (AppLanguage) -> Unit = {}
) {
    val options = listOf(
        AppThemeMode.SYSTEM to strings.themeSystem,
        AppThemeMode.DARK to strings.themeDark,
        AppThemeMode.LIGHT to strings.themeLight
    )
    val langOptions = listOf(
        AppLanguage.EN to "English",
        AppLanguage.BN to "বাংলা"
    )

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SectionHeader(strings.sectionAppearance)
        Spacer(modifier = Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            options.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = appThemeMode == mode,
                    onClick = { onAppThemeModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag("chip_theme_${mode.name.lowercase()}")
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = strings.languageLabel,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            langOptions.forEachIndexed { index, (lang, label) ->
                SegmentedButton(
                    selected = appLanguage == lang,
                    onClick = { onAppLanguageChange(lang) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = langOptions.size),
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag("chip_lang_${lang.code}")
                )
            }
        }
    }
}

@Composable
internal fun AccessControlSection(
    readOnlyMode: Boolean,
    uploadOnlyMode: Boolean = false,
    showHiddenFiles: Boolean,
    strings: UiStrings = stringsFor(AppLanguage.EN),
    onReadOnlyModeChange: (Boolean) -> Unit,
    onUploadOnlyModeChange: (Boolean) -> Unit = {},
    onShowHiddenFilesChange: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        SectionHeader(strings.sectionAccess)
        ToggleSettingRow(
            title = strings.readOnlyTitle,
            subtitle = strings.readOnlySub,
            checked = readOnlyMode,
            onCheckedChange = onReadOnlyModeChange,
            testTagName = "switch_read_only_mode"
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
        ToggleSettingRow(
            title = strings.uploadOnlyTitle,
            subtitle = strings.uploadOnlySub,
            checked = uploadOnlyMode,
            onCheckedChange = onUploadOnlyModeChange,
            testTagName = "switch_upload_only_mode"
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
        ToggleSettingRow(
            title = strings.showHiddenTitle,
            subtitle = strings.showHiddenSub,
            checked = showHiddenFiles,
            onCheckedChange = onShowHiddenFilesChange,
            testTagName = "switch_show_hidden_files"
        )
    }
}

@Composable
internal fun SecurityAndLimitsSection(
    requirePin: Boolean,
    pinCode: String,
    maxUploadSizeMb: Int,
    strings: UiStrings = stringsFor(AppLanguage.EN),
    onPinProtectionChange: (Boolean) -> Unit,
    onPinCodeChange: (String) -> Unit,
    onMaxUploadSizeChange: (Int) -> Unit
) {
    var pinText by remember(pinCode) { mutableStateOf(pinCode) }
    var pinVisible by remember { mutableStateOf(false) }

    val uploadPresets = listOf(
        0 to strings.unlimited,
        50 to "50 MB",
        100 to "100 MB",
        500 to "500 MB",
        1024 to "1 GB"
    )

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SectionHeader(strings.sectionSecurity)
        ToggleSettingRow(
            title = strings.requirePinTitle,
            subtitle = strings.requirePinSub,
            checked = requirePin,
            onCheckedChange = onPinProtectionChange,
            testTagName = "switch_pin_protection"
        )

        AnimatedVisibility(visible = requirePin) {
            OutlinedTextField(
                value = pinText,
                onValueChange = { input ->
                    pinText = input
                    onPinCodeChange(input)
                },
                label = { Text("PIN / password") },
                singleLine = true,
                visualTransformation = if (pinVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { pinVisible = !pinVisible }) {
                        Icon(
                            if (pinVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (pinVisible) "Hide PIN" else "Show PIN",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                shape = RoundedCornerShape(8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                    .testTag("input_pin_code")
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = strings.maxUploadTitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (maxUploadSizeMb == 0) strings.unlimited else "Max ${if (maxUploadSizeMb >= 1024) "1 GB" else "$maxUploadSizeMb MB"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(uploadPresets) { (sizeMb, label) ->
                    PresetPill(
                        label = label,
                        selected = maxUploadSizeMb == sizeMb,
                        onClick = { onMaxUploadSizeChange(sizeMb) },
                        testTag = "chip_upload_limit_$sizeMb"
                    )
                }
            }
        }
    }
}

@Composable
internal fun PowerAndAutomationSection(
    idleTimeoutMinutes: Int,
    smartWakeLock: Boolean,
    strings: UiStrings = stringsFor(AppLanguage.EN),
    onIdleTimeoutChange: (Int) -> Unit,
    onSmartWakeLockChange: (Boolean) -> Unit
) {
    val timeoutPresets = listOf(
        0 to "Off",
        15 to "15m",
        30 to "30m",
        60 to "1h",
        120 to "2h"
    )

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        SectionHeader(strings.sectionPower)
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = strings.autoStopTitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (idleTimeoutMinutes == 0) strings.stayRunning else "${strings.autoStop}: ${idleTimeoutMinutes}m",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(timeoutPresets) { (minutes, label) ->
                    PresetPill(
                        label = label,
                        selected = idleTimeoutMinutes == minutes,
                        onClick = { onIdleTimeoutChange(minutes) },
                        testTag = "chip_idle_timeout_$minutes"
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )

        ToggleSettingRow(
            title = strings.smartWakeTitle,
            subtitle = strings.smartWakeSub,
            checked = smartWakeLock,
            onCheckedChange = onSmartWakeLockChange,
            testTagName = "switch_smart_wake_lock"
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedScopeSection(
    scopeMode: SharedScopeMode,
    customDirectoryPath: String,
    strings: UiStrings = stringsFor(AppLanguage.EN),
    onScopeModeChange: (SharedScopeMode) -> Unit,
    onCustomDirectoryChange: (String) -> Unit,
    onOpenFolderPicker: () -> Unit
) {
    val quickFolders = remember {
        listOf(
            "Downloads" to (Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath ?: "/storage/emulated/0/Download"),
            "Documents" to (Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)?.absolutePath ?: "/storage/emulated/0/Documents"),
            "DCIM" to (Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)?.absolutePath ?: "/storage/emulated/0/DCIM"),
            "Pictures" to (Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)?.absolutePath ?: "/storage/emulated/0/Pictures"),
            "Music" to (Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)?.absolutePath ?: "/storage/emulated/0/Music")
        )
    }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        SectionHeader(strings.sectionSharedFolder)
        Spacer(modifier = Modifier.height(4.dp))
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            SegmentedButton(
                selected = scopeMode == SharedScopeMode.FULL_DEVICE,
                onClick = { onScopeModeChange(SharedScopeMode.FULL_DEVICE) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                label = { Text(strings.fullDevice, maxLines = 1) },
                modifier = Modifier.testTag("chip_scope_full")
            )
            SegmentedButton(
                selected = scopeMode == SharedScopeMode.CUSTOM_DIRECTORY,
                onClick = {
                    onScopeModeChange(SharedScopeMode.CUSTOM_DIRECTORY)
                    onOpenFolderPicker()
                },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                label = { Text(strings.customFolder, maxLines = 1) },
                modifier = Modifier.testTag("chip_scope_custom")
            )
        }

        AnimatedVisibility(visible = scopeMode == SharedScopeMode.CUSTOM_DIRECTORY) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickFolders) { (label, path) ->
                        PresetPill(
                            label = label,
                            selected = customDirectoryPath == path,
                            onClick = { onCustomDirectoryChange(path) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customDirectoryPath,
                        onValueChange = onCustomDirectoryChange,
                        label = { Text("Folder path") },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )

                    OutlinedButton(
                        onClick = onOpenFolderPicker,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("dialog_browse_folder_button")
                    ) {
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = "Browse folder",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PortSettingsSection(
    currentPort: Int,
    strings: UiStrings = stringsFor(AppLanguage.EN),
    onPortChange: (Int) -> Unit
) {
    val commonPorts = remember { listOf(8080, 8000, 8888, 9000) }
    var customPortText by remember(currentPort) { mutableStateOf(currentPort.toString()) }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        SectionHeader(strings.sectionNetwork)
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            Text(
                text = strings.listeningPort,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Valid range: 1024–65535",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(commonPorts) { port ->
                    PresetPill(
                        label = ":$port",
                        selected = currentPort == port,
                        onClick = {
                            onPortChange(port)
                            customPortText = port.toString()
                        },
                        monospace = true,
                        testTag = "chip_port_$port"
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = customPortText,
                onValueChange = { input ->
                    val filtered = input.filter { it.isDigit() }.take(5)
                    customPortText = filtered
                    val portNum = filtered.toIntOrNull()
                    if (portNum != null && portNum in 1024..65535) {
                        onPortChange(portNum)
                    }
                },
                label = { Text("Custom port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(8.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_custom_port")
            )
        }
    }
}

@Composable
private fun PresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    monospace: Boolean = false,
    testTag: String? = null
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
