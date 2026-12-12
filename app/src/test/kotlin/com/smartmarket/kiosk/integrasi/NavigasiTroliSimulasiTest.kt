// PENJELASAN FILE: Tes otomatis untuk memeriksa pergerakan dan pembatalan simulasi troli; tes ini tidak menjalankan troli fisik.
package com.smartmarket.kiosk.integrasi

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigasiTroliSimulasiTest {
    @Test
    fun berhentiMenahanPosisiDanLanjutDariTitikTerakhir() {
        val troli = NavigasiTroliSimulasi()
        troli.enterDemoMode()
        troli.startNavigation(listOf("awal", "lorong", "rak"), "rak")
        troli.step()
        troli.pause()
        troli.step()
        assertEquals(TrolleyStatus.STOPPED, troli.state.value.status)
        assertEquals("lorong", troli.state.value.currentNodeId)
        assertEquals(listOf("awal", "lorong", "rak"), troli.state.value.route)
        troli.resume()
        troli.step()
        assertEquals("rak", troli.state.value.currentNodeId)
        assertEquals(TrolleyStatus.ARRIVED, troli.state.value.status)
    }

    @Test
    fun simulasiBergerakDanTibaDiTitikTujuan() {
        val troli = NavigasiTroliSimulasi()
        troli.enterDemoMode()
        troli.startNavigation(listOf("awal", "lorong", "rak"), "rak")
        assertEquals("awal", troli.state.value.currentNodeId)
        troli.step()
        assertEquals("lorong", troli.state.value.currentNodeId)
        assertEquals(TrolleyStatus.NAVIGATING, troli.state.value.status)
        troli.step()
        assertEquals("rak", troli.state.value.currentNodeId)
        assertEquals(TrolleyStatus.ARRIVED, troli.state.value.status)
    }

    @Test
    fun pembatalanMenghentikanSimulasi() {
        val troli = NavigasiTroliSimulasi()
        troli.enterDemoMode()
        troli.startNavigation(listOf("awal", "rak"), "rak")
        troli.cancel()
        troli.step()
        assertEquals(TrolleyStatus.DEMO, troli.state.value.status)
        assertEquals(null, troli.state.value.currentNodeId)
    }
}
