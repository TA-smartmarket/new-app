// PENJELASAN FILE: Memilih foto lokal sesuai produk. Bila foto tidak tersedia, layar memakai ikon umum.
package com.smartmarket.kiosk.ui

import android.widget.ImageView
import coil.load
import coil.dispose
import com.smartmarket.kiosk.data.model_data.Product

/** Menampilkan foto lokal sesuai produk, atau ikon umum jika foto belum tersedia. */
object FotoProduk {
    // Memilih dan menampilkan foto yang sesuai dengan produk.
    fun tampilkan(view: ImageView, product: Product?) {
        view.contentDescription = product?.let { "Photo of ${it.name}" } ?: "Product photo unavailable"
        view.load(product?.fotoResId?.takeIf { it != 0 } ?: android.R.drawable.ic_menu_gallery) {
            crossfade(false)
            placeholder(android.R.drawable.ic_menu_gallery)
            error(android.R.drawable.ic_menu_gallery)
        }
    }

    fun clear(view: ImageView) {
        view.dispose()
        view.setImageDrawable(null)
    }
}
