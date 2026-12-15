package com.wifisentinel.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.wifisentinel.app.domain.Assessment
import com.wifisentinel.app.domain.WifiObservation
import com.wifisentinel.app.domain.WifiSecurity
import com.wifisentinel.app.domain.estimatePasswordStrength
import com.wifisentinel.app.domain.generateCandidatePassword
import com.wifisentinel.app.ui.SentinelUiState
import com.wifisentinel.app.ui.SentinelViewModel
import com.wifisentinel.app.ui.theme.SentinelTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

private val Mint = Color(0xFF48E1B3)
private val Muted = Color(0xFFA3B7B8)
private val CardBg = Color(0xFF17262D)
private val Raised = Color(0xFF20343B)
private val Amber = Color(0xFFFFC56E)
private val Coral = Color(0xFFFF8F83)

class MainActivity : ComponentActivity() {
    private val sentinelViewModel: SentinelViewModel by viewModels()
    private val permissionRevision = mutableIntStateOf(0)
    private var pendingBytes: ByteArray? = null
    private val csvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> finishExport(uri) }
    private val pdfLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> finishExport(uri) }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionRevision.intValue++
        sentinelViewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            // Observe permission changes so the scanner buttons and guidance update immediately after Android dialogs/settings.
            permissionRevision.intValue
            SentinelTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SentinelApp(
                        viewModel = sentinelViewModel,
                        canReadWifi = canReadWifiDetails(),
                        canScanWifi = canScanWifi(),
                        onRequestPermissions = { requestWifiPermissions() },
                        onRefreshPermissions = { permissionRevision.intValue++ },
                        onExportCsv = { text -> pendingBytes = text.toByteArray(Charsets.UTF_8); csvLauncher.launch("wifi-sentinel-report.csv") },
                        onExportPdf = { text ->
                            try {
                                pendingBytes = pdfBytes(text)
                                pdfLauncher.launch("wifi-sentinel-report.pdf")
                            } catch (_: Exception) {
                                pendingBytes = null
                                Toast.makeText(this, "Could not create the PDF report", Toast.LENGTH_LONG).show()
                            }
                        },
                        onShare = { text -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "WiFi Sentinel local security assessment"); putExtra(Intent.EXTRA_TEXT, text)
                        }, "Share assessment")) }
                    )
                }
            }
        }
    }

    private fun canReadWifiDetails() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun canScanWifi() = canReadWifiDetails() && (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED)
    private fun requestWifiPermissions() {
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.NEARBY_WIFI_DEVICES
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun finishExport(uri: Uri?) {
        val bytes = pendingBytes
        pendingBytes = null
        if (uri == null || bytes == null) return
        try {
            val output = contentResolver.openOutputStream(uri) ?: throw java.io.IOException("Destination could not be opened")
            output.use { it.write(bytes) }
            Toast.makeText(this, "Report exported", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Could not write the selected file", Toast.LENGTH_LONG).show()
        }
    }
}

private fun pdfBytes(text: String): ByteArray {
    val document = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(33, 48, 55); textSize = 10f }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(18, 91, 73); textSize = 15f; typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) }
    val lines = mutableListOf<String>()
    text.lines().forEach { line ->
        if (line.length <= 92) lines += line
        else line.chunked(92).forEach { lines += it }
    }
    val pages = lines.chunked(48).ifEmpty { listOf(listOf("WiFi Sentinel report")) }
    pages.forEachIndexed { pageIndex, pageLines ->
        val info = PdfDocument.PageInfo.Builder(612, 792, pageIndex + 1).create()
        val page = document.startPage(info)
        page.canvas.drawColor(android.graphics.Color.WHITE)
        page.canvas.drawText("WIFI SENTINEL  /  LOCAL SECURITY REPORT", 42f, 45f, titlePaint)
        var y = 77f
        pageLines.forEach { line -> page.canvas.drawText(line.take(110), 42f, y, paint); y += 14f }
        page.canvas.drawText("Page ${pageIndex + 1} of ${pages.size} · Generated on-device", 42f, 760f, paint)
        document.finishPage(page)
    }
    val output = ByteArrayOutputStream()
    document.writeTo(output)
    document.close()
    return output.toByteArray()
}

