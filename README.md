# codacom

*codacom = opencode coding agent session commander.*

Deux clients pour commander des sessions OpenCode à distance :

- **Android** (ce document, à la racine) : `app/`
- **Sailfish OS** : `sailfish/` (Silica/QML + backend Qt, voir `sailfish/README.md`)

Petite application Android qui se connecte en SSH à un ordinateur de
développement, retrouve le service **OpenCode V2** qui y tourne, et affiche
**un onglet par session OpenCode ouverte**. On peut lire la conversation,
envoyer un message et interrompre l'agent depuis le téléphone, dans la *même*
session que le terminal resté sur le bureau.

```
┌───────────────────────────┐        SSH (port 22)        ┌───────────────────────────────┐
│ Téléphone Android         │ ──────────────────────────► │ Ordinateur de dev             │
│                           │                             │                               │
│  codacom                  │   exec: découverte          │  sshd                         │
│   ├─ UI Compose           │   ──────────────────────►   │   └─ ~/.local/state/opencode/ │
│   ├─ client SSH (MINA)    │                             │        service.json           │
│   └─ tunnel direct-tcpip  │   tunnel 127.0.0.1:N ─────►  │  opencode service             │
│       127.0.0.1:port      │ ◄──── HTTP/SSE ───────────► │   (HTTP sur 127.0.0.1:N)      │
└───────────────────────────┘                             └───────────────────────────────┘
                                                                     ▲
                                                                     │ TUI locale
                                                              ┌──────┴──────┐
                                                              │  opencode   │
                                                              └─────────────┘
```

Les deux clients (terminal et téléphone) parlent au **même** service OpenCode :
les sessions, l'historique et les flux d'événements sont partagés. Rien n'est
dupliqué, rien n'est répliqué.

## Ce que fait l'application Android

- Connexion SSH par **mot de passe** ou **clé privée** (avec phrase de passe),
  vers un hôte enregistré (nom, hôte, port, utilisateur).
- **Découverte automatique** du service OpenCode sur l'hôte distant :
  port lu depuis `opencode service status`, mot de passe lu depuis
  `$XDG_STATE_HOME/opencode/service.json` (ou `~/.local/state/opencode/`).
  Les deux champs restent surchargeables à la main.
- **Tunnel SSH local** (`direct-tcpip`) vers `127.0.0.1:<port>` : le service
  OpenCode continue de n'écouter que sur la boucle locale du serveur.
- **Un onglet par session** : les sessions actives sont ouvertes d'office,
  les autres se choisissent dans une feuille « Sessions » (recherche par titre
  ou répertoire, tri actives d'abord).
- **Conversation en direct** : messages, appels d'outils (entrée/sortie
  dépliables), réflexion repliée, commandes shell, fin de tour. Les mises à
  jour arrivent par le flux SSE `/api/event` puis rechargement ciblé.
- **Envoi de prompts** et **interruption** de l'agent depuis le téléphone.
- **Photo en pièce jointe** : appareil photo ou galerie, redimensionnée
  (1024 px, JPEG q78), poussée par SSH dans `~/.cache/codacom/uploads/` sur
  l'hôte puis envoyée au prompt sous forme `files: [{uri: file://…}]` — le
  serveur lit le fichier localement et stocke l'image en base64.
  Les photos reçues s'affichent en vignette dans la conversation.
- **Demandes d'autorisation** : bandeau avec « Une fois / Toujours / Refuser ».
- **Questions de l'agent** (formulaires `question`) : champs texte, nombre,
  booléen, choix simples/multiples, conditions `when`, réponse renvoyée à
  l'agent.
