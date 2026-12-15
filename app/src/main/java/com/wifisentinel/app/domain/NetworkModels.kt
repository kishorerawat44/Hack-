package com.wifisentinel.app.domain

import java.security.SecureRandom
import kotlin.math.log2

enum class WifiSecurity(val label: String, val points: Int) {
    WPA3("WPA3", 100), WPA2("WPA2", 82), WPA1("WPA / WPA-Enterprise", 54),
    WEP("WEP", 22), OPEN("Open network", 12), OWE("Enhanced Open (OWE)", 58),
    UNKNOWN("Not available", 50)
}

data class NetworkSnapshot(
    val connected: Boolean = false, val ssid: String = "Not connected", val localIp: String = "—",
    val gatewayIp: String = "—", val security: WifiSecurity = WifiSecurity.UNKNOWN,
    val securityLabel: String = WifiSecurity.UNKNOWN.label, val signalDbm: Int? = null,
    val signalPercent: Int? = null, val linkSpeedMbps: Int? = null,
    val networkValidated: Boolean = false, val permissionRequired: Boolean = false
)

data class WifiObservation(
    val ssid: String, val bssid: String?, val rssiDbm: Int, val frequencyMhz: Int,
    val channel: Int?, val security: WifiSecurity, val securityLabel: String, val ageSeconds: Long
)

data class DiagnosticResult(val passed: Boolean, val summary: String, val detail: String, val latencyMs: Long? = null)
data class VisibleService(val name: String, val type: String, val host: String? = null, val port: Int? = null)
data class Assessment(val score: Int, val title: String, val explanation: String, val findings: List<String>, val recommendations: List<String>)
data class PasswordEstimate(val score: Int, val label: String, val guidance: String, val entropyBits: Double = 0.0, val resistance: String = "")
data class AuditRecord(val title: String, val score: Int, val severity: String, val timestamp: String)

fun assessNetwork(snapshot: NetworkSnapshot): Assessment {
    if (!snapshot.connected) return Assessment(0, "No Wi-Fi connection", "Connect to a Wi-Fi network to assess its reported security settings.", listOf("No active Wi-Fi connection was detected."), listOf("Connect to a network you own, then refresh this dashboard."))
    var score = snapshot.security.points
    val findings = mutableListOf<String>()
    val recommendations = mutableListOf<String>()
    when (snapshot.security) {
        WifiSecurity.WPA3 -> findings += "WPA3 is reported for this connection; router settings were not inspected."
        WifiSecurity.WPA2 -> {
            findings += "WPA2 is reported. It remains widely supported; WPA3 may be preferable when your devices support it."
            recommendations += "Consider WPA3-Personal (SAE) on your router if compatible with all required devices."
        }
        WifiSecurity.WPA1, WifiSecurity.WEP -> {
            score -= if (snapshot.security == WifiSecurity.WEP) 30 else 20
            findings += "${snapshot.security.label} is outdated and offers weaker protection."
            recommendations += "In your router settings, switch to WPA2-AES at minimum, or WPA3-Personal where supported."
        }
        WifiSecurity.OPEN -> {
            score -= 10
            findings += "This network reports no Wi-Fi link encryption. Nearby users may observe unencrypted traffic."
            recommendations += "For a private network you manage, enable WPA3-Personal or WPA2-AES with a unique passphrase."
        }
        WifiSecurity.OWE -> {
            findings += "Enhanced Open encrypts the wireless link but does not authenticate you to a trusted network."
            recommendations += "For a private home network, prefer WPA2-AES or WPA3-Personal with a unique passphrase."
        }
        WifiSecurity.UNKNOWN -> {
            findings += "Android did not expose the Wi-Fi security mode. This is not evidence that the network is unsafe."
            recommendations += "Check the wireless security mode in your router administration settings."
        }
    }
    if (snapshot.signalPercent != null && snapshot.signalPercent < 25) {
        score -= 5
        findings += "Signal is weak here; this can cause dropouts but is not itself a security vulnerability."
        recommendations += "Adjust access point placement if the connection is unreliable."
    }
    val unknownConfig = listOf("WPS status", "guest-network isolation", "router admin defaults", "firmware version")
    findings += unknownConfig.map { "$it cannot be verified from standard Android Wi-Fi connection data." }
    if (recommendations.isEmpty()) recommendations += "Use a long, unique Wi-Fi passphrase and keep router firmware up to date."
    recommendations += listOf(
        "Review router settings: disable WPS if unused, change default administrator credentials, and keep firmware current.",
        "Check guest-network isolation in the router control panel; Android cannot verify it from this device."
    )
    val result = score.coerceIn(0, 100)
    val (title, explanation) = when {
        snapshot.security == WifiSecurity.UNKNOWN -> "Limited information" to "Android did not provide the wireless security mode. This neutral score is not a weakness finding; confirm settings in your router administration page."
        result >= 90 -> "Strong reported configuration" to "Available connection details indicate modern Wi-Fi protection. Router features such as WPS and guest isolation were not tested."
        result >= 70 -> "Good, with room to improve" to "The reported connection has a reasonable baseline. Review router-side checks and recommendations below."
        result >= 40 -> "Needs attention" to "A reported setting may need improvement. Apply recommendations only when you administer this network."
        else -> "High-risk reported configuration" to "The reported wireless protection is weak or absent. Avoid sensitive activity until the network owner improves it."
    }
    return Assessment(result, title, explanation, findings.distinct(), recommendations.distinct())
}

