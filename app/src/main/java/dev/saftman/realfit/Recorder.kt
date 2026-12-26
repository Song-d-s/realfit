package dev.saftman.realfit

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Intent
import android.content.pm.ServiceInfo.*
import android.location.*
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.*

data class Live(val workout: Workout? = null, val belt: String = "Getrennt",
    val pulse: Pulse? = null, val time: Long = 0, val hrv: Int? = null,
    val gps: String = "Aus", val error: String = "")

val current = MutableStateFlow(Live())

@SuppressLint("MissingPermission")
class Recorder : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val journal by lazy { Store.open(this) }
    private var startElapsed = 0L
    private var timer: Job? = null
    private var belt: Job? = null
    private var sensor: String? = null
    private var location: Location? = null
    private var recordingGps = false
    private val manager by lazy { getSystemService(LocationManager::class.java)!! }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
            NotificationChannel("record","Aktive Messung",NotificationManager.IMPORTANCE_LOW))
    }

    private fun foreground() {
        val active = current.value.workout
        if (active == null && belt == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        var flags = if (recordingGps) FOREGROUND_SERVICE_TYPE_LOCATION else 0
        if (belt != null) flags = flags or FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val open = PendingIntent.getActivity(this,0,Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(this,"record")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("REALFIT · " + (active?.kind ?: "Brustgurt"))
            .setContentText("Zum Beenden öffnen").setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).build()
        startForeground(1,note, if (flags == 0) FOREGROUND_SERVICE_TYPE_SPECIAL_USE else flags)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching {
            when (intent?.action) {
                "connect" -> {
                    val device = intent.getParcelableExtra("device", BluetoothDevice::class.java)!!
                    sensor = intent.getStringExtra("label") ?: "BLE HR"
                    belt?.cancel()
                    belt = scope.launch { listen(device, sensor!!) }
                    foreground()
                }
                "disconnect" -> {
                    belt?.cancel()
                    belt = null
                    sensor = null
                    current.update { it.copy(belt="Getrennt", pulse=null, hrv=null) }
                    foreground()
                }
                "start" -> if (current.value.workout == null) {
                    recordingGps = intent.getBooleanExtra("gps",false)
                    startElapsed = SystemClock.elapsedRealtime()
                    val w = Workout(System.currentTimeMillis(),intent.getStringExtra("kind")!!,
                        0,null,sensor,false)
                    current.update { it.copy(workout=w,error="",gps=if (recordingGps) "Suche GPS …" else "Aus") }
                    foreground()
                    if (recordingGps) {
                        runCatching {
                            check(manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,3000,3f,listener)
                        }.onFailure { current.update { it.copy(gps="Kein GPS · Standort prüfen") } }
                    }
                    timer = scope.launch {
                        var last = -1L
                        while (isActive) {
                            val wip = current.value.workout ?: break
                            val update = wip.copy(seconds=elapsed())
                            current.update { it.copy(workout=update) }
                            if (update.seconds / 10 != last) {
                                last = update.seconds / 10
                                persist { save(update) }
                            }
                            delay(1000)
                        }
                    }
                }
                "finish" -> finish()
            }
        }.onFailure {
            current.update { it.copy(error="Start fehlgeschlagen · Berechtigungen prüfen") }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun elapsed() = (SystemClock.elapsedRealtime() - startElapsed) / 1000

    private suspend fun persist(write: suspend Journal.() -> Unit) {
        try { journal.write() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { current.update { it.copy(error="Speicherfehler · Daten unvollständig") } }
    }

    private fun finish() {
        val w = current.value.workout ?: return
        val seconds = elapsed()
        val previous = timer
        previous?.cancel()
        stopGps()
        current.update { it.copy(workout=null,gps="Aus") }
        scope.launch {
            previous?.join()
            persist { save(w.copy(seconds=seconds,finished=true)) }
            foreground()
        }
    }

    private val listener = LocationListener { p ->
        val w = current.value.workout ?: return@LocationListener
        if (!recordingGps || !p.hasAccuracy() || p.accuracy > 25 ||
            p.elapsedRealtimeMillis < startElapsed || p.elapsedRealtimeAgeMillis > 10000)
            return@LocationListener
        val old = location
        val delta = if (old == null) 0.0 else {
            val dt = (p.elapsedRealtimeMillis - old.elapsedRealtimeMillis) / 1000.0
            val d = old.distanceTo(p).toDouble()
            if (dt <= 0 || (dt <= 30 && (d/dt > 25 || d < max(4.0, p.accuracy * .65))))
                return@LocationListener
            if (dt > 30) 0.0 else d
        }
        location = p
        current.update { it.copy(gps="GPS ±${p.accuracy.roundToInt()} m",
            workout=w.copy(meters=(w.meters ?: 0.0) + delta)) }
        scope.launch { persist { save(Fix(w.start,p.time,p.latitude,p.longitude,p.accuracy)) } }
    }

    private fun stopGps() {
        if (recordingGps) runCatching { manager.removeUpdates(listener) }
        recordingGps = false
        location = null
    }

    private suspend fun listen(device: BluetoothDevice, label: String) {
        var backoff = 2000L
        while (currentCoroutineContext().isActive) {
            val link = Link()
            try {
                current.update { it.copy(belt="Verbinde · $label",pulse=null,hrv=null) }
                link.open(this,device,0x180d,0x2a37)
                current.update { it.copy(belt="$label · warte auf Puls") }
                var window = RrWindow()
                var last = 0L
                while (true) {
                    val packet = link.next(6000)
                    val pulse = parsePulse(packet.bytes)
                    val tick = SystemClock.elapsedRealtime()
                    if (pulse == null || tick-last > 3000) window = RrWindow()
                    last = tick
                    val now = System.currentTimeMillis()
                    val hrv = pulse?.let { window.update(it.rr) }
                    current.update { it.copy(belt=if (pulse == null) "$label · Signal prüfen" else "$label · verbunden",
                        pulse=pulse, time=now, hrv=hrv) }
                    backoff = 2000
                    val w = current.value.workout
                    if (w != null && pulse != null) persist {
                        save(Beat(workout=w.start,time=now,bpm=pulse.bpm,
                            rrMillis=pulse.rr.joinToString(","),rmssd=hrv,source=label))
                    }
                }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                current.update { it.copy(pulse=null,hrv=null,belt="$label · neuer Versuch in ${backoff/1000} s") }
            } finally { link.close() }
            delay(backoff)
            backoff = min(backoff*2,60000L)
        }
    }

    override fun onDestroy() {
        stopGps()
        scope.cancel()
        current.value = Live(error=current.value.error)
        super.onDestroy()
    }
}
