const adminToken = sessionStorage.getItem("sc_admin_token");
const adminRole = sessionStorage.getItem("sc_admin_role");
const page = document.body.dataset.page;
const money = value => "Rp " + Number(value || 0).toLocaleString("id-ID");
const count = value => Number(value || 0).toLocaleString("id-ID");
const $ = id => document.getElementById(id);
const text = (tag, value, className = "") => {
 const node = document.createElement(tag);
 node.textContent = value;
 if (className) node.className = className;
 return node;
};
const svgNS = "http://www.w3.org/2000/svg";
const svgNode = (tag, attrs, value) => {
 const node = document.createElementNS(svgNS, tag);
 for (const [key, val] of Object.entries(attrs)) node.setAttribute(key, String(val));
 if (value !== undefined) node.textContent = value;
 return node;
};

function showPageError(message) {
 const target = $("page-error");
 target.textContent = message;
 target.hidden = false;
}

async function adminApi(path, method = "GET", data) {
 const response = await fetch("/api" + path, {
  method,
  headers: {"Authorization": "Bearer " + adminToken, ...(data ? {"Content-Type": "application/json"} : {})},
  body: data ? JSON.stringify(data) : undefined
 });
 const payload = await response.json();
 if (response.status === 401) {
  sessionStorage.removeItem("sc_admin_token");
  sessionStorage.removeItem("sc_admin_name");
  sessionStorage.removeItem("sc_admin_role");
  sessionStorage.removeItem("sc_admin_requires_change");
  window.location.replace("/");
  throw Error("Sesi login berakhir.");
 }
 if (!response.ok) throw Error(payload.error || "Permintaan gagal.");
 return payload;
}

function formatTime(value) {
 if (!value) return "—";
 const date = new Date(value.replace(" ", "T") + "Z");
 return new Intl.DateTimeFormat("id-ID", {timeZone: "Asia/Jakarta", dateStyle: "medium", timeStyle: "short"}).format(date);
}

function statusPill(status) {
 const names = {PAID: "Lunas", PENDING: "Menunggu", CANCELLED: "Dibatalkan"};
 return text("span", names[status] || status, "pill " + (status || "").toLowerCase());
}

function renderSalesChart(days) {
 const target = $("sales-chart");
 const byDay = new Map(days.map(item => [item.day, Number(item.revenue)]));
 const today = new Date();
 const values = Array.from({length: 7}, (_, index) => {
  const date = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate() - 6 + index));
  const key = date.toISOString().slice(0, 10);
  return {key, label: new Intl.DateTimeFormat("id-ID", {day: "2-digit", month: "short", timeZone: "UTC"}).format(date), revenue: byDay.get(key) || 0};
 });
 const max = Math.max(1, ...values.map(item => item.revenue));
 const svg = svgNode("svg", {viewBox: "0 0 700 270", role: "img", "aria-label": "Omzet tujuh hari terakhir"});
 for (const y of [30, 80, 130, 180, 230]) svg.append(svgNode("line", {x1: 25, y1: y, x2: 680, y2: y, class: "chart-gridline"}));
 values.forEach((item, index) => {
  const x = 49 + index * 94;
  const height = Math.round(item.revenue / max * 170);
  const bar = svgNode("rect", {x, y: 230 - Math.max(2, height), width: 52, height: Math.max(2, height), rx: 5, class: "chart-bar"});
  bar.append(svgNode("title", {}, item.label + ": " + money(item.revenue)));
  svg.append(bar);
  svg.append(svgNode("text", {x: x + 26, y: 252, "text-anchor": "middle", class: "chart-label"}, item.label));
 });
 target.replaceChildren(svg);
}

