// PENJELASAN FILE: Menjelaskan bentuk data produk, kategori, isi keranjang, lokasi produk, dan profil pengguna.
package com.smartmarket.kiosk.data.model_data

/** Data produk katalog. Nilai uang memakai bilangan bulat Rupiah agar perhitungan tidak menggunakan pecahan. */
data class Product(
    val id: String,
    val name: String,
    val categoryId: String,
    val description: String,
    val price: Int,
    val stock: Int,
    val emoji: String,
    val fotoResId: Int = 0,
)

data class Category(
    val id: String,
    val title: String,
    val emoji: String,
)

data class CartItem(
    val id: String,
    val name: String,
    val quantity: Int,
    val unitPrice: Int,
    val emoji: String? = null,
) {
    val subtotal: Int get() = quantity * unitPrice
}

/** Menghubungkan produk ke lokasi fisik atau demo pada denah; pemetaan rak nyata dapat menggantikan data demo tanpa mengubah tampilan. */
data class ProductLocation(
    val productId: String,
    val shelfId: String,
    val destinationId: String,
    val nodeId: String,
)

/** Profil pengguna yang terautentikasi; tidak pernah menyimpan kata sandi. */
data class UserProfile(
    val id: String,
    val name: String,
    val email: String,
)
