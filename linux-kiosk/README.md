# Smart Market untuk Linux dan layar sentuh

Versi ini berjalan sebagai aplikasi web lokal dalam browser Linux, sehingga kode yang sama dapat dipakai pada Linux x86-64, Raspberry Pi, dan Orange Pi yang memiliki browser dan dukungan grafis. Ukuran tampilan mengikuti layar; tombol dapat dipakai dengan sentuhan maupun mouse. Keyboard layar muncul saat kolom dipilih pada perangkat sentuh, atau dapat dibuka dengan ikon keyboard di kanan atas.

## Coba di komputer sekarang

Di terminal dari folder `linux-kiosk` jalankan `python server.py`, lalu buka `http://127.0.0.1:8765` di browser. Untuk berhenti tekan Ctrl+C. Di Windows gunakan `python`; di Linux gunakan `python3`.

## Raspberry Pi / Orange Pi

Siapkan Linux yang kompatibel dengan perangkat, Python 3, Chromium, dan sistem grafis yang sesuai dengan driver layar sentuh/HDMI. Untuk menguji, jalankan `chmod +x start-kiosk.sh` lalu `./start-kiosk.sh` dari sesi grafis. Skrip juga mendukung sesi terminal yang menjalankan compositor Wayland `cage`; compositor dan izin akses layar/input harus tersedia. HDMI dan layar sentuh perlu diuji pada perangkat aslinya.

Pada Orange Pi 3B yang dipasang untuk proyek ini, kiosk menggunakan Cage dan jendela WebKitGTK layar penuh (`webkit-kiosk.py`; membutuhkan `python3-gi`, `gir1.2-gtk-3.0`, dan `gir1.2-webkit2-4.1`). Pilih dengan `SMARTMARKET_BROWSER=webkit-shell` di `kiosk.env`. Driver grafis sistem belum menyediakan akselerasi GPU yang berfungsi untuk browser, sehingga mode render CPU dipakai dan scroll masih dapat terasa lambat. Tampilan menonaktifkan beberapa efek untuk mengurangi beban. Mode otomatis disiapkan pada tty1; service lama `lcd-dashboard.service` dinonaktifkan tanpa menghapus filenya.

Simpan salinan `config.example.env` ke `~/.config/smart-market/kiosk.env`, lalu ubah alamat dan tag bila diperlukan. Jangan simpan password server pada file ini atau di aplikasi browser. Di menu Pengaturan, pilihan mulai otomatis membuat/menghapus entri XDG autostart untuk **sesi desktop** pengguna. Untuk perangkat tanpa desktop, jalankan sekali `chmod +x install-tty-autostart.sh && ./install-tty-autostart.sh` sebagai pengguna kiosk; ini memasang hook pada `.profile` untuk membuka aplikasi saat login tty1 dan toggle mulai otomatis aktif. Admin tetap harus mengatur login otomatis tty1 sesuai distribusi dan menyiapkan `cage` serta izin GPU/input. Hook tty tidak mengubah pengaturan login sistem secara otomatis.

## Status integrasi

Produk dan denah saat ini mengikuti data lokal Android. Navigasi yang terlihat adalah simulasi; tombol STOP hanya menghentikan simulasi. Penghubung motor dan pembacaan RFID pada perangkat belum ada; keranjang serta pembayaran terhubung ke API server dalam lingkungan sandbox. Koneksi UWB membaca `GET /api/v1/navigation/map` dan `/api/v1/navigation/position` melalui proxy lokal; URL dapat dikonfigurasi. Respons posisi 404 berarti server terhubung tetapi belum ada tag. Bila server tidak tersedia, aplikasi menyatakan terputus dan tidak memakai posisi lama sebagai posisi langsung. Peta contoh 9 × 6 m tidak otomatis ditumpangkan dengan posisi pada denah server yang berdimensi berbeda; peta toko dan titik rak perlu dikalibrasi terlebih dahulu.

Tab Area UWB telah dihapus dari antarmuka. Posisi UWB hanya dapat ditampilkan pada denah toko setelah koordinat dan dimensinya dikalibrasi terhadap area fisik. Navigasi dan pergerakan troli tetap simulasi sampai perangkat dan pengendalinya terintegrasi.

Login server belanja dapat dilakukan melalui Pengaturan. Sesuai pilihan pengguna, Linux dapat menyimpan username dan password di `~/.config/smart-market/shop-credentials.json` dengan izin `0600` dan mencoba login ulang setelah boot atau gangguan jaringan; file itu berisi password dalam teks biasa, hanya untuk pengguna perangkat tersebut, dan tidak dikirim ke browser. Demi keamanan gunakan akun khusus kiosk dengan password berbeda dari akun SSH. Token tetap hanya di memori proses. Putuskan akun di Pengaturan untuk menghapus file login lokal. Katalog, daftar troli, pembukaan sesi, pembacaan keranjang dan QRIS **sandbox** menggunakan API server; pembukaan sesi, pengembalian troli, dan checkout hanya dikirim setelah tombol terkait ditekan pengguna. Server belum mengirim lokasi rak atau foto pada katalog. Secara bawaan produk server tidak memiliki tombol navigasi aktif. Setelah nomor produk dan lokasi benar-benar diketahui, admin dapat menyalin `product-layout.example.json` menjadi `product-layout.json`, mengganti ID contoh dan node/rak, serta menambahkan foto ke `web/images`. Peta dan pergerakan rute masih simulasi walaupun pemetaan diisi.

Layanan UWB yang ditemukan di server memakai `https://uwb.103-155-224-184.sslip.io`; port internal 8080 hanya bisa diakses dari server itu sendiri. API map berhasil merespons dari komputer pengembang, sedangkan posisi mengembalikan 404 karena belum ada tag. Username/password SSH tidak disimpan pada proyek dan tidak diperlukan untuk membaca API navigasi publik tersebut.

## QR akun pelanggan

Layar awal dapat membuat QR penyandingan berumur singkat melalui server toko. Pelanggan masuk di aplikasi Android, membuka Cart, memilih Scan trolley QR, lalu menyetujui permintaan. Kata sandi dan kode khusus perangkat tidak disertakan di QR. Pilihan Continue as guest tetap tersedia. Pada Orange Pi pasang paket `qrencode`; sebagai alternatif Python dapat menggunakan paket `qrcode` dan Pillow. Kedua perangkat harus dapat mengakses server toko. Server harus menjalankan versi `server-toko` yang memiliki endpoint pairing.