private enum class SentinelSection(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    DASHBOARD("Dashboard", Icons.Filled.Assessment), SCANNER("Wi-Fi Scanner", Icons.Filled.Wifi),
    DISCOVERY("Network Discovery", Icons.Filled.Devices), AUDIT("Security Audit", Icons.Filled.Security),
    LAB("Attack Simulator", Icons.Filled.School), PASSWORD("Password Analyzer", Icons.Filled.Lock),
    REPORTS("Reports", Icons.Filled.Description), SETTINGS("Settings", Icons.Filled.Settings)
}

@Composable
private fun SentinelApp(
    viewModel: SentinelViewModel,
    canReadWifi: Boolean,
    canScanWifi: Boolean,
    onRequestPermissions: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onExportCsv: (String) -> Unit,
    onExportPdf: (String) -> Unit,
    onShare: (String) -> Unit
) {
    val state by viewModel.state.collectAsState()
    var section by remember { mutableStateOf(SentinelSection.DASHBOARD) }
    var candidate by remember { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
                onRefreshPermissions()
            }
            if (event == Lifecycle.Event.ON_STOP) {
                candidate = ""
                viewModel.stopDiscovery("Browse stopped when app left foreground.")
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); candidate = "" }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().padding(top = 10.dp)
        ) {
            Header(viewModel::refresh)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SentinelSection.entries.forEach { item ->
                    FilterChip(selected = section == item, onClick = { section = item }, label = { Text(item.title, maxLines = 1) }, leadingIcon = { Icon(item.icon, null, Modifier.size(16.dp)) })
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                when (section) {
                    SentinelSection.DASHBOARD -> DashboardScreen(state, canReadWifi, canScanWifi, onRequestPermissions, viewModel::scanWifi, viewModel::runAudit, viewModel::checkConnectivity, viewModel::startDiscovery, viewModel::stopDiscovery, { section = SentinelSection.AUDIT }, { section = SentinelSection.REPORTS })
                    SentinelSection.SCANNER -> ScannerScreen(state, canScanWifi, onRequestPermissions, viewModel::scanWifi)
                    SentinelSection.DISCOVERY -> DiscoveryScreen(state, viewModel::checkConnectivity, viewModel::startDiscovery, viewModel::stopDiscovery)
                    SentinelSection.AUDIT -> AuditScreen(state, viewModel::runAudit)
                    SentinelSection.LAB -> SimulatorScreen()
                    SentinelSection.PASSWORD -> PasswordScreen(candidate, { candidate = it })
                    SentinelSection.REPORTS -> ReportsScreen(state, viewModel::generateReport, viewModel::reportCsv, onExportCsv, onExportPdf, onShare)
                    SentinelSection.SETTINGS -> SettingsScreen(canReadWifi, canScanWifi, onRequestPermissions, { viewModel.generateReport() })
                }
                Footer()
            }
        }
    }
}

@Composable
private fun Header(onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF173A35)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Shield, null, tint = Mint, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("WIFI SENTINEL", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
            Text("CYBERSECURITY RESEARCH LAB", style = MaterialTheme.typography.labelSmall, color = Muted, letterSpacing = .9.sp)
        }
        IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Refresh device network information", tint = Muted) }
    }
}

@Composable
private fun DashboardScreen(
    state: SentinelUiState, canRead: Boolean, canScan: Boolean, request: () -> Unit,
    scan: () -> Unit, audit: () -> Unit, check: () -> Unit, discover: () -> Unit, stop: () -> Unit,
    goAudit: () -> Unit, goReports: () -> Unit
) {
    HeroCard(state)
    if (!canRead) PermissionCard(request)
    SectionTitle("LIVE NETWORK", "Android-reported connection details")
    NetworkCard(state, canRead)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("Access points", state.observations.size.toString(), Icons.Filled.Wifi, Modifier.weight(1f))
        MetricCard("Services", state.services.size.toString(), Icons.Filled.Devices, Modifier.weight(1f))
        MetricCard("Audits", state.auditHistory.size.toString(), Icons.Filled.Assessment, Modifier.weight(1f))
    }
    SectionTitle("QUICK ACTIONS", "Each check is opt-in")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = scan, enabled = canScan && !state.wifiScanRunning, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
            if (state.wifiScanRunning) CircularProgressIndicator(Modifier.size(16.dp), color = Color(0xFF08251D), strokeWidth = 2.dp) else Icon(Icons.Filled.WifiFind, null, Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp)); Text("Scan")
        }
        OutlinedButton(onClick = audit, modifier = Modifier.weight(1f)) { Icon(Icons.Filled.Security, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("Audit") }
        OutlinedButton(onClick = check, modifier = Modifier.weight(1f), enabled = !state.diagnosticRunning) { Icon(Icons.Filled.NetworkCheck, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("Check") }
    }
    if (!canScan) Text("Wi-Fi scan requires runtime permission. Android can also throttle scan requests.", style = MaterialTheme.typography.bodySmall, color = Muted)
    state.diagnostic?.let { DiagnosticCard(it.passed, it.summary, it.detail, it.latencyMs) }
    SectionTitle("LAST SECURITY REVIEWS", "Session history · held in memory")
    if (state.auditHistory.isEmpty()) InfoCard("No local assessment has been run this session. Run Security Audit to add an entry; Android and router limitations are shown explicitly.")
    else state.auditHistory.take(4).forEach { AuditRow(it.title, it.score, it.severity, it.timestamp) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = goAudit, modifier = Modifier.weight(1f)) { Text("Open full audit") }
        OutlinedButton(onClick = goReports, modifier = Modifier.weight(1f)) { Text("Create report") }
    }
    if (state.discoveryRunning) DiscoveryCard(state, check, discover, stop)
}

