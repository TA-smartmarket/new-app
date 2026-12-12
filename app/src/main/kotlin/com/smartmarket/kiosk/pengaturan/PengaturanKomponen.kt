// PENJELASAN FILE: Menyatukan sumber produk, keranjang, posisi UWB, dan navigasi troli yang dipakai aplikasi. Saat ini produk dan navigasi masih demo.
package com.smartmarket.kiosk.pengaturan

import android.content.Context
import com.smartmarket.kiosk.BuildConfig
import com.smartmarket.kiosk.data.sumber_data.SumberKeranjang
import com.smartmarket.kiosk.data.sumber_data.SumberProduk
import com.smartmarket.kiosk.data.sumber_data.SumberProdukDemo
import com.smartmarket.kiosk.data.sumber_data.PendingCartRepository
import com.smartmarket.kiosk.data.uwb.KoneksiPosisiUwb
import com.smartmarket.kiosk.integrasi.NavigasiTroliSimulasi
import com.smartmarket.kiosk.integrasi.SumberNavigasiTroli
import com.smartmarket.kiosk.ui.pengatur_data.PengaturDataKeranjang

/** Tempat menyiapkan komponen aplikasi secara manual tanpa pustaka khusus. Satu instans dimiliki oleh [com.smartmarket.kiosk.SmartMarketApplication]. Katalog memakai data demo lokal; navigasi memakai simulasi sampai penghubung perangkat dan firmware terverifikasi. */
class PengaturanKomponen(context: Context) {

    private val appContext = context.applicationContext

    /** Katalog lokal yang masih menggunakan data contoh. */
    val catalogRepository: SumberProduk = SumberProdukDemo()

    /** Navigasi troli simulasi yang tidak mengirim perintah motor. */
    val trolleyRepository: SumberNavigasiTroli =
        NavigasiTroliSimulasi().also { it.enterDemoMode() }

    /** Memeriksa peta dan posisi dari API navigasi UWB saat tersedia. */
    val uwbRepository: KoneksiPosisiUwb =
        KoneksiPosisiUwb(
            baseUrl = BuildConfig.UWB_BASE_URL,
            tagId = BuildConfig.UWB_TAG_ID,
        )

    /** Sumber resmi keranjang. Sebelum kontrak RFID/backend tersedia, sumber ini kosong dan diberi label "menunggu data RFID", tanpa membuat transaksi palsu. */
    val cartRepository: SumberKeranjang = PendingCartRepository()

    /** Keranjang bersama aplikasi, hanya untuk dibaca; isinya berasal dari [cartRepository]. */
    val cartViewModel: PengaturDataKeranjang = PengaturDataKeranjang(cartRepository)
}
