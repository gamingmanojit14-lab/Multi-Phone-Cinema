package com.example.core.network

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket

object LocalNetworkHelper {
    fun getLocalIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 1
                    name.startsWith("ap") || name.startsWith("swlan") -> 2
                    name.startsWith("eth") -> 3
                    name.startsWith("rmnet") -> 10
                    else -> 5
                }
                for (addr in intf.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) {
                            candidates.add(priority to ip)
                        } else {
                            candidates.add((priority + 20) to ip)
                        }
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    fun findFreePort(preferredPort: Int): Int {
        return try {
            ServerSocket(preferredPort).use { it.localPort }
        } catch (_: Exception) {
            ServerSocket(0).use { it.localPort }
        }
    }

    fun isLocalLanIp(ip: String): Boolean {
        return ip.startsWith("192.168.") ||
            ip.startsWith("10.") ||
            ip.startsWith("172.") ||
            ip == "127.0.0.1"
    }

    fun acquireWakeLock(context: Context, tag: String = "MultiPhoneCinema:Playback"): PowerManager.WakeLock? {
        return try {
            val pm = context.getSystemService(PowerManager::class.java) ?: return null
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun acquireMulticastLock(context: Context): WifiManager.MulticastLock? {
        return try {
            val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
            wifi.createMulticastLock("MultiPhoneCinema:LanLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }
    }
}
