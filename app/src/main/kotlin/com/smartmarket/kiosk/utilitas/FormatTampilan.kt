// PENJELASAN FILE: Mengubah angka harga menjadi tulisan Rupiah agar harga mudah dibaca.
package com.smartmarket.kiosk.utilitas

import java.text.NumberFormat
import java.util.Locale

private val rupiahFormatter = NumberFormat.getIntegerInstance(Locale("id", "ID"))

/** Mengubah bilangan bulat menjadi format Rupiah, misalnya 35000 menjadi "Rp 35.000". */
// Mengubah angka menjadi teks harga Rupiah.
fun formatRupiah(amount: Int): String = "Rp ${rupiahFormatter.format(amount)}"
