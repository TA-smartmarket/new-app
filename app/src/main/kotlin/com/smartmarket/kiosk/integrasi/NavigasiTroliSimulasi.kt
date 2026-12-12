// PENJELASAN FILE: Menyimulasikan pergerakan penanda troli mengikuti rute. Kode ini tidak menggerakkan motor troli fisik.
package com.smartmarket.kiosk.integrasi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Simulasi troli dalam memori yang menggerakkan penanda satu titik setiap langkah mengikuti rute. Tidak pernah mengirim perintah motor atau mengklaim koneksi perangkat nyata; layar menandainya sebagai "Simulasi". */
class NavigasiTroliSimulasi : SumberNavigasiTroli {

    private val _state = MutableStateFlow(TrolleyState())
    override val state: StateFlow<TrolleyState> = _state.asStateFlow()

    // Menyiapkan status untuk mode simulasi.
    override fun enterDemoMode() {
        _state.update {
            it.copy(
                status = TrolleyStatus.DEMO,
                source = TrolleySource.DEMO,
                route = emptyList(),
                routeIndex = 0,
                currentNodeId = null,
                targetNodeId = null,
                message = "Simulation active - physical trolley disconnected",
            )
        }
    }

    // Menangani permintaan memulai rute sesuai implementasi sumber navigasi.
    override fun startNavigation(route: List<String>, targetNodeId: String) {
        if (route.isEmpty()) {
            _state.update {
                it.copy(
                    status = TrolleyStatus.FAULT,
                    source = TrolleySource.DEMO,
                    message = "Empty route",
                )
            }
            return
        }
        _state.update {
            it.copy(
                status = TrolleyStatus.NAVIGATING,
                source = TrolleySource.DEMO,
                route = route,
                routeIndex = 0,
                currentNodeId = route.first(),
                targetNodeId = targetNodeId,
                message = "Navigating (simulation)",
                lastUpdateMs = System.currentTimeMillis(),
            )
        }
    }

    // Menjalankan satu langkah navigasi sesuai implementasi yang dipakai.
    override fun step() {
        _state.update {
            if (it.status != TrolleyStatus.NAVIGATING) it
            else {
                val nextIndex = it.routeIndex + 1
                val arrived = nextIndex >= it.route.lastIndex
                it.copy(
                    routeIndex = if (arrived) it.route.lastIndex else nextIndex,
                    currentNodeId = if (arrived) it.route.last() else it.route[nextIndex],
                    status = if (arrived) TrolleyStatus.ARRIVED else TrolleyStatus.NAVIGATING,
                    message = if (arrived) "Arrived at destination (simulation)" else "Navigating (simulation)",
                    lastUpdateMs = System.currentTimeMillis(),
                )
            }
        }
    }

    // Menghentikan sementara proses yang sedang berjalan.
    override fun pause() {
        _state.update {
            if (it.status == TrolleyStatus.NAVIGATING)
                it.copy(status = TrolleyStatus.STOPPED, message = "Stopped (simulation)")
            else it
        }
    }

    // Melanjutkan kembali proses yang sebelumnya dijeda.
    override fun resume() {
        _state.update {
            if (it.status == TrolleyStatus.STOPPED)
                it.copy(status = TrolleyStatus.NAVIGATING, message = "Navigating (simulation)")
            else it
        }
    }

    // Mengembalikan status ke keadaan awal.
    override fun reset() {
        _state.update {
            it.copy(
                status = TrolleyStatus.DEMO,
                source = TrolleySource.DEMO,
                route = emptyList(),
                routeIndex = 0,
                currentNodeId = null,
                targetNodeId = null,
                message = "Simulation active - physical trolley disconnected",
                lastUpdateMs = null,
            )
        }
    }

    // Membatalkan proses yang sedang diminta.
    override fun cancel() {
        _state.update {
            it.copy(
                status = TrolleyStatus.DEMO,
                route = emptyList(),
                routeIndex = 0,
                currentNodeId = null,
                targetNodeId = null,
                message = "Navigation cancelled",
                lastUpdateMs = System.currentTimeMillis(),
            )
        }
    }

    // Menangani permintaan membersihkan status gangguan.
    override fun clearFault() {
        _state.update {
            if (it.status == TrolleyStatus.FAULT)
                it.copy(status = TrolleyStatus.DEMO, message = "Fault cleared (simulation)")
            else it
        }
    }
}