function renderStatusChart(statuses) {
 const definitions = [
  {key: "PAID", label: "Lunas", color: "#2563eb"},
  {key: "PENDING", label: "Menunggu", color: "#ec4899"},
  {key: "CANCELLED", label: "Dibatalkan", color: "#0d9488"}
 ];
 const total = definitions.reduce((sum, item) => sum + Number(statuses[item.key] || 0), 0);
 const circumference = 2 * Math.PI * 60;
 const svg = svgNode("svg", {viewBox: "0 0 180 180", role: "img", "aria-label": "Status pembayaran"});
 svg.append(svgNode("circle", {cx: 90, cy: 90, r: 60, class: "status-track"}));
 let used = 0;
 for (const item of definitions) {
  const amount = Number(statuses[item.key] || 0);
  if (!amount || !total) continue;
  const length = circumference * amount / total;
  svg.append(svgNode("circle", {cx: 90, cy: 90, r: 60, class: "status-arc",
   stroke: item.color, "stroke-dasharray": `${length} ${circumference - length}`,
   "stroke-dashoffset": -used}));
  used += length;
 }
 svg.append(svgNode("text", {x: 90, y: 91, class: "status-center"}, count(total)));
 svg.append(svgNode("text", {x: 90, y: 109, class: "status-sub"}, "order"));
 $("status-chart").replaceChildren(svg);
 const legend = $("status-legend");
 legend.replaceChildren();
 for (const item of definitions) {
  const row = document.createElement("div");
  row.className = "legend-row";
  const label = text("span", item.label);
  const dot = text("i", "", "legend-dot " + item.key.toLowerCase());
  label.prepend(dot);
  row.append(label, text("b", count(statuses[item.key] || 0)));
  legend.append(row);
 }
}

async function loadDashboard() {
 const data = await adminApi("/admin/dashboard");
 $("metric-revenue").textContent = money(data.sales.revenue);
 $("metric-transactions").textContent = count(data.sales.transactions);
 $("metric-products").textContent = count(data.inventory.products);
 $("metric-low-stock").textContent = count(data.inventory.low_stock);
 renderSalesChart(data.daily);
 renderStatusChart(data.statuses);
 const target = $("recent-payments");
 target.replaceChildren();
 if (!data.recent.length) {target.append(text("p", "Belum ada transaksi.", "empty-state")); return}
 for (const item of data.recent) {
  const row = document.createElement("div");
  row.className = "recent-row";
  const who = document.createElement("div");
  who.append(text("strong", item.customer || "Pelanggan"), text("small", formatTime(item.created_at)));
  row.append(who, text("span", money(item.total_idr), "amount"), statusPill(item.status));
  target.append(row);
 }
}

async function fileToJpegBase64(file) {
 if (!file || !["image/jpeg", "image/png", "image/webp"].includes(file.type) || file.size > 8_000_000)
  throw Error("Pilih gambar JPG, PNG, atau WebP maksimal 8 MB.");
 const bitmap = await createImageBitmap(file);
 const scale = Math.min(1, 640 / Math.max(bitmap.width, bitmap.height));
 const canvas = document.createElement("canvas");
 canvas.width = Math.max(1, Math.round(bitmap.width * scale));
 canvas.height = Math.max(1, Math.round(bitmap.height * scale));
 const ctx = canvas.getContext("2d");
 ctx.fillStyle = "#ffffff";
 ctx.fillRect(0, 0, canvas.width, canvas.height);
 ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
 bitmap.close();
 const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", .84));
 if (!blob || blob.size > 2_000_000) throw Error("Gambar hasil olahan terlalu besar.");
 const dataUrl = await new Promise((resolve, reject) => {
  const reader = new FileReader();
  reader.onload = () => resolve(reader.result);
  reader.onerror = () => reject(Error("Gambar gagal dibaca."));
  reader.readAsDataURL(blob);
 });
 return dataUrl.split(",")[1];
}

async function uploadProductImage(productId, file) {
 const image_base64 = await fileToJpegBase64(file);
 return adminApi("/admin/products/" + productId + "/image", "POST", {image_base64});
}

let inventoryProducts = [];
function inventoryMessage(message, error = false) {
 const node = $("inventory-feedback");
 node.textContent = message;
 node.classList.toggle("error", error);
}

