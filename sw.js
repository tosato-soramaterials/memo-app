// オフラインでも起動できるように、アプリ本体をキャッシュする
const CACHE = 'memo-v9';
const FILES = ['./', 'index.html', 'config.js', 'manifest.webmanifest', 'https://cdn.jsdelivr.net/npm/dompurify@3.5.0/dist/purify.min.js', 'https://cdn.jsdelivr.net/npm/@supabase/supabase-js@2.119.2/dist/umd/supabase.js',
  'icons/icon.svg', 'icons/icon-180.png', 'icons/icon-192.png', 'icons/icon-512.png', 'icons/maskable-512.png'];
self.addEventListener('install', e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES))); self.skipWaiting(); });
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('memo-') && k !== CACHE).map(k => caches.delete(k)))));
  self.clients.claim();
});
// 自サイトのファイルは「ネット優先、だめならキャッシュ」。Supabase への通信はキャッシュしない
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET') return;
  if (u.hostname === 'cdn.jsdelivr.net') { e.respondWith(caches.match(e.request).then(r => r || fetch(e.request))); return; }
  if (u.origin !== location.origin) return;
  e.respondWith(fetch(e.request).then(r => {
    const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); return r;
  }).catch(() => caches.match(e.request, { ignoreSearch: true }).then(r => r || caches.match('index.html'))));
});
