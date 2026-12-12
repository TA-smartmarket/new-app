let token="",session="";
let paymentPollTimer=null,paymentPollOrder="",paymentPollGeneration=0,paymentPollFeedback=null;
function stopPaymentPolling(){
 if(paymentPollTimer!==null) clearTimeout(paymentPollTimer);
 paymentPollTimer=null;
 paymentPollOrder="";
 paymentPollFeedback=null;
 paymentPollGeneration++;
}
const result=document.getElementById("result");
const money=n=>"Rp"+n.toLocaleString("id-ID");
const trolley=document.getElementById("trolley");
const startButton=document.getElementById("start");
const returnButton=document.getElementById("return");
const labels = {PENDING: "Menunggu pembayaran", PAID: "Lunas", CANCELLED: "Dibatalkan"};
const historyList = document.getElementById("history");
let historyRequest = 0;

function localTime(timestamp) {
 return new Date(timestamp.replace(" ", "T") + "Z").toLocaleString("id-ID");
}

async function refreshHistory() {
 const request = ++historyRequest;
 document.getElementById("history-section").hidden = false;
 try {
  const payments = await api("/payments");
  if (request !== historyRequest) return;
  historyList.replaceChildren();
  if (!payments.length) historyList.textContent = "Belum ada transaksi.";
  for (const p of payments) {
   const details = document.createElement("details");
   const summary = document.createElement("summary");
   summary.textContent = localTime(p.created_at) + " | " + p.trolley_id + " | " +
    money(p.total_idr) + " | " + labels[p.status];
   const info = document.createElement("p");
   info.textContent = p.id + " | " + p.jumlah_barang + " barang";
   if (p.paid_at) info.append(" | Lunas " + localTime(p.paid_at));
   details.append(summary, info);
   const lines = document.createElement("ul");
   for (const item of p.items) {
    const line = document.createElement("li");
    line.textContent = item.quantity + " x " + item.name + " (" + money(item.unit_price) +
     ") = " + money(item.quantity * item.unit_price);
    lines.append(line);
   }
   if (p.items.length) details.append(lines);
   else info.append(" | Rincian produk belum tersimpan pada transaksi lama.");
   historyList.append(details);
  }
 } catch (error) {
  if (request === historyRequest) historyList.textContent = error.message;
 }
}
document.getElementById("refresh-history").onclick = refreshHistory;

function showCart(cart){
 if(!cart.payment || cart.payment.status!=="PENDING") stopPaymentPolling();
 const groups=new Map();
 for(const item of cart.items){
  const key=JSON.stringify([item.name,item.price_idr]);
  if(!groups.has(key)) groups.set(key,{name:item.name,price:item.price_idr,quantity:0});
  groups.get(key).quantity++;
 }
 result.replaceChildren();
 const list=document.createElement("ul");
 list.className="cart-list";
 for(const {name,price,quantity} of groups.values()){
  const row=document.createElement("li");
  const detail=document.createElement("span");
  detail.textContent=name;
  const units=document.createElement("small");
  units.textContent=quantity+" × "+money(price);
  detail.append(units);
  const subtotal=document.createElement("strong");
  subtotal.textContent=money(quantity*price);
  row.append(detail,subtotal);
  list.append(row);
 }
 if(list.children.length) result.append(list);
 else result.textContent="Keranjang masih kosong.";
 const total=document.createElement("p");
 total.className="cart-total";
 const amount=document.createElement("span");
 amount.textContent=money(cart.total_idr);
 total.append("Total belanja",amount);
 result.append(total);
 if (cart.payment) {
  showPayment(cart.payment);
  return;
 }
 const tombol = document.createElement("button");
 tombol.textContent = "Checkout";
 tombol.disabled = cart.items.length === 0;
 const pesan = document.createElement("p");
 const sesiTroli = session;
 tombol.onclick = () => checkout(sesiTroli, tombol, pesan);
 result.append(tombol, pesan);
}
async function selectTrolley(){
 const option=trolley.selectedOptions[0];
 const nextSession=option?.dataset.session || "";
 if(nextSession!==session) stopPaymentPolling();
 session=nextSession;
 startButton.disabled=option?.dataset.available !== "1";
 returnButton.disabled=!session;
 if(!session){
  result.textContent=startButton.disabled ? "Troli sedang dipakai." : "Troli tersedia. Klik Mulai sesi.";
  return;
 }
 const selected=session;
 const cart=await api("/sessions/"+selected);
 if(session===selected) showCart(cart);
}
async function refreshTrolleys(){
 const previous=trolley.value;
 const rows=await api("/trolleys");
 trolley.replaceChildren(...rows.map(row=>{
  const status=row.my_session ? "Sesi kamu" : row.available ? "Tersedia" : "Dipakai";
  const option=new Option(row.id+" · "+status,row.id);
  option.dataset.session=row.my_session || "";
  option.dataset.available=String(row.available);
  return option;
 }));
 if(previous) trolley.value=previous;
 trolley.disabled=false;
 await selectTrolley();
}
trolley.onchange=()=>selectTrolley().catch(e=>result.textContent=e.message);
async function api(path,method="GET",data){
 const r=await fetch("/api"+path,{method,headers:{"Content-Type":"application/json",...(token?{Authorization:"Bearer "+token}:{})},body:data?JSON.stringify(data):undefined});
 const x=await r.json();if(!r.ok)throw Error(x.error);return x;
}
async function loadCatalog() {
 const catalog = document.getElementById("catalog");
 try {
  const products = await api("/catalog");
  const list = document.createElement("ul");
  for (const product of products) {
   const row = document.createElement("li");
   row.textContent = product.product_name + " | " + money(product.price) +
    " | Stok " + product.stock + " | RFID " + product.rfid_tag;
   list.append(row);
  }
  if (products.length) catalog.replaceChildren(list);
  else catalog.textContent = "Katalog produk kosong.";
 } catch (error) {
  catalog.textContent = error.message;
 }
}
document.getElementById("reload-catalog").onclick = loadCatalog;
const authForm = document.getElementById("auth-form");
const authTitle = document.getElementById("auth-title");
const authMessage = document.getElementById("auth-message");
const submitAuth = document.getElementById("submit-auth");
const switchMode = document.getElementById("switch-mode");
const logout = document.getElementById("logout");
const navLogout = document.getElementById("nav-logout");
let registering = false;

