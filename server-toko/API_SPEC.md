# Kontrak API Smart Cashier Terintegrasi Smart Trolley

**Base URL** `https://103-155-224-184.sslip.io/api`  
**Lingkungan pembayaran** Midtrans Sandbox, Core API QRIS (GoPay).  
**Klien** ESP32 milik tim Pariz dan aplikasi mobile milik tim Zaki.

Semua path di bawah relatif terhadap Base URL. Di luar API, `GET https://103-155-224-184.sslip.io/` menyajikan antarmuka web HTML. ID sesi, ID order, token, URL gambar, dan waktu pada contoh adalah ilustrasi. Gunakan nilai dari respons aktual untuk mengirim permintaan berikutnya.

## Alur integrasi

1. **Zaki** melakukan login, memuat `GET /trolleys`, lalu membuka sesi pada troli yang tersedia. Simpan `session_id` dari respons `201`. Jika permintaan membuka sesi terputus, baca `my_session` di daftar troli sebelum mencoba lagi.
2. **Pariz** mengirim tag ke `POST /sessions/{session_id}/cart` memakai token pelanggan pemilik sesi. ESP32 perlu mendapatkan konteks sesi itu dari alur integrasi tim. Endpoint ini memeriksa identitas pelanggan. Tidak ada token perangkat khusus di API saat ini.
3. **Zaki** menampilkan keranjang dari `GET /sessions/{session_id}`, lalu memanggil `POST /checkout`. Tampilkan gambar dari `qr_url` dan simpan `order_id`.
4. Setelah pengguna membayar, baca lagi detail sesi atau riwayat transaksi. Tampilkan “Lunas” ketika backend mengembalikan `PAID`. Midtrans mengirim notifikasi langsung ke webhook server.

## Header dan tipe data

```http
Authorization: Bearer <token_dari_login>
Content-Type: application/json
Accept: application/json
```

Gunakan `Authorization` untuk route yang memerlukan login. Kirim body POST sebagai objek JSON. Batas body adalah 4.096 byte untuk route aplikasi dan 65.536 byte untuk webhook. Pada route tanpa parameter, kirim `{}`. GET tidak memerlukan body.

Token login tersimpan di memori backend. Setelah logout atau restart layanan, lakukan login lagi jika mendapat `401`. Sesi belanja tersimpan di MySQL dan bisa ditemukan kembali melalui `my_session` pada akun yang sama. Nilai harga dan total berupa angka rupiah. Timestamp pembayaran memakai UTC dengan bentuk `YYYY-MM-DD HH:MM:SS`.

## Kesehatan dan akun

| Metode dan path | Akses | Body | Respons sukses |
|---|---|---|---|
| `GET /health` | Publik | — | `200 {"status":"ok"}` |
| `POST /register` | Publik | `{"username":"pelanggan_demo","password":"<kata_sandi_baru>"}` | `201 {"message":"Akun pelanggan dibuat. Silakan masuk."}` |
| `POST /login` | Publik | `{"username":"pelanggan_demo","password":"<kata_sandi>"}` | `200 {"token":"<token_dari_login>","name":"pelanggan_demo","role":"user","mysql_catalog":true}` |
| `POST /logout` | `user` atau `admin` | `{}` | `200 {"message":"Sudah keluar."}` |

Pendaftaran menghasilkan akun `user`. Nama pengguna terdiri dari 3–80 karakter huruf ASCII, angka, atau `_ . @ -` dan dinormalisasi menjadi huruf kecil. Kata sandi saat pendaftaran berukuran 8–128 karakter. Akun `admin` memakai endpoint login yang sama. Username terpakai menghasilkan `409`, kredensial salah menghasilkan `401`.

## Katalog

| Metode dan path | Akses | Contoh respons `200` |
|---|---|---|
| `GET /catalog` | `user` atau `admin` | `[{"product_id":1,"rfid_tag":"DUMMY-SUSU-A101","product_name":"Susu UHT 250 ml (Dummy)","price":7500,"stock":10}]` |

### Pengelolaan admin

Semua endpoint berikut memerlukan token Bearer dari akun `admin`. Harga memakai rupiah bulat dan stok tidak boleh negatif. Perubahan langsung disimpan di `smart_market.PRODUCTS`.

