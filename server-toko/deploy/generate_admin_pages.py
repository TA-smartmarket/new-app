from pathlib import Path

root = Path(__file__).resolve().parents[1]

pages = {
    'dashboard': {
        'file': 'admin-dashboard.html',
        'title': 'Dashboard',
        'intro': 'Ringkasan toko',
        'description': 'Pantau penjualan, persediaan, dan aktivitas transaksi terbaru.',
        'content': '''
<section class="metric-grid" aria-label="Ringkasan utama">
 <article class="metric-card"><div class="metric-icon blue">Rp</div><p>Total pemasukan</p><strong id="metric-revenue">—</strong><small>Dari transaksi lunas</small></article>
 <article class="metric-card"><div class="metric-icon rose">✓</div><p>Transaksi lunas</p><strong id="metric-transactions">—</strong><small>Semua waktu</small></article>
 <article class="metric-card"><div class="metric-icon teal">▦</div><p>Produk terdaftar</p><strong id="metric-products">—</strong><small>Item dalam katalog</small></article>
 <article class="metric-card"><div class="metric-icon amber">!</div><p>Stok menipis</p><strong id="metric-low-stock">—</strong><small>Produk dengan stok 5 atau kurang</small></article>
</section>
<div class="dashboard-grid">
 <section class="admin-card chart-card"><div class="card-head"><div><span class="section-kicker">PENJUALAN</span><h2>7 hari terakhir</h2><p>Omzet dari pembayaran lunas, menurut tanggal UTC.</p></div><a class="text-link" href="/admin/bookkeeping">Lihat pembukuan →</a></div><div id="sales-chart" class="chart-host" aria-label="Grafik omzet tujuh hari"></div></section>
 <section class="admin-card status-card"><div class="card-head"><div><span class="section-kicker">TRANSAKSI</span><h2>Status pembayaran</h2><p>Komposisi seluruh order.</p></div></div><div class="status-chart-wrap"><div id="status-chart" class="status-chart"></div><div id="status-legend" class="status-legend"></div></div></section>
</div>
<section class="admin-card"><div class="card-head"><div><span class="section-kicker">AKTIVITAS</span><h2>Transaksi terbaru</h2><p>Lima transaksi terakhir.</p></div><a class="text-link" href="/admin/bookkeeping">Buka semua log →</a></div><div id="recent-payments" class="recent-list"></div></section>'''
    },
    'inventory': {
        'file': 'admin-inventory.html',
        'title': 'Inventaris',
        'intro': 'Kelola produk',
        'description': 'Tambah produk, ubah harga dan stok, serta ganti gambar produk.',
        'content': '''
<section class="admin-card"><div class="card-head"><div><span class="section-kicker">PRODUK BARU</span><h2>Tambah ke inventaris</h2><p>Data produk langsung tersimpan di MySQL. Gambar disimpan di server.</p></div></div>
 <form id="add-product" class="product-form"><label>Nama produk<input name="product_name" required maxlength="100" placeholder="Contoh: Indomie Goreng"></label><label>Tag RFID<input name="rfid_tag" required maxlength="50" placeholder="Kode unik RFID"></label><label>Harga (Rp)<input name="price" type="number" min="1" max="2147483647" step="1" required></label><label>Stok awal<input name="stock" type="number" min="0" max="2147483647" step="1" required></label><label class="file-field">Gambar produk (opsional)<input name="image" type="file" accept="image/jpeg,image/png,image/webp"><small>JPG, PNG, atau WebP. Otomatis dioptimalkan sebelum disimpan.</small></label><div class="form-submit"><button class="primary-button" type="submit">Tambah produk</button></div></form><p id="inventory-feedback" class="feedback" role="status"></p>
</section>
<section class="admin-card"><div class="card-head"><div><span class="section-kicker">INVENTARIS</span><h2>Daftar produk</h2><p id="inventory-count">Memuat produk…</p></div><div class="card-actions"><input id="product-search" type="search" placeholder="Cari nama atau RFID" aria-label="Cari produk"><button id="refresh-products" type="button">Muat ulang</button></div></div><div id="inventory-grid" class="inventory-grid" aria-live="polite"></div></section>'''
    },
    'bookkeeping': {
        'file': 'admin-bookkeeping.html',
        'title': 'Pembukuan',
        'intro': 'Log pembelian',
        'description': 'Pilih tanggal dan jumlah data untuk meninjau transaksi dengan cepat.',
        'content': '''
<section class="admin-card"><div class="card-head"><div><span class="section-kicker">FILTER TRANSAKSI</span><h2>Cari log pembelian</h2><p>Tanggal memakai zona waktu WIB. Tampilan awal menunjukkan transaksi hari ini.</p></div></div>
 <form id="log-filter" class="filter-row"><label>Tanggal<input id="log-date" type="date"></label><label>Data per halaman<select id="log-limit"><option value="10">10 data</option><option value="25">25 data</option><option value="50">50 data</option><option value="100">100 data</option></select></label><button class="primary-button" type="submit">Terapkan</button><button id="clear-log-date" type="button">Semua tanggal</button></form>
</section>
<div class="bookkeeping-metrics"><article class="admin-card mini-stat"><span>Transaksi sesuai filter</span><strong id="log-records">—</strong></article><article class="admin-card mini-stat"><span>Sudah lunas</span><strong id="log-paid">—</strong></article><article class="admin-card mini-stat"><span>Pemasukan lunas</span><strong id="log-revenue">—</strong></article></div>
<section class="admin-card"><div class="card-head"><div><span class="section-kicker">PEMBUKUAN</span><h2>Daftar transaksi</h2><p id="log-meta">Memuat data…</p></div></div><div class="table-scroll"><table class="log-table"><thead><tr><th>Tanggal</th><th>Order / pelanggan</th><th>Troli</th><th>Barang</th><th>Nominal</th><th>Status</th></tr></thead><tbody id="log-body"></tbody></table></div><div class="pager"><span id="log-page-info">Halaman 1</span><div><button id="log-prev" type="button">← Sebelumnya</button><button id="log-next" type="button">Berikutnya →</button></div></div></section>'''
    }
}


