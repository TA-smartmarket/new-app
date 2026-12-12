// PENJELASAN FILE: Mengatur pencarian, kategori, produk rekomendasi, serta tombol pada halaman beranda.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.smartmarket.kiosk.utilitas.formatRupiah
import com.smartmarket.kiosk.NavigasiHalaman
import com.smartmarket.kiosk.R
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import com.smartmarket.kiosk.databinding.FragmentHomeBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

/** Halaman utama belanja: pencarian, kategori, dan rekomendasi produk. */
class HalamanBeranda : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val navigator get() = requireActivity() as NavigasiHalaman

    private var guideDialog: androidx.appcompat.app.AlertDialog? = null
    private lateinit var adapter: PengaturDaftarProduk

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = PengaturDaftarProduk(
            onClick = { product -> navigator.showProductDetail(product.id) },
            onNavigate = { product -> navigator.showMap(navigateToProductId = product.id) },
            tampilkanStok = false,
        )
        binding.rvRecommended.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.rvRecommended.adapter = adapter
        adapter.submitList(DataProdukDemo.products.take(6))

        buildCategoryChips()
        binding.btnViewAll.setOnClickListener { navigator.showCatalog() }
        binding.btnOpenMap.setOnClickListener { navigator.showMap() }
        binding.btnCartSummary.setOnClickListener { navigator.showCart() }
        binding.btnHowItWorks.setOnClickListener {
            val guide = android.widget.ScrollView(requireContext()).apply {
                val spacing = (16 * resources.displayMetrics.density).toInt()
                setPadding(spacing, 0, spacing, spacing)
                addView(layoutInflater.inflate(com.smartmarket.kiosk.R.layout.view_shopping_steps, this, false))
            }
            guideDialog?.dismiss()
            guideDialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("How it works")
                .setView(guide)
                .setPositiveButton("Got it", null)
                .show()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                appContainer.cartViewModel.state.collect {
                    val cart = appContainer.cartViewModel
                    binding.btnCartSummary.text = "Trolley · ${cart.itemCount} items · ${formatRupiah(cart.total)}"
                }
            }
        }

        binding.etSearch.setOnEditorActionListener { _, actionId, event ->
            if (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            ) {
                if (event == null || (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0)) {
                    navigator.showCatalog(query = binding.etSearch.text.toString())
                }
                true
            } else {
                false
            }
        }

        // Status ini hanya menunjukkan apakah posisi UWB tersedia dan masih baru.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                appContainer.uwbRepository.state.map { state ->
                    state.connected && state.tagOnline && !state.stale && state.x != null && state.y != null
                }.distinctUntilChanged().collect { terhubung ->
                    binding.tvUwbConnection.text = if (terhubung) "Connected" else "Disconnected"
                    binding.tvUwbConnection.contentDescription = if (terhubung)
                        "UWB positioning connected" else "UWB positioning disconnected"
                    binding.uwbConnectionBadge.backgroundTintList = android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.parseColor(if (terhubung) "#E8F5EE" else "#F2F4F3"),
                    )
                    binding.uwbConnectionDot.backgroundTintList = android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(requireContext(), if (terhubung) R.color.sm_green else R.color.sm_error),
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appContainer.uwbRepository.start()
    }

    override fun onStop() {
        super.onStop()
        appContainer.uwbRepository.pause()
    }

    // Membuat tombol kategori berdasarkan kategori yang tersedia.
    private fun buildCategoryChips() {
        binding.chipGroup.removeAllViews()
        DataProdukDemo.categories.forEach { category ->
            val chip = Chip(requireContext()).apply {
                applyShoppingSpacing()
                text = "${category.emoji} ${category.title}"
                isCheckable = false
                setOnClickListener { navigator.showCatalog(categoryId = category.id) }
            }
            binding.chipGroup.addView(chip)
        }
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        guideDialog?.dismiss()
        guideDialog = null
        binding.rvRecommended.adapter = null
        _binding = null
    }
}
