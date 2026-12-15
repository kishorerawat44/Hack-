package com.wifisentinel.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.wifisentinel.app.domain.DiagnosticResult
import com.wifisentinel.app.domain.NetworkRepository
import com.wifisentinel.app.domain.NetworkSnapshot
import com.wifisentinel.app.domain.VisibleService
import com.wifisentinel.app.domain.WifiObservation
import com.wifisentinel.app.domain.WifiSecurity
import com.wifisentinel.app.domain.channelForFrequency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class AndroidNetworkRepository(context: Context) : NetworkRepository {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val discoveryListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val foundServices = ConcurrentHashMap<String, VisibleService>()
    @Volatile private var discoveryUpdate: ((List<VisibleService>, String) -> Unit)? = null
    @Volatile private var isDiscovering = false

    override fun snapshot(): NetworkSnapshot {
        val network = connectivity.activeNetwork ?: return NetworkSnapshot()
        val capabilities = connectivity.getNetworkCapabilities(network)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            return NetworkSnapshot(connected = false)
        }
        val hasLocation = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val locationEnabled = try {
            app.getSystemService(LocationManager::class.java)?.isLocationEnabled == true
        } catch (_: Exception) { false }
        val detailsAllowed = hasLocation && locationEnabled
        val info = try { wifi.connectionInfo } catch (_: SecurityException) { null }
        val rawSsid = if (detailsAllowed) info?.ssid?.removeSurrounding("\"", "\"") else null
        val ssid = rawSsid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "SSID unavailable"
        val security = readSecurity(info?.bssid, detailsAllowed)
        val properties = connectivity.getLinkProperties(network)
        val localIp = properties?.linkAddresses
            ?.mapNotNull { it.address.takeIf { address -> !address.isLoopbackAddress && !address.isLinkLocalAddress }?.hostAddress }
            ?.firstOrNull { it.contains(':').not() }
            ?: properties?.linkAddresses?.firstOrNull { !it.address.isLoopbackAddress }?.address?.hostAddress
            ?: "—"
        val gateway = properties?.routes?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress ?: "—"
        val rssi = info?.rssi?.takeIf { it in -100..0 }
        val level = rssi?.let { ((it + 100) * 2).coerceIn(0, 100) }
        return NetworkSnapshot(
            connected = true,
            ssid = ssid,
            localIp = localIp,
            gatewayIp = gateway,
            security = security.first,
            securityLabel = security.second,
            signalDbm = rssi,
            signalPercent = level,
            linkSpeedMbps = info?.linkSpeed?.takeIf { it > 0 },
            networkValidated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            permissionRequired = !detailsAllowed || ssid == "SSID unavailable"
        )
    }

    @Suppress("DEPRECATION")
    override fun requestWifiScan(): Boolean = try {
        wifi.startScan()
    } catch (_: SecurityException) { false } catch (_: Exception) { false }

    @Suppress("DEPRECATION")
    override fun wifiScanResults(): List<WifiObservation> = try {
        val nowMicros = SystemClock.elapsedRealtimeNanos() / 1_000
        wifi.scanResults.map { result ->
            val security = parseCapabilities(result.capabilities.orEmpty())
            val ssid = result.SSID?.takeIf { it.isNotBlank() } ?: "Hidden / unavailable SSID"
            val bssid = result.BSSID?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
            WifiObservation(
                ssid = ssid,
                bssid = bssid,
                rssiDbm = result.level,
                frequencyMhz = result.frequency,
                channel = channelForFrequency(result.frequency),
                security = security.first,
                securityLabel = security.second,
                ageSeconds = ((nowMicros - result.timestamp).coerceAtLeast(0) / 1_000_000).coerceAtLeast(0)
            )
        }.sortedByDescending { it.rssiDbm }
    } catch (_: SecurityException) { emptyList() } catch (_: Exception) { emptyList() }

    @Suppress("DEPRECATION")
    private fun parseCapabilities(capabilities: String): Pair<WifiSecurity, String> {
        val c = capabilities.uppercase(Locale.ROOT)
        return when {
            c.contains("SAE") || c.contains("WPA3") -> WifiSecurity.WPA3 to "WPA3"
            c.contains("OWE") -> WifiSecurity.OWE to "Enhanced Open (OWE)"
            c.contains("WEP") -> WifiSecurity.WEP to "WEP"
            c.contains("WPA2") -> WifiSecurity.WPA2 to "WPA2"
            c.contains("WPA") -> WifiSecurity.WPA1 to "WPA (legacy)"
            c.isNotBlank() -> WifiSecurity.OPEN to "Open"
            else -> WifiSecurity.UNKNOWN to WifiSecurity.UNKNOWN.label
        }
    }

    @Suppress("DEPRECATION")
    private fun readSecurity(bssid: String?, allowScanResults: Boolean): Pair<WifiSecurity, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val type = try { wifi.connectionInfo.currentSecurityType } catch (_: Exception) { -1 }
            val fromPlatform = when (type) {
                0 -> WifiSecurity.OPEN to "Open"
                1 -> WifiSecurity.WEP to "WEP"
                2 -> WifiSecurity.WPA2 to "WPA2-Personal (PSK)"
                3 -> WifiSecurity.WPA2 to "WPA2-Enterprise (EAP)"
                4 -> WifiSecurity.WPA3 to "WPA3-Personal (SAE)"
                5 -> WifiSecurity.WPA3 to "WPA3-Enterprise"
                6 -> WifiSecurity.OWE to "Enhanced Open (OWE)"
                7 -> WifiSecurity.WPA3 to "WPA3-Enterprise 192-bit"
                else -> null
            }
            if (fromPlatform != null) return fromPlatform
        }
        if (allowScanResults && !bssid.isNullOrBlank()) {
            val caps = try { wifi.scanResults.firstOrNull { it.BSSID.equals(bssid, ignoreCase = true) }?.capabilities.orEmpty() }
            catch (_: Exception) { "" }
            if (caps.isNotBlank()) {
                val parsed = parseCapabilities(caps)
                return parsed.first to "${parsed.second} (from Android scan cache)"
            }
        }
        return WifiSecurity.UNKNOWN to WifiSecurity.UNKNOWN.label
    }

    override suspend fun checkConnectivity(): DiagnosticResult = withContext(Dispatchers.IO) {
        val network = connectivity.activeNetwork
            ?: return@withContext DiagnosticResult(false, "No active network", "Connect to a network before running this check.")
        val caps = connectivity.getNetworkCapabilities(network)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            return@withContext DiagnosticResult(false, "Wi-Fi is not connected", "This check only reports diagnostics for the currently connected Wi-Fi network.")
        }
        return@withContext try {
            val start = SystemClock.elapsedRealtimeNanos()
            // A single ordinary DNS lookup is used as a low-impact reachability and response-time check.
            val addresses = network.getAllByName("example.com")
            val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
            if (addresses.isNotEmpty()) {
                DiagnosticResult(true, "Internet DNS reachable", "One DNS lookup succeeded. Timing is approximate and can vary with caching and your provider.", elapsed)
            } else {
                DiagnosticResult(false, "DNS lookup returned no addresses", "Check your router's internet connection or DNS settings.", elapsed)
            }
        } catch (e: Exception) {
            DiagnosticResult(false, "Internet DNS check failed", "The network did not resolve the test hostname. This may be a captive portal, outage, or DNS restriction.")
        }
    }

    override fun startServiceDiscovery(onUpdate: (List<VisibleService>, String) -> Unit) {
        stopServiceDiscovery()
        foundServices.clear()
        discoveryUpdate = onUpdate
        isDiscovering = true
        onUpdate(emptyList(), "Browsing advertised local services (mDNS/NSD). No ports are scanned.")
        val types = listOf("_http._tcp.", "_ipp._tcp.", "_googlecast._tcp.", "_airplay._tcp.")
        types.forEach { type ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!isDiscovering) return
                    try {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                if (!isDiscovering) return
                                val host = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull()?.hostAddress else info.host?.hostAddress
                                val item = VisibleService(
                                    name = info.serviceName,
                                    type = info.serviceType.trimEnd('.'),
                                    host = host,
                                    port = info.port.takeIf { it > 0 }
                                )
                                foundServices["${item.name}|${item.type}"] = item
                                discoveryUpdate?.invoke(foundServices.values.sortedBy { it.name }, "Discovery is limited to services that advertise themselves on this LAN.")
                            }
                        })
                    } catch (_: Exception) { Unit }
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    foundServices.entries.removeIf { it.value.name == serviceInfo.serviceName && it.value.type == serviceInfo.serviceType.trimEnd('.') }
                    discoveryUpdate?.invoke(foundServices.values.sortedBy { it.name }, "A previously advertised service is no longer visible.")
                }
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    discoveryUpdate?.invoke(foundServices.values.sortedBy { it.name }, "Android could not start $serviceType discovery (platform error $errorCode). Results may be unavailable.")
                    try { nsd.stopServiceDiscovery(this) } catch (_: Exception) { }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    discoveryUpdate?.invoke(foundServices.values.sortedBy { it.name }, "Android could not cleanly stop $serviceType discovery (platform error $errorCode).")
                    try { nsd.stopServiceDiscovery(this) } catch (_: Exception) { }
                }
            }
            synchronized(discoveryListeners) { discoveryListeners += listener }
            try { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
            catch (_: Exception) { synchronized(discoveryListeners) { discoveryListeners.remove(listener) } }
        }
    }

    override fun stopServiceDiscovery() {
        isDiscovering = false
        synchronized(discoveryListeners) {
            discoveryListeners.forEach { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) { } }
            discoveryListeners.clear()
        }
        discoveryUpdate = null
    }
}
