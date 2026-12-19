# UNSONMIS — intégration NewPipe Extractor

## État
L’interface PWA est ajoutée dans l’onglet **NewPipe**. Elle attend un service Java séparé : NewPipe Extractor n’est pas une bibliothèque JavaScript et ne peut pas être exécuté directement dans GitHub Pages.

## Contrat HTTP attendu
Configurer l’URL publique HTTPS du service avec la balise HTML :
`<meta name="unsonmis-newpipe-api" content="https://VOTRE-SERVICE-HTTPS">`

- `GET /api/newpipe/search?q=terme` retourne `{"items":[{"title":"…","artist":"…","service":"YouTube","duration":"…","thumbnail":"https://…","url":"https://…","webUrl":"https://…"}]}`.
- `GET /api/newpipe/stream?url=https%3A%2F%2F…` retourne `{"streamUrl":"https://…"}`.

Le service doit retourner uniquement des URL de flux accessibles et autorisées par les conditions du service source, limiter les requêtes, valider les domaines/URL, appliquer un délai d’expiration et ne jamais accepter une URL arbitraire comme proxy ouvert. L’API doit activer CORS uniquement pour le domaine UNSONMIS.

## Déploiement restant
1. Créer et héberger le service Java avec NewPipe Extractor sur un hébergement HTTPS (ce n’est pas possible sur GitHub Pages seul).
2. Implémenter les deux routes ci-dessus avec les API de recherche et de flux de NewPipe Extractor.
3. Définir la balise meta avec l’URL réelle du service, puis tester YouTube, YouTube Music, SoundCloud, Bandcamp et PeerTube selon leur disponibilité.
4. Vérifier la licence GPL-3.0 et les conditions des plateformes avant toute diffusion publique.

## Licence et marque
NewPipe Extractor est sous GPL-3.0. Toute redistribution d’un dérivé doit respecter cette licence et ses obligations de mise à disposition du code source. UNSONMIS est un projet indépendant et ne doit pas se présenter comme une application officielle NewPipe ni laisser entendre une approbation de TeamNewPipe.

Références : https://github.com/TeamNewPipe/NewPipeExtractor et https://github.com/TeamNewPipe/NewPipe
