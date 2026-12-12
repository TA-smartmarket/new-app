package com.smartmarket.kiosk.ui

import com.smartmarket.kiosk.integrasi.TrolleyState
import com.smartmarket.kiosk.integrasi.TrolleyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProdukTujuanTest {
    @Test
    fun fotoHanyaDitampilkanUntukProdukYangSesuaiTujuanAktif() {
        val menujuChitato = TrolleyState(status = TrolleyStatus.NAVIGATING, targetNodeId = "2")
        assertEquals("p3", produkTujuanAktif("p3", menujuChitato)?.id)
        assertNull(produkTujuanAktif("p1", menujuChitato))
        assertNull(produkTujuanAktif(null, menujuChitato))
        assertNull(produkTujuanAktif("p3", menujuChitato.copy(status = TrolleyStatus.DEMO)))
        assertEquals("p3", produkTujuanAktif("p3", menujuChitato.copy(status = TrolleyStatus.STOPPED))?.id)
    }
}
