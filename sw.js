const C='zoomcam-v3';
const L=['./','index.html','manifest.webmanifest','icon-192.png','icon-512.png'];
const M='https://cdn.jsdelivr.net/npm/@mediapipe/selfie_segmentation@0.1.1675465747/';
const MF=['selfie_segmentation.js','selfie_segmentation.binarypb','selfie_segmentation.tflite','selfie_segmentation_landscape.tflite','selfie_segmentation_solution_simd_wasm_bin.js','selfie_segmentation_solution_simd_wasm_bin.wasm','selfie_segmentation_solution_wasm_bin.js','selfie_segmentation_solution_wasm_bin.wasm'];
self.addEventListener('install',e=>{
  e.waitUntil((async()=>{
    const c=await caches.open(C);
    await c.addAll(L);
    await Promise.all(MF.map(f=>fetch(M+f,{mode:'cors'}).then(r=>{if(r.ok)return c.put(M+f,r)}).catch(()=>{})));
  })());
  self.skipWaiting();
});
self.addEventListener('activate',e=>{
  e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(x=>x!==C).map(x=>caches.delete(x)))).then(()=>self.clients.claim()));
});
self.addEventListener('fetch',e=>{
  const r=e.request;
  if(r.method!=='GET')return;
  const u=r.url;
  if(u.startsWith(M)){
    e.respondWith(caches.match(r).then(h=>h||fetch(r).then(x=>{if(x.ok){const k=x.clone();caches.open(C).then(c=>c.put(r,k)).catch(()=>{})}return x})));
    return;
  }
  if(u.startsWith(self.location.origin)){
    e.respondWith(fetch(r).then(x=>{if(x.ok){const k=x.clone();caches.open(C).then(c=>c.put(r,k)).catch(()=>{})}return x}).catch(()=>caches.match(r,{ignoreSearch:true})));
  }
});
