# UNSONMIS — NewPipe backend

Independent Java HTTP service for the UNSONMIS PWA. It uses the official NewPipe Extractor library (GPL-3.0).

## Endpoints
- `GET /api/newpipe/health`
- `GET /api/newpipe/search?q=artist` — searches registered NewPipe services and returns up to 8 audio/video results.
- `GET /api/newpipe/stream?url=<encoded-source-url>` — resolves the first direct audio stream. The input must be a URL recognized by NewPipe; this is not a general-purpose URL proxy.

## Run locally
Requires JDK 17 and Maven 3.9+.

```sh
mvn spring-boot:run
```

Set `UNSONMIS_ORIGIN` to the exact HTTPS origin hosting the PWA. Default: `https://lpcdjn-hub.github.io`.

## Deploy on Render
The included `render.yaml` describes a free Docker web service. In Render, create a Blueprint from this repository and set the service's Dockerfile path to `unsonmis/newpipe-service/Dockerfile` if Render asks for a path relative to the repository root. Free instances may sleep when idle and cold-start slowly; free hosting is not guaranteed permanent availability.

After deployment, add this tag to the PWA HTML head, replacing the URL with the real Render service URL:

```html
<meta name="unsonmis-newpipe-api" content="https://YOUR-SERVICE.onrender.com">
```

## Important
- NewPipe Extractor currently targets Java 17+ and is pinned here to v0.27.1.
- Upstream platforms can change at any time; search/stream extraction may temporarily fail.
- The service returns upstream media URLs to the browser. It does not download, store, re-host, or bypass access controls.
- Respect the source platforms' terms and copyright rules. Use streams only where permitted.
- NewPipe Extractor is GPL-3.0. This independent backend must comply with its license and must not imply it is an official NewPipe product.
- This service has not yet been built, deployed, or live-tested in this repository environment.
