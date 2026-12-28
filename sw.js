const CACHE = "eng-v28-1";
const DICTCACHE = "eng-dict-v1";
const FILES = ["./english.html", "./manifest.json", "./icon-192.png", "./icon-512.png"];
self.addEventListener("install", function(e){
  e.waitUntil(caches.open(CACHE).then(function(c){ return c.addAll(FILES); }).then(function(){ return self.skipWaiting(); }));
});
self.addEventListener("activate", function(e){
  e.waitUntil(caches.keys().then(function(ks){
    return Promise.all(ks.filter(function(k){ return k !== CACHE && k !== DICTCACHE; }).map(function(k){ return caches.delete(k); }));
  }).then(function(){ return self.clients.claim(); }));
});
self.addEventListener("fetch", function(e){
  if(e.request.method !== "GET") return;
  if(/version\.json/.test(e.request.url)) return;
  if(/dict\.json/.test(e.request.url)) return;
  var isDoc = (e.request.mode === "navigate") || /\.html(\?|$)/.test(e.request.url);
  if(isDoc){
    e.respondWith(
      fetch(e.request).then(function(res){
        var copy = res.clone();
        caches.open(CACHE).then(function(c){ c.put("./english.html", copy); }).catch(function(){});
        return res;
      }).catch(function(){ return caches.match("./english.html"); })
    );
  } else {
    e.respondWith(
      caches.match(e.request).then(function(r){
        if(r) return r;
        return fetch(e.request).then(function(res){
          var copy = res.clone();
          caches.open(CACHE).then(function(c){ c.put(e.request, copy); }).catch(function(){});
          return res;
        });
      })
    );
  }
});