| Endpoint | Body / hasil |
| --- | --- |
| `POST /admin/products` | `{"rfid_tag":"TAG-001","product_name":"Nama produk","price":7500,"stock":10}`; menghasilkan produk baru (`201`) |
| `PATCH /admin/products/{product_id}` | `{"price":8000}` untuk mengganti harga, atau `{"stock_delta":5}` / `{"stock_delta":-5}` untuk menambah atau mengurangi stok |
| `POST /admin/products/{product_id}/image` | `{"image_base64":"<JPEG dalam base64>"}`; admin saja, JPEG maksimal 2 MB. Gambar tersimpan sebagai berkas di VPS dan ditautkan ke ID produk. Respons berisi `image_url`. |
| `GET /product-images/{product_id}` | Publik; mengembalikan gambar JPEG produk jika tersedia. `GET /catalog` juga mengirim `image_url` atau `null`. |
| `GET /admin/dashboard` | Ringkasan produk dan stok, transaksi lunas, omzet tujuh hari terakhir, komposisi status, serta lima order terbaru. |
| `GET /admin/payments?date=2026-12-12&limit=10&page=1` | Log berdasarkan tanggal transaksi WIB (`date` opsional), jumlah data per halaman 1–100, dan nomor halaman mulai 1. Respons berisi `summary.records`, `summary.transactions`, `summary.revenue`, `payments`, `page`, `limit`, `date`, dan `total_pages`. |

Order yang sudah dibuat menyimpan harga pada `sc_payment_items`. Mengubah harga produk tidak mengubah nilai transaksi lama.
| `GET /products` | `user` | `[{"product_id":1,"epc":"DUMMY-SUSU-A101","name":"Susu UHT 250 ml (Dummy)","price_idr":7500,"stock":10}]` |

Keduanya membaca `smart_market.PRODUCTS`. `rfid_tag` dan `epc` menunjukkan tag yang dikirim ESP32 sebagai `rfid_uid`. Daftar dapat kosong. Label “Dummy” pada contoh di atas memang bagian dari nama produk pada katalog uji. Stok dapat berubah sesudah katalog dibaca.

## Troli dan kepemilikan sesi

| Metode dan path | Akses | Body | Contoh respons |
|---|---|---|---|
| `GET /trolleys` | `user` | — | `200 [{"id":"TROLLEY-01","available":1,"my_session":null}]` |
| `POST /trolleys/{trolley_id}/sessions` | `user` | `{}` | `201 {"session_id":"11111111111111111111111111111111","trolley_id":"TROLLEY-01","status":"OPEN"}` |
| `POST /sessions/{session_id}/close` | Pemilik sesi | `{}` | `200 {"trolley_id":"TROLLEY-01","status":"CLOSED"}` |
| `POST /trolleys/{trolley_id}/reset` | `admin` | `{"session_id":"11111111111111111111111111111111"}` atau `{}` | `200 {"trolley_id":"TROLLEY-01","status":"available"}` |

`available` pada daftar adalah angka `1` atau `0`. Ketika troli dipakai akun yang sedang login, `my_session` berisi ID sesinya. Jika troli dipakai pelanggan lain, `available` bernilai `0` dan `my_session` bernilai `null`. Percobaan membuka troli yang sudah dipakai menghasilkan `409`.

Pada reset admin, sertakan `session_id` yang hendak ditutup agar server dapat mendeteksi pergantian sesi (`409`). Reset tanpa ID menargetkan sesi yang sedang aktif. Menutup sesi atau mereset troli mengosongkan keranjang. Jika order QRIS masih menunggu, server memeriksa status ke Midtrans dan dapat meminta pembatalan. Selama statusnya belum bisa dipastikan, tangani respons error dan baca ulang sesi.

## Keranjang dan tag RFID

`POST /sessions/{session_id}/cart` memerlukan token pemilik. `POST /sessions/{session_id}/events` mendukung format dan respons yang sama. Kirim tepat satu pengenal produk. `action` menerima `ADD` atau `REMOVE` dan nilai bawaannya `ADD`.

