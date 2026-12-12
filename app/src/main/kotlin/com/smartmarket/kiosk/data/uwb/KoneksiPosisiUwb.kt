// PENJELASAN FILE: Meminta posisi tag troli dari server UWB secara berkala dan menyimpan status koneksi. Ini tidak mengirim perintah motor.
package com.smartmarket.kiosk.data.uwb

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Menunjukkan apakah posisi berasal dari perangkat UWB nyata atau tidak tersedia. */
enum class UwbSource { NONE, REAL }

/** Posisi dari API navigasi UWB. Koordinat dalam meter, sumbu Y ke atas. */
data class UwbState(
    val connected: Boolean = false,
    val tagOnline: Boolean = false,
    val x: Float? = null,
    val y: Float? = null,
    val confidence: Float? = null,
    val ambiguous: Boolean = false,
    val lastSeenM: Long = 0L,
    val source: UwbSource = UwbSource.NONE,
    val stale: Boolean = false,
    val error: String? = null,
    /** Lebar ruangan pada sumbu X dalam meter, dari metadata peta. */
    val roomWidthM: Float = 0f,
    /** Kedalaman ruangan pada sumbu Y dalam meter, dari `height_m` pada peta 2D. */
    val roomHeightM: Float = 0f,
    /** Titik asal peta server, dalam meter. */
    val roomOriginXM: Float = 0f,
    val roomOriginYM: Float = 0f,
)