@Composable
private fun HeroCard(state: SentinelUiState) {
    val score = state.assessment.score
    val animated by animateFloatAsState(score / 100f, label = "security-score")
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF15352F))) {
        Column(Modifier.fillMaxWidth().padding(19.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Security, null, tint = Mint, modifier = Modifier.size(23.dp))
                Spacer(Modifier.width(9.dp))
                Text("SECURITY POSTURE", color = Color(0xFFB9D6CD), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.1.sp)
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(CircleShape).background(if (state.network.connected) Color(0xFF255044) else Color(0xFF4A3833)).padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(if (state.network.connected) "● CONNECTED" else "● OFFLINE", style = MaterialTheme.typography.labelSmall, color = if (state.network.connected) Mint else Amber)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(if (state.network.connected) state.network.ssid else "No Wi-Fi connected", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(82.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawArc(Color(0xFF36534C), -90f, 360f, false, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
                        drawArc(Mint, -90f, 360f * animated, false, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$score", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text("/ 100", style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.assessment.title, style = MaterialTheme.typography.titleMedium, color = Mint, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(state.assessment.explanation, style = MaterialTheme.typography.bodySmall, color = Color(0xFFBDCFCA))
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Reported configuration heuristic · router controls are not remotely verified", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB9D6CD))
        }
    }
}

@Composable
private fun PermissionCard(onRequest: () -> Unit) {
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF2B382F))) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Filled.Info, null, tint = Amber); Spacer(Modifier.width(8.dp)); Text("Android permission needed", fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(6.dp))
            Text("Wi-Fi names and scan results are protected by Android permissions. WiFi Sentinel reads no GPS or location history; details may still be withheld by system settings.", style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRequest) { Text("Request Wi-Fi permissions") }
        }
    }
}

@Composable
private fun NetworkCard(state: SentinelUiState, canRead: Boolean) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 5.dp)) {
            DataRow(Icons.Filled.Wifi, "SSID", if (!canRead && state.network.connected) "Permission required" else state.network.ssid)
            Divider(color = Raised)
            DataRow(Icons.Filled.Router, "Local IP", state.network.localIp)
            Divider(color = Raised)
            DataRow(Icons.Filled.NetworkCheck, "Gateway", state.network.gatewayIp)
            Divider(color = Raised)
            DataRow(Icons.Filled.Lock, "Security", state.network.securityLabel, state.network.security in listOf(WifiSecurity.WPA2, WifiSecurity.WPA3))
            Divider(color = Raised)
            DataRow(Icons.Filled.SignalCellularAlt, "Signal", state.network.signalDbm?.let { "$it dBm  ·  ${state.network.signalPercent}%" } ?: "Unavailable")
        }
    }
}

