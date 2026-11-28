# codacom — Sailfish OS

Client Sailfish du même principe que l'application Android : connexion SSH à
l'ordinateur de développement, découverte du service **OpenCode V2**, et un
onglet par session ouverte.

```
┌────────────────────────┐        SSH (openssh)        ┌──────────────────────────────┐
│ Téléphone Sailfish     │ ──────────────────────────► │ Ordinateur de dev            │
│                        │                             │                              │
│  codacom (Silica/QML)  │   exec: découverte          │  sshd                        │
│   ├─ AppController     │   ──────────────────────►   │   └─ ~/.local/state/opencode/│
│   ├─ SshManager        │                             │        service.json          │
│   └─ OpenCodeApi       │   tunnel 127.0.0.1:N ─────►  │  opencode (HTTP local)       │
│                        │ ◄──── HTTP/SSE ───────────► │                              │
└────────────────────────┘                             └──────────────────────────────┘
```

## Ce qui fonctionne

| Domaine | État |
|---|---|
| Hôtes (nom, hôte, port, utilisateur), clé ed25519 générée sur l'appareil | ✅ |
| Connexion SSH par clé, `known_hosts` TOFU dédié à l'app | ✅ |
| Découverte port + mot de passe (`opencode service status`, `service.json`) | ✅ |
| Tunnel local `direct-tcpip` via `ssh -L` | ✅ |
| Liste des sessions, onglets, reprise au lancement | ✅ |
| Conversation (texte, outils, raisonnement, shell), envoi, interruption | ✅ |
| Autorisations (une fois / toujours / refuser) | ✅ |
| Photo en pièce jointe (`ImagePickerPage`, redimensionnement 1024 px) | ✅ |
| Indicateur d'activité animé (Réflexion / Outil / Réponse) | ✅ |
| Notifications (fin de tour, autorisation, question) | ✅ |
| Écran maintenu allumé (`Nemo.KeepAlive`) | ✅ |
| Reconnexion auto au retour au premier plan | ✅ |
| Formulaires de l'agent (texte, nombre, booléen, choix, multi, `when`) | ✅ |
| Viseur photo intégré (pour l'instant : sélecteur d'images) | ⏳ |
| Transfert des appels SSH hors du thread UI | ⏳ |

## Construire

Le SDK Sailfish (`sfdk`) n'est pas installé sur cette machine ; l'application
se compile dans Qt Creator avec le kit Sailfish ou en ligne de commande :

```sh
# une fois
sfdk config target=SailfishOS-5.0.0.62-aarch64   # adapter à la version installée

cd sailfish
sfdk build
sfdk deploy --manual        # puis installer le RPM sur l'appareil
```

Sans SDK, le **backend** se compile et se teste sur un Linux avec Qt :

```sh
cd sailfish/tests
qmake tests.pro && make -j8
./tst_codacom
```

Le test d'intégration utilise la vraie machine (sshd local + service opencode
déjà lancé) et la clé de test :

```sh
CODACOM_IT_HOST=127.0.0.1 \
CODACOM_IT_KEY=$HOME/.ssh/codacom_test_ed25519 \
./tst_codacom
```

Résultat attendu : `TstUtil` 8 tests, `TstIntegration` 1 test (SSH + découverte
+ tunnel + `/api/info`, `/api/session`, `/api/session/{id}/message`, SSE,
`/api/fs/list`).

## Langues

Les chaînes source sont en français ; `translations/harbour-codacom-en.ts` fournit
l'anglais, chargé par `QTranslator` pour toute locale non française. Ajouter une
langue = un nouveau `.ts` dans `TRANSLATIONS` puis `lupdate`/`lrelease`.

## Licence dans le binaire

Le texte de la GPL est compilé dans les ressources Qt et imprimé sans ouvrir
d'interface (utile en SSH ou dans un script) :

```sh
harbour-codacom -L          # ou --licence / --license
```

Dans l'app, **Hôtes → Tirer vers le bas → À propos** affiche le même texte.

## Police des messages

Le texte des messages utilise **JetBrains Mono** (OFL, embarquée dans les
ressources Qt), parce qu'elle couvre tout le bloc Unicode de dessin de boîtes
(U+2500–257F, 128/128) et les flèches de base : les diagrammes ASCII et les
tableaux restent alignés. L'interlettrage est forcé à zéro, sinon les styles
Sailfish cassent les colonnes.

## Déploiement sur l'appareil

Sans SDK Sailfish (`sfdk`), la compilation se fait dans l'image **Platform SDK**
communautaire, avec une cible aarch64 ajoutée à la main :

