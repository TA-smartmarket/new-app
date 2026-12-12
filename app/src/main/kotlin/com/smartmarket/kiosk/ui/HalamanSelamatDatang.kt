// PENJELASAN FILE: Mengatur layar awal: tombol mulai belanja dan status koneksi UWB.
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
import com.smartmarket.kiosk.R
import com.smartmarket.kiosk.NavigasiHalaman
import com.smartmarket.kiosk.appContainer
import com.smartmarket.kiosk.databinding.FragmentIdleBinding
import com.smartmarket.kiosk.data.uwb.statusLabel
import com.smartmarket.kiosk.data.uwb.sourceLabel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Layar selamat datang saat sesi belanja belum aktif. Tidak ada login; tombol "Start shopping" memulai sesi lokal. Status kecil menunjukkan koneksi UWB tanpa membuat posisi palsu. */
class HalamanSelamatDatang : Fragment() {

    private var _binding: FragmentIdleBinding? = null
    private val binding get() = _binding!!

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentIdleBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Dijalankan setelah tampilan dibuat; menyiapkan data dan tindakan tombol pada halaman.
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnStartShopping.setOnClickListener {
            (requireActivity() as NavigasiHalaman).showBeranda()
        }

        val uwb = appContainer.uwbRepository

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                uwb.state.collectLatest { s ->
                    binding.tvIdleStatus.text = buildString {
                        append(s.sourceLabel())
                        append(" · ")
                        append(s.statusLabel())
                    }
                    binding.idleDot.background.setTint(
                        ContextCompat.getColor(requireContext(), dotColor(s)),
                    )
                }
            }
        }
    }

    private fun dotColor(s: com.smartmarket.kiosk.data.uwb.UwbState): Int = when {
        s.connected && s.tagOnline && !s.stale -> R.color.sm_green
        s.connected -> R.color.sm_warning
        else -> R.color.sm_muted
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
        _binding = null
    }
}