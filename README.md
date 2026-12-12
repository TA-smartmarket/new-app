# Smart Market

Project aplikasi pelanggan Android, layar troli Linux, dan backend pengembangan.

- `app/` ? aplikasi Android pelanggan. Buka folder repository ini di Android Studio.
- `linux-kiosk/` ? aplikasi layar sentuh troli untuk Linux, Orange Pi dan Raspberry Pi; cara menjalankan ada di `linux-kiosk/README.md`.
- `server-toko/` ? salinan kode layanan toko yang terpasang di server, tanpa kredensial atau data.
- `backend/` ? backend FastAPI pengembangan; petunjuk instalasi ada di `backend/README.md`. Backend ini berbeda dari layanan toko yang sedang digunakan perangkat.
- `gradle/` dan file Gradle di root ? konfigurasi build Android.

## Status integrasi

Android menggunakan API server toko untuk login, registrasi, katalog, riwayat pembayaran, dan membaca sesi troli milik akun yang sama. Layar troli menggunakan layanan toko dan UWB. Penyandingan QR menggunakan kode sekali pakai yang kedaluwarsa; Android membaca sesi dan keranjang akun yang tersambung dari server. Kamera HP masih perlu diuji langsung saat memindai layar troli. Diskon dan pembayaran kartu memerlukan integrasi backend. Navigasi fisik dan pembayaran produksi belum tersedia.

Konfigurasi lokal, kredensial, database dan hasil build tidak disertakan.
