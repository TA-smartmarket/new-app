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
| `GET /admin/payments?limit=100` | `{"summary":{"transactions":2,"revenue":15000},"payments":[...]}`; `limit` 1–500, default 100. Ringkasan mencakup seluruh transaksi `PAID`, daftar diurutkan dari yang terbaru dan memuat pelanggan, troli, status, waktu, dan rincian barang. |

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
