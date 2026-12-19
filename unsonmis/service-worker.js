const CACHE_NAME = "unsonmis-shell-v30";
const APP_SHELL = [
  "./",
  "./index.html",
  "./newpipe-integration.js?v=1",
  "./manifest.webmanifest",
  "./assets/graffiti-wall.svg",
  "./assets/graffiti-wall.svg?v=6",
  "./assets/rave-stage-birthday.svg?v=1",
  "./assets/unsonmis-rave-background.jpg?v=1",
  "./assets/graffiti-background.jpg?v=3",
  "./icons/icon-192.png",
  "./icons/icon-512.png"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then((cache) => cache.addAll(APP_SHELL))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((key) => key !== CACHE_NAME).map((key) => caches.delete(key)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  event.respondWith(
    fetch(request).then((response) => {
      if (response && response.ok) {
        const copy = response.clone();
        caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
      }
      return response;
    }).catch(() => caches.match(request).then((cached) => cached || caches.match("./index.html")))
  );
});
