// PENJELASAN FILE: Menampilkan isi dan total keranjang dari sumber data, serta menangani tombol navigasi dan pembayaran simulasi.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.smartmarket.kiosk.NavigasiHalaman
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.data.sumber_data.CartSource
import com.smartmarket.kiosk.databinding.FragmentCartBinding
import com.smartmarket.kiosk.utilitas.formatRupiah
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Keranjang hanya untuk dibaca. Barang dan jumlah berasal dari sistem RFID/backend; jika belum ada data, layar menampilkan "menunggu data RFID". */
class HalamanKeranjang : Fragment() {

    private var _binding: FragmentCartBinding? = null
    private val binding get() = _binding!!

    private val navigator get() = requireActivity() as NavigasiHalaman

    private lateinit var adapter: PengaturDaftarKeranjang

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentCartBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val cart = appContainer.cartViewModel

        adapter = PengaturDaftarKeranjang()
        binding.rvCart.layoutManager = LinearLayoutManager(requireContext())
        binding.rvCart.adapter = adapter

        binding.btnNavigateCart.setOnClickListener {
            val first = cart.state.value.items.firstOrNull()
            if (first != null) {
                navigator.showMap(navigateToProductId = first.id)
            }
        }

        binding.btnSimulatePayment.setOnClickListener {
            val data = cart.state.value
            if (data.items.isEmpty()) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Trolley unavailable")
                    .setMessage("Payment simulation is available after the RFID system adds items to the trolley.")
                    .setPositiveButton("Got it", null)
                    .show()
            } else {
                val ringkasan = data.items.joinToString("\n") {
                    "${it.name} × ${it.quantity}: ${formatRupiah(it.subtotal)}"
                }
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Payment simulation summary")
                    .setMessage("$ringkasan\n\nTotal: ${formatRupiah(cart.total)}\n\nThis is a simulation. No QRIS or real payment is processed.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Simulate payment") { _, _ ->
                        MaterialAlertDialogBuilder(requireContext())
                            .setView(layoutInflater.inflate(com.smartmarket.kiosk.R.layout.dialog_payment_success, null))
                            .setPositiveButton("Back to home") { _, _ -> navigator.showBeranda() }
                            .show()
                    }
                    .show()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                cart.state.collectLatest { data ->
                    adapter.submitList(data.items)

                    val pending = data.source == CartSource.NONE &&
                        cart.itemCount == 0
                    when {
                        pending -> {
                            binding.emptyView.visibility = View.VISIBLE
                            binding.rvCart.visibility = View.GONE
                            binding.tvEmptyTitle.text = "Trolley data unavailable"
                            binding.tvEmptyMessage.text =
                                "Waiting for RFID connection. Detected items will appear here."
                        }

                        data.items.isEmpty() -> {
                            binding.emptyView.visibility = View.VISIBLE
                            binding.rvCart.visibility = View.GONE
                            binding.tvEmptyTitle.text = getString(com.smartmarket.kiosk.R.string.empty_cart_title)
                            binding.tvEmptyMessage.text = getString(com.smartmarket.kiosk.R.string.empty_cart_body)
                        }

                        else -> {
                            binding.emptyView.visibility = View.GONE
                            binding.rvCart.visibility = View.VISIBLE
                        }
                    }

                    binding.tvCount.text = "${cart.itemCount} items"
                    binding.tvTotal.text = formatRupiah(cart.total)
                    binding.btnNavigateCart.isEnabled = data.items.isNotEmpty()
                }
            }
        }
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvCart.adapter = null
        _binding = null
    }
}
