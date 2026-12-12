// PENJELASAN FILE: Mengatur daftar produk, kata pencarian, filter kategori, dan perpindahan ke detail atau peta.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.chip.Chip
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.data.model_data.Category
import com.smartmarket.kiosk.data.model_data.Product
import com.smartmarket.kiosk.databinding.FragmentCatalogBinding
import com.smartmarket.kiosk.NavigasiHalaman
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

/** Katalog produk demo dengan pencarian dan pilihan filter kategori. */
class HalamanKatalog : Fragment() {

    private var _binding: FragmentCatalogBinding? = null
    private val binding get() = _binding!!

    private val navigator get() = requireActivity() as NavigasiHalaman

    private lateinit var adapter: PengaturDaftarProduk
    private var categories: List<Category> = emptyList()
    private var loadJob: Job? = null
    private var query: String = ""
    private var selectedCategory: String? = null

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentCatalogBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        query = arguments?.getString(ARG_QUERY).orEmpty()
        selectedCategory = arguments?.getString(ARG_CATEGORY)

        adapter = PengaturDaftarProduk(
            onClick = { product -> navigator.showProductDetail(product.id) },
            onNavigate = { product -> navigator.showMap(navigateToProductId = product.id) },
        )
        val columns = (resources.configuration.screenWidthDp / 190).coerceIn(2, 5)
        binding.rvCatalog.layoutManager = GridLayoutManager(requireContext(), columns)
        binding.rvCatalog.adapter = adapter

        binding.btnBack.setOnClickListener {
            requireActivity().supportFragmentManager.popBackStack()
        }

        binding.etSearch.setText(query)
        binding.etSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER)) {
                if (event == null || (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0)) {
                    query = binding.etSearch.text.toString()
                    load()
                }
                true
            } else {
                false
            }
        }

        loadCategoriesAndProducts()
    }

    // Mengambil kategori dan produk, lalu menampilkannya di katalog.
    private fun loadCategoriesAndProducts() {
        viewLifecycleOwner.lifecycleScope.launch {
            categories = appContainer.catalogRepository.getCategories()
            buildCategoryChips()
        }
        load()
    }

    // Membuat tombol kategori berdasarkan kategori yang tersedia.
    private fun buildCategoryChips() {
        binding.chipCategories.removeAllViews()

        val allChip = Chip(requireContext()).apply {
                applyShoppingSpacing()
            text = "All"
            isCheckable = true
            isChecked = selectedCategory == null
            setOnClickListener {
                selectedCategory = null
                rebuildChipSelection()
                load()
            }
        }
        binding.chipCategories.addView(allChip)

        categories.forEach { category ->
            val chip = Chip(requireContext()).apply {
                applyShoppingSpacing()
                text = "${category.emoji} ${category.title}"
                isCheckable = true
                isChecked = selectedCategory == category.id
                setOnClickListener {
                    selectedCategory = category.id
                    rebuildChipSelection()
                    load()
                }
            }
            binding.chipCategories.addView(chip)
        }
    }

    // Menyesuaikan penanda kategori yang sedang dipilih.
    private fun rebuildChipSelection() {
        for (i in 0 until binding.chipCategories.childCount) {
            val view = binding.chipCategories.getChildAt(i) as? Chip ?: continue
            val category = categories.getOrNull(i - 1)
            view.isChecked = if (i == 0) selectedCategory == null
            else category?.id == selectedCategory
        }
    }

    // Memuat ulang produk sesuai pencarian dan filter yang aktif.
    private fun load() {
        binding.tvCatalogStatus.visibility = View.VISIBLE
        binding.tvCatalogStatus.text = "Loading products..."
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val repo = appContainer.catalogRepository
            val products = repo.getProducts(query, selectedCategory)
            adapter.submitList(products)
            binding.tvCatalogStatus.visibility =
                if (products.isEmpty()) View.VISIBLE else View.GONE
            if (products.isEmpty()) binding.tvCatalogStatus.text = "No matching products"
        }
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvCatalog.adapter = null
        _binding = null
    }

    companion object {
        private const val ARG_QUERY = "query"
        private const val ARG_CATEGORY = "category"

        fun newInstance(query: String? = null, categoryId: String? = null) =
            HalamanKatalog().apply {
                arguments = Bundle().apply {
                    putString(ARG_QUERY, query)
                    putString(ARG_CATEGORY, categoryId)
                }
            }
    }
}
