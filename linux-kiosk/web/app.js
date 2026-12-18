'use strict';

if (new URLSearchParams(location.search).get('lowpower') === '1') {
  document.documentElement.classList.add('low-power');
}

let products = [];
const state = {page:'home', liveMap:null, liveScene:null, query:'', category:'All', selected:null, openProduct:null, homeScroll:0, route:[], routeIndex:0, position:null, uwbConnected:false, tagOnline:false, lastPositionStamp:null, lastPositionChange:0, autostart:false, autostartSupported:false, mapCalibrated:false, uwbUrl:'', shopConnected:false, shopBusy:false, shopSaved:false, lastServerResponse:0, positionInFlight:false, trolleys:[], session:null, cart:null, cartFetchedAt:0, cartSequence:0, cartAppliedSequence:0, cartStaleNotice:false, payment:null, shopError:''};
const main = document.querySelector('#content');
const keyboard=document.querySelector('#touch-keyboard');
let keyboardTarget=null, keyboardShift=false, keyboardSymbols=false;
const rupiah = n => new Intl.NumberFormat('id-ID',{style:'currency',currency:'IDR',maximumFractionDigits:0}).format(n);
const esc = value => String(value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));

// The kiosk holds the device secret locally. The QR contains only the one-use phone code.
let pairGeneration=0;
async function startPairing(){
 const welcome=document.querySelector('#welcome'),status=document.querySelector('#pair-status'),qr=document.querySelector('#pair-qr'),retry=document.querySelector('#pair-retry');
 if(!welcome)return;const generation=++pairGeneration;qr.hidden=true;retry.hidden=true;status.textContent='Preparing QR code...';
 try{
  // The saved shop account is restored asynchronously after the kiosk starts.
  for(let attempt=0;attempt<15;attempt++){
   const settings=await (await fetch('/api/settings',{cache:'no-store'})).json();
   if(settings.shop_connected||!settings.shop_saved)break;
   status.textContent='Connecting to the shop server...';
   await new Promise(resolve=>setTimeout(resolve,2000));
   if(generation!==pairGeneration||!welcome.isConnected)return;
  }
  const response=await fetch('/api/pair/start',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'});const body=await response.json();if(!response.ok)throw Error(body.error||'QR unavailable');
  if(generation!==pairGeneration||!welcome.isConnected)return;qr.src='data:image/png;base64,'+body.image;qr.hidden=false;status.textContent='Scan with the Smart Market app';
  // Refresh before the server deadline to account for network and rendering delay.
  const expires=Date.now()+Math.max(1,body.expires_in-10)*1000;
  while(generation===pairGeneration&&welcome.isConnected&&Date.now()<expires){
   await new Promise(resolve=>setTimeout(resolve,2500));if(!welcome.isConnected||generation!==pairGeneration)return;if(Date.now()>=expires)break;
   const check=await fetch('/api/pair/check',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'});const result=await check.json();if(!check.ok)throw Error(result.error||'Unable to connect');
   if(result.pending===false){status.textContent='Account connected';resetShop();state.shopConnected=true;await loadShop();render();welcome.remove();main.focus({preventScroll:true});return;}
  }
  if(welcome.isConnected){startPairing();return;}
 }catch(error){
  if(generation!==pairGeneration||!welcome.isConnected)return;
  qr.hidden=true;status.textContent=error.message||'QR unavailable';retry.hidden=false;
  // Coba lagi setelah koneksi pulih; tombol manual tetap bisa dipakai.
  setTimeout(()=>{if(generation===pairGeneration&&welcome.isConnected)startPairing();},10000);
 }
}
document.querySelector('#pair-retry').addEventListener('click',startPairing);
window.addEventListener('load',startPairing);

function imageSource(p) { return p.serverImage || (p.image ? 'images/' + p.image : ''); }
// A failed image request can be temporary when the network reconnects.
document.addEventListener('error', event => {
  const img = event.target;
  if (!(img instanceof HTMLImageElement) || !img.classList.contains('catalog-image')) return;
  const attempt = Number(img.dataset.retry || 0);
  if (attempt < 3) {
    img.dataset.retry = String(attempt + 1);
    setTimeout(() => { if (img.isConnected) img.src = img.dataset.src; }, (attempt + 1) * 2000);
  } else {
    img.hidden = true;
    const label = document.createElement('span');
    label.className = 'product-image-unavailable';
    label.textContent = 'Photo unavailable';
    img.parentElement.appendChild(label);
  }
}, true);
function productCard(p) {
  const open=state.openProduct===p.id, id=esc(p.id), name=esc(p.name);
  return `<article class="product ${open?'product-open':''}"><div class="product-content" ${open?'aria-hidden="true"':''}><div class="product-photo">${imageSource(p)?`<img class="catalog-image" src="${esc(imageSource(p))}" data-src="${esc(imageSource(p))}" alt="" decoding="async">`:'<span class="product-image-unavailable">Photo unavailable</span>'}</div><div class="product-info"><span class="eyebrow">${esc(p.category)}</span><h3>${name}</h3><div class="price">${rupiah(p.price)}</div></div></div>${open?`<div class="product-actions" role="group" aria-label="Actions for ${name}"><button class="product-close" data-close-product aria-label="Close actions for ${name}">&times;</button><button class="button" data-product="${id}">View product</button><button class="button outline" data-go-product="${id}" ${p.node?'':'disabled'}>Take me there</button>${p.node?'':'<span class="product-action-hint">Shelf location unavailable</span>'}</div>`:`<button class="product-trigger" data-open-product="${id}" aria-label="Show actions for ${name}" aria-expanded="false"></button>`}</article>`;
}
function updateProductCards(){const section=document.querySelector('#products');if(section)section.innerHTML=listSection();}
function filteredProducts() { const q=state.query.trim().toLocaleLowerCase('id'); return products.filter(p => (state.category==='All'||p.category===state.category) && (!q||p.name.toLocaleLowerCase('id').includes(q))); }
function searchArea() { const categories=['All',...new Set(products.map(p=>p.category))];return `<label class="search"><span aria-hidden="true">⌕</span><input id="search" type="text" inputmode="none" value="${esc(state.query)}" placeholder="Search products..." aria-label="Search products"></label><div class="chips section" aria-label="Product categories">${categories.map(c=>`<button class="chip ${state.category===c?'active':''}" data-category="${esc(c)}">${esc(c)}</button>`).join('')}</div>`; }
function listSection() { const list=filteredProducts(); return `<div class="section-heading"><div><h2>All products</h2><p class="muted">Choose a product to see details or find its shelf.</p></div><span class="muted">${list.length} products</span></div>${list.length?`<div class="grid">${list.map(productCard).join('')}</div>`:'<div class="surface empty"><h3>No products found</h3><p class="muted">Try another search or category.</p></div>'}`; }
function home() {
  return `<section class="page catalog-page">${!state.shopConnected?'<p class="notice">Shopping service is temporarily unavailable.</p>':''}<div class="catalog-header"><h1>Find your products</h1>${searchArea()}</div><section id="products">${listSection()}</section></section>`;
}
function detail() {
  const p=products.find(x=>x.id===state.selected);if(!p)return home();
  return `<section class="page"><button class="text-button" data-page="home">&larr; Back to products</button><div class="surface details section">${imageSource(p)?`<img src="${esc(imageSource(p))}" alt="${esc(p.name)}">`:'<div class="product-photo"><span class="empty-icon" aria-hidden="true">&#9633;</span></div>'}<div><p class="eyebrow">${esc(p.category)}</p><h1>${esc(p.name)}</h1><div class="price">${rupiah(p.price)}</div><p class="muted">${p.node?`${esc(p.shelf)} &middot; Point ${esc(p.node)} on the store layout`:'Shelf location is not available yet.'}</p><p class="notice">${p.node?'Shows the shelf on the layout. Trolley control is not connected.':'The store must add a shelf location before directions are available.'}</p></div></div><div class="detail-action"><button class="button outline detail-go" data-go-product="${esc(p.id)}" ${p.node?'':'disabled'}>Take me there</button></div></section>`;
}
// Penanda hanya dipasang jika denah dan koordinat UWB sudah dikalibrasi.
function storeLayoutSvg(){
  const nodes=[[90,480],[330,480],[570,480],[810,480],[90,300],[330,300],[570,300],[810,300],[90,120],[330,120],[569.3317,120],[810,120]];
  const shelves=[{x:635,y:150,label:'Shelf 1'},{x:165,y:140,label:'Shelf 2'},{x:400,y:150,label:'Shelf 3'}];
  const racks=shelves.map(s=>`<g><title>${s.label}</title><rect class="shelf" x="${s.x}" y="${s.y}" width="100" height="300" rx="8"/><text class="shelf-label" x="${s.x+50}" y="${s.y+155}" text-anchor="middle">${s.label}</text></g>`).join('');
  const destination=products.find(p=>p.id===state.selected)?.node;
  const dots=nodes.map(([x,y],i)=>`<g><circle class="${String(i+1)===destination?'layout-destination':'layout-dot'}" cx="${x}" cy="${y}" r="${String(i+1)===destination?13:7}"/><text class="layout-node-label" x="${x+16}" y="${y-10}">${i+1}</text></g>`).join('');
  const pos=state.position, map=state.liveMap;
  const calibrated=state.mapCalibrated && pos && map && Math.abs(map.width_m-9)<0.001 && Math.abs(map.height_m-6)<0.001;
  const x=calibrated?(pos.x-(Number(map.origin_x_m)||0))*100:0, y=calibrated?600-(pos.y-(Number(map.origin_y_m)||0))*100:0;
  const marker=calibrated?`<g aria-label="Trolley position"><circle class="trolley-halo" cx="${x}" cy="${y}" r="22"/><circle class="map-marker" cx="${x}" cy="${y}" r="13"/></g>`:`<g aria-label="Example trolley position, not live"><circle class="trolley-halo" cx="90" cy="480" r="22"/><circle class="map-marker" cx="90" cy="480" r="13"/></g>`;
  return `<svg class="store-layout" viewBox="0 0 900 600" role="img" aria-label="Store layout with three shelves and twelve numbered points"><rect x="2" y="2" width="896" height="596" rx="12" fill="#f7faf8" stroke="#abcac0" stroke-width="4"/>${racks}${dots}${marker}</svg>`;
}
function mapPage() {
  const pos=state.position, destination=products.find(p=>p.id===state.selected&&p.node);
  const mapped=!!(state.mapCalibrated && pos && state.liveMap && Math.abs(state.liveMap.width_m-9)<0.001 && Math.abs(state.liveMap.height_m-6)<0.001);
  const points=[[90,480],[330,480],[570,480],[810,480],[90,300],[330,300],[570,300],[810,300],[90,120],[330,120],[569.3317,120],[810,120]];
  const px=mapped?(pos.x-(Number(state.liveMap.origin_x_m)||0))*100:0, py=mapped?600-(pos.y-(Number(state.liveMap.origin_y_m)||0))*100:0;
  const nearest=mapped?points.reduce((best,p,i)=>Math.hypot(p[0]-px,p[1]-py)<best.d?{d:Math.hypot(p[0]-px,p[1]-py),number:i+1}:best,{d:Infinity,number:0}).number:null;
  return `<section class="page"><div class="section-heading"><div><p class="eyebrow">Store positioning</p><h1>Store map</h1><p class="muted">Find your shelf at a glance.</p></div></div><div class="two-col"><div class="surface"><div class="map-frame">${storeLayoutSvg()}</div><p class="muted map-caption">${mapped?'<span class="trolley-key"></span> Trolley &nbsp; &middot; &nbsp; ':'<span class="trolley-key"></span> Example position (not live) &nbsp; &middot; &nbsp; '}${destination?'<span class="destination-key"></span> Product destination &nbsp; &middot; &nbsp; ':''}Shelf locations need to be checked at the store.</p></div><aside class="surface status-card">${destination&&imageSource(destination)?`<div class="destination-photo"><img class="catalog-image" src="${esc(imageSource(destination))}" data-src="${esc(imageSource(destination))}" alt="${esc(destination.name)}"></div>`:''}<div><p class="eyebrow">${destination?'Selected destination':'Trolley position'}</p><h2>${destination?esc(destination.name):pos?'Position available':'Position unavailable'}</h2><p class="muted">${destination?`${esc(destination.shelf)} &middot; Point ${esc(destination.node)}`:pos?`${pos.x.toFixed(2)}, ${pos.y.toFixed(2)} m &middot; UWB coordinates`:'Waiting for a valid UWB tag position.'}</p></div>${destination?'<p class="notice">The highlighted point is the product location on the layout. Automatic trolley movement is not connected.</p>':'<p class="notice">Select Take me there on a product to see its shelf on the layout.</p>'}${mapped?`<p class="muted">Trolley near point ${nearest} &middot; ${pos.x.toFixed(2)}, ${pos.y.toFixed(2)} m</p>`:pos&&destination?`<p class="muted">Trolley UWB coordinates: ${pos.x.toFixed(2)}, ${pos.y.toFixed(2)} m.</p>`:''}${!mapped?'<p class="notice">The blue marker is an example, not the live trolley position. Calibrate the UWB map to show the actual position.</p>':''}</aside></div></section>`;
}
function cartPage(){
  const items=state.cart?.items||[];
  const fresh=!!state.cart&&Date.now()-state.cartFetchedAt<=15000;
  const rows=items.map(item=>{
    const product=products.find(p=>String(p.id)===String(item.product_id));
    const image=product&&imageSource(product);
    return `<div class="cart-item">${image?`<img src="${esc(image)}" alt="">`:'<div class="cart-placeholder" aria-hidden="true">&ndash;</div>'}<div><h3>${esc(item.name)}</h3><span class="muted">1 item</span></div><strong>${rupiah(item.price_idr)}</strong></div>`;
  }).join('');
  const start=state.shopConnected&&!state.session?state.trolleys.find(t=>t.available):null;
  const empty=state.session?(state.cart?'Scan an item to add it to your basket.':'Loading your basket...'):'Start shopping to use your basket.';
  return `<section class="page cart-page"><div class="cart-heading"><h1>Shopping basket</h1><span>${items.length} items</span></div><div class="surface basket-list">${!state.shopConnected?'<p class="notice">Shopping service is temporarily unavailable. Please ask for assistance.</p>':''}${rows||`<div class="empty"><h2>${state.session&&state.cart?'Your basket is empty':'Your basket'}</h2><p class="muted">${empty}</p>${start?`<button class="button" data-start-trolley="${esc(start.id)}">Start shopping</button>`:state.shopConnected&&!state.session?'<button class="button outline" data-action="refresh-trolleys">Try again</button>':''}</div>`}</div><div class="basket-summary"><div><span class="muted">Total price</span><strong>${state.cart?rupiah(state.cart.total_idr||0):state.session?'?':rupiah(0)}</strong></div><div class="basket-actions"><button class="button checkout-button" disabled>Checkout</button><small>Checkout is currently unavailable.</small></div>${state.session?'<button class="text-button" data-action="refresh-cart">Refresh basket</button><button class="text-button" data-action="end-session">Return trolley</button>':''}${state.session&&!fresh?'<p class="notice">Waiting for current basket data.</p>':''}</div></section>`;
}
function updateConnection(){const badge=document.querySelector('#connection');badge.classList.toggle('online',state.uwbConnected&&state.tagOnline);badge.innerHTML=`<i></i> ${state.tagOnline?'UWB connected':state.uwbConnected?'Tag offline':'UWB offline'}`;}
function render(){main.innerHTML=state.page==='home'?home():state.page==='detail'?detail():state.page==='map'?mapPage():state.page==='cart'?cartPage():home();document.querySelectorAll('[data-nav]').forEach(b=>b.classList.toggle('active',b.dataset.nav===(state.page==='detail'?'home':state.page)));updateConnection();}
function goto(page){const previous=state.page;if(previous==='home'&&page==='detail')state.homeScroll=window.scrollY;hideKeyboard();keyboardTarget=null;state.openProduct=null;state.page=page;render();main.focus({preventScroll:true});window.scrollTo({top:page==='home'&&previous==='detail'?state.homeScroll:0,behavior:'auto'});}
function toast(message){const el=document.querySelector('#toast');el.textContent=message;el.classList.add('show');setTimeout(()=>el.classList.remove('show'),2800);}
function drawKeyboard(){const row=keys=>`<div class="key-row">${[...keys].map(k=>`<button type="button" data-key="${esc(k)}">${esc(k)}</button>`).join('')}</div>`;const letters=keyboardShift?['QWERTYUIOP','ASDFGHJKL','ZXCVBNM']:['qwertyuiop','asdfghjkl','zxcvbnm'];const symbols=['1234567890','@#$%&*!?','()[]{}<>','+-=_/\\|','.,:;\'"`~'];keyboard.innerHTML=(keyboardSymbols?symbols.map(row).join(''):row('1234567890')+letters.map(row).join('')+row('@._-/!?#'))+`<div class="key-row"><button type="button" class="key-wide" data-key="symbols">${keyboardSymbols?'ABC':'Symbols'}</button><button type="button" class="key-wide" data-key="shift" aria-label="Uppercase">${keyboardShift?'Lowercase':'Uppercase'}</button><button type="button" class="key-space" data-key="space">Space</button><button type="button" class="key-wide" data-key="backspace" aria-label="Delete character">Delete</button><button type="button" class="key-wide key-done" data-key="done">Done</button></div>`;}
function showKeyboard(){if(!keyboardTarget||!keyboardTarget.isConnected)return;drawKeyboard();keyboard.hidden=false;keyboardTarget.scrollIntoView({block:'center',behavior:'smooth'});}
function hideKeyboard(){keyboard.hidden=true;}
document.addEventListener('focusin',event=>{if(event.target.matches('input[type="search"],input[type="text"],input[type="password"],input:not([type])')){keyboardTarget=event.target;showKeyboard();}});
document.addEventListener('pointerdown', event => {
  if (keyboard.contains(event.target)) return;
  if (event.target.matches('input[type="text"],input[type="search"],input[type="password"]')) {keyboardTarget=event.target;showKeyboard();return;}
  hideKeyboard();keyboardTarget=null;
}, true);
keyboard.addEventListener('pointerdown',event=>{if(event.target.closest('button'))event.preventDefault();});
document.addEventListener('keydown',event=>{if(event.key==='Escape'&&state.openProduct){state.openProduct=null;updateProductCards();}});
function typeKey(key){if(key==='done'){hideKeyboard();return;}if(key==='shift'){keyboardShift=!keyboardShift;drawKeyboard();return;}if(key==='symbols'){keyboardSymbols=!keyboardSymbols;drawKeyboard();return;}const input=keyboardTarget;if(!input||!input.isConnected)return;let start=input.selectionStart??input.value.length,end=input.selectionEnd??start;if(key==='backspace'){if(start===end&&start>0)start--;input.setRangeText('',start,end,'end');}else{const value=key==='space'?' ':key;if(input.maxLength>=0&&input.value.length-(end-start)+value.length>input.maxLength)return;input.setRangeText(value,start,end,'end');}input.dispatchEvent(new Event('input',{bubbles:true}));input.focus({preventScroll:true});}
keyboard.addEventListener('click',event=>{const key=event.target.closest('[data-key]');if(key)typeKey(key.dataset.key);});
document.addEventListener('click',async event=>{const b=event.target.closest('button');if(!b){if(state.openProduct&&!event.target.closest('.product')){state.openProduct=null;updateProductCards();}return;}if(b.dataset.openProduct){state.openProduct=b.dataset.openProduct;updateProductCards();if(event.detail===0)document.querySelector('.product-open [data-product]')?.focus({preventScroll:true});return;}if(b.hasAttribute('data-close-product')){state.openProduct=null;updateProductCards();return;}if(b.dataset.page){goto(b.dataset.page);return;}if(b.dataset.product){state.selected=b.dataset.product;goto('detail');return;}if(b.dataset.goProduct){const p=products.find(x=>x.id===b.dataset.goProduct);if(p?.node){state.selected=p.id;goto('map');}return;}if(b.dataset.category){state.openProduct=null;state.category=b.dataset.category;render();return;}if(b.dataset.startTrolley||b.dataset.action?.startsWith('shop-')||['checkout','payment-status','refresh-cart','refresh-trolleys','end-session'].includes(b.dataset.action)){if(state.shopBusy)return;if(b.dataset.action==='end-session'&&!window.confirm('Return the trolley? The cart will be cleared and pending payments may be cancelled.'))return;b.disabled=true;state.shopBusy=true;try{state.shopError='';if(b.dataset.startTrolley){const result=await shopFetch(`/api/shop/trolleys/${encodeURIComponent(b.dataset.startTrolley)}/sessions`,'POST',{});state.session={id:result.session_id,trolley_id:result.trolley_id};await loadCart();}else if(b.dataset.action==='shop-logout'){await shopFetch('/api/shop/logout','POST',{});resetShop();goto('settings');return;}else if(b.dataset.action==='end-session'){if(state.cart?.session?.state!=='CLOSED')await shopFetch(`/api/shop/sessions/${encodeURIComponent(state.session.id)}/close`,'POST',{});state.session=null;state.cart=null;state.cartFetchedAt=0;state.payment=null;await loadTrolleys();}else if(b.dataset.action==='refresh-trolleys')await loadTrolleys();else if(b.dataset.action==='refresh-cart')await loadCart();else if(b.dataset.action==='checkout'){state.payment=await shopFetch('/api/shop/checkout','POST',{session_id:state.session.id});}else if(b.dataset.action==='payment-status'){state.payment=await shopFetch(`/api/shop/payments/${encodeURIComponent(state.payment.id)}/status`);if(state.payment.status==='PAID')await loadCart();}render();}catch(error){state.shopError=error.message;render();}finally{state.shopBusy=false;}}});
document.addEventListener('input',event=>{if(event.target.id==='search'){state.openProduct=null;state.query=event.target.value;const section=document.querySelector('#products');if(section)section.innerHTML=listSection();}});
document.addEventListener('change',async event=>{if(event.target.id!=='autostart')return;const control=event.target;control.disabled=true;try{const response=await fetch('/api/autostart',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({enabled:control.checked})});const data=await response.json();if(!response.ok)throw Error(data.error);state.autostart=data.autostart;toast(state.autostart?'Autostart enabled':'Autostart disabled');}catch(error){control.checked=!control.checked;toast(error.message||'Could not save settings');}finally{control.disabled=false;}});
document.addEventListener('submit',async event=>{if(event.target.id!=='shop-login')return;event.preventDefault();const form=event.target;const button=form.querySelector('button');button.disabled=true;try{state.shopError='';await shopFetch('/api/shop/login','POST',{username:form.elements.username.value,password:form.elements.password.value,remember:!!form.elements.remember?.checked});form.elements.password.value='';state.shopConnected=true;await loadShop();toast('Shop server connected');render();}catch(error){form.elements.password.value='';state.shopError=error.message;render();}});
async function shopFetch(path,method='GET',body){const response=await fetch(path,{method,headers:body?{'Content-Type':'application/json'}:{},body:body?JSON.stringify(body):undefined,cache:'no-store'});const data=await response.json();if(!response.ok){if(response.status===401&&path!=='/api/shop/login')resetShop();throw Error(data.error||'Server request failed');}return data;}
function resetShop(){state.shopConnected=false;state.session=null;state.cart=null;state.cartFetchedAt=0;state.payment=null;state.trolleys=[];state.selected=null;state.route=[];state.category='All';state.openProduct=null;products=[];}
async function loadTrolleys(){const list=await shopFetch('/api/shop/trolleys');if(!Array.isArray(list))throw Error('Invalid trolley data');state.trolleys=list;const active=list.find(t=>t.my_session);if(active){state.session={id:active.my_session,trolley_id:active.id};await loadCart();}}
async function loadCart(){if(!state.session)return;const id=state.session.id;const sequence=++state.cartSequence;const data=await shopFetch(`/api/shop/sessions/${encodeURIComponent(id)}`);if(state.session?.id!==id||sequence<state.cartAppliedSequence)return;state.cartAppliedSequence=sequence;state.cart=data;state.cartFetchedAt=Date.now();state.cartStaleNotice=false;state.payment=data.payment??null;}
let catalogInFlight=false;
async function loadCatalog(){
  if(catalogInFlight)return;
  catalogInFlight=true;
  try {
    const list=await shopFetch('/api/shop/catalog');if(!Array.isArray(list))throw Error('Invalid catalog data');
    let layout={};try{const response=await fetch('/api/product-layout',{cache:'no-store'});if(response.ok)layout=await response.json();}catch{}
    const next=list.map(p=>{const loc=layout[String(p.product_id)]||{};const url=typeof p.image_url==='string'&&/^\/api\/product-images\/[1-9][0-9]{0,9}(?:\?v=[0-9]{1,24})?$/.test(p.image_url)?'/api/shop'+p.image_url.slice(4):null;return {id:String(p.product_id),name:String(p.product_name),category:loc.category||'Server products',price:Number(p.price)||0,image:loc.image||null,serverImage:url,node:loc.node||null,shelf:loc.shelf||null,description:'',server:true};});
    if(JSON.stringify(products)===JSON.stringify(next))return;
    products=next;
    if(state.category!=='All'&&!products.some(p=>p.category===state.category))state.category='All';
    if(state.page==='home'){
      const section=document.querySelector('#products');if(section)section.innerHTML=listSection();
      const chips=document.querySelector('.chips');if(chips){const categories=['All',...new Set(products.map(p=>p.category))];chips.innerHTML=categories.map(c=>`<button class="chip ${state.category===c?'active':''}" data-category="${esc(c)}">${esc(c)}</button>`).join('');}
    }else if(state.page==='detail'&&document.activeElement?.tagName!=='INPUT')render();
  } finally {catalogInFlight=false;}
}
async function loadShop(){await loadCatalog();await loadTrolleys();}
async function refreshPosition(){if(state.positionInFlight)return;const previousPosition=JSON.stringify([state.position,state.liveMap,state.liveScene]);state.positionInFlight=true;const controller=new AbortController();const timeout=setTimeout(()=>controller.abort(),12000);try{const response=await fetch('/api/position',{cache:'no-store',signal:controller.signal});if(!response.ok)throw Error();const data=await response.json();const sample=data.state.position;const map=data.state.map;const stamp=sample?.timestamp_ms;if(Number.isFinite(stamp)&&stamp!==state.lastPositionStamp){state.lastPositionStamp=stamp;state.lastPositionChange=Date.now();}const fresh=Number.isFinite(stamp)&&Date.now()-state.lastPositionChange<6000;const pos=sample?.position;state.uwbConnected=true;state.lastServerResponse=Date.now();state.liveMap=map;state.liveScene=data.state.scene;state.tagOnline=sample?.valid===true&&fresh;const ox=Number(map.origin_x_m)||0,oy=Number(map.origin_y_m)||0;state.position=state.tagOnline&&sample.frame_id===map.frame_id&&Number.isFinite(pos?.x_m)&&Number.isFinite(pos?.y_m)&&pos.x_m>=ox&&pos.y_m>=oy&&pos.x_m<=ox+map.width_m&&pos.y_m<=oy+map.height_m?{x:pos.x_m,y:pos.y_m,mapWidth:map.width_m,mapHeight:map.height_m}:null;}catch{state.uwbConnected=false;state.tagOnline=false;state.position=null;state.liveMap=null;state.liveScene=null;}finally{clearTimeout(timeout);state.positionInFlight=false;}updateConnection();if(state.page==='map'&&previousPosition!==JSON.stringify([state.position,state.liveMap,state.liveScene]))render();}
async function init(){try{const response=await fetch('/api/settings');const data=await response.json();state.autostart=data.autostart;state.autostartSupported=data.autostart_supported;state.uwbUrl=data.uwb_url;state.mapCalibrated=data.map_calibrated;state.shopConnected=data.shop_connected;state.shopSaved=data.shop_saved;if(state.shopConnected)await loadShop();}catch(error){state.shopError=error.message;}render();refreshPosition();setInterval(refreshPosition,4000);setInterval(()=>{if(state.page==='cart'&&state.cart&&!state.cartStaleNotice&&Date.now()-state.cartFetchedAt>15000){state.cartStaleNotice=true;render();}if(state.tagOnline&&Date.now()-state.lastServerResponse>6000){state.tagOnline=false;state.position=null;updateConnection();if(state.page==='map')render();}},1000);setInterval(async()=>{if(!state.shopConnected){try{const data=await(await fetch('/api/settings')).json();if(data.shop_connected){state.shopConnected=true;state.shopSaved=data.shop_saved;await loadShop();render();}}catch{}}},5000);setInterval(async()=>{if(state.shopConnected&&!state.shopBusy){try{await loadCatalog();}catch(error){state.shopError=error.message;}}},5000);setInterval(async()=>{if(state.shopConnected&&state.session&&!state.shopBusy){try{const before=JSON.stringify([state.cart,state.payment,state.cartStaleNotice]);await loadCart();if(state.page==='cart'&&before!==JSON.stringify([state.cart,state.payment,state.cartStaleNotice])&&!state.shopBusy)render();}catch(error){state.shopError=error.message;if(state.page==='cart')render();}}},5000);}
init();
