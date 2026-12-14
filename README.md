# Smart Market

Project aplikasi pelanggan Android, layar troli Linux, dan backend pengembangan.

- `app/` ? aplikasi Android pelanggan. Buka folder repository ini di Android Studio.
- `linux-kiosk/` ? aplikasi layar sentuh troli untuk Linux, Orange Pi dan Raspberry Pi; cara menjalankan ada di `linux-kiosk/README.md`.
- `server-toko/` ? salinan kode layanan toko yang terpasang di server, termasuk halaman admin dan contoh gambar produk; kredensial dan isi database tidak disertakan.
- `backend/` ? backend FastAPI pengembangan; petunjuk instalasi ada di `backend/README.md`. Backend ini berbeda dari layanan toko yang sedang digunakan perangkat.
- `gradle/` dan file Gradle di root ? konfigurasi build Android.

## Status integrasi

Android menggunakan API server toko untuk login, registrasi, katalog, riwayat pembayaran, dan membaca sesi troli milik akun yang sama. Layar troli menggunakan layanan toko dan UWB. Penyandingan QR menggunakan kode sekali pakai yang kedaluwarsa; pemindaian dengan kamera HP dan koneksi ke layar troli sudah diuji. Katalog layar troli diperbarui berkala dari server. Diskon dan pembayaran kartu memerlukan integrasi backend. Navigasi fisik dan pembayaran produksi belum tersedia.

Katalog dan daftar troli aktif memakai kolom `is_active`; jalankan migrasi `server-toko/05-active-inventory.sql` setelah mencadangkan database dan memastikan tidak ada sesi troli aktif. Produk dan troli nonaktif tetap disimpan untuk menjaga riwayat. Layar troli hanya menampilkan peta dan posisi yang tersedia dari UWB; rute simulasi tidak digunakan. Checkout sandbox dinonaktifkan melalui pengaturan server sampai pembayaran produksi siap. Kode layar Android lama masih ada di proyek, tetapi bukan activity yang diluncurkan aplikasi pelanggan.

Perubahan server yang menggabungkan penyandingan QR dan penyaringan data aktif dengan fitur RFID/workspace terbaru masih perlu diterapkan saat tidak ada sesi belanja aktif; versi yang sedang berjalan mungkin berbeda. Pastikan membandingkan file server terbaru sebelum deployment, karena server dapat diperbarui anggota tim lain.

Konfigurasi lokal, kredensial, database dan hasil build tidak disertakan.