function makeProductCard(product) {
 const card = document.createElement("article");
 card.className = "product-card";
 const picture = document.createElement("div");
 picture.className = "product-image";
 if (product.image_url) {
  const image = document.createElement("img");
  image.src = product.image_url;
  image.alt = "Foto " + product.product_name;
  image.loading = "lazy";
  picture.append(image);
 } else picture.textContent = "Belum ada gambar";
 const body = document.createElement("div");
 body.className = "product-body";
 body.append(text("h3", product.product_name), text("span", "RFID: " + product.rfid_tag, "product-tag"));
 const stock = text("span", "Stok " + product.stock, "stock-pill" + (product.stock <= 5 ? " low" : ""));
 body.append(stock);
 const priceRow = document.createElement("div");
 priceRow.className = "product-edit-row";
 const priceLabel = text("label", "Harga (Rp)");
 const priceInput = document.createElement("input");
 priceInput.type = "number"; priceInput.min = "1"; priceInput.max = "2147483647"; priceInput.step = "1"; priceInput.value = product.price;
 priceInput.setAttribute("aria-label", "Harga " + product.product_name);
 priceLabel.append(priceInput);
 const priceButton = text("button", "Simpan");
 priceButton.type = "button";
 priceButton.onclick = async () => {
  const value = Number(priceInput.value);
  if (!Number.isInteger(value) || value < 1 || value > 2147483647) {inventoryMessage("Harga tidak valid.", true); return}
  priceButton.disabled = true;
  try {
   await adminApi("/admin/products/" + product.product_id, "PATCH", {price: value});
   inventoryMessage("Harga " + product.product_name + " tersimpan.");
  } catch (error) {inventoryMessage(error.message, true)}
  finally {priceButton.disabled = false}
 };
 priceRow.append(priceLabel, priceButton);
 body.append(priceRow);
 const stockRow = document.createElement("div");
 stockRow.className = "product-edit-row";
 const stockLabel = text("label", "Ubah stok");
 const stockInput = document.createElement("input");
 stockInput.type = "number"; stockInput.min = "1"; stockInput.max = "2147483647"; stockInput.step = "1"; stockInput.value = "1";
 stockInput.setAttribute("aria-label", "Jumlah perubahan stok " + product.product_name);
 stockLabel.append(stockInput);
 const actions = document.createElement("div");
 actions.className = "stock-actions";
 for (const [label, direction] of [["+ Tambah", 1], ["− Kurangi", -1]]) {
  const button = text("button", label);
  button.type = "button";
  button.onclick = async () => {
   const value = Number(stockInput.value);
   if (!Number.isInteger(value) || value < 1 || value > 2147483647) {inventoryMessage("Jumlah stok tidak valid.", true); return}
   button.disabled = true;
   try {
    const updated = await adminApi("/admin/products/" + product.product_id, "PATCH", {stock_delta: direction * value});
    product.stock = updated.stock;
    stock.textContent = "Stok " + updated.stock;
    stock.classList.toggle("low", updated.stock <= 5);
    inventoryMessage("Stok " + product.product_name + " tersimpan.");
   } catch (error) {inventoryMessage(error.message, true)}
   finally {button.disabled = false}
  };
  actions.append(button);
 }
 stockRow.append(stockLabel, actions);
 body.append(stockRow);
 const imageLabel = text("label", "Ganti gambar", "image-edit");
 const imageInput = document.createElement("input");
 imageInput.type = "file"; imageInput.accept = "image/jpeg,image/png,image/webp";
 imageInput.setAttribute("aria-label", "Ganti gambar " + product.product_name);
 imageInput.onchange = async () => {
  const file = imageInput.files[0];
  if (!file) return;
  imageInput.disabled = true;
  inventoryMessage("Mengunggah gambar " + product.product_name + "…");
  try {
   const updated = await uploadProductImage(product.product_id, file);
   product.image_url = updated.image_url;
   const image = document.createElement("img");
   image.src = updated.image_url; image.alt = "Foto " + product.product_name;
   picture.replaceChildren(image);
   inventoryMessage("Gambar " + product.product_name + " tersimpan.");
  } catch (error) {inventoryMessage(error.message, true)}
  finally {imageInput.value = ""; imageInput.disabled = false}
 };
 imageLabel.append(imageInput);
 body.append(imageLabel);
 card.append(picture, body);
 return card;
}

function renderProductCards() {
 const query = $("product-search").value.trim().toLowerCase();
 const selected = inventoryProducts.filter(item => (item.product_name + " " + item.rfid_tag).toLowerCase().includes(query));
 const grid = $("inventory-grid");
 grid.replaceChildren();
 $("inventory-count").textContent = count(inventoryProducts.length) + " produk terdaftar";
 if (!selected.length) {grid.append(text("p", "Produk tidak ditemukan.", "empty-state")); return}
 for (const product of selected) grid.append(makeProductCard(product));
}

async function loadProducts() {
 inventoryProducts = await adminApi("/catalog");
 renderProductCards();
}

