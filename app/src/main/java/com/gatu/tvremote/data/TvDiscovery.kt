package com.gatu.tvremote.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class DiscoveredTv(
    val host: String,
    val friendlyName: String,
    val model: String?,
    val manufacturer: String?,
) {
    val label: String get() = friendlyName.ifBlank { model ?: host }
}

class TvDiscovery(private val context: Context) {

    companion object {
        private const val SERVICE_TYPE = "_androidtvremote2._tcp."
        private const val REMOTE_PORT = 6466
    }

    suspend fun discover(): List<DiscoveredTv> {
        val found = discoverViaMdns()
        return found.ifEmpty { discoverViaSweep() }
    }

    private suspend fun discoverViaMdns(): List<DiscoveredTv> =
        withContext(Dispatchers.IO) {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as WifiManager

            val lock = runCatching {
                wifi.createMulticastLock("tv-remote-mdns").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()

            try {
                val nsd = context.getSystemService(Context.NSD_SERVICE)
                    as NsdManager
                val results = ConcurrentHashMap<String, DiscoveredTv>()

                withTimeoutOrNull(6000) {
                    suspendCancellableCoroutine<Unit> { continuation ->

                        val listener = object : NsdManager.DiscoveryListener {

                            override fun onDiscoveryStarted(type: String) {}

                            override fun onServiceFound(info: NsdServiceInfo) {
                                if (!info.serviceType.trimEnd('.').equals(
                                        SERVICE_TYPE.trimEnd('.'),
                                        ignoreCase = true
                                    )
                                ) return

                                nsd.resolveService(
                                    info,
                                    object : NsdManager.ResolveListener {
                                        override fun onResolveFailed(
                                            service: NsdServiceInfo,
                                            errorCode: Int
                                        ) {}

                                        override fun onServiceResolved(
                                            service: NsdServiceInfo
                                        ) {
                                            val host = service.host?.hostAddress
                                                ?: return

                                            if (service.port == REMOTE_PORT) {
                                                results[host] = DiscoveredTv(
                                                    host = host,
                                                    friendlyName = service.serviceName,
                                                    model = null,
                                                    manufacturer = "Android TV"
                                                )
                                            }
                                        }
                                    }
                                )
                            }

                            override fun onServiceLost(info: NsdServiceInfo) {}

                            override fun onDiscoveryStopped(type: String) {}

                            override fun onStartDiscoveryFailed(
                                type: String,
                                errorCode: Int
                            ) {
                                if (continuation.isActive) {
                                    continuation.resume(Unit)
                                }
                            }

                            override fun onStopDiscoveryFailed(
                                type: String,
                                errorCode: Int
                            ) {}
                        }

                        continuation.invokeOnCancellation {
                            runCatching {
                                nsd.stopServiceDiscovery(listener)
                            }
                        }

                        runCatching {
                            nsd.discoverServices(
                                SERVICE_TYPE,
                                NsdManager.PROTOCOL_DNS_SD,
                                listener
                            )
                        }.onFailure {
                            if (continuation.isActive) {
                                continuation.resume(Unit)
                            }
                        }
                    }
                }

                results.values.toList()
            } finally {
                runCatching { lock?.release() }
            }
        }

    private suspend fun discoverViaSweep(): List<DiscoveredTv> {
        val candidates = localSubnetAddresses() ?: return emptyList()
        val found = mutableListOf<DiscoveredTv>()

        for (batch in candidates.chunked(48)) {
            val results = coroutineScope {
                batch.map { host ->
                    async(Dispatchers.IO) { probe(host) }
                }.awaitAll()
            }
            found += results.filterNotNull()
        }

        return found.distinctBy { it.host }
    }

    private fun probe(host: String): DiscoveredTv? {
        val reachable = runCatching {
            Socket().use {
                it.connect(
                    InetSocketAddress(host, REMOTE_PORT),
                    350
                )
            }
        }.isSuccess

        return if (reachable) {
            DiscoveredTv(host, host, null, "Android TV")
        } else null
    }

    private fun localSubnetAddresses(): List<String>? {
        val iface = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }

            val wifi = interfaces.firstOrNull {
                it.name == "wlan0"
            }

            (wifi ?: interfaces.firstOrNull { networkInterface ->
                networkInterface.interfaceAddresses.any {
                    it.address is Inet4Address &&
                        !it.address.isLoopbackAddress
                }
            })?.interfaceAddresses?.firstOrNull {
                it.address is Inet4Address &&
                    !it.address.isLoopbackAddress
            }
        }.getOrNull() ?: return null

        val address = iface.address as Inet4Address
        val prefix = iface.networkPrefixLength.toInt()

        if (prefix !in 22..30) return null

        val bytes = address.address
        val base = bytes.foldIndexed(0L) { i, acc, b ->
            acc or ((b.toLong() and 255) shl (8 * (3 - i)))
        }

        val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val network = base and mask
        val broadcast = network or mask.inv().and(0xFFFFFFFFL)

        return ((network + 1) until broadcast).map { value ->
            "${(value shr 24) and 255}.${(value shr 16) and 255}." +
                "${(value shr 8) and 255}.${value and 255}"
        }.filter { it != address.hostAddress }
    }
}
