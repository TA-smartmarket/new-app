// PENJELASAN FILE: Menyediakan data keranjang untuk layar dan menghitung jumlah barang serta total harga dari isi keranjang.
package com.smartmarket.kiosk.ui.pengatur_data

import androidx.lifecycle.ViewModel
import com.smartmarket.kiosk.data.sumber_data.CartData
import com.smartmarket.kiosk.data.sumber_data.SumberKeranjang
import kotlinx.coroutines.flow.StateFlow

/** Data keranjang untuk dibaca berasal dari [SumberKeranjang] (RFID/backend). Pengguna tidak dapat menambah, menghapus, atau mengubah jumlah. Nilai uang tetap berupa bilangan bulat Rupiah; `total` dan `itemCount` dihitung dari isi keranjang. */
class PengaturDataKeranjang(repository: SumberKeranjang) : ViewModel() {

    val state: StateFlow<CartData> = repository.state

    val total: Int get() = state.value.items.sumOf { it.subtotal }

    val itemCount: Int get() = state.value.items.sumOf { it.quantity }
}