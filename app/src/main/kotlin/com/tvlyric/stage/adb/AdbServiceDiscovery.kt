package com.tvlyric.stage.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

data class AdbEndpoint(
    val serviceName: String,
    val host: String,
    val port: Int
)

class AdbServiceDiscovery(
    context: Context,
    private val serviceType: String
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private val _endpoints = MutableStateFlow<List<AdbEndpoint>>(emptyList())
    val endpoints: StateFlow<List<AdbEndpoint>> = _endpoints.asStateFlow()

    private val pendingQueue = ArrayDeque<PendingResolve>()
    private var resolving = false
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private data class PendingResolve(
        val serviceInfo: NsdServiceInfo,
        val retriesLeft: Int = 3
    )

    fun start() {
        synchronized(lock) {
            if (discoveryListener != null) return
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) {
                    Log.d(TAG, "Discovery started: $type")
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    Log.d(TAG, "Service found ($serviceType): ${serviceInfo.serviceName}")
                    enqueueResolve(PendingResolve(serviceInfo))
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    synchronized(lock) {
                        val updated = _endpoints.value.filterNot {
                            it.serviceName == serviceInfo.serviceName
                        }
                        if (updated.size != _endpoints.value.size) {
                            Log.d(TAG, "Service lost ($serviceType): ${serviceInfo.serviceName}")
                            _endpoints.value = updated
                        }
                    }
                }

                override fun onDiscoveryStopped(type: String) {
                    Log.d(TAG, "Discovery stopped: $type")
                }

                override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
                    Log.w(TAG, "Start discovery failed ($type): $errorCode")
                    synchronized(lock) {
                        discoveryListener = null
                    }
                }

                override fun onStopDiscoveryFailed(type: String, errorCode: Int) {
                    Log.w(TAG, "Stop discovery failed ($type): $errorCode")
                }
            }
            discoveryListener = listener
            runCatching {
                nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure {
                Log.e(TAG, "discoverServices failed ($serviceType)", it)
                discoveryListener = null
            }
        }
    }

    fun stop() {
        val listener: NsdManager.DiscoveryListener?
        synchronized(lock) {
            listener = discoveryListener
            discoveryListener = null
            pendingQueue.clear()
            resolving = false
            _endpoints.value = emptyList()
        }
        if (listener != null) {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
    }

    private fun enqueueResolve(item: PendingResolve) {
        synchronized(lock) {
            if (discoveryListener == null) return
            pendingQueue.addLast(item)
            if (!resolving) {
                startNextResolveLocked()
            }
        }
    }

    private fun startNextResolveLocked() {
        if (discoveryListener == null) {
            resolving = false
            pendingQueue.clear()
            return
        }
        val next = pendingQueue.removeFirstOrNull()
        if (next == null) {
            resolving = false
            return
        }
        resolving = true
        @Suppress("DEPRECATION")
        nsdManager.resolveService(next.serviceInfo, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Resolve failed ($serviceType, ${info.serviceName}): code=$errorCode")
                if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE && next.retriesLeft > 0) {
                    mainHandler.postDelayed({
                        synchronized(lock) {
                            resolving = false
                            if (discoveryListener != null) {
                                pendingQueue.addLast(next.copy(retriesLeft = next.retriesLeft - 1))
                                startNextResolveLocked()
                            }
                        }
                    }, 300L)
                } else {
                    synchronized(lock) {
                        startNextResolveLocked()
                    }
                }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                handleResolved(info)
                synchronized(lock) {
                    startNextResolveLocked()
                }
            }
        })
    }

    private fun handleResolved(info: NsdServiceInfo) {
        @Suppress("DEPRECATION")
        val addr = info.host ?: return
        if (addr !is Inet4Address) {
            Log.d(TAG, "Ignoring non-IPv4 resolved service ($serviceType): ${addr.hostAddress}")
            return
        }
        val host = addr.hostAddress ?: return
        val port = info.port
        if (port <= 0) return

        val localIps = collectLocalIps()
        val isLocal = host in localIps
        Log.i(TAG, "Resolved ($serviceType): $host:$port (${info.serviceName}) filteredAsLocal=$isLocal")
        if (isLocal) return

        synchronized(lock) {
            val current = _endpoints.value.filterNot {
                it.serviceName == info.serviceName || (it.host == host && it.port == port)
            }
            _endpoints.value = current + AdbEndpoint(info.serviceName, host, port)
        }
    }

    private fun collectLocalIps(): Set<String> {
        val ips = mutableSetOf<String>()
        runCatching {
            for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (addr in Collections.list(ni.inetAddresses)) {
                    addr.hostAddress?.substringBefore('%')?.let { ips += it }
                }
            }
        }
        return ips
    }

    companion object {
        private const val TAG = "KTV-Nsd"
    }
}
