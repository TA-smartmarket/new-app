# Smart Market untuk Linux dan layar sentuh

Versi ini berjalan sebagai aplikasi web lokal dalam browser Linux, sehingga kode yang sama dapat dipakai pada Linux x86-64, Raspberry Pi, dan Orange Pi yang memiliki browser dan dukungan grafis. Ukuran tampilan mengikuti layar; tombol dapat dipakai dengan sentuhan maupun mouse. Keyboard layar muncul saat kolom dipilih pada perangkat sentuh, atau dapat dibuka dengan ikon keyboard di kanan atas.

## Coba di komputer sekarang

Di terminal dari folder `linux-kiosk` jalankan `python server.py`, lalu buka `http://127.0.0.1:8765` di browser. Untuk berhenti tekan Ctrl+C. Di Windows gunakan `python`; di Linux gunakan `python3`.

## Raspberry Pi / Orange Pi

Siapkan Linux yang kompatibel dengan perangkat, Python 3, Chromium, dan sistem grafis yang sesuai dengan driver layar sentuh/HDMI. Untuk menguji, jalankan `chmod +x start-kiosk.sh` lalu `./start-kiosk.sh` dari sesi grafis. Skrip juga mendukung sesi terminal yang menjalankan compositor Wayland `cage`; compositor dan izin akses layar/input harus tersedia. HDMI dan layar sentuh perlu diuji pada perangkat aslinya.

Pada Orange Pi 3B yang dipasang untuk proyek ini, kiosk menggunakan Cage dan jendela WebKitGTK layar penuh (`webkit-kiosk.py`; membutuhkan `python3-gi`, `gir1.2-gtk-3.0`, dan `gir1.2-webkit2-4.1`). Pilih dengan `SMARTMARKET_BROWSER=webkit-shell` di `kiosk.env`. Driver grafis sistem belum menyediakan akselerasi GPU yang berfungsi untuk browser, sehingga mode render CPU dipakai dan scroll masih dapat terasa lambat. Tampilan menonaktifkan beberapa efek untuk mengurangi beban. Mode otomatis disiapkan pada tty1; service lama `lcd-dashboard.service` dinonaktifkan tanpa menghapus filenya.

Simpan salinan `config.example.env` ke `~/.config/smart-market/kiosk.env`, lalu ubah alamat dan tag bila diperlukan. Jangan simpan password server pada file ini atau di aplikasi browser. Di menu Pengaturan, pilihan mulai otomatis membuat/menghapus entri XDG autostart untuk **sesi desktop** pengguna. Untuk perangkat tanpa desktop, jalankan sekali `chmod +x install-tty-autostart.sh && ./install-tty-autostart.sh` sebagai pengguna kiosk; ini memasang hook pada `.profile` untuk membuka aplikasi saat login tty1 dan toggle mulai otomatis aktif. Admin tetap harus mengatur login otomatis tty1 sesuai distribusi dan menyiapkan `cage` serta izin GPU/input. Hook tty tidak mengubah pengaturan login sistem secara otomatis.

## Status integrasi

Katalog dan keranjang dibaca dari server toko. Katalog diperiksa ulang setiap 5 detik dan foto produk ditampilkan bila tersedia dari server. Bila server tidak terhubung, aplikasi tidak menggantinya dengan produk contoh. Server saat ini memiliki satu troli aktif; data yang dinonaktifkan tetap disimpan untuk menjaga riwayat transaksi.

Peta menampilkan denah tiga rak dan 12 titik dari aplikasi sebelumnya. Tombol Take me there menandai titik rak produk sesuai pemetaan pada `product-layout.json`. Contoh pemetaan ada pada `product-layout.reference.json`, berdasarkan denah lama dan harus diperiksa di lokasi. Denah belum dikalibrasi terhadap area UWB, sehingga posisi troli tidak ditumpangkan pada denah tersebut. Koordinat UWB ditampilkan sebagai teks bila tag mengirim data valid dan mutakhir. Jika tag belum tersedia atau koneksi putus, posisi dinyatakan tidak tersedia. Lokasi rak, pengendalian motor dan navigasi otomatis belum terintegrasi; aplikasi tidak menampilkan gerak simulasi sebagai posisi nyata. Peta fisik dan lokasinya masih perlu diverifikasi di lokasi pengujian.

Pembayaran produksi dan diskon belum tersedia. Checkout sandbox telah dinonaktifkan dalam pengaturan server; jangan menganggap keranjang sebagai pembayaran yang telah dilakukan.

Login server toko dapat dilakukan melalui Pengaturan. Jika pengguna memilih menyimpannya, username dan password ditulis ke `~/.config/smart-market/shop-credentials.json` dengan izin `0600`, lalu dipakai untuk masuk kembali setelah boot atau gangguan jaringan. Password tersimpan sebagai teks biasa di perangkat dan tidak dikirim ke browser. Gunakan akun khusus kiosk yang berbeda dari akun SSH. Tombol putuskan akun akan menghapus berkas login lokal; token hanya disimpan di memori proses.

Server UWB memakai `https://uwb.103-155-224-184.sslip.io`; alamat dapat diubah dalam konfigurasi. Kredensial SSH tidak dibutuhkan untuk membaca endpoint UWB yang digunakan aplikasi.

## QR akun pelanggan

Layar awal dapat membuat QR penyandingan berumur singkat melalui server toko. Pelanggan masuk di aplikasi Android, membuka Cart, memilih Scan trolley QR, lalu menyetujui permintaan. Kata sandi dan kode khusus perangkat tidak disertakan di QR. Pilihan Continue as guest tetap tersedia. Pada Orange Pi pasang paket `qrencode`; sebagai alternatif Python dapat menggunakan paket `qrcode` dan Pillow. Kedua perangkat harus dapat mengakses server toko. Server harus menjalankan versi `server-toko` yang memiliki endpoint pairing. Jika koneksi terganggu, layar akan mencoba membuat QR kembali secara otomatis, atau pengguna dapat memilih Try again.

## Kalibrasi penanda troli

Penanda biru dan titik terdekat hanya ditampilkan jika `SMARTMARKET_MAP_CALIBRATED=1`, data UWB valid dan baru, frame cocok, dan ukuran peta UWB 9 x 6 meter. Mode ini menganggap origin UWB berada di kiri bawah denah, sumbu X ke kanan dan Y ke atas. Periksa origin, skala, sumbu, orientasi dan lokasi rak secara fisik sebelum mengaktifkannya di kiosk.env, lalu mulai ulang kiosk. Jika belum cocok, biarkan 0 dan lakukan kalibrasi; jangan menampilkan perkiraan sebagai posisi aktual. Titik terdekat adalah pendekatan dari posisi, bukan lokasi yang dibulatkan secara pasti.
