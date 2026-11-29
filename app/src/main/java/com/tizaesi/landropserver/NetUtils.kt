package com.tizaesi.landropserver

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

object NetUtils {

    /** Best-effort LAN IPv4 address, preferring Wi-Fi / Ethernet interfaces. */
    fun localIpv4(): String? {
        val candidates = ArrayList<Pair<Int, String>>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                val score = when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("eth") -> 1
                    name.startsWith("ap") || name.contains("softap") -> 2
                    name.startsWith("rndis") || name.startsWith("usb") -> 5
                    name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") -> 9
                    else -> 6
                }
                for (address in Collections.list(nif.inetAddresses)) {
                    if (address is Inet4Address && !address.isLoopbackAddress && address.isSiteLocalAddress) {
                        candidates.add(score to address.hostAddress.orEmpty())
                    }
                }
            }
        } catch (_: Exception) {
        }
        return candidates.sortedBy { it.first }.firstOrNull()?.second
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return if (index == 0) {
            "${value.toLong()} ${units[index]}"
        } else {
            String.format("%.1f %s", value, units[index])
        }
    }
}
