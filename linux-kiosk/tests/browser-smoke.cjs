// Browser smoke test against a running Chromium CDP endpoint and local kiosk.
const assert = require('node:assert/strict');
const fs = require('node:fs');

async function main() {
  const url = process.env.KIOSK_URL || 'http://127.0.0.1:8765';
  const pages = await (await fetch('http://127.0.0.1:9228/json')).json();
  let page = pages.find(p => p.url.startsWith(url));
  if (!page) page = await (await fetch(`http://127.0.0.1:9228/json/new?${encodeURIComponent(url)}`, {method:'PUT'})).json();
  if (!page) throw new Error('Kiosk tab not found');
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((resolve,reject) => {ws.onopen=resolve;ws.onerror=reject;});
  let id=0; const pending=new Map();
  ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.id&&pending.has(m.id)){const p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(m.error):p.resolve(m.result)}};
  function send(method,params={}){return new Promise((resolve,reject)=>{const n=++id;pending.set(n,{resolve,reject});ws.send(JSON.stringify({id:n,method,params}));});}
  async function evaluate(expression){const result=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(result.exceptionDetails)throw Error(result.exceptionDetails.text);return result.result.value;}
  await send('Page.enable'); await send('Runtime.enable');
  // Isolate layout tests from the live shop service and never create a real pairing.
  const fixture=fs.readFileSync('web/images/login-test-qr.png').toString('base64');
  await send('Page.addScriptToEvaluateOnNewDocument',{source:`(()=>{const real=window.fetch;window.testQrAttempts=0;window.fetch=(url,...args)=>String(url)==='/api/pair/start'?(++window.testQrAttempts===1?Promise.resolve(new Response(JSON.stringify({error:'Temporary outage'}),{status:503,headers:{'Content-Type':'application/json'}})):Promise.resolve(new Response(JSON.stringify({image:${JSON.stringify(fixture)},expires_in:120}),{status:200,headers:{'Content-Type':'application/json'}}))):String(url)==='/api/pair/check'?Promise.resolve(new Response(JSON.stringify({pending:true}),{status:200,headers:{'Content-Type':'application/json'}})):real(url,...args)})()`});
  await send('Page.reload', {ignoreCache:true});
  await new Promise(r=>setTimeout(r,11500));
  assert.ok(await evaluate(`window.testQrAttempts >= 2`),'QR retries automatically after an outage');
  assert.equal(await evaluate(`!!document.querySelector('#welcome #start-shopping')`),true,'guest option visible');
  assert.equal(await evaluate(`document.querySelector('.test-qr img').naturalWidth > 0`),true,'test QR loaded');
  for (const [width,height] of [[320,480],[360,800],[480,320],[800,480],[1280,800],[1920,1080]]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});
    assert.equal(await evaluate(`(() => {const w=document.querySelector('#welcome');return w.scrollWidth <= w.clientWidth})()`),true,`welcome horizontal overflow at ${width}x${height}`);
    if(width===360&&height===800){
      assert.equal(await evaluate(`(()=>{document.querySelector('#welcome').scrollTop=0;const r=document.querySelector('#start-shopping').getBoundingClientRect();return r.top>=0&&r.bottom<=innerHeight})()`),true,'guest action visible without scrolling on a narrow screen');
    }
    for (const selector of ['.test-qr img','#start-shopping']) {
      const bounds=await evaluate(`(() => {const el=document.querySelector('${selector}');el.scrollIntoView({block:'center',inline:'center'});const r=el.getBoundingClientRect();const hit=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);return {width:r.width,height:r.height,visible:r.top>=0&&r.bottom<=innerHeight&&r.left>=0&&r.right<=innerWidth,hit:hit===el||el.contains(hit)}})()`);
      assert.equal(bounds.visible && bounds.hit,true,`${selector} unreachable at ${width}x${height}: ${JSON.stringify(bounds)}`);
      if(selector==='#start-shopping') assert.ok(bounds.height>=44 && bounds.width>=44,`guest touch target too small at ${width}x${height}`);
    }
  }
  await evaluate(`document.querySelector('#start-shopping').click()`);
  assert.equal(await evaluate(`document.querySelector('#welcome') === null`),true,'guest option opens app');
  await evaluate(`products=[{id:'p1',name:'Test product',category:'Food',price:1000},{id:'p2',name:'Second',category:'Food',price:2000},{id:'p3',name:'Chitato',category:'Snack',price:3000,node:'9',shelf:'Shelf 2'},{id:'p4',name:'Fourth',category:'Food',price:4000}];render()`);
  for(const [width,height] of [[320,480],[360,800],[480,320],[800,480],[1280,800],[1920,1080]]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});
    await evaluate(`document.querySelector('[data-page="home"]').click()`);
    await new Promise(r=>setTimeout(r,300));
    assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth'),true,`horizontal overflow at ${width}`);
    assert.ok(await evaluate(`parseFloat(getComputedStyle(document.querySelector('#connection')).fontSize) >= 10`),`connection label hidden at ${width}`);
    assert.equal(await evaluate('document.querySelectorAll(".product").length'),4);
    const png=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:false});
    if (process.env.KIOSK_SCREENSHOTS) fs.writeFileSync(`${process.env.KIOSK_SCREENSHOTS}/preview-${width}.png`,Buffer.from(png.data,'base64'));
  }
  await evaluate(`document.querySelector('#search').focus();document.querySelector('#keyboard-toggle').click();document.querySelector('[data-key="c"]').click()`);
  assert.equal(await evaluate(`document.querySelector('#search').value`),'c','touch keyboard enters text');
  await evaluate(`document.querySelector('[data-key="symbols"]').click();document.querySelector('[data-key="%"]').click()`);
  assert.equal(await evaluate(`document.querySelector('#search').value`),'c%','touch keyboard enters password symbols');
  await evaluate(`document.querySelector('[data-key="backspace"]').click()`);
  await evaluate(`document.querySelector('[data-key="done"]').click()`);
  assert.equal(await evaluate(`document.querySelector('#touch-keyboard').hidden`),true);
  assert.equal(await evaluate(`(() => {const x=document.querySelector('#search');x.value='chitato';x.dispatchEvent(new Event('input',{bubbles:true}));return document.querySelectorAll('.product').length})()`),1);
  await evaluate(`document.querySelector('[data-open-product="p3"]').click()`);
  assert.equal(await evaluate(`document.querySelectorAll('.product-open .product-actions .button').length`),2,'tap opens two actions');
  assert.equal(await evaluate(`document.querySelector('.product-open [data-go-product]').disabled`),false,'mapped product action enabled');
  await evaluate(`document.querySelector('.product-close').click()`);
  assert.equal(await evaluate(`document.querySelector('.product-open')===null`),true,'close hides actions');
  await evaluate(`document.querySelector('[data-open-product="p3"]').click();document.querySelector('.product-open [data-go-product]').click()`);
  assert.equal(await evaluate(`document.querySelector('.layout-destination')!==null`),true,'card action opens map with destination');
  await evaluate(`document.querySelector('[data-page="home"]').click();document.querySelector('[data-open-product="p3"]').click()`);
  await evaluate(`document.querySelector('[data-product="p3"]').click()`);
  assert.equal(await evaluate(`document.querySelector('h1').textContent.includes('Chitato')`),true);
  assert.equal(await evaluate(`document.querySelector('.text-button').textContent.trim()`),'\u2190 Back to products','back button should show an arrow');
  await evaluate(`state.homeScroll=400`);
  await evaluate(`document.querySelector('.text-button').click()`);
  assert.equal(await evaluate(`!!document.querySelector('#search')`),true,'back button must return to the product list');
  assert.ok(await evaluate(`Math.abs(window.scrollY-Math.min(400,document.documentElement.scrollHeight-innerHeight))<3`),'back button restores the catalog scroll position');
  await evaluate(`document.querySelector('[data-open-product=\"p3\"]').click()`);
  await evaluate(`document.querySelector('[data-product=\"p3\"]').click()`);
  assert.equal(await evaluate(`document.querySelector('[data-go-product]').disabled`),false,'known shelf must enable Take me there');
  await evaluate(`document.querySelector('[data-go-product]').click()`);
  assert.equal(await evaluate(`document.querySelectorAll('.store-layout .shelf').length`),3,'store layout must contain the three original shelves');
  assert.equal(await evaluate(`document.querySelectorAll('.store-layout .layout-dot, .store-layout .layout-destination').length`),12,'store layout must contain twelve points');
  assert.equal(await evaluate(`document.querySelector('.layout-destination').getAttribute('cx')`),'90','destination should highlight point 9');
  assert.equal(await evaluate(`document.querySelector('main').textContent.includes('Shelf 2')`),true,'destination shelf should be visible');
  assert.equal(await evaluate(`document.querySelector('main').textContent.includes('UWB area')`),false,'separate UWB area must not appear');
  assert.equal(await evaluate(`document.querySelector('.store-layout .map-marker')===null`),true,'uncalibrated layout must not show a false trolley position');
  await evaluate(`state.position={x:2,y:3,mapWidth:6,mapHeight:9};state.tagOnline=true;state.lastServerResponse=Date.now();render()`);
  assert.equal(await evaluate(`document.querySelector('.store-layout .map-marker')===null`),true,'live coordinates must not be placed on an uncalibrated layout');
  await evaluate(`state.tagOnline=true;state.lastServerResponse=Date.now()-7000`);
  await new Promise(r=>setTimeout(r,1300));
  assert.equal(await evaluate(`state.position===null`),true,'stale position must disappear');
  await evaluate(`document.querySelector('[data-page="cart"]').click()`);
  assert.equal(await evaluate(`document.querySelector('main').textContent.includes('Connect shop server')`),true);
  await evaluate(`state.shopConnected=true;state.session={id:'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',trolley_id:'test'};state.cart={items:[{name:'Test',price_idr:1000}],total_idr:1000};state.cartFetchedAt=Date.now()-16000;render()`);
  assert.equal(await evaluate(`document.querySelector('[data-action="checkout"]')===null`),true,'sandbox checkout must not be offered');
  assert.equal(await evaluate(`document.querySelector('main').textContent.includes('Cart data may be outdated')`),true,'stale cart must be clearly labelled');
  assert.equal(await evaluate(`(async()=>{const old=window.fetch;let waiting=[];window.fetch=(url,...args)=>String(url).includes('/api/shop/sessions/')?new Promise(resolve=>waiting.push(resolve)):old(url,...args);state.payment=null;const a=loadCart();const b=loadCart();waiting[1](new Response(JSON.stringify({items:[],total_idr:2000,payment:null}),{status:200}));await b;waiting[0](new Response(JSON.stringify({items:[],total_idr:1000,payment:null}),{status:200}));await a;window.fetch=old;return state.cart.total_idr;})()`),2000,'older cart reply must not overwrite newer reply');
  assert.equal(await evaluate(`state.cartFetchedAt > Date.now()-5000`),true,'successful refresh must mark the cart fresh');
  await evaluate(`resetShop()`);
  await evaluate(`document.querySelector('[data-page="settings"]').click()`);
  assert.equal(await evaluate(`document.querySelector('main').textContent.includes('UWB positioning server')`),true);
  console.log('Browser smoke tests passed: 6 viewport sizes, search, product destination, store map, stale position, cart, settings.');
  ws.close();
}
main().catch(e=>{console.error(e);process.exit(1)});