```sh
# 1. cible aarch64 officielle (177 Mo) pour la version visée
curl -O https://releases.sailfishos.org/sdk/targets/Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar.7z
7z x Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar.7z
tar --numeric-owner -xpf Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar -C aarch64-rootfs

# 2. enregistrer la cible sb2 (dans le conteneur, depuis le rootfs de la cible)
sb2-init -L --sysroot=/ -C --sysroot=/ -c /usr/bin/qemu-aarch64-dynamic -m sdk-build -n -N \
  -t /srv/mer/toolings/SailfishOS-5.0.0.62 SailfishOS-5.0.0.62-aarch64 \
  /srv/mer/toolings/SailfishOS-5.0.0.62/opt/cross/bin/aarch64-meego-linux-gnu-gcc

# 3. compiler
sb2 -t SailfishOS-5.0.0.62-aarch64 -m sdk-build qmake harbour-codacom.pro
sb2 -t SailfishOS-5.0.0.62-aarch64 -m sdk-build make -j4
```

Déploiement sur le Jolla : copier le binaire dans `/usr/bin/harbour-codacom`, le QML
dans `/usr/share/harbour-codacom/qml`, le `.desktop` dans `/usr/share/applications` et
les icônes dans `/usr/share/icons/hicolor/*/apps` (via `devel-su`), puis lancer
avec `invoker --type=silica-qt5 /usr/bin/harbour-codacom`.

## Paquet RPM et publication

```mermaid
flowchart LR
    A[make dans le Platform SDK] --> B[harbour-codacom aarch64]
    B --> C{emballage}
    C -->|release Git| D[build-release-rpm.sh]
    C -->|Chum / OBS| E[make-obs-package.sh]
    D --> F[harbour-codacom-0.1.0-1.aarch64.rpm]
    F --> G[pkcon install-local]
    E --> H[spec + codacom-0.1.0.tar.gz]
    H --> I[osc commit puis submit chum:testing]
```

### Release Git (GitHub / GitLab)

`packaging/build-release-rpm.sh` assemble le RPM à partir des artefacts déjà
compilés. L'emballage lui-même tourne dans le **rootfs aarch64 du SDK** (via
qemu-user) : le paquet a donc le même format que ceux d'OBS (payload `xz`,
pas de dépendance automatique calculée par une autre distribution).

```sh
cd sailfish
./packaging/build-release-rpm.sh
# → harbour-codacom-0.1.0-1.aarch64.rpm
```

Le script depend de `llvm-strip` (retire les infos de debug du binaire croisé)
et de `qemu-aarch64` enregistré dans `binfmt_misc`. `SAILFISH_TARGET_ROOTFS`
permet d'indiquer un autre rootfs de cible.

Le tag `Build Host` est forcé à `codacom.invalid` pour ne pas publier le nom de
la machine de build.

Installation sur l'appareil (terminal de l'appareil) :

```sh
pkcon install-local --allow-untrusted codacom.rpm
# ou, si pkcon est indisponible hors session graphique :
devel-su rpm -Uvh codacom.rpm
```

Aucune signature n'est nécessaire pour une installation locale ; les dépôts
(OBS, Harbour) signent leurs propres paquets.

Publication de la release (exemple GitHub) :

```sh
gh release create v0.1.0 \
    harbour-codacom-0.1.0-1.aarch64.rpm \
    harbour-codacom-0.1.0-1.aarch64.rpm.sha256 \
    ../LICENSE --title "codacom 0.1.0" --notes-file ../CHANGELOG.md
```

Le fichier `.sha256` est produit par le script ; il permet de vérifier
l'archive avant de l'installer :

```sh
sha256sum -c harbour-codacom-0.1.0-1.aarch64.rpm.sha256
```

### Chum / Sailfish OBS

Chum compile depuis les sources : aucun binaire préemballé n'est accepté.
`packaging/obs/make-obs-package.sh` produit les deux fichiers à déposer dans un
paquet OBS, et dérive le spec de `rpm/harbour-codacom.spec` pour éviter toute
divergence :

```sh
cd sailfish
./packaging/obs/make-obs-package.sh
# → harbour-codacom.spec          (Source0 = codacom-0.1.0.tar.gz, %setup adapté)
# → codacom-0.1.0.tar.gz          (dépôt entier, racine codacom-0.1.0/)
```

La seule différence avec le spec d'origine : le projet qmake est dans
`sailfish/`, donc `%build` et `%install` font `cd sailfish` avant `%qmake5`.

Ensuite :

