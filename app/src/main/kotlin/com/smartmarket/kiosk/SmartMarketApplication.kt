// PENJELASAN FILE: Titik awal aplikasi Android. Menyiapkan komponen bersama yang dapat dipakai berbagai layar.
package com.smartmarket.kiosk

import android.app.Application
import com.smartmarket.kiosk.pengaturan.PengaturanKomponen

class SmartMarketApplication : Application() {

    // Layar pelanggan tidak memakai komponen versi lama; jangan memulai simulasi saat aplikasi dibuka.
    val container: PengaturanKomponen by lazy { PengaturanKomponen(this) }
}
