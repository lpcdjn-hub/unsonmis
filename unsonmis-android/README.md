# UNSONMIS Android (APK)

Application Android native complémentaire au site UNSONMIS. Recherche de contenus YouTube avec **NewPipe Extractor** et lecture audio avec AndroidX Media3 / ExoPlayer. Le lecteur est hébergé dans un `MediaSessionService` pour permettre la lecture lorsque l'écran est verrouillé.

## Construire l'APK

Le workflow GitHub Actions `Build UNSONMIS Android APK` construit automatiquement un APK debug à chaque modification de `unsonmis-android/**`. L'APK est disponible dans les artefacts du workflow.

## Licences et attribution

NewPipe Extractor est un logiciel libre sous **GNU GPL v3 ou ultérieure**. Cette application qui l'intègre est publiée sous GPL-3.0-or-later. Le code source correspondant doit rester disponible avec toute distribution binaire. Voir https://github.com/TeamNewPipe/NewPipeExtractor et https://www.gnu.org/licenses/gpl-3.0.html.

UNSONMIS est un projet distinct et n'est ni affilié à YouTube ni au projet NewPipe. « NewPipe » est une marque du projet TeamNewPipe : l'application utilise NewPipe Extractor et ne se présente pas comme une version officielle de NewPipe.

La disponibilité et les formats de flux dépendent des services tiers et peuvent changer. Utiliser les contenus conformément aux conditions des plateformes et aux droits applicables.