@Composable
private fun DataRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, positive: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Mint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
        Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, color = if (positive) Mint else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun MetricCard(label: String, count: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = Mint, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(6.dp)); Text(label, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1) }
            Spacer(Modifier.height(5.dp)); Text(count, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ScannerScreen(state: SentinelUiState, canScan: Boolean, request: () -> Unit, scan: () -> Unit) {
    SectionTitle("WI-FI SCANNER", "Android scan cache · read-only inspection")
    InfoCard("Shows access points Android makes available to this app. SSID/BSSID, signal, channel and security may be withheld by permissions, location settings, hardware, or OS scan throttling. Results can be cached and are not guaranteed to be live.")
    if (!canScan) Button(onClick = request, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) { Text("Grant Android Wi-Fi permissions") }
    Button(onClick = scan, enabled = canScan && !state.wifiScanRunning, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
        if (state.wifiScanRunning) CircularProgressIndicator(Modifier.size(17.dp), color = Color(0xFF08251D), strokeWidth = 2.dp) else Icon(Icons.Filled.WifiFind, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp)); Text(if (state.wifiScanRunning) "Waiting for Android…" else "Request Wi-Fi scan")
    }
    Text(state.wifiScanMessage, style = MaterialTheme.typography.bodySmall, color = Muted)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { SectionTitle("VISIBLE ACCESS POINTS", "${state.observations.size} cached record(s)"); Text("RSSI", color = Muted, style = MaterialTheme.typography.labelSmall) }
    if (state.observations.isEmpty()) InfoCard("No access-point results are currently available from Android. Check Wi-Fi, permission and system Location settings, then retry.")
    state.observations.forEachIndexed { index, entry -> AccessPointCard(index + 1, entry) }
}

@Composable
private fun AccessPointCard(index: Int, item: WifiObservation) {
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(29.dp).clip(RoundedCornerShape(9.dp)).background(Raised), contentAlignment = Alignment.Center) { Text(index.toString(), style = MaterialTheme.typography.labelMedium, color = Mint) }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.ssid, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(item.bssid ?: "BSSID unavailable", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${item.rssiDbm} dBm", color = signalColor(item.rssiDbm), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    Text("${item.ageSeconds}s old", color = Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Tag(item.securityLabel, if (item.security in listOf(WifiSecurity.OPEN, WifiSecurity.WEP, WifiSecurity.WPA1)) Coral else Mint)
                Tag("${item.frequencyMhz} MHz", Muted)
                Tag("Ch ${item.channel ?: "—"}", Muted)
            }
            Spacer(Modifier.height(10.dp))
            FrequencyBar(item.frequencyMhz, item.rssiDbm)
        }
    }
}

@Composable
private fun FrequencyBar(frequency: Int, rssi: Int) {
    val fraction = ((rssi + 100) / 65f).coerceIn(0.08f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(when { frequency < 3000 -> "2.4 GHz"; frequency < 5900 -> "5 GHz"; else -> "6 GHz" }, color = Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(58.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Raised)) { Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(CircleShape).background(signalColor(rssi))) }
    }
}

private fun signalColor(rssi: Int) = when { rssi > -55 -> Mint; rssi > -70 -> Amber; else -> Coral }

@Composable
private fun DiscoveryScreen(state: SentinelUiState, check: () -> Unit, discover: () -> Unit, stop: () -> Unit) {
    var authorizationDialog by remember { mutableStateOf(false) }
    SectionTitle("NETWORK DISCOVERY", "Visible local advertisements · bounded to 20 seconds")
    InfoCard("Android does not expose a general API to enumerate LAN clients or retrieve their MAC addresses. This screen only browses mDNS/DNS-SD services that choose to advertise. It does not sweep addresses, probe ports, or access devices.")
    state.network.connected.let { if (!it) WarningCard("Connect to Wi-Fi before starting authorized local service discovery.") }
    Button(onClick = check, enabled = !state.diagnosticRunning, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
        Icon(Icons.Filled.NetworkCheck, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Check internet DNS reachability")
    }
    state.diagnostic?.let { DiagnosticCard(it.passed, it.summary, it.detail, it.latencyMs) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("mDNS / NSD browse", fontWeight = FontWeight.SemiBold); Text("No IP range or port scan", color = Muted, style = MaterialTheme.typography.bodySmall) }
        if (state.discoveryRunning) OutlinedButton(onClick = stop) { Text("Stop") } else OutlinedButton(onClick = { authorizationDialog = true }, enabled = state.network.connected) { Text("Start 20s browse") }
    }
    Text(state.discoveryMessage, style = MaterialTheme.typography.bodySmall, color = Muted)
    if (state.services.isEmpty()) InfoCard(if (state.discoveryRunning) "Listening for locally advertised services. Results can be incomplete because devices often do not advertise." else "No services discovered in this session.")
    if (state.services.isNotEmpty()) InfoCard("${state.services.size} locally advertised service(s) were visible in this session. This is informational exposure inventory only—not a port scan or vulnerability finding. Confirm each service is expected in your router and device settings.")
    state.services.forEach { service -> ServiceCard(service.name, service.type, service.host, service.port) }
    if (authorizationDialog) AlertDialog(
        onDismissRequest = { authorizationDialog = false },
        title = { Text("Confirm authorization") },
        text = { Text("This will browse standard advertised services on the currently connected local network for up to 20 seconds. Start only on a network you own or are explicitly authorized to assess.") },
        confirmButton = { TextButton(onClick = { authorizationDialog = false; discover() }) { Text("I am authorized · Start") } },
        dismissButton = { TextButton(onClick = { authorizationDialog = false }) { Text("Cancel") } }, containerColor = CardBg
    )
}

