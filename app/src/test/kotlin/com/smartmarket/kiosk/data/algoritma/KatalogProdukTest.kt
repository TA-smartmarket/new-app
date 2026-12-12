// PENJELASAN FILE: Tes otomatis untuk memastikan produk contoh memakai foto dan tujuan peta yang sesuai.
package com.smartmarket.kiosk.data.algoritma

import com.smartmarket.kiosk.R
import com.smartmarket.kiosk.data.data_demo.DataPetaDemo
import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class KatalogProdukTest {
    @Test
    fun produkMemilikiFotoDanTujuanPetaYangSesuai() {
        val produk = DataProdukDemo.products.associateBy { it.id }
        assertEquals(setOf("p1", "p2", "p3", "p4"), produk.keys)
        assertEquals(R.drawable.ayambawang, produk.getValue("p1").fotoResId)
        assertEquals(R.drawable.koppi, produk.getValue("p2").fotoResId)
        assertEquals(R.drawable.chitato, produk.getValue("p3").fotoResId)
        assertEquals(10_500, produk.getValue("p3").price)
        assertEquals(R.drawable.beras_punokawan, produk.getValue("p4").fotoResId)
        assertEquals(149_000, produk.getValue("p4").price)

        for (item in produk.values) {
            val lokasi = DataProdukDemo.locationByProduct.getValue(item.id)
            val tujuan = DataPetaDemo.graph.destinationById[lokasi.destinationId]
            assertNotNull(tujuan)
            assertEquals(lokasi.nodeId, tujuan!!.nodeId)
            assertEquals(lokasi.shelfId, tujuan.shelfId)
        }
    }
}
