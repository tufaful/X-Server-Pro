package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.example.server.InterfaceType
import com.example.server.NetworkAddressItem
import com.example.server.StorageStats
import com.example.ui.MainScreenContent
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [34])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun greeting_screenshot() {
    val sampleAddresses = listOf(
        NetworkAddressItem(
            name = "wlan0",
            displayName = "Wi-Fi (wlan0)",
            ipAddress = "192.168.1.142",
            port = 8080,
            url = "http://192.168.1.142:8080",
            type = InterfaceType.WIFI
        )
    )

    val sampleStats = StorageStats(
        totalBytes = 128_000_000_000L,
        freeBytes = 64_000_000_000L,
        usedBytes = 64_000_000_000L,
        usedPercent = 50
    )

    composeTestRule.setContent {
      MyApplicationTheme {
        MainScreenContent(
            isRunning = true,
            addresses = sampleAddresses,
            selectedAddress = sampleAddresses.first(),
            selectedPort = 8080,
            accessLogs = emptyList(),
            storageStats = sampleStats,
            errorMessage = null,
            qrUrl = null,
            hasStoragePermission = true,
            onToggleServer = {},
            onRefreshNetwork = {},
            onSelectAddress = {},
            onPortChange = {},
            onShowQr = {},
            onDismissQr = {},
            onClearLogs = {},
            onRequestPermission = {}
        )
      }
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/greeting.png")
  }
}
