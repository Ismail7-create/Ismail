const CACHE = "eng-v34-1";
const DICTCACHE = "eng-dict-v1";
const META = "eng-meta-v1";
const FILES = ["./english.html", "./manifest.json", "./icon-192.png", "./icon-512.png"];
self.addEventListener("install", function(e){
  e.waitUntil(caches.open(CACHE).then(function(c){ return c.addAll(FILES); }).then(function(){ return self.skipWaiting(); }));
});
self.addEventListener("activate", function(e){
  e.waitUntil(caches.keys().then(function(ks){
    return Promise.all(ks.filter(function(k){ return k !== CACHE && k !== DICTCACHE && k !== META; }).map(function(k){ return caches.delete(k); }));
  }).then(function(){ return self.clients.claim(); }));
});
self.addEventListener("fetch", function(e){
  if(e.request.method !== "GET") return;
  if(/version\.json/.test(e.request.url)) return;
  if(/dict\.json/.test(e.request.url)) return;
  var isDoc = (e.request.mode === "navigate") || /\.html(\?|$)/.test(e.request.url);
  if(isDoc){
    e.respondWith(
      fetch(e.request, {cache: "no-store"}).then(function(res){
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

function metaGet(key){
  return caches.open(META).then(function(c){ return c.match(key); }).then(function(r){ return r ? r.text() : ""; }).catch(function(){ return ""; });
}
function metaSet(key, val){
  return caches.open(META).then(function(c){ return c.put(key, new Response(String(val))); }).catch(function(){});
}
function notify(title, body, tag){
  return self.registration.showNotification(title, {
    body: body, icon: "./icon-192.png", badge: "./icon-192.png", tag: tag, dir: "rtl", lang: "ar"
  });
}
function periodicCheck(){
  return fetch("./version.json?t=" + Date.now(), {cache: "no-store"})
    .then(function(r){ return r.json(); })
    .then(function(j){
      if(!j || !j.version) return;
      return metaGet("./eng-runver").then(function(run){
        var rb = +run || 0, jb = (typeof j.build === "number") ? j.build : 0;
        if(rb && jb && rb !== jb){
          return notify("تحديث جديد في English Daily", (j.notes || "نسخة جديدة جاهزة"), "eng-update");
        }
        return metaGet("./eng-lastremind").then(function(last){
          var t = +last || 0;
          if(Date.now() - t > 20 * 60 * 60 * 1000){
            return notify("وقت الإنجليزي 📚", "خمس دقايق بس وتكون خلّصت كلمات النهاردة.", "eng-remind").then(function(){ return metaSet("./eng-lastremind", Date.now()); });
          }
        });
      });
    })
    .catch(function(){});
}
self.addEventListener("periodicsync", function(e){
  if(e.tag === "eng-check"){ e.waitUntil(periodicCheck()); }
});
self.addEventListener("sync", function(e){
  if(e.tag === "eng-check"){ e.waitUntil(periodicCheck()); }
});
self.addEventListener("notificationclick", function(e){
  e.notification.close();
  e.waitUntil(self.clients.matchAll({type: "window", includeUncontrolled: true}).then(function(list){
    for(var i = 0; i < list.length; i++){
      if(list[i].url.indexOf("english.html") >= 0 && "focus" in list[i]) return list[i].focus();
    }
    if(self.clients.openWindow) return self.clients.openWindow("./english.html");
  }));
});
