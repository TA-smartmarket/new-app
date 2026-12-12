// PENJELASAN FILE: Pengatur utama aplikasi: menampilkan layar yang dipilih dan mengatur menu bawah serta perpindahan halaman.
package com.smartmarket.kiosk

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.smartmarket.kiosk.databinding.ActivityMainBinding
import com.smartmarket.kiosk.ui.HalamanKeranjang
import com.smartmarket.kiosk.ui.HalamanKatalog
import com.smartmarket.kiosk.ui.HalamanBeranda
import com.smartmarket.kiosk.ui.HalamanSelamatDatang
import com.smartmarket.kiosk.ui.HalamanPeta
import com.smartmarket.kiosk.ui.HalamanDetailProduk

/** Pengelola utama layar XML. Tanpa masuk atau registrasi; aplikasi membuka layar selamat datang dan tombol "Start shopping" memulai sesi lokal. */
class MainActivity : AppCompatActivity(), NavigasiHalaman {

    private lateinit var binding: ActivityMainBinding

    private var pendingNavigateProductId: String? = null

    var navigationProductId: String? = null
        private set

    /** Bernilai benar saat tab dipilih lewat program untuk mencegah pemilihan berulang. */
    private var syncingBottomNav = false

    // Dijalankan Android saat komponen dibuat; menyiapkan bagian awal yang diperlukan.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        navigationProductId = savedInstanceState?.getString("navigation_product_id")
        pendingNavigateProductId = savedInstanceState?.getString("pending_navigation_product_id")
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportFragmentManager.registerFragmentLifecycleCallbacks(
            object : FragmentManager.FragmentLifecycleCallbacks() {
                // Menyesuaikan menu bawah saat halaman kembali tampil, termasuk setelah tombol kembali ditekan.
                override fun onFragmentResumed(fm: FragmentManager, fragment: Fragment) {
                    if (fm !== supportFragmentManager) return
                    when (fragment) {
                        is HalamanSelamatDatang, is HalamanKatalog, is HalamanDetailProduk -> setShoppingUi(false)
                        is HalamanBeranda, is HalamanPeta, is HalamanKeranjang -> setShoppingUi(true)
                    }
                }
            },
            false,
        )

        binding.bottomNav.setOnItemSelectedListener { item ->
            if (syncingBottomNav) return@setOnItemSelectedListener true
            when (item.itemId) {
                R.id.nav_home -> showBeranda()
                R.id.nav_map -> showMap()
                R.id.nav_cart -> showCart()
            }
            true
        }

        if (savedInstanceState == null) {
            showIdle()
        }
    }

    // Menampilkan layar selamat datang.
    override fun showIdle() {
        setShoppingUi(false)
        replaceRoot(HalamanSelamatDatang(), TAG_IDLE)
    }

    // Menampilkan halaman beranda.
    override fun showBeranda() {
        setShoppingUi(true)
        selectTab(R.id.nav_home)
        replaceRoot(HalamanBeranda(), TAG_HOME)
    }

    // Membuka katalog, dengan kata pencarian atau kategori jika diberikan.
    override fun showCatalog(query: String?, categoryId: String?) {
        setShoppingUi(false)
        val fragment = HalamanKatalog.newInstance(query, categoryId)
        push(fragment, TAG_CATALOG)
    }

    // Membuka detail dari produk yang dipilih.
    override fun showProductDetail(productId: String) {
        val fragment = HalamanDetailProduk.newInstance(productId)
        push(fragment, TAG_DETAIL)
    }

    // Membuka peta dan dapat membawa ID produk sebagai tujuan.
    override fun showMap(navigateToProductId: String?) {
        setShoppingUi(true)
        selectTab(R.id.nav_map)
        pendingNavigateProductId = navigateToProductId
        if (navigateToProductId != null) navigationProductId = navigateToProductId
        replaceRoot(HalamanPeta(), TAG_MAP)
    }

    // Pilihan rak manual tidak selalu berkaitan dengan satu produk tertentu.
    fun clearNavigationProduct() {
        navigationProductId = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("navigation_product_id", navigationProductId)
        outState.putString("pending_navigation_product_id", pendingNavigateProductId)
        super.onSaveInstanceState(outState)
    }

    // Menampilkan halaman keranjang.
    override fun showCart() {
        setShoppingUi(true)
        selectTab(R.id.nav_cart)
        replaceRoot(HalamanKeranjang(), TAG_CART)
    }

    /** Dipakai sekali oleh [HalamanPeta] untuk menuju rak produk secara otomatis. */
    // Mengambil sekali ID produk yang akan dituju di peta.
    fun consumePendingMapProduct(): String? {
        val v = pendingNavigateProductId
        pendingNavigateProductId = null
        return v
    }

    // Meminta konfirmasi dan mengakhiri sesi belanja jika disetujui.
    override fun endSession() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.end_session_title)
            .setMessage(R.string.end_session_message)
            .setNegativeButton(R.string.stay) { d, _ -> d.dismiss() }
            .setPositiveButton(R.string.yes) { d, _ ->
                d.dismiss()
                binding.bottomNav.selectedItemId = R.id.nav_home
                showIdle()
            }
            .show()
    }

    // Menampilkan atau menyembunyikan menu bawah sesuai halaman.
    private fun setShoppingUi(visible: Boolean) {
        binding.bottomNav.visibility = if (visible) android.view.View.VISIBLE else android.view.View.GONE
    }

    // Memilih tombol menu bawah yang sesuai dengan halaman aktif.
    private fun selectTab(id: Int) {
        if (syncingBottomNav) return
        if (binding.bottomNav.selectedItemId == id) return
        syncingBottomNav = true
        binding.bottomNav.selectedItemId = id
        syncingBottomNav = false
    }

    // Mengganti halaman utama yang sedang terlihat.
    private fun replaceRoot(fragment: Fragment, tag: String) {
        supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragmentHost, fragment, tag)
            .commit()
    }

    // Membuka halaman baru dan menyimpan jalan kembali ke halaman sebelumnya.
    private fun push(fragment: Fragment, tag: String) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(
                android.R.anim.fade_in,
                android.R.anim.fade_out,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            )
            .replace(R.id.fragmentHost, fragment, tag)
            .addToBackStack(tag)
            .commit()
    }

    private companion object {
        const val TAG_IDLE = "idle"
        const val TAG_HOME = "home"
        const val TAG_CATALOG = "catalog"
        const val TAG_DETAIL = "detail"
        const val TAG_MAP = "map"
        const val TAG_CART = "cart"
    }
}
