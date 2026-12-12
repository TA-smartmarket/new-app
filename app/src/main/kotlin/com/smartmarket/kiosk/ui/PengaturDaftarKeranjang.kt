// PENJELASAN FILE: Mengisi setiap baris keranjang dengan foto, nama, jumlah, dan subtotal barang yang diterima dari sistem.
package com.smartmarket.kiosk.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.smartmarket.kiosk.data.model_data.CartItem
import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import com.smartmarket.kiosk.databinding.ItemCartBinding
import com.smartmarket.kiosk.utilitas.formatRupiah

/** Baris keranjang hanya untuk dibaca. Jumlah dikonfirmasi RFID/backend; tidak ada tombol tambah, kurang, atau hapus. */
class PengaturDaftarKeranjang : ListAdapter<CartItem, PengaturDaftarKeranjang.Holder>(Diff) {

    // Membuat satu tampilan kartu atau baris yang dapat dipakai ulang dalam daftar.
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemCartBinding.inflate(
            LayoutInflater.from(parent.context), parent, false,
        )
        return Holder(binding)
    }

    // Mengisi kartu atau baris yang terlihat dengan data pada posisi terkait.
    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: Holder) {
        holder.recycle()
        super.onViewRecycled(holder)
    }

    inner class Holder(
        private val binding: ItemCartBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun recycle() = FotoProduk.clear(binding.imgProduct)

        // Mengisi tampilan satu produk atau barang keranjang dengan datanya.
        fun bind(item: CartItem) {
            FotoProduk.tampilkan(binding.imgProduct, DataProdukDemo.products.firstOrNull { it.id == item.id })
            binding.tvName.text = item.name
            binding.tvPrice.text = "${formatRupiah(item.subtotal)} (×${item.quantity})"
            binding.tvQuantity.text = item.quantity.toString()
        }
    }

    private object Diff : DiffUtil.ItemCallback<CartItem>() {
        override fun areItemsTheSame(a: CartItem, b: CartItem) = a.id == b.id
        override fun areContentsTheSame(a: CartItem, b: CartItem) = a == b
    }
}
