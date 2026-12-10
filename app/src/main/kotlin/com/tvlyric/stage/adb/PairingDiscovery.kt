package com.tvlyric.stage.adb

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class DiscoveredPairing(
    val serviceName: String,
    val host: String,
    val port: Int
)

class PairingDiscovery(context: Context) {
    private val discovery = AdbServiceDiscovery(context, SERVICE_TYPE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val discovered: StateFlow<DiscoveredPairing?> = discovery.endpoints
        .map { list ->
            list.firstOrNull()?.let { DiscoveredPairing(it.serviceName, it.host, it.port) }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    fun start() = discovery.start()

    fun stop() = discovery.stop()

    companion object {
        private const val SERVICE_TYPE = "_adb-tls-pairing._tcp"
    }
}
