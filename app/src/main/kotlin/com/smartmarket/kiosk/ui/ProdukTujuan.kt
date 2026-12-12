package com.smartmarket.kiosk.ui

import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import com.smartmarket.kiosk.data.model_data.Product
import com.smartmarket.kiosk.integrasi.TrolleyState
import com.smartmarket.kiosk.integrasi.TrolleyStatus

/** Pilih foto hanya jika produk memang sesuai dengan tujuan navigasi yang aktif. */
internal fun produkTujuanAktif(productId: String?, state: TrolleyState): Product? {
    if (state.status !in setOf(TrolleyStatus.NAVIGATING, TrolleyStatus.STOPPED, TrolleyStatus.ARRIVED)) return null
    val product = DataProdukDemo.products.firstOrNull { it.id == productId } ?: return null
    return product.takeIf { DataProdukDemo.locationByProduct[it.id]?.nodeId == state.targetNodeId }
}