/** Local-only heuristic. Avoid entering a real/reused password; this function never persists or transmits input. */
fun estimatePasswordStrength(input: String): PasswordEstimate {
    if (input.isEmpty()) return PasswordEstimate(0, "Not assessed", "Type a sample candidate. Nothing is saved or sent.")
    val lower = input.lowercase()
    val chars = input.length
    val alphabet = (if (input.any(Char::isLowerCase)) 26 else 0) + (if (input.any(Char::isUpperCase)) 26 else 0) +
        (if (input.any(Char::isDigit)) 10 else 0) + (if (input.any { !it.isLetterOrDigit() }) 32 else 0)
    var entropy = if (alphabet > 0) chars * log2(alphabet.toDouble()) else 0.0
    val common = lower in setOf("password", "password123", "12345678", "qwerty123", "letmein", "admin123", "iloveyou")
    val patterns = listOf("123456", "abcdef", "qwerty", "password", "admin", "letmein").any(lower::contains)
    val repeated = input.toSet().size <= 2
    if (common) entropy = 0.0 else if (patterns || repeated) entropy *= 0.45
    val points = (entropy / 0.8).toInt().coerceIn(0, 100)
    val label = when {
        common || chars < 8 || points < 25 -> "Weak"
        points < 45 -> "Fair"
        points < 70 -> "Good"
        else -> "Strong"
    }
    val resistance = when {
        entropy < 28 -> "Low: predictable candidates may be guessed quickly."
        entropy < 45 -> "Limited: offline guessing risk depends heavily on router protections and attacker resources."
        entropy < 70 -> "Improved: stronger than common patterns, but this estimate is not a cracking-time prediction."
        else -> "High estimated uncertainty; not a guarantee. Long unique random passphrases are preferable."
    }
    val guidance = when {
        common -> "Common or predictable phrase detected. Choose a unique candidate and avoid reusing passwords."
        chars < 12 -> "Use at least 12 characters; a unique passphrase of four or more unrelated words is easier to remember."
        patterns -> "A predictable sequence/pattern reduces the estimate. Avoid names, dates, keyboard walks, and common words."
        else -> "Keep it unique to this network. Do not enter the current Wi-Fi password here."
    }
    return PasswordEstimate(points, label, guidance, entropy, resistance)
}

/** Creates a candidate locally using SecureRandom. It is returned to the caller only; never persisted. */
fun generateCandidatePassword(length: Int = 20): String {
    val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%&*+-_"
    val random = SecureRandom()
    val output = CharArray(length.coerceIn(12, 64)) { alphabet[random.nextInt(alphabet.length)] }
    // Ensure useful character variety without weakening unbiased selection of remaining characters.
    val sets = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!@#$%&*+-_")
    sets.forEachIndexed { index, set -> output[index] = set[random.nextInt(set.length)] }
    for (i in output.lastIndex downTo 1) {
        val j = random.nextInt(i + 1)
        val value = output[i]; output[i] = output[j]; output[j] = value
    }
    return output.concatToString()
}

fun channelForFrequency(frequencyMhz: Int): Int? = when (frequencyMhz) {
    in 2412..2472 -> (frequencyMhz - 2407) / 5
    2484 -> 14
    in 5000..5895 -> (frequencyMhz - 5000) / 5
    in 5955..7115 -> (frequencyMhz - 5950) / 5
    else -> null
}