@Composable
private fun ServiceCard(name: String, type: String, host: String?, port: Int?) {
    Card(shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Filled.Devices, null, tint = Mint); Spacer(Modifier.width(8.dp)); Text(name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)) }
            Spacer(Modifier.height(5.dp)); Text(type, style = MaterialTheme.typography.labelSmall, color = Muted)
            Text("IP ${host ?: "unavailable"}  ·  advertised port ${port ?: "unavailable"}", style = MaterialTheme.typography.bodySmall, color = Muted)
            Text("Advertisement only. Service is not contacted or validated.", style = MaterialTheme.typography.labelSmall, color = Amber)
        }
    }
}

@Composable
private fun AuditScreen(state: SentinelUiState, runAudit: () -> Unit) {
    SectionTitle("SECURITY AUDIT", "Evidence-based checks and explicit unknowns")
    HeroCard(state)
    Button(onClick = runAudit, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
        Icon(Icons.Filled.Security, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Run local configuration review")
    }
    Text("Assessment evaluates connection details exposed by Android. It does not connect to or query router administration interfaces.", style = MaterialTheme.typography.bodySmall, color = Muted)
    SectionTitle("OBSERVATIONS", "Security mode reported by the device")
    state.assessment.findings.forEach { finding -> FindingCard(finding, finding.contains("outdated", true) || finding.contains("no Wi-Fi link encryption", true)) }
    SectionTitle("ROUTER-SIDE CONTROLS", "Not verifiable from this Android connection")
    listOf(
        "WPS status · Review the router control panel and disable WPS if it is not needed.",
        "Default administrator password · Change it to a unique credential; this app cannot test it.",
        "Guest isolation · Verify guest clients cannot reach trusted devices in router settings.",
        "Firmware version · Check the router vendor's official support page and update process."
    ).forEach { FindingCard(it, false, "UNVERIFIED") }
    SectionTitle("RECOMMENDED ACTIONS", "Apply only to networks you administer")
    state.assessment.recommendations.forEachIndexed { i, text -> RecommendationCard(i + 1, text) }
    SectionTitle("RECENT AUDIT RUNS", "Session-only history")
    if (state.auditHistory.isEmpty()) InfoCard("No audit run yet.") else state.auditHistory.forEach { AuditRow(it.title, it.score, it.severity, it.timestamp) }
}

@Composable
private fun FindingCard(text: String, risk: Boolean, badge: String = if (risk) "REVIEW" else "INFO") {
    Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.Top) {
            Icon(if (risk) Icons.Filled.Info else Icons.Filled.CheckCircle, null, tint = if (risk) Amber else Mint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(9.dp)); Text(text, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f))
            Tag(badge, if (risk) Amber else Muted)
        }
    }
}

