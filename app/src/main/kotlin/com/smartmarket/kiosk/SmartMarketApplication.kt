// PENJELASAN FILE: Titik awal aplikasi Android. Menyiapkan komponen bersama yang dapat dipakai berbagai layar.
package com.smartmarket.kiosk

import android.app.Application
import com.smartmarket.kiosk.pengaturan.PengaturanKomponen

class SmartMarketApplication : Application() {

    lateinit var container: PengaturanKomponen
        private set

    // Dijalankan Android saat komponen dibuat; menyiapkan bagian awal yang diperlukan.
    override fun onCreate() {
        super.onCreate()
        container = PengaturanKomponen(this)
    }
}