pages.update({
    'accounts': {'file': 'admin-accounts.html', 'title': 'Akun', 'intro': 'Daftar akun',
        'description': 'Identitas, waktu pendaftaran, dan riwayat pembelian tiap pelanggan.',
        'content': '''<section class="admin-card"><div class="card-head"><div><span class="section-kicker">PENGGUNA</span><h2>Akun terdaftar</h2><p>Kata sandi tersimpan sebagai hash. Super admin dapat membuat kata sandi sementara.</p></div></div><div class="table-scroll"><table class="log-table"><thead><tr><th>Akun / ID</th><th>Kontak</th><th>Terdaftar</th><th>Pembelian</th><th>Aksi</th></tr></thead><tbody id="accounts-body"></tbody></table></div><div class="pager"><span id="accounts-page-info"></span><div><button id="accounts-prev" type="button">Sebelumnya</button><button id="accounts-next" type="button">Berikutnya</button></div></div></section><section class="admin-card" id="account-detail" hidden><div class="card-head"><div><span class="section-kicker">RIWAYAT</span><h2 id="account-detail-title">Pembelian pelanggan</h2></div></div><div id="account-purchases"></div></section><p id="account-feedback" class="feedback" role="status"></p>'''},
    'control': {'file': 'admin-control.html', 'title': 'Pusat kontrol', 'intro': 'Kontrol sistem',
        'description': 'Pantau RFID, aplikasi, troli, dan UWB; kelola konfigurasi serta perangkat.',
        'content': '''<div id="component-grid" class="metric-grid"></div><section class="admin-card"><div class="card-head"><div><span class="section-kicker">KONFIGURASI</span><h2>Pengaturan sistem</h2><p>Perangkat perlu membaca konfigurasi dari API agar perubahan diterapkan.</p></div></div><div id="settings-list" class="settings-list"></div></section><section class="admin-card"><div class="card-head"><div><span class="section-kicker">PERANGKAT</span><h2>Token perangkat</h2><p>Token baru hanya ditampilkan sekali. Simpan secara aman pada perangkat atau Node-RED.</p></div></div><form id="device-form" class="filter-row"><label>Komponen<select name="component"><option>RFID</option><option>APP</option><option>TROLLEY</option><option>UWB</option></select></label><label>ID perangkat<input name="device_id" required maxlength="80" pattern="[A-Za-z0-9_.:-]{2,80}" placeholder="esp32-01"></label><button class="primary-button" type="submit">Buat token</button></form><p id="device-secret" class="feedback" role="status"></p><div class="table-scroll"><table class="log-table"><thead><tr><th>Komponen</th><th>Perangkat</th><th>Dibuat</th><th>Status</th><th>Aksi</th></tr></thead><tbody id="device-body"></tbody></table></div></section><section class="admin-card"><div class="card-head"><div><span class="section-kicker">AUDIT</span><h2>Perubahan terakhir</h2></div></div><div id="audit-list" class="recent-list"></div></section>'''},
    'change-password': {'file': 'change-password.html', 'title': 'Ganti kata sandi', 'intro': 'Amankan akun',
        'description': 'Ganti kata sandi sementara sebelum membuka panel admin.',
        'content': '''<section class="admin-card narrow-card"><form id="password-form" class="stack-form"><label>Kata sandi saat ini<input name="current_password" type="password" required autocomplete="current-password"></label><label>Kata sandi baru<input name="new_password" type="password" required minlength="12" autocomplete="new-password"></label><button class="primary-button" type="submit">Simpan kata sandi baru</button></form><p id="password-feedback" class="feedback" role="status"></p></section>'''}
})

