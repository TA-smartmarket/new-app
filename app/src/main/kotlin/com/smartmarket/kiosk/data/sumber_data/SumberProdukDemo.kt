// PENJELASAN FILE: Mengambil produk dan kategori dari data demo lokal, lalu menyaringnya sesuai kata pencarian atau kategori.
package com.smartmarket.kiosk.data.sumber_data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import com.smartmarket.kiosk.data.model_data.Category
import com.smartmarket.kiosk.data.model_data.Product

/** Sumber katalog lokal yang masih menggunakan data contoh. */
class SumberProdukDemo : SumberProduk {
    override val isRemote: Boolean = false

    // Mengambil daftar kategori produk.
    override suspend fun getCategories(): List<Category> = DataProdukDemo.categories

    // Mengambil daftar produk dan menerapkan filter yang diberikan.
    override suspend fun getProducts(query: String?, categoryId: String?): List<Product> = withContext(Dispatchers.Default) {
        var result = DataProdukDemo.products
        if (!query.isNullOrBlank()) {
            result = result.filter { it.name.contains(query, ignoreCase = true) }
        }
        if (!categoryId.isNullOrBlank()) {
            result = result.filter { it.categoryId == categoryId }
        }
        result
    }

    // Mencari produk berdasarkan ID.
    override suspend fun getProduct(id: String): Product? =
        DataProdukDemo.products.firstOrNull { it.id == id }
}
