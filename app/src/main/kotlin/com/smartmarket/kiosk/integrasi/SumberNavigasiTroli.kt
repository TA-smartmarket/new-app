// PENJELASAN FILE: Menjelaskan status troli dan perintah navigasi yang perlu disediakan oleh simulasi atau penghubung perangkat.
package com.smartmarket.kiosk.integrasi

import kotlinx.coroutines.flow.StateFlow

/** Status troli di sisi aplikasi adalah rancangan status tampilan, bukan klaim status firmware nyata. Pemetaan ke firmware menunggu format telemetri yang terverifikasi. */
enum class TrolleyStatus {
    DISCONNECTED,
    DEMO,
    READY,
    WAITING_DESTINATION,
    NAVIGATING,
    STOPPED,
    /** Sistem navigasi kehilangan posisi yang valid dan berhenti dengan aman (telemetri `POSITION_LOST`). */
    POSITION_LOST,
    ARRIVED,
    FAULT,
}

/** Sumber status troli; status demo tidak ditampilkan sebagai data nyata. */
enum class TrolleySource {
    NONE,
    DEMO,
    HARDWARE,
}

data class TrolleyState(
    val status: TrolleyStatus = TrolleyStatus.DISCONNECTED,
    val source: TrolleySource = TrolleySource.NONE,
    val currentNodeId: String? = null,
    val targetNodeId: String? = null,
    val route: List<String> = emptyList(),
    val routeIndex: Int = 0,
    val message: String? = null,
    val lastUpdateMs: Long? = null,
)

/** Penghubung antara aplikasi dan sistem navigasi troli. Nantinya perangkat dapat mengirim tujuan dan menerima telemetri melalui bagian ini. Jangan kirim perintah motor sebelum protokol firmware terverifikasi; implementasi demo hanya menggerakkan penanda simulasi. */
interface SumberNavigasiTroli {
    val state: StateFlow<TrolleyState>

    /** Aktifkan mode demo secara jelas tanpa melibatkan perangkat. */
    // Menyiapkan status untuk mode simulasi.
    fun enterDemoMode()

    /** Mulai navigasi pada rute yang diberikan menuju [targetNodeId]. */
    // Menangani permintaan memulai rute sesuai implementasi sumber navigasi.
    fun startNavigation(route: List<String>, targetNodeId: String)

    /** Majukan penanda simulasi satu titik. */
    // Menjalankan satu langkah navigasi sesuai implementasi yang dipakai.
    fun step()

    // Menghentikan sementara proses yang sedang berjalan.
    fun pause()

    // Melanjutkan kembali proses yang sebelumnya dijeda.
    fun resume()

    // Mengembalikan status ke keadaan awal.
    fun reset()

    // Membatalkan proses yang sedang diminta.
    fun cancel()

    // Menangani permintaan membersihkan status gangguan.
    fun clearFault()
}