def make_html(page_id, page):
    links = [('dashboard', 'Dashboard', '◫'), ('inventory', 'Inventaris', '▦'), ('bookkeeping', 'Pembukuan', '▤')]
    links.extend([('accounts', 'Akun', '♙'), ('control', 'Pusat kontrol', '⚙')])
    navigation = ''.join(
        f'<a class="admin-nav-link{" active" if key == page_id else ""}" href="/admin/{key}"'
        f'{" aria-current=\"page\"" if key == page_id else ""}><span aria-hidden="true">{icon}</span>{label}</a>'
        for key, label, icon in links
    )
    navigation = navigation.replace('href="/admin/control"', 'href="/admin/control" data-super-only hidden')
    return f'''<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="theme-color" content="#f6f8fb"><title>{page['title']} | Smart Trolley Admin</title><link rel="stylesheet" href="/admin.css"></head>
<body data-page="{page_id}"><div class="admin-app"><aside class="admin-sidebar"><a class="admin-brand" href="/admin/dashboard"><span class="admin-brand-mark">S</span><span>Smart Trolley<small>Admin workspace</small></span></a><div class="admin-nav-title">MENU ADMIN</div><nav aria-label="Navigasi admin">{navigation}</nav><div class="sidebar-help">Data produk dan transaksi tersimpan secara langsung.</div></aside><div class="admin-main"><header class="admin-topbar"><div class="topbar-current">Smart Trolley <span>/</span> <strong>{page['title']}</strong></div><div class="topbar-user"><span class="user-avatar" aria-hidden="true">A</span><span id="admin-name">Admin</span><button id="admin-logout" type="button">Keluar</button></div></header><main class="admin-content"><div class="page-intro"><div><span class="section-kicker">SMART CASHIER · ADMIN</span><h1>{page['intro']}</h1><p>{page['description']}</p></div><span class="intro-badge">Panel operasional</span></div><p id="page-error" class="page-error" role="alert" hidden></p>{page['content']}</main></div></div><script src="/admin.js" defer></script></body></html>
'''


for page_id, page in pages.items():
    (root / page['file']).write_text(make_html(page_id, page), encoding='utf-8')