- **Nouvelle session** : choix du répertoire de travail à distance (navigation
  dans l'arborescence via `fs/list`), puis création et ouverture immédiate.
- **Notifications locales** : fin de tour (réussite, échec, interruption) et
  demande d'autorisation ou question en attente ; un appui ouvre directement
  la session concernée.
- **Reprise de l'espace de travail** : les onglets ouverts et l'onglet actif
  sont enregistrés par hôte ; au lancement suivant l'app se reconnecte seule et
  rouvre la même session, même si Android a tué le processus.
- **Reconnexion automatique** : au retour au premier plan, le tunnel est
  vérifié (`/api/info`) et rétabli sans perdre les onglets ni l'historique.
- **Écran maintenu allumé** tant que l'atelier est affiché
  (`FLAG_KEEP_SCREEN_ON`) : c'est ce qui empêche le tunnel de mourir quand le
  téléphone est posé sur le bureau.
- **Aller au dernier message** : un bouton flottant ↓ apparaît dès qu'on
  remonte dans la conversation, avec une pastille « nouveau message » quand du
  contenu arrive pendant la lecture.
- **Historique paginé** : « Charger les messages plus anciens » remonte dans la
  session par pages de 50 (curseurs de l'API), sans perdre la pagination lors
  des rafraîchissements.
- **Police terminal** : JetBrains Mono embarquée (OFL), avec tout le bloc de
  dessin de boîtes, pour que les diagrammes ASCII et les tableaux restent
  alignés.
- **Licence embarquée** : le texte GPL est copié dans les assets de l'APK au
  build et consultable via **Menu ⋮ → À propos** (et l'icône ⓘ de l'écran
  d'accueil).
- **Épinglage de clé d'hôte SSH** (TOFU) : la première empreinte est mémorisée,
  toute empreinte différente bloque la connexion avec un message explicite.

## Prérequis côté serveur

1. Un serveur SSH joignable depuis le téléphone (port 22 par défaut).
2. OpenCode V2 démarré (`opencode` en TUI, ou `opencode serve`), avec la CLI
   `opencode` accessible dans le `PATH` du compte utilisé en SSH. C'est elle
   qui fournit l'URL du service : `opencode service status`.
3. Un shell POSIX (`sh`, `sed`, `base64`) — le cas de toute distribution Linux
   courante.

Si la CLI n'est pas dans le `PATH` non interactif, l'application essaie aussi
`~/.opencode/bin/opencode`, `~/.local/bin/opencode`, `/usr/local/bin/opencode`
et `/usr/bin/opencode`.

## Clé SSH dédiée pour le téléphone

Une clé par appareil vaut mieux qu'un mot de passe partagé : elle se révoque
d'une ligne dans `authorized_keys`.

```sh
# 1. Générer la paire (ed25519, sans phrase de passe)
ssh-keygen -t ed25519 -C "codacom-$(hostname)" \
  -f ~/.ssh/codacom_phone_ed25519 -N ""

# 2. Autoriser la clé publique pour le compte visé
cat ~/.ssh/codacom_phone_ed25519.pub >> ~/.ssh/authorized_keys
chmod 600 ~/.ssh/authorized_keys

# 3. Vérifier avant de la copier sur le téléphone
ssh -i ~/.ssh/codacom_phone_ed25519 -o IdentitiesOnly=yes \
  vous@127.0.0.1 'echo ok'
```

Sans phrase de passe, **le fichier de clé est le secret** : quiconque le lit
peut ouvrir un shell sur la machine. À réserver à un hôte non exposé à
Internet, et à conserver dans le gestionnaire de mots de passe plutôt qu'en
clair sur le téléphone. L'application en garde de toute façon une copie dans
son stockage privé (`files/keys/`, chiffrement AES-GCM du Keystore) après
import : la copie dans `Documents/` peut donc être supprimée.

Dans l'application : *Hôte → Clé privée → Importer une clé…*. Laisser le champ
« phrase de passe » vide pour une clé non chiffrée.

Révoquer l'accès = supprimer la ligne correspondante (le commentaire
`codacom-…` sert de repère) dans `~/.ssh/authorized_keys`.

## Construire et installer

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

AGP 8.7 a besoin d'un **JDK 21** (JDK 27 n'est pas supporté) : exportez
`JAVA_HOME=/chemin/vers/jdk-21` avant `./gradlew`. Le SDK Android est trouvé par
`ANDROID_HOME` ou par un `local.properties` local (`sdk.dir=...`, non versionné).

Pour une release signée, créer un `keystore.properties` (non versionné) :

```properties
storeFile=/chemin/vers/codacom.jks
storePassword=...
keyAlias=codacom
keyPassword=...
```

puis `./gradlew :app:assembleRelease`. Sans ce fichier, la variante release
n'est pas signée (elle reste installable en debug).

Tests unitaires (analyseur SSE, découverte, modèles JSON) :

```sh
./gradlew :app:testDebugUnitTest
```

Test d'intégration sur l'appareil (SSH + tunnel + API + SSE + Keystore) :
il se saute tout seul si le serveur SSH de test n'écoute pas.

```sh
# Fixture : serveur SSH local sur 127.0.0.1:2222, mot de passe « codacom »,
# forwarding autorisé (voir app/src/androidTest/.../StackTest.kt).
adb reverse tcp:2222 tcp:2222
./gradlew :app:connectedDebugAndroidTest
```

## Utilisation

1. **Hôte** → renseigner nom, hôte/IP, utilisateur, port SSH, mode
   d'authentification.
   - Mot de passe : saisi une fois, stocké chiffré.
   - Clé privée : bouton « Importer une clé… » (PEM/OpenSSH), phrase de passe
     éventuelle.
2. **Se connecter** : l'app se connecte, découvre OpenCode, ouvre le tunnel et
   affiche l'hôte et la version du service.
3. Les sessions en cours s'ouvrent en onglets. Le bouton **+** ouvre la liste
   complète.
4. Écrire dans le champ du bas, envoyer. Le bouton carré interrompt l'agent.
5. Menu **⋮** : oublier la clé d'hôte SSH (ré-épinglage) ou se déconnecter.

## Sécurité

| Donnée | Traitement |
|---|---|
| Mot de passe SSH, phrase de passe, mot de passe OpenCode | chiffrés AES-256-GCM avec une clé du **Keystore Android**, stockés dans les préférences privées de l'app |
| Clé privée importée | fichier dans le stockage privé de l'app (`files/keys/`), permissions restreintes |
| Trafic HTTP OpenCode | jamais exposé : uniquement via le tunnel SSH, sur `127.0.0.1` (le fichier `network_security_config.xml` n'autorise le clair que pour la boucle locale) |
| Clé d'hôte SSH | empreinte SHA-256 épinglée au premier contact (TOFU), refus en cas de changement |
| Sauvegarde Android | désactivée (`allowBackup=false`) |

Le mot de passe OpenCode n'est **pas** stocké : il est relu à chaque connexion.
Limite connue : le chiffrement protège les secrets au repos, pas contre un
appareil rooté ou déverrouillé.

## Architecture du code

```
app/src/main/java/dev/codacom/
├── MainActivity.kt          point d'entrée Compose, deep link des notifications
├── api/
│   ├── Models.kt            DTO minimalistes (sessions, messages, permissions, événements)
│   ├── SseParser.kt         analyseur text/event-stream incrémental
│   └── OpenCodeClient.kt    HTTP + SSE sur le port du tunnel
├── notif/Notifier.kt        canaux, notifications, PendingIntent vers la session
├── data/
│   ├── Profile.kt           hôte + brouillon d'édition
│   ├── ProfileStore.kt      préférences, clés importées, empreintes d'hôtes
│   └── SecretStore.kt       chiffrement Keystore AES/GCM
├── ssh/
│   ├── SshTunnel.kt         session MINA SSHD, exec, tunneling direct-tcpip, TOFU
│   └── Discovery.kt         script POSIX de découverte port + mot de passe
└── ui/
    ├── AppViewModel.kt      machine à états connexion / onglets / messages
    ├── CodacomApp.kt        aiguillage écran de connexion ↔ espace de travail
    ├── Format.kt            chemins courts, temps relatif, résumés d'outils
    ├── Images.kt                     décodage d'images échantillonné (aperçus)
    ├── components/Messages.kt
    ├── components/Forms.kt           rendu et envoi des formulaires
    ├── screens/ConnectScreen.kt
    ├── screens/DirectoryBrowser.kt   choix du répertoire d'une nouvelle session
    ├── screens/WorkspaceScreen.kt
    └── theme/Theme.kt
```

## API OpenCode utilisée

| Méthode | Chemin | Usage |
|---|---|---|
| GET | `/api/info` | vérifier l'authentification, version |
| GET | `/api/session?parentID=null` | sessions récentes (les sous-agents sont filtrés) |
| GET | `/api/session/active` | sessions en cours d'exécution |
| GET | `/api/session/{id}/message` | historique |
| POST | `/api/session/{id}/prompt` | envoyer un message |
| POST | `/api/session/{id}/interrupt` | arrêter l'agent |
| GET | `/api/permission/request` | autorisations en attente |
| POST | `/api/session/{id}/permission/{rid}/reply` | répondre (`once`/`always`/`reject`) |
| GET | `/api/event` | flux SSE |

L'authentification est *Basic* (`opencode:<mot de passe du service>`), et le
répertoire de travail est transmis par l'en-tête `x-opencode-directory`
(encodé URL), comme le fait le client officiel.

## Notifications

Deux canaux, créés au démarrage :

| Canal | Importance | Déclencheur |
|---|---|---|
| Fins de tour | basse | `session.execution.succeeded/failed/interrupted` |
| Autorisations et questions | haute (vibration) | `permission.asked`, `form.created` |

Règles : seules les sessions racines notifient (pas les sous-agents), et rien
n'est affiché si la session concernée est déjà à l'écran. Un appui sur la
notification amène directement sur l'onglet de la session (extra
`dev.codacom.extra.SESSION_ID`, activité `singleTop`). Android 13+ demande la
permission `POST_NOTIFICATIONS` au premier lancement.

## Limites assumées (v1)

- Rendu Markdown partiel : les blocs de code sont reconnus, le reste est
  affiché en texte sélectionnable. Seules les images sont prises en charge
  comme pièces jointes (pas de PDF ni de fichiers arbitraires).
- Les images sont stockées **en base64 dans chaque message** par le serveur :
  l'historique est donc limité aux 40 derniers messages et rafraîchi au plus
  toutes les 600 ms pour ne pas saturer le tunnel.
- L'appareil photo est celui du système (pas d'aperçu intégré, pas de
  permission `CAMERA` nécessaire : un `FileProvider` partage le fichier).
