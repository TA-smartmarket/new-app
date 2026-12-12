// PENJELASAN FILE: Tempat mengubah produk contoh, kategori, harga, foto lokal, dan hubungan produk ke lokasi rak. Harga dan lokasi masih demo.
package com.smartmarket.kiosk.data.data_demo

import com.smartmarket.kiosk.data.model_data.Category
import com.smartmarket.kiosk.data.model_data.Product
import com.smartmarket.kiosk.data.model_data.ProductLocation
import com.smartmarket.kiosk.R

/** Katalog contoh untuk pengembangan, diberi label "Data Demo". [com.smartmarket.kiosk.data.sumber_data.SumberProduk] memungkinkan sumber ini diganti backend nyata tanpa mengubah layar. */
object DataProdukDemo {

    // Harga mengikuti contoh pada layout; harga, stok, dan lokasi rak masih data demo.
    val categories: List<Category> = listOf(
        Category(id = "sembako", title = "Food", emoji = "\uD83C\uDF5C"),
        Category(id = "minuman", title = "Beverages", emoji = "\u2615"),
        Category(id = "snack", title = "Snack", emoji = "\uD83C\uDF5F"),
        Category(id = "beras", title = "Rice & essentials", emoji = "\uD83C\uDF5A"),
    )

    val products: List<Product> = listOf(
        Product(
            "p1", "Indomie Chicken & Onion Instant Noodles 69 g", "sembako", "Chicken and onion flavoured instant noodles, 69 g pack.",
            3_100, 0, "\uD83C\uDF5C", R.drawable.ayambawang,
        ),
        Product(
            "p2", "Kapal Api Special Mix", "minuman", "Kapal Api Special Mix coffee and sugar in sachets.",
            20_900, 0, "\u2615", R.drawable.koppi,
        ),
        Product(
            "p3", "Chitato Lite Potato Nori Seaweed 68 g", "snack",
            "Nori seaweed flavoured potato chips, 68 g pack.",
            10_500, 0, "\uD83C\uDF5F", R.drawable.chitato,
        ),
        Product(
            "p4", "Punokawan Premium Rice 10 kg", "beras",
            "Punokawan premium rice, 10 kg bag.",
            149_000, 0, "\uD83C\uDF5A", R.drawable.beras_punokawan,
        ),
    )

    // Lokasi rak hanya untuk simulasi peta.
    val locations: List<ProductLocation> = listOf(
        ProductLocation("p1", "rak2", "d_makanan", "9"),
        ProductLocation("p2", "rak3", "d_minuman", "10"),
        ProductLocation("p3", "rak2", "d_snack", "2"),
        ProductLocation("p4", "rak1", "d_beras", "11"),
    )

    val locationByProduct: Map<String, ProductLocation> = locations.associateBy { it.productId }
}