@Composable
private fun RecommendationCard(index: Int, text: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(CardBg).padding(13.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(0xFF204239)), contentAlignment = Alignment.Center) { Text(index.toString(), color = Mint, style = MaterialTheme.typography.labelSmall) }
        Spacer(Modifier.width(10.dp)); Text(text, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

private data class LabModule(val name: String, val concept: String, val mechanism: String, val stages: List<String>, val indicators: String, val defenses: String)
private val labModules = listOf(
    LabModule("WPA2 handshake", "A four-message exchange lets a client and access point confirm possession of key material without sending the passphrase itself.", "Captured handshake data can enable offline guesses if the passphrase is weak. This lab uses an invented, non-cryptographic storyboard only.", listOf("Client requests association", "AP and client exchange nonce values", "Both derive session key material", "Encrypted session begins"), "Unexpected AP identity changes, repeated reconnect prompts, and weak reused passphrases deserve review.", "Use a long unique passphrase, WPA2-AES or WPA3, and verify the genuine AP identity."),
    LabModule("Dictionary risk", "A dictionary attack tries candidate phrases from word lists against a verifier. It is a concept, not an action performed here.", "Offline guessing can run without router rate limits after captured authentication data. Candidate order and phrase predictability matter.", listOf("Attacker has hypothetical verifier data", "Common candidates are ranked", "Weak phrase appears early in a toy model", "Strong random phrase is not tested"), "Common passwords, seasonal suffixes, names, and reused credentials increase guessability.", "Use a unique random passphrase; never reuse credentials. This simulator does not accept a real network capture."),
    LabModule("Brute-force economics", "The search space grows with length and the number of possible symbols. Real resistance depends on KDF cost, hardware, and attacker budget.", "The bar below is qualitative. It does not calculate real cracking time or call an attack tool.", listOf("Choose a hypothetical candidate space", "Search space expands exponentially", "Offline verification changes the economics", "Long unique phrases increase uncertainty"), "Short phrases and predictable patterns are the main educational warning signs.", "Prefer at least 12–16 characters or several unrelated words; use unique, high-entropy choices."),
    LabModule("WPS design risk", "WPS push-button/PIN setup aims to simplify joining. PIN implementation weaknesses in some legacy devices historically enabled guessing risks.", "Actual router WPS state is not available through standard Android Wi-Fi APIs; this exercise is a configuration walkthrough only.", listOf("Router offers a setup shortcut", "Legacy PIN design can reduce effective search", "Router implementation varies", "No WPS request is sent in this lab"), "Unexpected setup prompts or an always-enabled convenience feature can merit an owner review.", "Disable WPS when not needed; use WPA2-AES/WPA3 and current router firmware."),
    LabModule("Evil Twin & rogue AP", "A rogue access point imitates a trusted network name. SSID similarity alone is not proof; clients can be deceived by lookalikes.", "This is a static storyboard. The app does not create an access point, capture credentials, or redirect traffic.", listOf("Lookalike network name appears", "User/device selects a network", "Fake captive portal may request secrets", "User disconnects and reports it"), "Unexpected captive portals, duplicate SSIDs, or certificate warnings can be indicators—not definitive proof.", "Avoid entering credentials in unexpected portals; verify with the network owner and use trusted encrypted services."),
    LabModule("Deauthentication concept", "Management frames help clients and access points coordinate. Unprotected legacy management frames could be abused to disrupt connections.", "No frames are transmitted by WiFi Sentinel. The simulation illustrates availability impact only.", listOf("Client is connected", "Hypothetical disruption occurs", "Connection drops in the storyboard", "Availability is restored after mitigation"), "Unexplained repeated disconnects can have many causes, including interference or router faults.", "Enable Protected Management Frames (802.11w/PMF) where compatible; investigate radio interference and router logs."),
    LabModule("Social engineering", "Attackers may impersonate support staff or send QR codes/links to persuade users to reveal network secrets.", "The lab never collects credentials. The activity uses fictional scenarios and safe response choices.", listOf("Unexpected message requests Wi-Fi key", "Sender creates urgency", "User verifies through known channel", "Suspicious request is reported"), "Unsolicited urgency, shortened links, and requests for passwords are warning signs.", "Never share router admin credentials or Wi-Fi passwords in response to unsolicited messages; verify independently.")
)

@Composable
private fun SimulatorScreen() {
    var selected by remember { mutableIntStateOf(0) }
    var step by remember { mutableIntStateOf(-1) }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val module = labModules[selected]
    SectionTitle("ATTACK SIMULATOR", "Toy storyboard · no radio/network actions")
    WarningCard("Educational simulation only. No packets, credentials, attacks, network traffic, or real target data are used.")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        labModules.forEachIndexed { index, item -> FilterChip(selected == index, onClick = { selected = index; step = -1; running = false }, label = { Text(item.name) }) }
    }
    Card(shape = RoundedCornerShape(21.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(module.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Mint)
            Spacer(Modifier.height(9.dp)); Text(module.concept, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp)); Text(module.mechanism, style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(14.dp))
            module.stages.forEachIndexed { index, title ->
                val active = index <= step
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(25.dp).clip(CircleShape).background(if (active) Color(0xFF245445) else Raised), contentAlignment = Alignment.Center) {
                        Text(if (active) "✓" else "${index + 1}", style = MaterialTheme.typography.labelSmall, color = if (active) Mint else Muted)
                    }
                    Spacer(Modifier.width(10.dp)); Text(title, color = if (active) MaterialTheme.colorScheme.onSurface else Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                if (running) return@Button
                running = true; step = -1
                scope.launch {
                    module.stages.indices.forEach { i -> delay(750); step = i }
                    running = false
                }
            }, enabled = !running, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
                if (running) CircularProgressIndicator(Modifier.size(17.dp), color = Color(0xFF08251D), strokeWidth = 2.dp) else Icon(Icons.Filled.School, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text(if (running) "Playing safe storyboard…" else "Play simulated lifecycle")
            }
        }
    }
    SectionTitle("DEFENSIVE INDICATORS", "Context matters; none alone proves an attack")
    InfoCard(module.indicators)
    SectionTitle("PREVENTION & RESPONSE", "Owner-focused controls")
    InfoCard(module.defenses)
    InfoCard("The lab is fully self-contained and uses only fictional explanations and an animated local sequence. It does not accept capture files or target information.")
}