function startInventory() {
 $("product-search").oninput = renderProductCards;
 $("refresh-products").onclick = () => loadProducts().catch(error => inventoryMessage(error.message, true));
 $("add-product").onsubmit = async event => {
  event.preventDefault();
  const form = event.currentTarget;
  const button = form.querySelector('button[type="submit"]');
  const file = form.elements.image.files[0];
  button.disabled = true;
  inventoryMessage("Menyimpan produk…");
  try {
   const product = await adminApi("/admin/products", "POST", {
    product_name: form.elements.product_name.value.trim(),
    rfid_tag: form.elements.rfid_tag.value.trim(),
    price: Number(form.elements.price.value), stock: Number(form.elements.stock.value)
   });
   if (file) {
    try {await uploadProductImage(product.product_id, file)}
    catch (error) {inventoryMessage("Produk ditambah, tetapi gambar gagal: " + error.message, true)}
   }
   form.reset();
   await loadProducts();
   if (!$("inventory-feedback").classList.contains("error")) inventoryMessage("Produk " + product.product_name + " ditambahkan.");
  } catch (error) {inventoryMessage(error.message, true)}
  finally {button.disabled = false}
 };
 void loadProducts().catch(error => showPageError(error.message));
}

let logPage = 1;
function tableCell(label, content) {
 const cell = document.createElement("td");
 cell.dataset.label = label;
 if (content instanceof Node) cell.append(content);
 else cell.textContent = content;
 return cell;
}

async function loadBookkeeping() {
 const params = new URLSearchParams({limit: $("log-limit").value, page: String(logPage)});
 if ($("log-date").value) params.set("date", $("log-date").value);
 const data = await adminApi("/admin/payments?" + params);
 $("log-records").textContent = count(data.summary.records);
 $("log-paid").textContent = count(data.summary.transactions);
 $("log-revenue").textContent = money(data.summary.revenue);
 $("log-meta").textContent = data.date ? "Tanggal " + data.date + " · " + count(data.summary.records) + " transaksi" : "Semua tanggal · " + count(data.summary.records) + " transaksi";
 $("log-page-info").textContent = "Halaman " + data.page + " dari " + data.total_pages;
 $("log-prev").disabled = data.page <= 1;
 $("log-next").disabled = data.page >= data.total_pages;
 const body = $("log-body");
 body.replaceChildren();
 if (!data.payments.length) {
  const row = document.createElement("tr");
  const cell = text("td", "Tidak ada transaksi untuk filter ini.");
  cell.colSpan = 6;
  row.append(cell);
  body.append(row);
  return;
 }
 for (const payment of data.payments) {
  const row = document.createElement("tr");
  const order = document.createElement("div");
  order.append(text("strong", payment.customer || "Pelanggan"), text("small", payment.id, "order-id"));
  const items = document.createElement("div");
  items.append(text("strong", count(payment.jumlah_barang) + " barang"));
  if (payment.items.length) items.append(text("small", payment.items.map(item => item.quantity + "× " + item.name).join(", ")));
  row.append(tableCell("Tanggal", formatTime(payment.created_at)), tableCell("Order / pelanggan", order),
   tableCell("Troli", payment.trolley_id), tableCell("Barang", items),
   tableCell("Nominal", money(payment.total_idr)), tableCell("Status", statusPill(payment.status)));
  body.append(row);
 }
}

function startBookkeeping() {
 $("log-date").value = new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10);
 $("log-filter").onsubmit = event => {event.preventDefault(); logPage = 1; void loadBookkeeping().catch(error => showPageError(error.message))};
 $("clear-log-date").onclick = () => {$("log-date").value = ""; logPage = 1; void loadBookkeeping().catch(error => showPageError(error.message))};
 $("log-prev").onclick = () => {if (logPage > 1) {logPage--; void loadBookkeeping().catch(error => showPageError(error.message))}};
 $("log-next").onclick = () => {logPage++; void loadBookkeeping().catch(error => showPageError(error.message))};
 void loadBookkeeping().catch(error => showPageError(error.message));
}