- Pas de terminal PTY.
- Pas de service de premier plan : si Android tue le processus, le tunnel tombe
  et la reconnexion se fait au retour au premier plan (pas en arrière-plan).
- Le formulaire affiché est celui de l'onglet courant ; les autres sessions
  signalent leur question par une notification.
- `gradle.properties` et `local.properties` sont propres à cette machine.

## Prochaines étapes

1. Captures d'écran neutres pour la fiche de store (`phoneScreenshots/`).
2. Service de premier plan pour garder le tunnel vivant et notifier en
   arrière-plan.
3. Aperçu du dernier message dans la notification.
4. Traductions supplémentaires (`values-de`, `values-es`, …) : le catalogue
   complet est déjà isolé dans `values/strings.xml`.

## Licence

codacom est distribué sous **GNU GPL v3.0 ou ultérieure** (voir `LICENSE`).
Les composants tiers et leurs licences sont listés dans `THIRD-PARTY.md` ; la
police embarquée (JetBrains Mono) reste sous SIL OFL 1.1.

## Publication

### Dépôts

| Remote | URL | Rôle |
|---|---|---|
| `origin` | <https://github.com/zx97/codacom> | dépôt de référence (F-Droid pointe ici) |
| `gitlab` | <https://gitlab.com/zx97/codacom> | miroir |

