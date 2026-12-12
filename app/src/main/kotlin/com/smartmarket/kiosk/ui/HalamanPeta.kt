// PENJELASAN FILE: Menghubungkan tampilan peta dengan data denah, pencarian rute Dijkstra, status UWB, dan simulasi navigasi troli.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.chip.Chip
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.databinding.FragmentMapBinding
import com.smartmarket.kiosk.integrasi.TrolleyStatus
import com.smartmarket.kiosk.integrasi.TrolleySource
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Layar peta dan navigasi menampilkan denah demo, pilihan tujuan, rute, serta status posisi UWB dan navigasi troli secara terpisah. Data demo dan UWB nyata dibedakan tanpa membuat koordinat palsu. */
class HalamanPeta : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!

    private val navigator get() = requireActivity() as com.smartmarket.kiosk.NavigasiHalaman

    private var renderedProductId: String? = null
    private var routeJob: Job? = null
    private var lastRoute: List<String>? = null
    private var cachedDistance = 0

    private var selectedDestinationId: String? = null
    private var liveMapSelected = false

    private val graph get() = com.smartmarket.kiosk.data.data_demo.DataPetaDemo.graph

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.mapView.setGraph(graph)
        liveMapSelected = savedInstanceState?.getBoolean("show_live_map") ?: liveMapSelected
        applyMapMode()
        binding.btnMapMode.setOnClickListener {
            liveMapSelected = !liveMapSelected
            applyMapMode()
        }

        buildDestinationChips()

        binding.btnStart.setOnClickListener {
            val destId = selectedDestinationId ?: return@setOnClickListener
            val trolley = appContainer.trolleyRepository
            val destination = graph.destinationById[destId]
            if (trolley.state.value.source == TrolleySource.DEMO &&
                trolley.state.value.status == TrolleyStatus.STOPPED &&
                trolley.state.value.targetNodeId == destination?.nodeId) {
                trolley.resume()
            } else {
                computeAndStart(destId)
            }
        }
        binding.btnCancel.setOnClickListener {
            val trolley = appContainer.trolleyRepository
            if (trolley.state.value.source == TrolleySource.DEMO) {
                trolley.pause()
            }
        }

        // Mulai navigasi otomatis saat datang dari detail atau keranjang melalui "Cari di Peta".
        val pending = (requireActivity() as com.smartmarket.kiosk.MainActivity)
            .consumePendingMapProduct()
        if (pending != null) {
            autoNavigateToProduct(pending)
        } else {
            // Pulihkan tujuan yang sudah dipilih ketika layar berubah orientasi.
            savedInstanceState?.getString("selected_destination_id")
                ?.takeIf { graph.destinationById.containsKey(it) }
                ?.let { destinationId ->
                    selectedDestinationId = destinationId
                    reflectSelection(destinationId)
                    if (appContainer.trolleyRepository.state.value.route.isEmpty()) {
                        computeRoute(destinationId)
                    }
                }
        }

        observeTrolley()
        observeUwb()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selected_destination_id", selectedDestinationId)
        outState.putBoolean("show_live_map", liveMapSelected)
        super.onSaveInstanceState(outState)
    }

    private fun applyMapMode() {
        binding.mapView.setLiveMode(liveMapSelected)
        binding.btnMapMode.setText(
            if (liveMapSelected) com.smartmarket.kiosk.R.string.map_show_example
            else com.smartmarket.kiosk.R.string.map_show_live,
        )
    }

    // Mencari lokasi produk, memilih tujuan, menghitung rute, dan memulai navigasi yang tersedia.
    private fun autoNavigateToProduct(productId: String) {
        val location = com.smartmarket.kiosk.data.data_demo.DataProdukDemo.locationByProduct[productId]
        if (location == null) {
            binding.tvNavStatus.text = "Product location unavailable"
            binding.tvRouteInfo.visibility = View.GONE
            return
        }
        selectedDestinationId = location.destinationId
        reflectSelection(location.destinationId)
        computeAndStart(location.destinationId)
    }

    // Membuat tombol pilihan tujuan pada peta.
    private fun buildDestinationChips() {
        binding.chipDestinations.removeAllViews()
        val destinations = com.smartmarket.kiosk.data.data_demo.DataPetaDemo.destinations
        destinations.forEach { dest ->
            val chip = Chip(requireContext()).apply {
                applyShoppingSpacing()
                text = dest.label
                isCheckable = true
                setOnClickListener {
                    (requireActivity() as com.smartmarket.kiosk.MainActivity).clearNavigationProduct()
                    binding.productDestination.visibility = View.GONE
                    selectedDestinationId = dest.id
                    reflectSelection(dest.id)
                    computeRoute(dest.id)
                }
            }
            binding.chipDestinations.addView(chip)
        }
    }

    // Menandai tombol tujuan yang sedang dipilih.
    private fun reflectSelection(destinationId: String) {
        val destinations = com.smartmarket.kiosk.data.data_demo.DataPetaDemo.destinations
        for (i in 0 until binding.chipDestinations.childCount) {
            val chip = binding.chipDestinations.getChildAt(i) as? Chip ?: continue
            chip.isChecked = destinations.getOrNull(i)?.id == destinationId
        }
    }

    // Menghitung dan menampilkan rute menuju tujuan; bila gagal, tampilkan pesan yang sesuai.
    private fun computeRoute(destinationId: String) = requestRoute(destinationId, start = false)

    private fun computeAndStart(destinationId: String) = requestRoute(destinationId, start = true)

    private fun requestRoute(destinationId: String, start: Boolean) {
        routeJob?.cancel()
        val destination = graph.destinationById[destinationId]
        if (destination == null) {
            binding.btnStart.isEnabled = false
            binding.tvRouteInfo.visibility = View.GONE
            binding.tvNavStatus.text = "Invalid destination"
            return
        }
        val startNode = currentDemoNode()
        routeJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                com.smartmarket.kiosk.data.algoritma.Dijkstra.shortestPath(graph, startNode, destination.nodeId)
            }
            val route = (result as? com.smartmarket.kiosk.data.algoritma.PathResult.Success)?.route
            binding.mapView.setRoute(route)
            if (route == null) {
                binding.btnStart.isEnabled = false
                binding.tvRouteInfo.visibility = View.GONE
                binding.tvNavStatus.text = if (result is com.smartmarket.kiosk.data.algoritma.PathResult.InvalidNode)
                    "Destination not found in the navigation graph" else "Destination unreachable"
                return@launch
            }
            binding.btnStart.isEnabled = appContainer.trolleyRepository.state.value.status != TrolleyStatus.NAVIGATING
            binding.tvNavStatus.text = "Destination: ${destination.label}"
            binding.tvRouteInfo.text = String.format(java.util.Locale.US,
                "Route: %d points - estimated distance %.2f m (simulation)",
                route.nodeIds.size, route.totalWeight / 100.0)
            binding.tvRouteInfo.visibility = View.VISIBLE
            if (start) appContainer.trolleyRepository.startNavigation(route.nodeIds, destination.nodeId)
        }
    }

    // Rute simulasi berikutnya dimulai dari titik terakhir, bukan kembali ke titik awal.
    private fun currentDemoNode(): String {
        val state = appContainer.trolleyRepository.state.value
        return state.currentNodeId?.takeIf {
            state.source == TrolleySource.DEMO && graph.nodeById.containsKey(it)
        } ?: graph.startNodeId
    }

    // Mengamati perubahan status troli dan memperbarui layar; pada mode demo juga memajukan simulasi.
    private fun observeTrolley() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    appContainer.trolleyRepository.state.collectLatest { state ->
                        renderTrolley(state)
                    }
                }
                launch {
                    appContainer.trolleyRepository.state.map {
                        it.source == TrolleySource.DEMO && it.status == TrolleyStatus.NAVIGATING
                    }.distinctUntilChanged().collectLatest { navigating ->
                        if (navigating) while (isActive) {
                            delay(1_000)
                            appContainer.trolleyRepository.step()
                        }
                    }
                }
            }
        }
    }

    // Memperbarui tampilan status troli berdasarkan data saat ini.
    private fun renderTrolley(state: com.smartmarket.kiosk.integrasi.TrolleyState) {
        val nodeId = state.currentNodeId
        if (state.source == TrolleySource.DEMO &&
            state.status in setOf(TrolleyStatus.NAVIGATING, TrolleyStatus.STOPPED, TrolleyStatus.ARRIVED)) {
            val node = nodeId?.let { graph.nodeById[it] }
            if (node != null) {
                binding.mapView.setSimPosition(node.x, node.y)
            }
        } else if (state.status == TrolleyStatus.DEMO || state.source == TrolleySource.NONE) {
            binding.mapView.clearSimPosition()
        }

        if (state.source == TrolleySource.DEMO && state.route.isNotEmpty()) {
            if (selectedDestinationId == null) {
                selectedDestinationId = graph.destinations.firstOrNull { it.nodeId == state.targetNodeId }?.id
                selectedDestinationId?.let { reflectSelection(it) }
            }
            if (lastRoute != state.route) {
                lastRoute = state.route
                cachedDistance = state.route.zipWithNext().sumOf { (a, b) ->
                    graph.edges.firstOrNull { (it.from == a && it.to == b) || (it.from == b && it.to == a) }?.weight ?: 0
                }
            }
            binding.mapView.setRoute(com.smartmarket.kiosk.data.model_data.Route(state.route, cachedDistance))
        }

        val hasRoute = state.route.isNotEmpty()
        val routeStatus = when (state.status) {
            TrolleyStatus.NAVIGATING -> "Navigating (simulation)"
            TrolleyStatus.STOPPED -> "Stopped at the last point (simulation)"
            TrolleyStatus.ARRIVED -> "Arrived at destination (simulation)"
            TrolleyStatus.POSITION_LOST -> "Position lost - stopped safely"
            else -> state.message ?: "No navigation command yet"
        }
        binding.tvNavStatus.text = "Trolley status: $routeStatus"

        // Foto hanya ditampilkan bila produk yang dipilih cocok dengan tujuan aktif.
        val productId = (requireActivity() as com.smartmarket.kiosk.MainActivity).navigationProductId
        val product = produkTujuanAktif(productId, state)
        binding.productDestination.visibility = if (product != null) View.VISIBLE else View.GONE
        if (product != null && renderedProductId != product.id) {
            renderedProductId = product.id
            FotoProduk.tampilkan(binding.imgDestinationProduct, product)
            binding.tvDestinationProduct.text = product.name
        }

        binding.btnCancel.isEnabled = state.source == TrolleySource.DEMO && state.status == TrolleyStatus.NAVIGATING
        binding.btnStart.text = if (state.status == TrolleyStatus.STOPPED) "Resume simulation" else "Start navigation"
        binding.btnStart.isEnabled = selectedDestinationId != null && (!hasRoute || state.status == TrolleyStatus.STOPPED || state.status == TrolleyStatus.ARRIVED)
    }

    // Mengamati data posisi dari server UWB selama halaman peta aktif.
    private fun observeUwb() {
        val uwb = appContainer.uwbRepository
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                uwb.state.collectLatest { s ->
                    renderUwb(s)
                }
            }
        }
    }

    // Menampilkan status UWB dan posisi yang valid pada peta.
    private fun renderUwb(s: com.smartmarket.kiosk.data.uwb.UwbState) {
        // Posisi asli hanya digambar pada mode area UWB, tidak pada denah rak contoh.
        if (s.connected) {
            binding.mapView.setLiveArea(s.roomWidthM, s.roomHeightM, s.roomOriginXM, s.roomOriginYM)
        } else {
            binding.mapView.setLiveArea(0f, 0f, 0f, 0f)
        }
        if (s.connected && s.tagOnline && !s.stale && s.x != null && s.y != null) {
            binding.mapView.setRealPosition(s.x, s.y)
        } else {
            binding.mapView.setRealPosition(null, null)
        }
        binding.tvUwbStatus.text = when {
            !s.connected -> "UWB: tidak terhubung"
            s.tagOnline && !s.stale && s.x != null && s.y != null ->
                String.format(java.util.Locale.US,
                    "UWB: (%.2f, %.2f) m · area %.1f × %.1f m. Rak belum dikalibrasi.",
                    s.x, s.y, s.roomWidthM, s.roomHeightM)
            else -> "UWB terhubung · posisi tag belum tersedia"
        }
    }

    // Dijalankan saat halaman berhenti terlihat; digunakan untuk menghentikan pekerjaan yang tidak diperlukan.
    override fun onStart() {
        super.onStart()
        appContainer.uwbRepository.start()
    }

    override fun onStop() {
        super.onStop()
        appContainer.uwbRepository.pause()
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        FotoProduk.clear(binding.imgDestinationProduct)
        renderedProductId = null
        lastRoute = null
        _binding = null
    }
}
