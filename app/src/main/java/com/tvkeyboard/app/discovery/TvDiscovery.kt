package com.tvkeyboard.app.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.tvkeyboard.app.protocol.TvPlatform
import com.tvkeyboard.app.protocol.WebOsClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets

data class DiscoveredTv(
    val name: String,
    val host: String,
    val port: Int,
    val platform: TvPlatform = TvPlatform.ANDROID_TV
)

/**
 * Discovers both:
 * 1. Android TV / Google TV devices via mDNS (`_androidtvremote2._tcp.`).
 * 2. LG webOS TVs via UPnP SSDP (`urn:lge-com:service:webos-second-screen:1`).
 */
class TvDiscovery(context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var ssdpSocket: DatagramSocket? = null
    private var ssdpThread: Thread? = null

    private val _devices = MutableStateFlow<List<DiscoveredTv>>(emptyList())
    val devices: StateFlow<List<DiscoveredTv>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun start() {
        if (discoveryListener != null || ssdpThread != null) return

        try {
            multicastLock = wifiManager.createMulticastLock("tv_keyboard_mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }

        _isScanning.value = true
        startAndroidTvMdns()
        startLgWebOsSsdp()
    }

    fun stop() {
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            try {
                nsdManager.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        try {
            ssdpSocket?.close()
        } catch (_: Exception) {
        }
        ssdpSocket = null
        ssdpThread?.interrupt()
        ssdpThread = null
        try {
            multicastLock?.release()
        } catch (_: Exception) {
        }
        multicastLock = null
        _isScanning.value = false
    }

    private fun startAndroidTvMdns() {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType?.contains("_androidtvremote2") != true) return
                resolveService(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val lostName = serviceInfo.serviceName ?: return
                synchronized(_devices) {
                    _devices.value = _devices.value.filterNot {
                        it.platform == TvPlatform.ANDROID_TV && it.name == lostName
                    }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }

        discoveryListener = listener
        try {
            nsdManager.discoverServices(ANDROID_TV_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            discoveryListener = null
        }
    }

    private fun startLgWebOsSsdp() {
        val thread = Thread {
            try {
                val socket = DatagramSocket().apply {
                    soTimeout = 1500
                    broadcast = true
                }
                ssdpSocket = socket
                val multicastAddr = InetAddress.getByName(SSDP_ADDR)

                val queries = listOf(
                    buildMSearch("urn:lge-com:service:webos-second-screen:1"),
                    buildMSearch("urn:dial-multiscreen-org:service:dial:1")
                )

                val seenHosts = mutableSetOf<String>()
                val buf = ByteArray(4096)

                // Send 2 discovery bursts spaced out
                for (attempt in 0 until 2) {
                    if (Thread.currentThread().isInterrupted || socket.isClosed) break
                    for (q in queries) {
                        val data = q.toByteArray(StandardCharsets.UTF_8)
                        socket.send(DatagramPacket(data, data.size, multicastAddr, SSDP_PORT))
                    }

                    val burstDeadline = System.currentTimeMillis() + 3500L
                    while (System.currentTimeMillis() < burstDeadline && !socket.isClosed) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(pkt)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        val host = pkt.address?.hostAddress ?: continue
                        if (host in seenHosts) continue

                        val response = String(pkt.data, 0, pkt.length, StandardCharsets.UTF_8)
                        val lower = response.lowercase()
                        val isWebOsHeader = lower.contains("webos") ||
                            lower.contains("lge-com") ||
                            lower.contains("lg electronics")

                        val location = extractHeader(response, "location")
                        if (!isWebOsHeader && location.isNullOrBlank()) continue

                        val friendlyName = if (!location.isNullOrBlank()) {
                            fetchLgFriendlyName(location, mustVerifyLg = !isWebOsHeader)
                        } else if (isWebOsHeader) {
                            "LG webOS TV"
                        } else {
                            null
                        }

                        if (friendlyName != null) {
                            seenHosts.add(host)
                            upsertDevice(
                                DiscoveredTv(
                                    name = friendlyName,
                                    host = host,
                                    port = WebOsClient.PORT_WSS,
                                    platform = TvPlatform.LG_WEBOS
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    ssdpSocket?.close()
                } catch (_: Exception) {
                }
                ssdpSocket = null
            }
        }
        thread.isDaemon = true
        ssdpThread = thread
        thread.start()
    }

    private fun buildMSearch(st: String): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: $st\r\n\r\n"

    private fun extractHeader(raw: String, name: String): String? {
        for (line in raw.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx > 0 && line.substring(0, idx).trim().equals(name, ignoreCase = true)) {
                return line.substring(idx + 1).trim()
            }
        }
        return null
    }

    private fun fetchLgFriendlyName(locationUrl: String, mustVerifyLg: Boolean): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(locationUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
            }
            if (conn.responseCode !in 200..299) {
                return if (mustVerifyLg) null else "LG webOS TV"
            }
            val xml = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
            val lowerXml = xml.lowercase()
            val isLg = lowerXml.contains("lg electronics") ||
                lowerXml.contains("webos") ||
                lowerXml.contains("lge-com")
            if (mustVerifyLg && !isLg) return null

            val nameMatch = Regex("""<friendlyName>([^<]+)</friendlyName>""", RegexOption.IGNORE_CASE).find(xml)
            nameMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() } ?: "LG webOS TV"
        } catch (_: Exception) {
            if (mustVerifyLg) null else "LG webOS TV"
        } finally {
            conn?.disconnect()
        }
    }

    private fun upsertDevice(tv: DiscoveredTv) {
        synchronized(_devices) {
            val current = _devices.value.toMutableList()
            val idx = current.indexOfFirst { it.host == tv.host && it.platform == tv.platform }
            if (idx >= 0) {
                current[idx] = tv
            } else {
                current.add(tv)
            }
            _devices.value = current.sortedBy { it.name.lowercase() }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(serviceInfo: NsdServiceInfo) {
        try {
            nsdManager.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            info.hostAddresses.firstOrNull()?.hostAddress
                        } else {
                            info.host?.hostAddress
                        } ?: return

                        upsertDevice(
                            DiscoveredTv(
                                name = info.serviceName ?: hostAddress,
                                host = hostAddress,
                                port = if (info.port > 0) info.port else 6466,
                                platform = TvPlatform.ANDROID_TV
                            )
                        )
                    }
                }
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val ANDROID_TV_SERVICE_TYPE = "_androidtvremote2._tcp."
        private const val SSDP_ADDR = "239.255.255.250"
        private const val SSDP_PORT = 1900
    }
}
