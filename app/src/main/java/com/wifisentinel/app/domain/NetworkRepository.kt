package com.wifisentinel.app.domain

interface NetworkRepository {
    fun snapshot(): NetworkSnapshot
    fun wifiScanResults(): List<WifiObservation>
    /** Requests a platform scan; false means Android throttled/rejected it. */
    fun requestWifiScan(): Boolean
    suspend fun checkConnectivity(): DiagnosticResult
    fun startServiceDiscovery(onUpdate: (List<VisibleService>, String) -> Unit)
    fun stopServiceDiscovery()
}