| Operasi | Body JSON |
|---|---|
| ESP32 memindai barang masuk | `{"rfid_uid":"DUMMY-SUSU-A101","action":"ADD"}` |
| ESP32 memindai barang keluar | `{"rfid_uid":"DUMMY-SUSU-A101","action":"REMOVE"}` |
| Tombol tambah pada aplikasi | `{"product_id":1}` |
| Tombol hapus pada aplikasi | `{"product_id":1,"action":"REMOVE"}` |
| Klien lama yang mengirim EPC | `{"epc":"DUMMY-SUSU-A101","action":"ADD"}` |

`rfid_uid` adalah string. `product_id` adalah ID positif dari katalog. Pemindaian berulang untuk barang yang sama menghasilkan satu item dalam sesi. Menambah melalui `product_id` lalu memindai tag barang itu juga menghasilkan satu item. Pengulangan `REMOVE` untuk produk katalog yang sudah keluar mengembalikan isi keranjang terkini.

Contoh respons `200` setelah penambahan:

```json
{
  "items": [
    {"product_id": 1, "epc": "DUMMY-SUSU-A101", "name": "Susu UHT 250 ml (Dummy)", "price_idr": 7500}
  ],
  "total_idr": 7500
}
```

Contoh respons setelah item terakhir dihapus adalah `200 {"items":[],"total_idr":0}`. Tag yang belum terdaftar menghasilkan `404`. Stok habis, tag berada di troli lain, sesi tertutup, atau keranjang terkunci selama pembayaran menghasilkan `409`.

### Membaca sesi

`GET /sessions/{session_id}` memerlukan token pemilik. Pembacaan sesi milik pelanggan lain menghasilkan `404`. Contoh respons `200` sebelum checkout:

```json
{
  "items": [
    {"product_id": 1, "epc": "DUMMY-SUSU-A101", "name": "Susu UHT 250 ml (Dummy)", "price_idr": 7500}
  ],
  "total_idr": 7500,
  "session": {"id": "11111111111111111111111111111111", "trolley_id": "TROLLEY-01", "state": "OPEN"},
  "payment": null
}
```

Setelah order dibuat, `payment` berisi `id`, `session_id`, `jumlah_barang`, `total_idr`, `status`, `created_at`, `paid_at` dan `qr_url`. Setelah settlement berhasil, `session.state` menjadi `CLOSED`, `items` menjadi `[]` dan total keranjang menjadi `0`. Nominal yang sudah dibayar tetap ada di `payment.total_idr`.

## Checkout QRIS

**`POST /checkout` · pemilik sesi.** Kirim ID sesi dari respons saat membuka troli.

```json
{"session_id":"11111111111111111111111111111111"}
```

Server membaca harga dan stok dari MySQL, membekukan rincian order, dan mengirim nominal ke Midtrans. Contoh struktur respons `200` untuk QR yang berhasil diterbitkan:

```json
{
  "id": "SC-22222222222222222222222222222222",
  "order_id": "SC-22222222222222222222222222222222",
  "session_id": "11111111111111111111111111111111",
  "jumlah_barang": 1,
  "total_idr": 7500,
  "gross_amount": 7500,
  "status": "PENDING",
  "created_at": "2026-12-10 01:00:00",
  "paid_at": null,
  "qr_url": "https://example.invalid/ilustrasi-qr.png"
}
```

`id` dan `order_id` mengacu pada pembayaran yang sama. `qr_url` dalam contoh hanya menunjukkan tipe data. Aplikasi merender URL HTTPS yang benar-benar diterima saat checkout. Jika koneksi terputus atau mendapat `502`, ulangi `POST /checkout` dengan `session_id` yang sama. Backend memakai kembali order tersebut. Untuk menunggu pembayaran, baca `GET /sessions/{session_id}` atau `GET /payments`. Memanggil `close` saat menunggu QR dapat membatalkan pembayaran.

Dua route kompatibilitas tersedia bagi klien yang memakai alur dua permintaan:

| Metode dan path | Body | Hasil `200` |
|---|---|---|
| `POST /sessions/{session_id}/checkout` | `{}` | Ringkasan saja, misalnya `{"session_id":"11111111111111111111111111111111","jumlah_barang":1,"total_idr":7500}`. |
| `POST /sessions/{session_id}/payments` | `{"expected_total":7500,"expected_count":1}` atau `{}` | Membuat atau mengambil pembayaran dengan struktur yang sama seperti `POST /checkout`. Jika memakai konfirmasi total dan jumlah, kirim kedua angka. Saat pembuatan, nilai yang berbeda dari keranjang menghasilkan `409`. |