/** Memeriksa server posisi UWB secara berkala dan menyediakan status tag terbaru. Saat server atau tag tidak tersedia, [UwbState] menunjukkan terputus dan posisi lama ditandai usang, bukan ditampilkan sebagai posisi langsung. Pemeriksaan dikelola melalui [start], [pause], dan [stop] sesuai kondisi layar. */
class KoneksiPosisiUwb(
    private val baseUrl: String,
    private val tagId: String = "",
    private val staleAfterMs: Long = 3_000L,
    private val pollIntervalMs: Long = 1_000L,
    client: OkHttpClient = defaultClient(),
) {

    private val client: OkHttpClient = client

    private val _state = MutableStateFlow(UwbState())
    val state: StateFlow<UwbState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    /** Waktu monoton posisi valid terakhir, digunakan untuk memeriksa apakah data usang. */
    @Volatile
    private var lastGoodElapsedMs: Long = 0L
    private var lastPositionTimestamp: Long? = null

    /** Jam monoton dapat diganti saat pengujian unit. */
    internal var elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() }

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                pollOnce()
                delay(pollIntervalMs)
            }
        }
    }

    /** Menghentikan pemeriksaan dan menyembunyikan posisi yang tidak lagi diperbarui. */
    // Menghentikan sementara proses yang sedang berjalan.
    fun pause() {
        pollJob?.cancel()
        pollJob = null
        val previous = _state.value
        if (previous.connected || previous.tagOnline || previous.x != null || previous.y != null) {
            _state.value = previous.copy(
                connected = false,
                tagOnline = false,
                x = null,
                y = null,
                stale = previous.x != null || previous.y != null || previous.stale,
                error = null,
            )
        }
    }

    /** Menghentikan pemeriksaan dan menghapus posisi yang pernah ditampilkan. */
    fun stop() {
        pause()
        _state.value = UwbState()
        lastPositionTimestamp = null
        lastGoodElapsedMs = 0L
    }

    /** Melakukan satu pemeriksaan; aman dipanggil berulang kali. */
    // Melakukan satu kali permintaan data posisi ke server UWB.
    suspend fun pollOnce() = withContext(Dispatchers.IO) {
        try {
            val base = baseUrl.trimEnd('/')
            val (mapCode, mapBody) = fetch(Request.Builder().url("$base/api/v1/navigation/map").get().build())
            currentCoroutineContext().ensureActive()
            if (mapCode !in 200..299 || mapBody.isNullOrBlank()) {
                updateDisconnected("UWB map unavailable: HTTP $mapCode")
                return@withContext
            }
            val positionUrl = "$base/api/v1/navigation/position".toHttpUrl().newBuilder().apply {
                if (tagId.isNotBlank()) addQueryParameter("tag", tagId)
            }.build()
            val (positionCode, positionBody) = fetch(Request.Builder().url(positionUrl).get().build())
            currentCoroutineContext().ensureActive()
            if (positionCode == 404) {
                applyNavigationJson(mapBody, null)
            } else if (positionCode in 200..299 && !positionBody.isNullOrBlank()) {
                applyNavigationJson(mapBody, positionBody)
            } else {
                updateDisconnected("UWB position unavailable: HTTP $positionCode")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            updateDisconnected("Disconnected from UWB server")
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            updateDisconnected("Invalid UWB response")
        }
    }

    /** OkHttp owns the I/O thread. Cancelling the screen cancels the socket as well. */
    private suspend fun fetch(request: Request): Pair<Int, String?> = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { it.code to it.body?.string() }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        })
    }

    // Gabungkan metadata peta dan sampel posisi hanya jika frame dan koordinat cocok.
    private fun applyNavigationJson(mapBody: String, positionBody: String?) {
        val map = JsonParser.parseString(mapBody).asJsonObject
        val width = map.number("width_m")?.toFloat()?.takeIf { it.isFinite() && it > 0f && it <= 10000f }
            ?: throw IllegalArgumentException("Invalid map width")
        val height = map.number("height_m")?.toFloat()?.takeIf { it.isFinite() && it > 0f && it <= 10000f }
            ?: throw IllegalArgumentException("Invalid map height")
        val frame = map.string("frame_id")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing map frame")
        val originX = map.number("origin_x_m")?.toFloat() ?: 0f
        val originY = map.number("origin_y_m")?.toFloat() ?: 0f
        require(originX.isFinite() && originY.isFinite())
        val sample = positionBody?.let { JsonParser.parseString(it).asJsonObject }
        val position = sample?.getAsJsonObject("position")
        val x = position?.number("x_m")?.toFloat()
        val y = position?.number("y_m")?.toFloat()
        val timestamp = sample?.number("timestamp_ms")?.toLong()
        val valid = sample?.get("valid")?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean } == true
        val usable = valid && sample?.string("frame_id") == frame && timestamp != null &&
            x != null && y != null && x.isFinite() && y.isFinite() &&
            x >= originX && x <= originX + width && y >= originY && y <= originY + height
        if (usable && timestamp != lastPositionTimestamp) {
            lastPositionTimestamp = timestamp
            lastGoodElapsedMs = elapsedRealtime()
        }
        val fresh = usable && !isStale()
        _state.value = UwbState(
            connected = true,
            tagOnline = fresh,
            x = if (fresh) x else null,
            y = if (fresh) y else null,
            confidence = sample?.number("quality")?.toFloat(),
            source = UwbSource.REAL,
            stale = usable && !fresh,
            error = if (fresh) null else "UWB tag offline or position unavailable",
            roomWidthM = width,
            roomHeightM = height,
            roomOriginXM = originX,
            roomOriginYM = originY,
        )
    }

    private fun JsonObject.number(key: String): Double? {
        val value = get(key) ?: return null
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isNumber) value.asDouble else null
    }

    private fun JsonObject.string(key: String): String? {
        val value = get(key) ?: return null
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
    }

    // Memperbarui status ketika server atau koneksi tidak tersedia.
    private fun updateDisconnected(message: String) {
        val prev = _state.value
        val hadData = prev.x != null
        _state.value = prev.copy(
            connected = false,
            tagOnline = false,
            source = if (hadData) UwbSource.REAL else UwbSource.NONE,
            stale = hadData && isStale(),
            error = message,
        )
    }

    // Memeriksa apakah posisi terakhir sudah terlalu lama dan dianggap usang.
    private fun isStale(): Boolean {
        if (lastGoodElapsedMs == 0L) return false
        return elapsedRealtime() - lastGoodElapsedMs > staleAfterMs
    }

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
    }
}