@Composable
private fun PasswordScreen(candidate: String, onCandidate: (String) -> Unit) {
    var generated by remember { mutableStateOf("") }
    var revealGenerated by remember { mutableStateOf(false) }
    val estimate = remember(candidate) { estimatePasswordStrength(candidate) }
    val clipboard = LocalClipboardManager.current
    SectionTitle("PASSWORD ANALYZER", "Local-only educational estimate")
    WarningCard("Do not enter your current or reused Wi-Fi password. Use a made-up candidate. Input stays in memory while this screen is open and is cleared when the app backgrounds.")
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            OutlinedTextField(value = candidate, onValueChange = onCandidate, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Sample candidate phrase") }, supportingText = { Text("Never submitted to a service; not saved.") })
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(estimate.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = riskColor(estimate.score))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Raised)) { Box(Modifier.fillMaxWidth(estimate.score / 100f).height(8.dp).clip(CircleShape).background(riskColor(estimate.score))) }
                Spacer(Modifier.width(9.dp)); Text("${estimate.score}/100", style = MaterialTheme.typography.labelMedium, color = Muted)
            }
            Spacer(Modifier.height(9.dp)); Text("Estimated entropy: ${"%.1f".format(estimate.entropyBits)} bits", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(estimate.resistance.ifEmpty { "Entropy is a rough search-space estimate, not a crack-time promise." }, style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(7.dp)); Text(estimate.guidance, style = MaterialTheme.typography.bodySmall, color = Amber)
        }
    }
    SectionTitle("GENERATE A CANDIDATE", "Created on-device with SecureRandom")
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("A random 20-character candidate is generated locally. It is not persisted or transmitted. Store any chosen password in a trusted password manager.", style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { generated = generateCandidatePassword(); revealGenerated = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) { Text("Generate strong candidate") }
            if (generated.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(if (revealGenerated) generated else "•".repeat(generated.length), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { revealGenerated = !revealGenerated }) { Text(if (revealGenerated) "Hide" else "Reveal") }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(generated)) }) { Text("Copy (explicit)") }
                }
            }
        }
    }
    InfoCard("Heuristic limitations: uses length, character categories and common-pattern checks. Does not consult a cloud breach database, estimate router KDF cost, or guarantee resistance. The actual Wi-Fi password is never read by this app.")
}

