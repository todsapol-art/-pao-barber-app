const CACHE='pao-barber-v16';
const FILES=['./','./index.html','./manifest.webmanifest','./icon-192.png','./icon-512.png'];
self.addEventListener('install',event=>{
 event.waitUntil(caches.open(CACHE).then(cache=>cache.addAll(FILES)).then(()=>self.skipWaiting()));
});
self.addEventListener('activate',event=>{
 event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(key=>key!==CACHE).map(key=>caches.delete(key)))).then(()=>self.clients.claim()));
});
/* หน้าเว็บ: ดึงไฟล์ใหม่ก่อน (ได้เวอร์ชันล่าสุดทันที) ถ้าออฟไลน์ค่อยใช้ไฟล์ที่เก็บไว้ · ไฟล์อื่น: ใช้ที่เก็บไว้ก่อน */
self.addEventListener('fetch',event=>{
 const req=event.request;
 if(req.method!=='GET'||new URL(req.url).origin!==location.origin)return;
 if(req.mode==='navigate'){
  event.respondWith(fetch(req).then(response=>{
   if(response&&response.ok){const copy=response.clone();caches.open(CACHE).then(cache=>cache.put('./index.html',copy))}
   return response;
  }).catch(()=>caches.match('./index.html')));
  return;
 }
 event.respondWith(caches.match(req).then(cached=>cached||fetch(req).then(response=>{
  if(!response||!response.ok)return response;
  const copy=response.clone();caches.open(CACHE).then(cache=>cache.put(req,copy));return response;
 })));
});
