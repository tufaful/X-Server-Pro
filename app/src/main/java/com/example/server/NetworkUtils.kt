package com.example.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

enum class InterfaceType {
    WIFI,
    HOTSPOT,
    VPN,
    ETHERNET,
    CELLULAR,
    LOOPBACK,
    OTHER
}

data class NetworkAddressItem(
    val name: String,
    val displayName: String,
    val type: InterfaceType,
    val ipAddress: String,
    val port: Int,
    val url: String
)

object NetworkUtils {

    fun getActiveNetworkAddresses(context: Context, port: Int): List<NetworkAddressItem> {
        val list = mutableListOf<NetworkAddressItem>()

        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                if (!intf.isUp) continue

                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        val name = intf.name.lowercase()
                        val type = determineInterfaceType(name, ip, addr.isLoopbackAddress)

                        // Format friendly name
                        val displayName = when (type) {
                            InterfaceType.WIFI -> "Wi-Fi (${intf.displayName})"
                            InterfaceType.HOTSPOT -> "Wi-Fi Hotspot / AP"
                            InterfaceType.VPN -> "VPN / Tailscale / Mesh (${intf.displayName})"
                            InterfaceType.ETHERNET -> "Ethernet (${intf.displayName})"
                            InterfaceType.CELLULAR -> "Mobile Data / Cellular"
                            InterfaceType.LOOPBACK -> "Local Device Loopback"
                            InterfaceType.OTHER -> "Interface (${intf.displayName})"
                        }

                        val url = "http://$ip:$port"
                        list.add(
                            NetworkAddressItem(
                                name = intf.name,
                                displayName = displayName,
                                type = type,
                                ipAddress = ip,
                                port = port,
                                url = url
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Prioritize Wi-Fi, then Hotspot, then VPN, then Ethernet, then Cellular, then Loopback
        return list.sortedWith(
            compareBy(
                {
                    when (it.type) {
                        InterfaceType.WIFI -> 1
                        InterfaceType.HOTSPOT -> 2
                        InterfaceType.VPN -> 3
                        InterfaceType.ETHERNET -> 4
                        InterfaceType.CELLULAR -> 5
                        InterfaceType.OTHER -> 6
                        InterfaceType.LOOPBACK -> 7
                    }
                },
                { it.name }
            )
        )
    }

    private fun determineInterfaceType(name: String, ip: String, isLoopback: Boolean): InterfaceType {
        if (isLoopback || ip.startsWith("127.")) return InterfaceType.LOOPBACK
        if (name.startsWith("wlan") || name.startsWith("wifi")) {
            // Android Wi-Fi hotspot typically assigns 192.168.43.1 or 192.168.50.1 on ap0 or wlan0/1
            if (name.contains("ap") || ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.")) {
                return InterfaceType.HOTSPOT
            }
            return InterfaceType.WIFI
        }
        if (name.startsWith("ap") || name.startsWith("tether") || name.startsWith("softap")) {
            return InterfaceType.HOTSPOT
        }
        if (name.startsWith("tun") || name.startsWith("tap") || name.startsWith("ppp") ||
            name.startsWith("tailscale") || name.startsWith("wg") || ip.startsWith("100.")
        ) {
            return InterfaceType.VPN
        }
        if (name.startsWith("eth") || name.startsWith("en")) {
            return InterfaceType.ETHERNET
        }
        if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("pdp")) {
            return InterfaceType.CELLULAR
        }
        return InterfaceType.OTHER
    }
}
