// PENJELASAN FILE: Menetapkan fungsi yang harus disediakan sumber data produk, agar sumbernya bisa diganti tanpa mengubah seluruh layar.
package com.smartmarket.kiosk.data.sumber_data

import com.smartmarket.kiosk.data.model_data.Category
import com.smartmarket.kiosk.data.model_data.Product

/** Kontrak sumber katalog yang dapat memakai data demo sekarang dan backend nanti. */
interface SumberProduk {
    val isRemote: Boolean
    // Mengambil daftar kategori produk.
    suspend fun getCategories(): List<Category>
    // Mengambil daftar produk dan menerapkan filter yang diberikan.
    suspend fun getProducts(query: String? = null, categoryId: String? = null): List<Product>
    // Mencari produk berdasarkan ID.
    suspend fun getProduct(id: String): Product?
}
