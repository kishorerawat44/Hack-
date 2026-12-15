package com.wifisentinel.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifisentinel.app.data.AndroidNetworkRepository
import com.wifisentinel.app.domain.Assessment
import com.wifisentinel.app.domain.AuditRecord
import com.wifisentinel.app.domain.DiagnosticResult
import com.wifisentinel.app.domain.NetworkSnapshot
import com.wifisentinel.app.domain.VisibleService
import com.wifisentinel.app.domain.WifiObservation
import com.wifisentinel.app.domain.assessNetwork
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

 data class SentinelUiState(
    val network: NetworkSnapshot = NetworkSnapshot(),
    val assessment: Assessment = assessNetwork(NetworkSnapshot()),
    val observations: List<WifiObservation> = emptyList(),
    val wifiScanRunning: Boolean = false,
    val wifiScanMessage: String = "Android may throttle scans. Results are shown only when the platform provides them.",
    val diagnostic: DiagnosticResult? = null,
    val diagnosticRunning: Boolean = false,
    val services: List<VisibleService> = emptyList(),
    val discoveryRunning: Boolean = false,
    val discoveryMessage: String = "Discovery is opt-in. Only inspect networks you are authorized to assess.",
    val auditHistory: List<AuditRecord> = emptyList(),
    val reportText: String? = null,
    val reportSavedAs: String? = null,
    val reportMessage: String? = null
)

class SentinelViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AndroidNetworkRepository(application)
    private val _state = MutableStateFlow(SentinelUiState())
    private var discoveryTimeout: Job? = null
    val state: StateFlow<SentinelUiState> = _state.asStateFlow()

    init {
        refresh()
        _state.value = _state.value.copy(observations = repository.wifiScanResults())
    }

    fun refresh() {
        val snapshot = repository.snapshot()
        _state.value = _state.value.copy(network = snapshot, assessment = assessNetwork(snapshot))
    }

    fun scanWifi() {
        if (_state.value.wifiScanRunning) return
        _state.value = _state.value.copy(wifiScanRunning = true, wifiScanMessage = "Requesting Android Wi-Fi scan…")
        viewModelScope.launch {
            val started = repository.requestWifiScan()
            var observations = repository.wifiScanResults()
            if (started) {
                for (attempt in 0 until 6) {
                    if (observations.any { it.ageSeconds < 10 }) break
                    delay(1_500)
                    observations = repository.wifiScanResults()
                }
            }
            val recent = observations.any { it.ageSeconds < 20 }
            val message = when {
                observations.isEmpty() -> "No scan results available. Check Wi-Fi, location services, and permissions; some devices expose no results."
                !started -> "Android declined or throttled a fresh scan. Showing platform-cached results only."
                recent -> "Results read from Android scan cache; ages are shown per access point. A recent timestamp does not guarantee a new scan completed."
                else -> "Scan request was accepted, but Android did not provide clearly fresh results. Showing cached results with their reported ages."
            }
            _state.value = _state.value.copy(wifiScanRunning = false, observations = observations, wifiScanMessage = message)
        }
    }

    fun runAudit() {
        refresh()
        val current = _state.value
        val severity = when {
            !current.network.connected -> "NO CONNECTION"
            current.network.security == com.wifisentinel.app.domain.WifiSecurity.WEP || current.network.security == com.wifisentinel.app.domain.WifiSecurity.OPEN -> "HIGH"
            current.network.security == com.wifisentinel.app.domain.WifiSecurity.UNKNOWN -> "LIMITED DATA"
            current.assessment.score < 70 -> "REVIEW"
            else -> "BASELINE OK"
        }
        val record = AuditRecord("Local configuration review", current.assessment.score, severity, DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.now()))
        _state.value = _state.value.copy(auditHistory = (listOf(record) + current.auditHistory).take(12))
    }

    fun checkConnectivity() {
        if (_state.value.diagnosticRunning) return
        _state.value = _state.value.copy(diagnosticRunning = true, diagnostic = null)
        viewModelScope.launch {
            val result = try { repository.checkConnectivity() } catch (_: Exception) {
                DiagnosticResult(false, "Connectivity check unavailable", "Android or this network blocked the DNS lookup.")
            }
            _state.value = _state.value.copy(diagnosticRunning = false, diagnostic = result)
        }
    }

    fun startDiscovery() {
        if (_state.value.discoveryRunning || !_state.value.network.connected) return
        discoveryTimeout?.cancel()
        _state.value = _state.value.copy(discoveryRunning = true, services = emptyList(), discoveryMessage = "Starting bounded local service browse…")
        repository.startServiceDiscovery { services, message ->
            _state.value = _state.value.copy(services = services, discoveryMessage = message)
        }
        discoveryTimeout = viewModelScope.launch {
            delay(20_000)
            discoveryTimeout = null
            stopDiscovery("Discovery stopped after 20 seconds.")
        }
    }

    fun stopDiscovery(message: String = "Discovery stopped.") {
        discoveryTimeout?.cancel()
        discoveryTimeout = null
        repository.stopServiceDiscovery()
        _state.value = _state.value.copy(discoveryRunning = false, discoveryMessage = message)
    }

    fun generateReport(): String {
        refresh()
        val current = _state.value
        val date = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z").withZone(ZoneId.systemDefault()).format(Instant.now())
        val text = buildString {
            appendLine("WIFI SENTINEL — LOCAL WI-FI SECURITY ASSESSMENT")
            appendLine("Generated locally: $date")
            appendLine("\nNETWORK CONFIGURATION")
            appendLine("Connected: ${if (current.network.connected) "Yes" else "No"}")
            appendLine("SSID: ${current.network.ssid}")
            appendLine("Local IP: ${current.network.localIp}")
            appendLine("Gateway: ${current.network.gatewayIp}")
            appendLine("Wi-Fi security: ${current.network.securityLabel}")
            appendLine("Signal: ${current.network.signalDbm?.let { "$it dBm / ${current.network.signalPercent}%" } ?: "Unavailable"}")
            appendLine("\nOBSERVED ACCESS POINTS — Android scan cache")
            if (current.observations.isEmpty()) appendLine("No scan results available.")
            current.observations.forEach { appendLine("${it.ssid}, BSSID ${it.bssid ?: "unavailable"}, ${it.rssiDbm} dBm, ${it.frequencyMhz} MHz, channel ${it.channel ?: "?"}, ${it.securityLabel}, age ${it.ageSeconds}s") }
            appendLine("\nSECURITY ASSESSMENT")
            appendLine("Score: ${current.assessment.score}/100 — ${current.assessment.title}")
            appendLine("Risk summary: ${riskLevel(current.network, current.assessment.score)}")
            appendLine(current.assessment.explanation)
            appendLine("Findings:")
            current.assessment.findings.forEach { appendLine("• $it") }
            appendLine("Recommendations:")
            current.assessment.recommendations.forEach { appendLine("• $it") }
            appendLine("\nLOCAL ADVERTISED SERVICES — no port scan performed")
            if (current.services.isEmpty()) appendLine("No services discovered in this session.")
            current.services.forEach { appendLine("${it.name} | ${it.type} | ${it.host ?: "host unavailable"} | port ${it.port ?: "unavailable"}") }
            appendLine("\nASSESSMENT LIMITATIONS")
            appendLine("WPS status, guest-network isolation, router administrator defaults, router firmware, and silent network clients are not verifiable through these standard Android APIs. No MAC addresses are inferred. A scan cache may be stale or incomplete. Advertised services are not proof of vulnerabilities. Scores are heuristic and are not a penetration test.")
        }
        return try {
            val fileName = "wifi-sentinel-assessment.txt"
            File(getApplication<Application>().filesDir, fileName).writeText(text)
            _state.value = _state.value.copy(reportText = text, reportSavedAs = "Private app storage · $fileName", reportMessage = "Report generated on this device.")
            text
        } catch (_: Exception) {
            _state.value = _state.value.copy(reportText = text, reportSavedAs = null, reportMessage = "Report is available in memory, but could not be saved locally.")
            text
        }
    }

    fun reportCsv(): String {
        val current = _state.value
        val rows = mutableListOf<List<String>>()
        rows += listOf("Section", "Name", "Value", "Details")
        rows += listOf("Network", "SSID", current.network.ssid, "")
        rows += listOf("Network", "Local IP", current.network.localIp, "")
        rows += listOf("Network", "Gateway", current.network.gatewayIp, "")
        rows += listOf("Network", "Wi-Fi security", current.network.securityLabel, "")
        rows += listOf("Assessment", "Score", "${current.assessment.score}/100", current.assessment.title)
        rows += listOf("Assessment", "Risk summary", riskLevel(current.network, current.assessment.score), "Heuristic, based on Android-reported security mode")
        current.assessment.findings.forEach { rows += listOf("Finding", "Observation", it, "") }
        current.assessment.recommendations.forEach { rows += listOf("Recommendation", "Action", it, "") }
        current.observations.forEach { rows += listOf("Wi-Fi scan cache", it.ssid, it.bssid ?: "Unavailable", "${it.rssiDbm} dBm; ${it.frequencyMhz} MHz; channel ${it.channel ?: "?"}; ${it.securityLabel}; age ${it.ageSeconds}s") }
        current.services.forEach { rows += listOf("Advertised service", it.name, it.host ?: "Unavailable", "${it.type}; port ${it.port ?: "Unavailable"}") }
        rows += listOf("Limitation", "Router settings", "Unverified", "WPS, guest isolation, firmware and admin defaults are not exposed by these Android APIs.")
        return rows.joinToString("\r\n") { row -> row.joinToString(",") { csvCell(it) } }
    }

    private fun riskLevel(network: NetworkSnapshot, score: Int): String = when {
        !network.connected -> "NOT ASSESSED — no Wi-Fi connection"
        network.security == com.wifisentinel.app.domain.WifiSecurity.OPEN || network.security == com.wifisentinel.app.domain.WifiSecurity.WEP -> "HIGH — reported open/outdated security"
        network.security == com.wifisentinel.app.domain.WifiSecurity.WPA1 -> "ELEVATED — legacy security reported"
        network.security == com.wifisentinel.app.domain.WifiSecurity.UNKNOWN -> "LIMITED DATA — security mode unavailable"
        score < 70 -> "REVIEW — reported configuration needs attention"
        else -> "BASELINE — reported mode appears modern; router-side settings unverified"
    }

    private fun csvCell(value: String): String {
        // Prevent spreadsheet formula interpretation of untrusted SSIDs/service names.
        val startsWithFormula = value.trimStart().firstOrNull()?.let { it in setOf('=', '+', '-', '@') } == true
        val safe = if (startsWithFormula) "'$value" else value
        return "\"${safe.replace("\"", "\"\"")}\""
    }

    override fun onCleared() {
        repository.stopServiceDiscovery()
        super.onCleared()
    }
}