1. demander un compte **SailfishOS-OBS** sur forum.sailfishos.org (compte fourni
   par `@lbt` / `@keto`, pas d'inscription libre) ;
2. `osc -A https://build.sailfishos.org checkout home:<utilisateur>` ;
3. créer le paquet, y copier les deux fichiers, `osc add` puis `osc commit` ;
4. quand la construction est verte (aarch64, armv7hl), soumettre avec
   `osc sr home:<utilisateur> harbour-codacom sailfishos:chum:testing`.

### Harbour (store Jolla)

`rpm/harbour-codacom.spec` respecte les conventions Harbour (nom `harbour-*`,
`%qmake5`, `desktop-file-install`, `%license`). Deux points restent à trancher
avec la QA Jolla :

- l'appel à `ssh`/`ssh-keygen` par `QProcess` n'est pas une API Sailfish
  standard, et il impose `Sandboxing=Disabled` (voir Sécurité) ;
- il faut un compte développeur Harbour et le RPM construit par OBS pour la
  cible du store.

### Liste de contrôle avant publication

- [x] URL du dépôt renseignée (https://github.com/zx97/codacom) ;
- [x] dépôt Git public + tag `v0.1.0` (https://github.com/zx97/codacom) ;
- [ ] captures d'écran neutres (aucun nom d'hôte, utilisateur ou session réels) ;
- [ ] incrémenter `Version:`/`Release:` et ajouter une entrée à
      `rpm/harbour-codacom.changes`.


## Sécurité

- La clé privée est générée par `ssh-keygen` dans le stockage privé de l'app
  (`~/.local/share/codacom/ssh/id_ed25519`, permissions 0600) et n'est jamais
  exposée à QML : seul le texte de la clé **publique** est affiché.
- `ssh` est lancé avec `-F /dev/null` (aucune config utilisateur),
  `IdentitiesOnly=yes`, `BatchMode=yes`, `StrictHostKeyChecking=accept-new` et
  un `known_hosts` propre à l'app.
- Le mot de passe opencode n'est jamais stocké : il est relu à chaque connexion
  par la découverte (`service.json`). Le champ de saisie manuelle a été retiré.
- Le service opencode reste sur la boucle locale du serveur ; il n'est joignable
  que par le tunnel.
- Sailjail est **désactivé** (`[X-Sailjail] Sandboxing=Disabled`) : le
  transport SSH repose sur les binaires `ssh` et `ssh-keygen`, que le
  `private-bin` de Sailjail ne rend pas visibles dans le bac à sable (seul le
  binaire de l'app y figure). Sans cette exception, l'app démarre mais ne peut
  pas se connecter. La permission `Internet` reste déclarée pour la fiche de
  store. Conséquence : Harbour peut signaler l'app comme non isolée ; un
  transport SSH en bibliothèque (libssh) serait nécessaire pour rentrer dans
  le bac à sable.

## Architecture

```
sailfish/
├── harbour-codacom.pro      qmake + sailfishapp
├── harbour-codacom.desktop  entrée de menu ; Sailjail désactivé (ssh externe)
├── icons/{86,108,128,172,256}x*/
├── fonts/                   JetBrains Mono (OFL) embarquée en ressources
├── translations/            source FR + harbour-codacom-en.ts/.qm
├── rpm/harbour-codacom.spec spec source (Harbour, OBS, sfdk)
├── packaging/
│   ├── build-release-rpm.sh RPM aarch64 pour release Git
│   ├── harbour-codacom-bin.spec  spec d'emballage du binaire précompilé
│   └── obs/make-obs-package.sh   paquet source pour Chum/OBS
├── qml/
│   ├── codacom.qml          ApplicationWindow + KeepAlive
│   ├── cover/CoverPage.qml
│   ├── pages/HostsPage.qml
│   ├── pages/HostEditPage.qml
│   ├── pages/SessionsPage.qml
│   ├── pages/SessionPage.qml
│   ├── pages/FormPage.qml
│   ├── pages/DirectoryPage.qml
│   ├── pages/AboutPage.qml
│   └── components/MessageItem.qml
├── src/
│   ├── main.cpp
│   ├── appcontroller.{h,cpp}  état, onglets, notifications, reprise
│   ├── sshmanager.{h,cpp}     ssh/ssh-keygen via QProcess, tunnel, upload
│   ├── opencodeapi.{h,cpp}    REST + SSE
│   ├── util.{h,cpp}           SSE, découverte, chemins, résumés d'outils
│   └── notifier.{h,cpp}       org.freedesktop.Notifications
└── tests/                     Qt Test (util + intégration réelle)
```

## Limites connues (v0.1)

- Les appels SSH (découverte, tunnel, upload) bloquent brièvement le thread
  graphique ; à déporter dans un `QThread` dédié.
- L'appareil photo passe par le sélecteur média Sailfish, pas par un viseur
  intégré.
- Les chaînes source sont en français ; seule la traduction anglaise est
  fournie. Une autre langue demande un `.ts` de plus dans `TRANSLATIONS`.
