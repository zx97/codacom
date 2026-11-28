# Publication F-Droid

La recette prête à déposer dans `fdroiddata` est `dev.codacom.yml`. Elle décrit
un build Gradle depuis les sources, sans binaire préembarqué : F-Droid compile
et signe lui-même.

## Ce qui est déjà en place

| Élément | Fichier |
|---|---|
| Recette de build | `fdroid/dev.codacom.yml` |
| Métadonnées de fiche (titre, descriptions, changelog FR/EN) | `fastlane/metadata/android/{en-US,fr-FR}/` |
| Licence GPL-3.0-or-later | `LICENSE`, embarquée dans l'APK via `assets/LICENSE` |
| Wrapper Gradle versionné | `gradle/wrapper/` |
| Dépôt public + tag `v0.1.0` | <https://github.com/zx97/codacom> |
| Captures d'écran FR/EN | `fastlane/metadata/android/*/images/phoneScreenshots/` |
| Build reproductible sans `local.properties` | vérifié : `ANDROID_HOME` suffit |
| Sortie attendue par F-Droid | `app/build/outputs/apk/release/app-release-unsigned.apk` |

## Ce qui reste à faire (côté mainteneur)

```mermaid
flowchart LR
    A[dépôt Git public] --> B[tag v0.1.0]
    B --> C[captures d'écran neutres]
    C --> D[remplacer les URL et le hash dans la recette]
    D --> E[fork fdroiddata]
    E --> F[fdroid lint + fdroid build local]
    F --> G[merge request]
    G --> H[F-Droid signe et publie]
```

1. **Publier le dépôt** (GitHub, GitLab, Codeberg…) et pousser un tag `v0.1.0`.
   F-Droid n'accepte pas de tag comme `commit:` : il faut le hash complet,
   qui se récupère avec `git rev-parse 'v0.1.0^{commit}'`.
2. **URL déjà renseignée** : `https://github.com/zx97/codacom`.
3. **Captures d'écran** : déjà présentes, 3 par langue dans
   `fastlane/metadata/android/{en-US,fr-FR}/images/phoneScreenshots/`
   (profil neutre `dev@example.com`, 1080×2400, sans canal alpha).
4. **Soumettre** :

```sh
git clone https://gitlab.com/fdroid/fdroiddata.git
cp fdroid/dev.codacom.yml fdroiddata/metadata/dev.codacom.yml
cd fdroiddata
fdroid lint dev.codacom          # vérifie la recette
fdroid build dev.codacom:1       # build local, même commande que la ferme
git checkout -b dev.codacom
git add metadata/dev.codacom.yml
git commit -m "New app: dev.codacom"
# puis merge request vers fdroid/fdroiddata
```

## Mises à jour suivantes

`AutoUpdateMode: Version` et `UpdateCheckMode: Tags` avec `UpdateCheckData`
permettent à F-Droid de proposer automatiquement chaque nouveau tag, en lisant
`versionCode`/`versionName` dans `app/build.gradle.kts`. Il faut donc :

- incrémenter `versionCode` à **chaque** version (F-Droid refuse deux APK au
  même code) ;
- garder le même schéma de tag (`v0.1.0`, `v0.2.0`, …) ;
- ajouter le changelog `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt`.

## Notes pour la revue

- `minSdk 26`, `targetSdk 35`, aucune bibliothèque propriétaire.
- `INTERNET` et `POST_NOTIFICATIONS` seulement ; l'application ne contacte que
  le serveur SSH configuré par l'utilisateur, via son propre tunnel.
- Aucun AntiFeature (pas de pistage, pas de réseau publicitaire, pas de
  dépendance non libre).
- `sailfish/` est le client Sailfish OS du même dépôt : F-Droid ne le compile
  pas, et il ne contient aucun binaire versionné.