@Composable
private fun ReportsScreen(
    state: SentinelUiState,
    generate: () -> String,
    csv: () -> String,
    exportCsv: (String) -> Unit,
    exportPdf: (String) -> Unit,
    share: (String) -> Unit
) {
    SectionTitle("LOCAL REPORTS", "PDF and CSV export use Android's save picker")
    InfoCard("A report includes connected-network details, available Wi-Fi scan-cache entries, observed advertised services, assessment findings, and explicit limitations. This information can identify your network; choose a private location if you export it.")
    ReportPreview(state.reportText, state.reportSavedAs, state.reportMessage)
    Button(onClick = { generate() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) {
        Icon(Icons.Filled.Description, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Generate local assessment")
    }
    OutlinedButton(onClick = { val report = generate(); exportPdf(report) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Export PDF")
    }
    OutlinedButton(onClick = { generate(); exportCsv(csv()) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Filled.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Export CSV")
    }
    if (!state.reportText.isNullOrEmpty()) OutlinedButton(onClick = { share(state.reportText) }, modifier = Modifier.fillMaxWidth()) { Text("Share text report…") }
}

@Composable
private fun ReportPreview(text: String?, savedAs: String?, message: String?) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Text(savedAs ?: "No report generated yet", color = Mint, style = MaterialTheme.typography.labelMedium)
            message?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Text(text?.take(1_100) ?: "Generate a report to capture the currently available on-device observations.", color = Muted, style = MaterialTheme.typography.bodySmall)
            if ((text?.length ?: 0) > 1_100) Text("…more content included in export", color = Mint, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SettingsScreen(canRead: Boolean, canScan: Boolean, request: () -> Unit, clearReport: () -> Unit) {
    SectionTitle("SETTINGS & PRIVACY", "Local-first, permissions explained")
    InfoCard("WiFi Sentinel has no account, cloud backend, analytics, or telemetry. Wi-Fi passwords are not requested, logged, or stored. Candidate phrases and generated values live in memory only; Android may place clipboard contents in system clipboard history if you explicitly copy a generated candidate.")
    SectionTitle("ANDROID ACCESS", "Grant only if you want these features")
    SettingRow("Fine / approximate location", if (canRead) "Granted · Android may require location services enabled" else "Not granted", Icons.Filled.Info)
    SettingRow("Nearby Wi-Fi devices", if (canScan) "Granted or not required on this Android version" else "Needed for scan results on Android 13+", Icons.Filled.Wifi)
    SettingRow("Internet / network state", "Connectivity check uses one DNS lookup when you request it", Icons.Filled.NetworkCheck)
    Button(onClick = request, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF08251D))) { Text("Review / request Wi-Fi permissions") }
    SectionTitle("ASSESSMENT LIMITATIONS", "Unverified does not mean unsafe—or safe")
    InfoCard("Standard Android APIs do not reveal WPS state, router admin defaults, guest isolation, firmware age, or all LAN clients. Android scan results may be stale, incomplete, permission-limited, or throttled. Local discovery only sees advertised services. Scores are guidance, not certification or a penetration test.")
    SectionTitle("REPORT RETENTION", "Private app storage")
    InfoCard("Generated report text is saved in the app's private internal files directory. It may include SSID and local IP information. Clear app data or uninstall to remove the internal copy. Exports are created only after you choose a location in Android's file picker.")
    OutlinedButton(onClick = clearReport, modifier = Modifier.fillMaxWidth()) { Text("Generate / refresh local report") }
}

@Composable
private fun SettingRow(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Mint, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(9.dp))
            Column { Text(title, fontWeight = FontWeight.SemiBold); Text(value, color = Muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun DiagnosticCard(passed: Boolean, title: String, detail: String, latency: Long?) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.Top) {
            Icon(if (passed) Icons.Filled.CheckCircle else Icons.Filled.Info, null, tint = if (passed) Mint else Amber)
            Spacer(Modifier.width(9.dp)); Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted) }
            latency?.let { Text("${it}ms", color = Mint, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun AuditRow(title: String, score: Int, severity: String, time: String) {
    Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Assessment, null, tint = Mint, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text("$time · $severity", color = Muted, style = MaterialTheme.typography.labelSmall) }
            Text("$score", color = riskColor(score), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, letterSpacing = .9.sp, color = Color(0xFFE1EFEB))
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
    }
}

@Composable
private fun InfoCard(text: String) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Info, null, tint = Mint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(9.dp)); Text(text, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
private fun WarningCard(text: String) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF342F25))) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.BugReport, null, tint = Amber, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(9.dp)); Text(text, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE8D5AD))
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Box(Modifier.clip(CircleShape).background(color.copy(alpha = .13f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
private fun Footer() {
    Text("WIFI SENTINEL  ·  AUTHORIZED, LOCAL-FIRST SECURITY EDUCATION", Modifier.fillMaxWidth().padding(top = 3.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = Muted.copy(alpha = .7f), letterSpacing = .55.sp)
}

private fun riskColor(score: Int) = when { score >= 75 -> Mint; score >= 45 -> Amber; else -> Coral }