let accountsPage = 1;
async function loadAccounts() {
 const data = await adminApi(`/admin/accounts?page=${accountsPage}&limit=25`);
 const body = $("accounts-body"); body.replaceChildren();
 for (const account of data.accounts) {
  const row = document.createElement("tr");
  const name = document.createElement("div"); name.append(text("strong", `${account.username} (${account.role})`), text("small", account.account_id, "order-id"));
  const contact = document.createElement("div"); contact.append(text("strong", account.email || "Email belum dicatat"), text("small", account.phone || "Telepon belum dicatat"));
  const spend = document.createElement("div"); spend.append(text("strong", `${count(account.purchases)} order`), text("small", money(account.spent)));
  const actions = document.createElement("div"); actions.className = "row-actions";
  const history = text("button", "Riwayat"); history.type = "button";
  history.onclick = async () => {
   try {
    const detail = await adminApi(`/admin/accounts/${account.account_id}/purchases`);
    $("account-detail").hidden = false; $("account-detail-title").textContent = `Pembelian ${detail.account.username}`;
    const list = $("account-purchases"); list.replaceChildren();
    if (!detail.purchases.length) list.append(text("p", "Belum ada pembelian."));
    for (const purchase of detail.purchases) {
     const item = document.createElement("div"); item.className = "recent-row";
     item.append(text("strong", purchase.id), text("span", money(purchase.total_idr)), statusPill(purchase.status));
     list.append(item);
    }
    $("account-detail").scrollIntoView({behavior:"smooth"});
   } catch (error) {showPageError(error.message)}
  }; actions.append(history);
  if (adminRole === "super_admin" && account.role !== "super_admin") {
   const reset = text("button", "Reset sandi"); reset.type = "button";
   reset.onclick = async () => {
    if (!confirm(`Buat kata sandi sementara untuk ${account.username}? Sesi lama akan berakhir.`)) return;
    try {const result = await adminApi(`/super/accounts/${account.account_id}/reset-password`, "POST", {});
     $("account-feedback").textContent = `Kata sandi sementara ${account.username}: ${result.temporary_password} — salin sekarang; hanya ditampilkan sekali.`;
    } catch (error) {showPageError(error.message)}
   }; actions.append(reset);
  }
  row.append(tableCell("Akun / ID", name), tableCell("Kontak", contact), tableCell("Terdaftar", formatTime(account.created_at)), tableCell("Pembelian", spend), tableCell("Aksi", actions));
  body.append(row);
 }
 $("accounts-page-info").textContent = `Halaman ${data.page} dari ${data.total_pages} · ${count(data.total)} akun`;
 $("accounts-prev").disabled = accountsPage <= 1; $("accounts-next").disabled = accountsPage >= data.total_pages;
}
function startAccounts() {
 $("accounts-prev").onclick = () => {accountsPage--; void loadAccounts().catch(e=>showPageError(e.message))};
 $("accounts-next").onclick = () => {accountsPage++; void loadAccounts().catch(e=>showPageError(e.message))};
 void loadAccounts().catch(e=>showPageError(e.message));
}
const settingLabels = {rfid_enabled:"Pembacaan RFID", app_checkout_enabled:"Checkout aplikasi", trolley_sessions_enabled:"Sesi troli", navigation_uwb_enabled:"Navigasi UWB", app_poll_seconds:"Interval polling aplikasi (detik)", uwb_refresh_seconds:"Interval pembaruan UWB (detik)"};
let memberWorkspaces = [];
let activeMember = "dika";
function renderMemberPortal() {
 let portal = $("member-portal");
 if (!portal) {
  portal = document.createElement("section"); portal.id = "member-portal"; portal.className = "admin-card";
  $("component-grid").after(portal);
 }
 portal.replaceChildren();
 const heading = document.createElement("div"); heading.className = "card-head";
 const title = document.createElement("div"); title.append(text("span", "RUANG KONFIGURASI & PORTAL ANGGOTA TIM", "section-kicker"), text("h2", "Portal Konfigurasi Tim"), text("p", "Atur tautan web dan parameter perangkat tanpa membuka terminal SSH."));
 heading.append(title); portal.append(heading);
 const tabs = document.createElement("div"); tabs.className = "member-tabs"; tabs.setAttribute("role", "tablist"); tabs.setAttribute("aria-label", "Anggota tim");
 for (const member of memberWorkspaces) {
  const tab = text("button", `${member.display_name} (${member.role_label})`);
  tab.type = "button"; tab.setAttribute("role", "tab"); tab.setAttribute("aria-selected", String(member.member_slug === activeMember));
  tab.onclick = () => {activeMember = member.member_slug; renderMemberPortal()};
  tabs.append(tab);
 }
 portal.append(tabs);
 const member = memberWorkspaces.find(item => item.member_slug === activeMember);
 if (!member) return;
 const panel = document.createElement("div"); panel.className = "member-panel"; panel.setAttribute("role", "tabpanel");
 const form = document.createElement("form"); form.className = "stack-form";
 const urlLabel = text("label", "URL Web Konfigurasi");
 const urlInput = document.createElement("input"); urlInput.type = "url"; urlInput.name = "external_web_url"; urlInput.placeholder = "https://contoh.domain/editor"; urlInput.value = member.external_web_url || ""; urlInput.maxLength = 2048;
 urlLabel.append(urlInput); form.append(urlLabel);
 const open = text("a", "Buka Web Konfigurasi", "member-open-link");
 if (member.external_web_url) {open.href = member.external_web_url; open.target = "_blank"; open.rel = "noopener noreferrer"}
 else {open.removeAttribute("href"); open.setAttribute("aria-disabled", "true")}
 form.append(open, text("h3", "Parameter Konfigurasi Khusus"));
 const rows = document.createElement("div"); rows.className = "member-param-list";
 function addRow(key = "", value = "") {
  const row = document.createElement("div"); row.className = "member-param-row";
  const keyInput = document.createElement("input"); keyInput.placeholder = "Nama parameter"; keyInput.maxLength = 64; keyInput.value = key; keyInput.setAttribute("aria-label", "Nama parameter");
  const valueInput = document.createElement("input"); valueInput.placeholder = "Nilai"; valueInput.maxLength = 512; valueInput.value = value; valueInput.setAttribute("aria-label", "Nilai parameter");
  const remove = text("button", "Hapus"); remove.type = "button"; remove.onclick = () => row.remove();
  row.append(keyInput, valueInput, remove); rows.append(row);
 }
 for (const [key,value] of Object.entries(member.custom_params || {})) addRow(key, value);
 form.append(rows);
 const add = text("button", "+ Tambah parameter"); add.type = "button"; add.onclick = () => addRow(); form.append(add);
 const save = text("button", "Simpan konfigurasi", "primary-button"); save.type = "submit"; form.append(save);
 const feedback = text("p", "", "feedback"); form.append(feedback);
 form.onsubmit = async event => {
  event.preventDefault(); save.disabled = true; feedback.textContent = "";
  try {
   const custom_params = {};
   for (const row of rows.children) {
    const [keyInput,valueInput] = row.querySelectorAll("input"); const key = keyInput.value.trim();
    if (!key && !valueInput.value) continue;
    if (!key || Object.hasOwn(custom_params, key)) throw Error("Nama parameter kosong atau duplikat.");
    custom_params[key] = valueInput.value;
   }
   const updated = await adminApi(`/super/member-workspaces/${member.member_slug}`, "POST", {external_web_url:urlInput.value.trim(),custom_params});
   memberWorkspaces = memberWorkspaces.map(item => item.member_slug === updated.member_slug ? updated : item);
   renderMemberPortal();
   $("member-portal").querySelector(".feedback").textContent = "Konfigurasi tersimpan.";
  } catch (failure) {feedback.textContent = failure.message; feedback.classList.add("error"); save.disabled = false}
 };
 panel.append(form);
 const activity = document.createElement("div"); activity.className = "member-activity";
 activity.append(text("h3", "Log error & aktivitas terakhir"));
 if (!member.activity?.length) activity.append(text("p", "Belum ada aktivitas komponen.", "empty-state"));
 for (const entry of member.activity || []) {
  const row = document.createElement("div"); row.className = "member-event";
  row.append(text("strong", `${entry.component} · ${entry.event_type}`), text("small", formatTime(entry.created_at)), text("span", entry.detail || entry.device_id || "—"));
  activity.append(row);
 }
 panel.append(activity); portal.append(panel);
}
async function loadControl() {
 const [overview,tokens,audit,workspaces] = await Promise.all([adminApi("/super/overview"),adminApi("/super/device-tokens"),adminApi("/super/audit"),adminApi("/super/member-workspaces")]);
 memberWorkspaces = workspaces;
 renderMemberPortal();
 const grid = $("component-grid"); grid.replaceChildren();
 for (const component of overview.components) {
  const card = document.createElement("article"); card.className = "metric-card";
  const stateLabel = {online:"Terhubung", warning:"Tidak aktif", error:"Gangguan", offline:"Belum terhubung"};
  card.append(text("p", component.component), text("strong", stateLabel[component.state] || "Belum terhubung"), text("small", component.last_event ? `Terakhir: ${formatTime(component.last_event.created_at)}` : "Belum ada heartbeat"));
  if (component.last_event?.detail) card.append(text("small", component.last_event.detail));
  grid.append(card);
 }
 const settings = $("settings-list"); settings.replaceChildren();
 for (const [key,label] of Object.entries(settingLabels)) {
  const row = document.createElement("div"); row.className = "setting-row";
  row.append(text("span", label));
  const current = overview.settings[key]; const input = document.createElement("input");
  input.type = typeof current === "boolean" ? "checkbox" : "number";
  if (input.type === "checkbox") input.checked = current; else {input.value = current; input.min = 1; input.max = 60;}
  const save = text("button", "Simpan"); save.type = "button";
  save.onclick = async () => {try {const value = input.type === "checkbox" ? input.checked : Number(input.value); await adminApi("/super/settings", "POST", {key,value}); save.textContent = "Tersimpan"; setTimeout(()=>save.textContent="Simpan",1800)} catch(e){showPageError(e.message)}};
  row.append(input,save); settings.append(row);
 }
 const tokenBody = $("device-body"); tokenBody.replaceChildren();
 for (const device of tokens) {
  const row = document.createElement("tr"); const action = text("button", "Cabut"); action.type = "button"; action.disabled = !!device.revoked_at;
  action.onclick = async () => {if (!confirm(`Cabut token ${device.device_id}?`)) return; try {await adminApi(`/super/device-tokens/${device.id}/revoke`,"POST",{}); await loadControl()} catch(e){showPageError(e.message)}};
  row.append(tableCell("Komponen",device.component),tableCell("Perangkat",device.device_id),tableCell("Dibuat",formatTime(device.created_at)),tableCell("Status",device.revoked_at ? "Dicabut" : "Aktif"),tableCell("Aksi",action)); tokenBody.append(row);
 }
 const auditList = $("audit-list"); auditList.replaceChildren();
 for (const item of audit.slice(0,30)) {const row = document.createElement("div");row.className="recent-row";row.append(text("strong",`${item.actor || "Sistem"}: ${item.action}`),text("span",item.target),text("small",formatTime(item.created_at)));auditList.append(row)}
}
function startControl() {
 $("device-form").onsubmit = async event => {event.preventDefault(); const form = event.currentTarget;
  try {const result = await adminApi("/super/device-tokens","POST",{component:form.elements.component.value,device_id:form.elements.device_id.value});
   $("device-secret").textContent = `Token ${result.device_id}: ${result.token} — salin sekarang; hanya ditampilkan sekali.`; form.reset(); await loadControl();
  } catch(e){showPageError(e.message)}
 };
 void loadControl().catch(e=>showPageError(e.message));
}
function startPasswordChange() {
 $("password-form").onsubmit = async event => {event.preventDefault(); const form=event.currentTarget;
  try {const result=await adminApi("/account/change-password","POST",{current_password:form.elements.current_password.value,new_password:form.elements.new_password.value});
   form.reset(); $("password-feedback").textContent=result.message;
   sessionStorage.clear(); setTimeout(()=>window.location.replace("/"),1500);
  } catch(e){showPageError(e.message)}
 };
}

if (!adminToken) {
 window.location.replace("/");
} else {
 if (sessionStorage.getItem("sc_admin_requires_change") === "true" && page !== "change-password") window.location.replace("/admin/change-password");
 if (page === "control" && adminRole !== "super_admin") window.location.replace("/admin/dashboard");
 document.querySelectorAll("[data-super-only]").forEach(link=>link.hidden=adminRole!=="super_admin");
 $("admin-name").textContent = sessionStorage.getItem("sc_admin_name") || "Admin";
 $("admin-logout").onclick = async () => {
  try {await adminApi("/logout", "POST", {})}
  catch (error) {showPageError(error.message); return}
  sessionStorage.removeItem("sc_admin_token");
  sessionStorage.removeItem("sc_admin_name");
  sessionStorage.removeItem("sc_admin_role");
  sessionStorage.removeItem("sc_admin_requires_change");
  window.location.replace("/");
 };
 if (page === "dashboard") void loadDashboard().catch(error => showPageError(error.message));
 if (page === "inventory") startInventory();
 if (page === "bookkeeping") startBookkeeping();
 if (page === "accounts") startAccounts();
 if (page === "control" && adminRole === "super_admin") startControl();
 if (page === "change-password") startPasswordChange();
}
