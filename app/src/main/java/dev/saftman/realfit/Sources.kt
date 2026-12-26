package dev.saftman.realfit

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.awaitClose
import java.time.*

val stepPermission = HealthPermission.getReadPermission(StepsRecord::class)

suspend fun syncSteps(context: Context, history: Boolean): String {
    if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE)
        return "Health Connect nicht verfügbar"
    val client = HealthConnectClient.getOrCreate(context)
    if (stepPermission !in client.permissionController.getGrantedPermissions())
        return "Schrittzugriff fehlt"
    val now = ZonedDateTime.now()
    val today = now.toLocalDate()
    for (i in 0L..(if (history) 6L else 0L)) {
        val date = today.minusDays(i)
        val start = date.atStartOfDay(now.zone).toInstant()
        val end = minOf(now.toInstant(),date.plusDays(1).atStartOfDay(now.zone).toInstant())
        if (start >= end) continue
        val total = StepsRecord.COUNT_TOTAL
        val response = client.aggregate(AggregateRequest(setOf(total),TimeRangeFilter.between(start,end)))
        Store.open(context).save(Day(date.toString(),response[total],
            response.dataOrigins.joinToString { it.packageName },now.toInstant().toEpochMilli()))
    }
    return "Health Connect"
}

data class Found(val device: BluetoothDevice, val label: String, val scale: Boolean)

@SuppressLint("MissingPermission")
fun scan(context: Context): Flow<Found> = callbackFlow {
    val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        ?: error("Bluetooth")
    val callback = object : ScanCallback() {
        override fun onScanFailed(errorCode: Int) { close(IllegalStateException()) }
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val name = record.deviceName.orEmpty()
            val mi = record.serviceData?.entries?.firstOrNull { it.key.uuid == uuid(0xfe95) }?.value
            val product = if (mi != null && mi.size >= 4)
                (mi[2].toInt() and 255) + ((mi[3].toInt() and 255) shl 8) else -1
            val scale = name.contains("S200",true) || product in setOf(0x45c9,0x4c04,0x4dcb)
            if (scale || record.serviceUuids?.any { it.uuid == uuid(0x180d) } == true ||
                name.contains("H6",true) || name.contains("coospo",true)) {
                trySend(Found(result.device, name.take(32).ifBlank {
                    if (scale) "Xiaomi S200" else "BLE HR" },scale))
            }
        }
    }
    scanner.startScan(null,ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback)
    awaitClose { runCatching { scanner.stopScan(callback) } }
}

suspend fun readScale(context: Context, device: BluetoothDevice, input: String, status: (String) -> Unit) {
    val link = Link()
    val token = input.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    try {
        status("S200 · Anmeldung läuft …")
        val weight = withTimeout(120000) {
            link.open(context,device,0xfe95,0x10,0x19,0x1b)
            Scale(link).weigh(token) { status("Verbunden · jetzt wiegen") }
        }
        val row = Store.open(context).save(weight)
        status(if (row == -1L) "Bereits gespeichert · getrennt" else "Gewicht gespeichert · getrennt")
    } catch (_: SecurityException) {
        status("Anmeldung fehlgeschlagen · Token und Zugriff prüfen")
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        status("Keine bestätigte Messung · Waage wecken und erneut verbinden")
    } finally {
        token.fill(0)
        link.close()
    }
}