function setAuthMode(register) {
 registering = register;
 document.getElementById("email-field").hidden = !register;
 document.getElementById("phone-field").hidden = !register;
 authForm.elements.email.required = register;
 authForm.elements.phone.required = register;
 authTitle.textContent = register ? "Daftar akun pelanggan" : "Masuk";
 submitAuth.textContent = register ? "Buat akun" : "Masuk";
 switchMode.textContent = register ? "Kembali ke login" : "Daftar akun pelanggan";
 authForm.elements.password.autocomplete = register ? "new-password" : "current-password";
 authForm.elements.password.minLength = register ? 8 : 1;
 authForm.elements.password.value = "";
 authMessage.textContent = register ? "Gunakan kata sandi minimal 8 karakter." : "";
}
switchMode.onclick = () => setAuthMode(!registering);
logout.onclick = async () => {
 try {
  await api("/logout", "POST", {});
  stopPaymentPolling();
  window.location.reload();
 } catch (error) { authMessage.textContent = error.message; }
};
navLogout.onclick = () => logout.click();
authForm.onsubmit=async(event)=>{
 event.preventDefault();
 submitAuth.disabled = switchMode.disabled = true;
 try{
  const data = {username: authForm.elements.username.value, password: authForm.elements.password.value};
  if (registering) {
   data.email = authForm.elements.email.value;
   data.phone = authForm.elements.phone.value;
   const reply = await api("/register", "POST", data);
   setAuthMode(false);
   authMessage.textContent = reply.message;
   authForm.elements.password.focus();
   return;
  }
  const x=await api("/login","POST",data);
  token=x.token;
  if (x.role === "admin" || x.role === "super_admin" || x.must_change_password) {
   sessionStorage.setItem("sc_admin_token", x.token);
   sessionStorage.setItem("sc_admin_name", x.name);
   sessionStorage.setItem("sc_admin_role", x.role);
   sessionStorage.setItem("sc_admin_requires_change", String(x.must_change_password));
   window.location.assign(x.must_change_password ? "/admin/change-password" : "/admin/dashboard");
   return;
  }
  authForm.reset();
  authForm.hidden = true;
  logout.hidden = false;
  navLogout.hidden = false;
  authTitle.textContent = x.role === "admin" ? "Akun admin" : "Akun pelanggan";
  authMessage.textContent = "Masuk sebagai " + x.name + ".";
  document.getElementById("catalog-section").hidden = !x.mysql_catalog;
  document.getElementById("nav-catalog").hidden = !x.mysql_catalog;
  document.getElementById("nav-shopping").hidden = x.role !== "user";
  if (x.mysql_catalog) void loadCatalog();
  if (x.role !== "user") return;
  document.getElementById("shopping").hidden = false;
  await Promise.all([refreshTrolleys(), refreshHistory()]);
  const products=await api("/products");
  document.getElementById("products").replaceChildren(...products.map(p=>{
   const row=document.createElement("p");row.textContent=p.name+" · "+p.epc+" · "+money(p.price_idr)+" ";
   for(const action of ["ADD","REMOVE"]){const b=document.createElement("button");b.textContent=action==="ADD"?"Tambah":"Hapus";b.disabled=action==="ADD" && p.stock<=0;b.onclick=()=>scan(p.product_id,action);row.append(b)}
   return row;
  }));
 }catch(e){authMessage.textContent=e.message}
 finally { submitAuth.disabled = switchMode.disabled = false; }
};
document.getElementById("start").onclick=async()=>{
 try{await api("/trolleys/"+document.getElementById("trolley").value+"/sessions","POST",{});
 await refreshTrolleys()}
 catch(e){result.textContent=e.message}
};
returnButton.onclick=async()=>{
 const selected=session;
 if(!selected || !confirm("Kembalikan "+trolley.value+"? Isi keranjang akan dikosongkan.")) return;
 returnButton.disabled=true;
 try{
  const closed=await api("/sessions/"+selected+"/close","POST",{});
  await Promise.all([refreshTrolleys(), refreshHistory()]);
  result.textContent=closed.trolley_id+" berhasil dikembalikan.";
 }catch(e){result.textContent=e.message;returnButton.disabled=!session}
};
async function scan(product_id,action){
 try{if(!session)throw Error("Login dan mulai sesi troli dulu.");
  const selected=session;
  const x=await api("/sessions/"+selected+"/cart","POST",{product_id,action});
  if(session===selected) showCart(x);
 }catch(e){result.textContent=e.message}
}
async function finishPayment(updated){
 const selectedTrolley=trolley.value;
 await Promise.all([refreshTrolleys(),refreshHistory(),loadCatalog()]);
 if(trolley.value===selectedTrolley && (!session || session===updated.session_id))
  result.textContent=updated.status==="PAID" ? "Pembayaran lunas. Troli tersedia kembali." : "Pembayaran dibatalkan. Troli tersedia kembali.";
}
function startPaymentPolling(payment,feedback){
 if(payment.status!=="PENDING" || !payment.qr_url) return;
 if(paymentPollOrder===payment.id){paymentPollFeedback=feedback;return}
 stopPaymentPolling();
 paymentPollOrder=payment.id;
 paymentPollFeedback=feedback;
 const generation=paymentPollGeneration;
 const poll=async()=>{
  if(paymentPollOrder!==payment.id || paymentPollGeneration!==generation || !token) return;
  try{
   const updated=await api("/payments/"+payment.id+"/status");
   if(paymentPollOrder!==payment.id || paymentPollGeneration!==generation) return;
   if(updated.status!=="PENDING"){
    stopPaymentPolling();
    await finishPayment(updated);
    return;
   }
   if(paymentPollFeedback) paymentPollFeedback.textContent=" Menunggu pembayaran...";
  }catch(error){
   if(paymentPollOrder!==payment.id || paymentPollGeneration!==generation) return;
   if(paymentPollFeedback) paymentPollFeedback.textContent=" Pemeriksaan otomatis gagal: "+error.message;
  }
  if(paymentPollOrder===payment.id && paymentPollGeneration===generation) paymentPollTimer=setTimeout(poll,4000);
 };
 paymentPollTimer=setTimeout(poll,4000);
}
function showPayment(payment) {
 const receipt = document.createElement("p");

 receipt.textContent = labels[payment.status] + " | " + payment.id + " | " + money(payment.total_idr);
 result.append(receipt);
 if (payment.status === "PAID") {
  const date = new Date(payment.paid_at.replace(" ", "T") + "Z");
  receipt.append(" | " + date.toLocaleString("id-ID"));
 }
 if (payment.status === "PENDING") {
  const button = document.createElement("button");
  if (payment.qr_url) {
   const image = document.createElement("img");
   image.src = payment.qr_url;
   image.alt = "Kode QRIS Midtrans Sandbox";
   image.width = 240;
   receipt.append(document.createElement("br"), image);
  }
  button.textContent = payment.qr_url ? "Periksa pembayaran" : "Muat ulang QRIS";
  receipt.append(button);
  const feedback = document.createElement("span");
  receipt.append(" ", feedback);
  if(payment.qr_url){
   feedback.textContent=" Status diperiksa otomatis tiap 4 detik.";
   startPaymentPolling(payment,feedback);
  }
  button.onclick = async () => {
   button.disabled = true;
   feedback.textContent = " Memeriksa status...";
   stopPaymentPolling();
   try {
    if (!payment.qr_url){
     await api("/checkout", "POST", {session_id:payment.session_id});
     await selectTrolley();
     return;
    }
    const updated = await api("/payments/" + payment.id + "/status");
    if(updated.status === "PENDING"){
     feedback.textContent=" Pembayaran masih menunggu.";
     startPaymentPolling(updated,feedback);
    }else await finishPayment(updated);
   } catch (error) {
    feedback.textContent = " " + error.message;
    startPaymentPolling(payment,feedback);
   } finally {
    button.disabled = false;
   }
  }; }
}
async function checkout(sesiTroli, tombol, pesan) {
 tombol.disabled = true;
 try {
  const payment = await api("/checkout","POST",{session_id:sesiTroli});
  if (session === sesiTroli && pesan.isConnected) {
   tombol.remove();
   pesan.remove();
   showPayment(payment);
  }
  void refreshHistory();
 } catch (error) { pesan.textContent=error.message; }
 finally { tombol.disabled=false; }
}

