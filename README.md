# Smart Market

Project aplikasi pelanggan Android, layar troli Linux, dan backend pengembangan.

- `app/` ? aplikasi Android pelanggan. Buka folder repository ini di Android Studio.
- `linux-kiosk/` ? aplikasi layar sentuh troli untuk Linux, Orange Pi dan Raspberry Pi; cara menjalankan ada di `linux-kiosk/README.md`.
- `backend/` ? backend FastAPI pengembangan; petunjuk instalasi ada di `backend/README.md`. Backend ini berbeda dari layanan toko yang sedang digunakan perangkat.
- `gradle/` dan file Gradle di root ? konfigurasi build Android.

## Status integrasi

Android terhubung ke API login dan katalog server toko. Layar troli menggunakan layanan toko dan UWB. Kode QR pada layar troli masih untuk uji tampilan; penyandingan akun dan sinkronisasi keranjang Android-troli belum tersedia. Registrasi pelanggan, histori, diskon, dan pembayaran kartu memerlukan integrasi backend. Navigasi fisik dan pembayaran produksi belum tersedia.

Konfigurasi lokal, kredensial, database dan hasil build tidak disertakan.
