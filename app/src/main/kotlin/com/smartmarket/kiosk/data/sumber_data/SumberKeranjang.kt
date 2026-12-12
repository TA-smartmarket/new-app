// PENJELASAN FILE: Menentukan asal data keranjang. Sumber yang dipakai sekarang masih kosong sambil menunggu integrasi RFID atau backend.
package com.smartmarket.kiosk.data.sumber_data

import com.smartmarket.kiosk.data.model_data.CartItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Asal isi keranjang; `NONE` berarti belum ada sumber resmi. */
enum class CartSource { NONE, RFID }

/** Isi keranjang yang dikonfirmasi sistem. `items` menjadi acuan barang di troli; jumlah ditentukan sistem RFID/backend, bukan pengguna. */
data class CartData(
    val items: List<CartItem> = emptyList(),
    val source: CartSource = CartSource.NONE,
)

/** Sumber resmi data keranjang RFID/backend. Sebelum kontraknya tersedia, [PendingCartRepository] menghasilkan keranjang kosong dan layar menampilkan "menunggu data RFID" tanpa transaksi palsu. */
interface SumberKeranjang {
    val state: StateFlow<CartData>
}

/** Kontrak RFID/backend belum terkonfirmasi sehingga keranjang awalnya kosong dan ditandai menunggu RFID. Penghubung nyata nantinya dapat menggantikan [SumberKeranjang] tanpa mengubah layar. */
class PendingCartRepository : SumberKeranjang {
    private val _state = MutableStateFlow(CartData())
    override val state: StateFlow<CartData> = _state.asStateFlow()
}