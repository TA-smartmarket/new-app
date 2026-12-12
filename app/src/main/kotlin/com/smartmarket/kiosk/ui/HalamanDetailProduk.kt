// PENJELASAN FILE: Menampilkan data produk yang dipilih dan membuka peta ketika pengguna meminta arah ke rak.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.smartmarket.kiosk.NavigasiHalaman
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.data.data_demo.DataProdukDemo
import com.smartmarket.kiosk.data.model_data.Product
import com.smartmarket.kiosk.databinding.FragmentProductDetailBinding
import com.smartmarket.kiosk.utilitas.formatRupiah
import kotlinx.coroutines.launch

/** Detail produk menampilkan deskripsi, harga, lokasi rak, dan navigasi peta. Tidak ada penambahan atau perubahan jumlah manual karena isi keranjang dikonfirmasi sistem RFID; memilih tujuan tidak boleh menambahkan produk. */
class HalamanDetailProduk : Fragment() {

    private var _binding: FragmentProductDetailBinding? = null
    private val binding get() = _binding!!

    private val navigator get() = requireActivity() as NavigasiHalaman

    private var product: Product? = null

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentProductDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener {
            requireActivity().supportFragmentManager.popBackStack()
        }

        loadProduct(arguments?.getString(ARG_PRODUCT_ID))

        binding.btnNavigate.setOnClickListener {
            val p = product ?: return@setOnClickListener
            navigator.showMap(navigateToProductId = p.id)
        }
    }

    // Mengambil data produk berdasarkan ID yang diterima halaman.
    private fun loadProduct(productId: String?) {
        if (productId == null) {
            showNotAvailable()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val p = appContainer.catalogRepository.getProduct(productId)
            if (p == null) {
                showNotAvailable()
            } else {
                product = p
                render()
            }
        }
    }

    // Menampilkan pesan jika produk yang diminta tidak ditemukan.
    private fun showNotAvailable() {
        binding.tvName.text = "Product not found"
        binding.tvPrice.text = ""
        binding.tvDescription.text = ""
        binding.btnNavigate.isEnabled = false
    }

    // Mengisi bagian tampilan menggunakan data yang tersedia.
    private fun render() {
        val p = product ?: return
        FotoProduk.tampilkan(binding.imgProduct, p)
        binding.tvName.text = p.name
        binding.tvDescription.text = p.description
        binding.tvPrice.text = formatRupiah(p.price)

        val category = DataProdukDemo.categories.firstOrNull { it.id == p.categoryId }
        binding.tvCategory.text = category?.title ?: p.categoryId

        val location = DataProdukDemo.locationByProduct[p.id]
        val shelf = location?.let { com.smartmarket.kiosk.data.data_demo.DataPetaDemo.shelves.associateBy { it.id }[it.shelfId] }
        binding.tvLocation.text = if (shelf != null) "Demo shelf: ${shelf.label}" else "Shelf location unavailable"

        val relatedAdapter = PengaturDaftarProduk(
            onClick = { navigator.showProductDetail(it.id) },
            onNavigate = { navigator.showMap(navigateToProductId = it.id) },
            tampilkanStok = false,
        )
        binding.rvRelated.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            requireContext(), androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false,
        )
        binding.rvRelated.adapter = relatedAdapter
        relatedAdapter.submitList(DataProdukDemo.products.filter { it.id != p.id }
            .sortedByDescending { it.categoryId == p.categoryId }.take(6))
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        FotoProduk.clear(binding.imgProduct)
        binding.rvRelated.adapter = null
        _binding = null
    }

    companion object {
        private const val ARG_PRODUCT_ID = "productId"

        fun newInstance(productId: String) = HalamanDetailProduk().apply {
            arguments = Bundle().apply { putString(ARG_PRODUCT_ID, productId) }
        }
    }
}