### Memeriksa status order

`GET /payments/{order_id}/status` memerlukan token pelanggan pemilik order. Respons `200` berisi data pembayaran dengan `id`, `order_id`, `session_id`, `gross_amount`, `total_idr`, `status`, `paid_at`, dan `qr_url`. Jika status lokal masih `PENDING`, backend meminta status terbaru ke Midtrans. Pada `settlement`, backend menyimpan `PAID`, memotong stok, dan melepas troli dalam satu transaksi database. Order yang bukan milik pelanggan menghasilkan `404`.

Setelah QRIS dari `POST /checkout` tampil, web memeriksa endpoint status otomatis setiap 4 detik selama order `PENDING`; tombol **Periksa pembayaran** tetap tersedia. Aplikasi mobile Zaki juga perlu memanggil `GET /payments/{order_id}/status` setiap 3–5 detik selama layar pembayaran aktif dan status masih `PENDING`. Hentikan polling saat status `PAID` atau `CANCELLED`, perbarui tampilan troli serta riwayat, dan lanjutkan polling setelah gangguan jaringan sementara. Jangan membuat order baru pada tiap polling; gunakan `order_id` dari respons checkout yang sama.

## Riwayat pembayaran

`GET /payments` dengan token `user` mengembalikan transaksi pelanggan tersebut, yang terbaru lebih dulu. Tanpa riwayat, hasilnya `200 []`. Contoh transaksi lunas:

```json
[
  {
    "id": "SC-22222222222222222222222222222222",
    "trolley_id": "TROLLEY-01",
    "jumlah_barang": 1,
    "total_idr": 7500,
    "status": "PAID",
    "created_at": "2026-12-10 01:00:00",
    "paid_at": "2026-12-10 01:02:00",
    "items": [
      {"payment_id":"SC-22222222222222222222222222222222","name":"Susu UHT 250 ml (Dummy)","unit_price":7500,"quantity":1}
    ]
  }
]
```

`PENDING` berarti menunggu pembayaran atau konfirmasi, `PAID` berarti lunas, dan `CANCELLED` berarti dibatalkan, ditolak, gagal, atau kedaluwarsa. Data riwayat lama dapat memiliki ID dengan format lama atau rincian `items` kosong. Perlakukan ID sebagai string.

## Webhook Midtrans

**`POST https://103-155-224-184.sslip.io/api/payment/webhook`** merupakan URL notifikasi yang perlu disetel pada merchant Sandbox. Panggilan berasal dari Midtrans tanpa Bearer token pelanggan. ESP32 dan mobile membaca hasilnya melalui detail sesi atau riwayat.

Saat membuat charge QRIS, backend menyertakan header `X-Override-Notification` dengan URL webhook di atas. Dengan demikian, notifikasi untuk order baru diarahkan ke endpoint ini meskipun pengaturan URL pada Dashboard Sandbox belum tersimpan. Uji URL Dashboard dengan `order_id` berawalan `payment_notif_test_` dijawab HTTP 200 tanpa akses atau perubahan database. Transaksi nyata tetap memerlukan signature yang valid dan dikonfirmasi melalui API status Midtrans.

Contoh bentuk payload. Nilai tanda tangan di bawah merupakan penanda tempat:

```json
{
  "order_id": "SC-22222222222222222222222222222222",
  "status_code": "200",
  "gross_amount": "7500.00",
  "transaction_status": "settlement",
  "signature_key": "<128_digit_heksadesimal_dari_midtrans>"
}
```

`order_id`, `status_code`, `gross_amount` dan `signature_key` harus berupa string. Backend memvalidasi tanda tangan SHA-512 dan memeriksa status order tertunda melalui API status Midtrans. Pada settlement yang cocok, satu transaksi database mencatat `PAID`, mengurangi stok, mengosongkan keranjang, dan melepaskan troli. Pengiriman ulang notifikasi untuk pembayaran yang telah diproses tidak memotong stok kedua kali.

