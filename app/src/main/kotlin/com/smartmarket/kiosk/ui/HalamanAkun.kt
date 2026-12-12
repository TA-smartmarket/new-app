// PENJELASAN FILE: Mengatur halaman akun. Login atau registrasi nyata belum aktif pada aplikasi ini.
package com.smartmarket.kiosk.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.smartmarket.kiosk.databinding.FragmentAccountBinding

/** Halaman akun sementara tanpa login atau registrasi. Halaman ini tidak mengklaim atau membuat autentikasi palsu; backend autentikasi dapat dihubungkan kemudian. */
class HalamanAkun : Fragment() {

    private var _binding: FragmentAccountBinding? = null
    private val binding get() = _binding!!

    // Membuat tampilan halaman dari file XML dan menghubungkannya ke kode.
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentAccountBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Melepas hubungan ke tampilan saat halaman tidak lagi dipakai agar tidak menyimpan tampilan lama.
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}