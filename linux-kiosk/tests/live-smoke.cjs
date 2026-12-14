// Read-only live check: login, catalogue, trolley list. Does not create sessions or payments.
const assert = require('node:assert/strict');
async function main(){
  if(!process.env.SMARTMARKET_TEST_USER||!process.env.SMARTMARKET_TEST_PASSWORD)throw Error('Provide test credentials through environment variables');
  const url='http://127.0.0.1:8765/';const pages=await(await fetch('http://127.0.0.1:9228/json')).json();let page=pages.find(p=>p.url.startsWith(url));if(!page)page=await(await fetch(`http://127.0.0.1:9228/json/new?${encodeURIComponent(url)}`,{method:'PUT'})).json();
  const ws=new WebSocket(page.webSocketDebuggerUrl);await new Promise((resolve,reject)=>{ws.onopen=resolve;ws.onerror=reject});let id=0;const pending=new Map();ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.id&&pending.has(m.id)){let p=pending.get(m.id);pending.delete(m.id);m.error?p.reject(m.error):p.resolve(m.result)}};
  function send(method,params={}){return new Promise((resolve,reject)=>{let n=++id;pending.set(n,{resolve,reject});ws.send(JSON.stringify({id:n,method,params}))})}
  async function run(expression){const r=await send('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.text);return r.result.value}
  await send('Page.reload',{ignoreCache:true});await new Promise(r=>setTimeout(r,3000));
  await run(`document.querySelector('[data-page="settings"]').click()`);
  const formExists=await run(`!!document.querySelector('#shop-login')`);
  if(formExists){const user=JSON.stringify(process.env.SMARTMARKET_TEST_USER), pass=JSON.stringify(process.env.SMARTMARKET_TEST_PASSWORD);await run(`(()=>{const f=document.querySelector('#shop-login');f.elements.username.value=${user};f.elements.password.value=${pass};f.requestSubmit()})()`);}
  for(let i=0;i<30;i++){if(await run(`document.querySelector('main').textContent.includes('Shop server account connected')`))break;await new Promise(r=>setTimeout(r,500));}
  assert.equal(await run(`document.querySelector('main').textContent.includes('Shop server account connected')`),true,'login failed');
  await run(`document.querySelector('[data-page="home"]').click()`);
  assert.equal(await run(`document.querySelector('main').textContent.includes('Indomie')`),true,'server product not shown');
  assert.equal(await run(`document.querySelector('main').textContent.includes('Server products')`),true,'server source not shown');
  await run(`document.querySelector('[data-page="cart"]').click()`);
  assert.equal(await run(`document.querySelector('main').textContent.includes('TROLLEY-01')`),true,'trolley list not shown');
  console.log('Live read-only browser test passed: login, actual catalog, trolley list.');ws.close();
}
main().catch(e=>{console.error(e);process.exitCode=1});
