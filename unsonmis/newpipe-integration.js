/* UNSONMIS — connecteur NewPipe Extractor (interface PWA)
 * API attendue : GET /api/newpipe/search?q=... -> { items: [...] }
 * GET /api/newpipe/stream?url=... -> { streamUrl: "https://..." }
 * Le service Java NewPipe Extractor doit être déployé séparément en HTTPS.
 */
(() => {
  "use strict";
  const root = document.getElementById("tab-newpipe");
  if (!root || root.dataset.initialized) return;
  root.dataset.initialized = "true";

  const configured = document.querySelector('meta[name="unsonmis-newpipe-api"]')?.content?.trim();
  const apiBase = configured ? configured.replace(/\/$/, "") : "";
  const input = root.querySelector("#newpipeSearch");
  const button = root.querySelector("#newpipeSearchBtn");
  const status = root.querySelector("#newpipeStatus");
  const results = root.querySelector("#newpipeResults");
  const audio = document.getElementById("audioEl");
  let requestId = 0;

  const safe = value => String(value ?? "").replace(/[&<>"']/g, c =>
    ({ "&":"&amp;", "<":"&lt;", ">":"&gt;", '"':"&quot;", "'":"&#39;" }[c]));

  function showSetup() {
    status.textContent = "Le module est prêt côté UNSONMIS, mais le service NewPipe Extractor n’est pas encore déployé. L’interface ne lance aucune extraction dans le navigateur.";
  }

  function card(item) {
    const article = document.createElement("article");
    article.className = "community-admin-item";
    article.style.display = "flex";
    article.style.alignItems = "center";
    article.style.gap = "12px";
    const image = document.createElement("img");
    image.alt = "";
    image.loading = "lazy";
    image.src = item.thumbnail || "";
    image.style.cssText = "width:64px;height:64px;object-fit:cover;border-radius:8px;background:#222;flex:0 0 64px";
    image.onerror = () => { image.hidden = true; };
    const meta = document.createElement("div");
    meta.style.cssText = "min-width:0;flex:1";
    const title = document.createElement("strong");
    title.textContent = item.title || "Titre sans nom";
    const sub = document.createElement("p");
    sub.textContent = [item.artist || item.uploader || "Artiste inconnu", item.service || "NewPipe", item.duration || ""].filter(Boolean).join(" · ");
    sub.style.cssText = "font-size:.78rem;color:var(--muted);margin:4px 0";
    meta.append(title, sub);
    const play = document.createElement("button");
    play.type = "button";
    play.className = "action-pill primary";
    play.textContent = "▶ Écouter";
    play.addEventListener("click", async () => {
      if (!apiBase) { showSetup(); return; }
      if (!item.url) { status.textContent = "Ce résultat ne fournit pas de lien source exploitable."; return; }
      play.disabled = true;
      status.textContent = "Préparation du flux audio…";
      try {
        const response = await fetch(apiBase + "/api/newpipe/stream?url=" + encodeURIComponent(item.url), { headers: { Accept: "application/json" } });
        if (!response.ok) throw new Error("Le service a répondu " + response.status);
        const data = await response.json();
        if (!data.streamUrl) throw new Error("Aucun flux audio disponible pour ce contenu.");
        if (typeof window.playFromQueue === "function") {
          window.playFromQueue([{ title: item.title || "Titre NewPipe", artist: item.artist || item.uploader || "NewPipe", url: data.streamUrl, isLive: false }], 0);
          status.textContent = "Lecture envoyée au lecteur UNSONMIS.";
        } else if (audio) {
          audio.src = data.streamUrl;
          await audio.play();
          status.textContent = "Lecture démarrée.";
        } else throw new Error("Lecteur UNSONMIS introuvable.");
      } catch (error) {
        status.textContent = "Lecture indisponible : " + (error.message || error);
      } finally { play.disabled = false; }
    });
    article.append(image, meta, play);
    if (item.webUrl) {
      const link = document.createElement("a");
      link.href = item.webUrl;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      link.textContent = "Source";
      link.style.cssText = "color:var(--yellow);font-size:.78rem";
      article.append(link);
    }
    return article;
  }

  async function search() {
    const query = input.value.trim();
    if (!query) { status.textContent = "Entre un artiste, un titre ou un style musical."; return; }
    if (!apiBase) { showSetup(); return; }
    const current = ++requestId;
    button.disabled = true;
    results.replaceChildren();
    status.textContent = "Recherche NewPipe en cours…";
    try {
      const response = await fetch(apiBase + "/api/newpipe/search?q=" + encodeURIComponent(query), { headers: { Accept: "application/json" } });
      if (!response.ok) throw new Error("Le service a répondu " + response.status);
      const data = await response.json();
      if (current !== requestId) return;
      const items = Array.isArray(data.items) ? data.items : [];
      items.forEach(item => results.append(card(item)));
      status.textContent = items.length ? items.length + " résultat(s) trouvé(s)." : "Aucun résultat trouvé. Essaie une autre recherche.";
    } catch (error) {
      status.textContent = "Recherche indisponible : " + (error.message || error) + ". Vérifie l’adresse HTTPS du service NewPipe.";
    } finally { if (current === requestId) button.disabled = false; }
  }

  button.addEventListener("click", search);
  input.addEventListener("keydown", event => { if (event.key === "Enter") search(); });
  showSetup();
})();
