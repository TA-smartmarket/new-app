// PENJELASAN FILE: Daftar perintah yang dapat dipakai layar untuk berpindah halaman; juga menyediakan akses ke komponen aplikasi.
package com.smartmarket.kiosk

import androidx.fragment.app.Fragment
import com.smartmarket.kiosk.pengaturan.PengaturanKomponen

/** Penghubung navigasi yang dipanggil setiap layar dalam satu Activity. */
interface NavigasiHalaman {
    // Menampilkan layar selamat datang.
    fun showIdle()
    // Menampilkan halaman beranda.
    fun showBeranda()
    // Membuka katalog, dengan kata pencarian atau kategori jika diberikan.
    fun showCatalog(query: String? = null, categoryId: String? = null)
    // Membuka detail dari produk yang dipilih.
    fun showProductDetail(productId: String)
    // Membuka peta dan dapat membawa ID produk sebagai tujuan.
    fun showMap(navigateToProductId: String? = null)
    // Menampilkan halaman keranjang.
    fun showCart()
    // Meminta konfirmasi dan mengakhiri sesi belanja jika disetujui.
    fun endSession()
}

/** Komponen bersama yang dipakai seluruh aplikasi dan disiapkan secara manual. */
val Fragment.appContainer: PengaturanKomponen
    get() = (requireActivity().application as SmartMarketApplication).container
