// PENJELASAN FILE: Kerangka untuk menghubungkan perangkat troli nantinya. Saat ini belum mengirim perintah ke motor atau firmware.
package com.smartmarket.kiosk.integrasi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Kerangka penghubung perangkat yang menerapkan [SumberNavigasiTroli], tetapi belum berkomunikasi dengan firmware nyata. Kontrak firmware yang dirujuk belum tersedia di repositori. Status [TrolleySource.HARDWARE] hanya layak digunakan jika backend nyata memberikan telemetri. Implementasi saat ini hanya mencatat permintaan dalam pesan status. Ganti dengan implementasi nyata setelah protokol telemetri terverifikasi; jangan kirim perintah motor sebelumnya. */
class NavigasiTroliPerangkat : SumberNavigasiTroli {

    private val _state = MutableStateFlow(
        TrolleyState(
            status = TrolleyStatus.DISCONNECTED,
            source = TrolleySource.HARDWARE,
            message = "Hardware adapter disconnected (firmware contract not verified)",
        ),
    )
    override val state: StateFlow<TrolleyState> = _state.asStateFlow()

    // Menyiapkan status untuk mode simulasi.
    override fun enterDemoMode() {
        // Mode demo ditangani NavigasiTroliSimulasi; penghubung perangkat hanya mencatat permintaan dan tidak diam-diam beralih ke simulasi.
        _state.update {
            it.copy(message = "Simulation command ignored by hardware adapter")
        }
    }

    // Menangani permintaan memulai rute sesuai implementasi sumber navigasi.
    override fun startNavigation(route: List<String>, targetNodeId: String) {
        // Tidak ada perintah motor yang dikirim. Protokol terverifikasi nantinya dapat menerjemahkan ini menjadi perintah tujuan firmware.
        _state.update {
            it.copy(
                route = route,
                targetNodeId = targetNodeId,
                message = "Navigation request recorded (no motor command sent)",
                lastUpdateMs = System.currentTimeMillis(),
            )
        }
    }

    // Menjalankan satu langkah navigasi sesuai implementasi yang dipakai.
    override fun step() {
        _state.update { it.copy(message = "step() ignored - hardware telemetry unavailable") }
    }

    // Menghentikan sementara proses yang sedang berjalan.
    override fun pause() {
        _state.update { it.copy(message = "pause() ignored - hardware telemetry unavailable") }
    }

    // Melanjutkan kembali proses yang sebelumnya dijeda.
    override fun resume() {
        _state.update { it.copy(message = "resume() ignored - hardware telemetry unavailable") }
    }

    // Mengembalikan status ke keadaan awal.
    override fun reset() {
        _state.update {
            it.copy(
                status = TrolleyStatus.DISCONNECTED,
                route = emptyList(),
                routeIndex = 0,
                currentNodeId = null,
                targetNodeId = null,
                message = "Hardware adapter reset",
                lastUpdateMs = null,
            )
        }
    }

    // Membatalkan proses yang sedang diminta.
    override fun cancel() {
        _state.update {
            it.copy(
                route = emptyList(),
                routeIndex = 0,
                currentNodeId = null,
                targetNodeId = null,
                message = "Navigation cancelled (no motor command sent)",
                lastUpdateMs = System.currentTimeMillis(),
            )
        }
    }

    // Menangani permintaan membersihkan status gangguan.
    override fun clearFault() {
        _state.update { it.copy(message = "clearFault() ignored - hardware telemetry unavailable") }
    }
}