Une release se pousse sur les deux :

```sh
git push origin main --tags && git push gitlab main --tags
```

### Android — F-Droid

| Élément | État |
|---|---|
| Interface bilingue (`values/` français, `values-en/` anglais) | ✅ 162 chaînes, sélecteur de langue par application (`localeConfig`, Android 13+) |
| Métadonnées `fastlane/metadata/android/{en-US,fr-FR}/` | ✅ |
| Recette de build `fdroid/dev.codacom.yml` (URL + hash v0.1.0) | ✅ |
| Build type F-Droid vérifié (sans `local.properties`, `ANDROID_HOME` seul) | ✅ produit `app-release-unsigned.apk` |
| `./gradlew :app:lintDebug` | ✅ 0 erreur |
| Dépôt Git public + tag | ✅ <https://github.com/zx97/codacom> (`v0.1.0`) |
| Captures d'écran neutres (`images/phoneScreenshots/`, 3 × FR/EN) | ✅ |

F-Droid compile et signe lui-même : aucune clé de signature à fournir. La
recette exige un **hash de commit complet** (pas un nom de tag) et l'URL réelle
du dépôt ; les étapes et la commande `fdroid build dev.codacom:1` sont dans
`fdroid/README.md`.

```mermaid
flowchart LR
    A[values/strings.xml<br/>français] --> B[values-en/strings.xml<br/>anglais]
    B --> C[assembleRelease]
    C --> D[app-release-unsigned.apk]
    D --> E[f-droid signe et publie]
```

### Sailfish OS — RPM, Chum/OBS, Harbour

| Voie | Ce qu'il faut | Commande |
|---|---|---|
| Release Git (immédiat) | rien de plus qu'un dépôt public | `sailfish/packaging/build-release-rpm.sh` |
| Chum / Sailfish OBS | compte OBS (forum, `@lbt`) | `sailfish/packaging/obs/make-obs-package.sh` |
| Harbour (store Jolla) | compte développeur + QA | spec déjà conforme, à valider |

Le RPM de release se fabrique à partir des artefacts croisés et s'installe sur
l'appareil avec `pkcon install-local --allow-untrusted` (ou
`devel-su rpm -Uvh`). Chum compile depuis les sources : le script produit le
spec et l'archive `codacom-<version>.tar.gz` prêts pour `osc`.

Détails, schéma du flux et liste de contrôle :
`sailfish/README.md#paquet-rpm-et-publication`.

```mermaid
flowchart LR
    SRC[dépôt Git public + tag] --> A[Android: Gradle + fastlane → F-Droid]
    SRC --> B[Sailfish: build aarch64]
    B --> C[RPM de release<br/>GitHub/GitLab]
    B --> D[paquet source OBS<br/>Chum]
    D --> E[sailfishos:chum:testing]
```