Contoh hasil `200 {"order_id":"SC-22222222222222222222222222222222","status":"PAID"}`. Payload kosong menghasilkan `400`, tanda tangan salah menghasilkan `403` saat kredensial tersedia, order tak dikenal menghasilkan `404` setelah tanda tangan lolos. Dokumentasi penyedia menjelaskan format notifikasi dan sumber kunci penandatanganan. [Midtrans Webhooks](https://docs.midtrans.com/docs/https-notification-webhooks) · [Midtrans Access Keys](https://docs.midtrans.com/docs/access-keys)

## Penanganan error

Respons kesalahan aplikasi berbentuk objek dengan properti `error`. Pilih tindakan berdasarkan kode HTTP dan gunakan pesannya untuk menjelaskan penyebab kepada pengguna.

| HTTP | Contoh body | Tindakan klien |
|---|---|---|
| `400` | `{"error":"Kirim salah satu dari rfid_uid atau product_id."}` | Perbaiki payload. Keranjang kosong juga menghasilkan `400` saat membuat order. |
| `401` | `{"error":"Login terlebih dahulu"}` | Login ulang lalu ambil kembali sesi melalui `GET /trolleys`. |
| `403` | `{"error":"Reset troli memerlukan akun admin."}` | Gunakan operasi yang sesuai dengan peran akun. |
| `404` | `{"error":"Produk tidak ditemukan di katalog."}` | Cocokkan tag atau ID dengan katalog. Untuk error sesi, periksa ID dan akun pemilik. |
| `409` | `{"error":"Troli sedang dipakai"}` | Muat ulang daftar troli atau keranjang sebelum mencoba kembali. |
| `502` | `{"error":"Midtrans belum dapat dikonfirmasi. Coba lagi untuk order yang sama."}` | Ulangi checkout pada sesi yang sama setelah jeda. |
| `503` | `{"error":"QRIS Sandbox belum dikonfigurasi pada server."}` | Hubungi pengelola backend. Gangguan MySQL juga dapat menghasilkan `503` dengan pesan tersendiri. |
# Akun dan pusat kontrol super admin

## Bridge RFID MQTT

Bridge (`rfid_bridge.py`) membaca data perangkat dari broker MQTT, mengubah keranjang lewat API, dan menyimpan data sensor ke MySQL.

| Topik | Pengirim | Yang dilakukan bridge |
| --- | --- | --- |
| `smartmarket/trolley/TROLLEY_SENSOR_01/event` | ESP32 RFID + timbangan (`rfid-v1`) | `ITEM_ADDED` menjadi `ADD`, `ITEM_REMOVED` menjadi `REMOVE`. Berat disimpan di `sc_weight_events`. |
| `smartmarket/trolley/TROLLEY_SENSOR_01/status` | ESP32 RFID + timbangan | Status online/offline di panel admin |
| `uwb/home/navigation/position` | Server UWB | Posisi troli disimpan di `sc_trolley_positions`, paling sering sekali per detik |
| `smart_trolley/TROLLEY_01/telemetry` | ESP32 motor (`wideband-navigation`) | Status online troli di panel admin |

`RFID_SCAN` saja tidak mengubah keranjang: firmware baru mengirim `ITEM_ADDED`/`ITEM_REMOVED` setelah beratnya cocok. Pesan yang terkirim dua kali dikenali dari `boot_id` + `seq`. Bila API sedang restart, bridge mencoba lagi selama beberapa detik. Bila MySQL terganggu, keranjang tetap berjalan dan hanya riwayat sensor yang tidak tercatat.

**Waktu.** `received_at` adalah jam server (UTC) saat pesan tiba. Jam perangkat tidak dipakai, jadi tiap ESP32 boleh memiliki jam berbeda. `device_uptime_ms` hanya untuk diagnosis.

**Pemasangan.** Jalankan `06-sensor-iot.sql` satu kali, salin `rfid_bridge.py` dan `sensor_store.py`, lalu `sudo systemctl restart smart-trolley-rfid-bridge`. Tes: `python -m unittest test_rfid_bridge`.

Broker menerima dua jalur, keduanya memakai username dan password: port `8883` (MQTTS, terenkripsi) dan port `1883` (tanpa enkripsi). Klien tidak memerlukan sertifikat sendiri.

Format scan lama berikut tetap didukung:

ESP32 troli 01 menerbitkan scan ke topik `smartmarket/trolley/TROLLEY_SENSOR_01/rfid` (atau `/scan`) dengan JSON `{"rfid_uid":"TAG-001","action":"ADD"}`. `action` dapat berupa `ADD` atau `REMOVE`. Scan tidak boleh dikirim sebagai retained message. Bridge VPS meneruskan scan ke `POST /api/device/rfid/scan` menggunakan token perangkat RFID yang dibatasi pada `TROLLEY-01`; payload API adalah `{"trolley_id":"TROLLEY-01","rfid_uid":"TAG-001","action":"ADD"}`. Endpoint memerlukan header `X-Device-Token`, sesi belanja aktif pada troli, dan produk dengan `PRODUCTS.rfid_tag` yang sama. Respons `200` berisi isi keranjang; `409` berarti belum ada sesi atau keranjang terkunci. `rfid_enabled=false` menghentikan pemindaian. Scan retained diabaikan agar scan lama tidak diputar ulang setelah bridge restart.

Pendaftaran pelanggan `POST /api/register` mengirim `username`, `password`, `email`, dan `phone` (awalan `0` atau `+62`). Respons berisi `account_id`; waktu pendaftaran (`created_at`) tersimpan di MySQL. `POST /api/login` mengembalikan `role`, `account_id`, dan `must_change_password`. Kata sandi disimpan sebagai hash PBKDF2, sehingga tidak dapat dibaca kembali oleh admin. `POST /api/account/change-password` menerima `current_password` dan `new_password`; token login lama dicabut setelah berhasil.

Admin dan super admin dapat membaca `GET /api/admin/accounts?page=1&limit=25` dan `GET /api/admin/accounts/{account_id}/purchases`. Daftar akun mencakup ID, username, email, telepon, role, timestamp, jumlah pembelian, dan total pembayaran lunas. Super admin dapat membuat kata sandi sementara melalui `POST /api/super/accounts/{account_id}/reset-password`; nilai hanya muncul pada respons sekali dan pengguna wajib menggantinya. Endpoint ini tidak dapat mereset super admin.

Khusus super admin, `GET /api/super/overview` menampilkan status komponen, troli, sesi, dan pengaturan; `POST /api/super/settings` menerima `{"key":"rfid_enabled","value":true}` (kunci lain: `app_checkout_enabled`, `trolley_sessions_enabled`, `navigation_uwb_enabled`, `app_poll_seconds`, `uwb_refresh_seconds`). Perubahan dicatat di `sc_audit_log`. `GET /api/super/audit` menampilkan 100 perubahan terbaru.

Perangkat RFID/APP/TROLLEY/UWB memakai token tersendiri yang dibuat lewat `POST /api/super/device-tokens` dengan `{"component":"RFID","device_id":"esp32-01"}`. Token hanya ditampilkan satu kali. Kirim `X-Device-Token: <token>` saat `GET /api/system/config` dan `POST /api/device/heartbeat` dengan JSON `{"status":"online","detail":"opsional"}`. Token dapat dicabut lewat `POST /api/super/device-tokens/{id}/revoke`. `GET /api/super/device-tokens` hanya menampilkan metadata, tidak nilai token.

Status “terhubung” memerlukan heartbeat dalam dua menit terakhir. Tim hardware dan aplikasi perlu mengirim heartbeat dan membaca konfigurasi secara berkala agar panel bisa memantau serta mengendalikan komponen yang berjalan di luar backend. Endpoint keranjang RFID, sesi troli, dan checkout sudah mematuhi sakelar backend terkait. Integrasi UWB pada perangkat harus mematuhi `navigation_uwb_enabled` dan `uwb_refresh_seconds` dari konfigurasi.

## Android Companion authentication (migration 06)

After applying `06-companion-full-name.sql` and restarting the shop API, customers may register with `{"full_name":"Customer Name","email":"customer@example.com","phone":"081234567890","password":"<password>"}`. The server generates a unique internal username and persists the full name; existing username-based registration is still accepted. Login accepts `{"email":"customer@example.com","password":"<password>"}` or the existing username request. Duplicate emails return 409. The Android app stores the bearer token encrypted using Android Keystore, checks it against GET /api/trolleys on startup, and calls POST /api/logout on logout. The current server issues 12-hour in-memory tokens and has no refresh-token endpoint. Expired or revoked tokens require sign-in again.
