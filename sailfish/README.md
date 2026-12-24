# codacom — Sailfish OS

Sailfish client built on the same principle as the Android app: SSH connection
to the development machine, discovery of the **OpenCode V2** service, and one
tab per open session.

```
┌────────────────────────┐        SSH (openssh)        ┌──────────────────────────────┐
│ Sailfish phone         │ ──────────────────────────► │ Development machine          │
│                        │                             │                              │
│  codacom (Silica/QML)  │   exec: discovery           │  sshd                        │
│   ├─ AppController     │   ──────────────────────►   │   └─ ~/.local/state/opencode/│
│   ├─ SshManager        │                             │        service.json          │
│   └─ OpenCodeApi       │   tunnel 127.0.0.1:N ─────►  │  opencode (local HTTP)       │
│                        │ ◄──── HTTP/SSE ───────────► │                              │
└────────────────────────┘                             └──────────────────────────────┘
```

## What works

| Area | Status |
|---|---|
| Hosts (name, host, port, user), ed25519 key generated on device | ✅ |
| SSH connection by key, app-specific TOFU `known_hosts` | ✅ |
| Port + password discovery (`opencode service status`, `service.json`) | ✅ |
| Local `direct-tcpip` tunnel through `ssh -L` | ✅ |
| Session list, tabs, restore on launch | ✅ |
| Conversation (text, tools, reasoning, shell), send, interrupt | ✅ |
| Permissions (once / always / reject) | ✅ |
| Photo attachment (`ImagePickerPage`, sent untouched by default, optional 1024 px resize) | ✅ |
| Animated activity indicator (Thinking / Tool / Answer) | ✅ |
| Notifications (turn end, permission, question) | ✅ |
| Screen kept on (`Nemo.KeepAlive`) | ✅ |
| Automatic reconnect when returning to the foreground | ✅ |
| Agent forms (text, number, boolean, choice, multi, `when`) | ✅ |
| Built-in camera viewfinder (image picker for now) | ⏳ |
| SSH calls moved off the UI thread | ⏳ |

## Building

The Sailfish SDK (`sfdk`) is not installed on this machine; the app builds in
Qt Creator with the Sailfish kit, or from the command line:

```sh
# once
sfdk config target=SailfishOS-5.0.0.62-aarch64   # adapt to the installed version

cd sailfish
sfdk build
sfdk deploy --manual        # then install the RPM on the device
```

Without the SDK, the **backend** builds and runs tests on a Linux box with Qt:

```sh
cd sailfish/tests
qmake tests.pro && make -j8
./tst_codacom
```

The integration test uses the real machine (local sshd + an already running
opencode service) and the test key:

```sh
CODACOM_IT_HOST=127.0.0.1 \
CODACOM_IT_KEY=$HOME/.ssh/codacom_test_ed25519 \
./tst_codacom
```

Expected result: `TstUtil` 8 tests, `TstIntegration` 1 test (SSH + discovery +
tunnel + `/api/info`, `/api/session`, `/api/session/{id}/message`, SSE,
`/api/fs/list`).

## Languages

English is the default language of the app and of everything published. The
source strings live in the code; `translations/harbour-codacom-en.ts` holds the
translation loaded by `QTranslator` for every non-French locale, so an
unsupported locale falls back to English. French is supported through the same
mechanism. Adding a language means one more `.ts` in `TRANSLATIONS`, then
`lupdate`/`lrelease`.

## Licence in the binary

The GPL text is compiled into the Qt resources and printed without opening any
UI (useful over SSH or in a script):

```sh
harbour-codacom -L          # or --licence / --license
```

In the app, **Hosts → Pull down → About** shows the same text.

## Message font

Message text uses **JetBrains Mono** (OFL, embedded in the Qt resources)
because it covers the whole Unicode box drawing block (U+2500–257F, 128/128)
and the basic arrows: ASCII diagrams and tables stay aligned. Letter spacing is
forced to zero, otherwise the Sailfish styles break the columns.

Aligned blocks are detected in C++ (`util::isAlignedDiagram`, mirroring
`Diagram.kt` on Android) and split out of the message text
(`util::splitTextBlocks`): a Markdown or ASCII table, a tree or a box-drawing
diagram is drawn by `DiagramText.qml` at its natural layout then scaled
uniformly to the block width, so columns stay aligned on any screen width.
Tapping it opens `DiagramPage.qml`, the same diagram at full size with both
scroll directions.

## Deploying to the device

Without the Sailfish SDK (`sfdk`), the build runs in the community **Platform
SDK** image, with an aarch64 target added by hand:

```sh
# 1. official aarch64 target (177 MB) for the version in use
curl -O https://releases.sailfishos.org/sdk/targets/Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar.7z
7z x Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar.7z
tar --numeric-owner -xpf Sailfish_OS-5.0.0.62-Sailfish_SDK_Target-aarch64.tar -C aarch64-rootfs

# 2. register the sb2 target (inside the container, from the target rootfs)
sb2-init -L --sysroot=/ -C --sysroot=/ -c /usr/bin/qemu-aarch64-dynamic -m sdk-build -n -N \
  -t /srv/mer/toolings/SailfishOS-5.0.0.62 SailfishOS-5.0.0.62-aarch64 \
  /srv/mer/toolings/SailfishOS-5.0.0.62/opt/cross/bin/aarch64-meego-linux-gnu-gcc

# 3. build
sb2 -t SailfishOS-5.0.0.62-aarch64 -m sdk-build qmake harbour-codacom.pro
sb2 -t SailfishOS-5.0.0.62-aarch64 -m sdk-build make -j4
```

Deploying to the Jolla: copy the binary to `/usr/bin/harbour-codacom`, the QML
to `/usr/share/harbour-codacom/qml`, the `.desktop` file to
`/usr/share/applications` and the icons to `/usr/share/icons/hicolor/*/apps`
(through `devel-su`), then start it with
`invoker --type=silica-qt5 /usr/bin/harbour-codacom`.

## RPM packaging and publication

```mermaid
flowchart LR
    A[make in the Platform SDK] --> B[harbour-codacom aarch64]
    B --> C{packaging}
    C -->|Git release| D[build-release-rpm.sh]
    C -->|Chum / OBS| E[make-obs-package.sh]
    D --> F[harbour-codacom-0.1.1-1.aarch64.rpm]
    F --> G[pkcon install-local]
    E --> H[spec + codacom-0.1.1.tar.gz]
    H --> I[osc commit then submit chum:testing]
```

### Git release (GitHub / GitLab)

`packaging/build-release-rpm.sh` assembles the RPM from the artefacts that were
already built. The packaging itself runs in the **SDK aarch64 rootfs** (through
qemu-user), so the package has the same format as OBS packages (`xz` payload,
no dependency computed by another distribution).

```sh
cd sailfish
./packaging/build-release-rpm.sh
# → harbour-codacom-0.1.1-1.aarch64.rpm
```

The script needs `llvm-strip` (removes the debug info of the cross-built binary)
and `qemu-aarch64` registered in `binfmt_misc`. `SAILFISH_TARGET_ROOTFS` points
at another target rootfs.

The `Build Host` tag is forced to `codacom.invalid` so the build machine name is
never published.

Installing on the device (from the device terminal):

```sh
pkcon install-local --allow-untrusted codacom.rpm
# or, when pkcon is unavailable outside a graphical session:
devel-su rpm -Uvh codacom.rpm
```

No signature is needed for a local install; repositories (OBS, Harbour) sign
their own packages.

Publishing the release (GitHub example):

```sh
gh release create v0.1.1 \
    harbour-codacom-0.1.1-1.aarch64.rpm \
    harbour-codacom-0.1.1-1.aarch64.rpm.sha256 \
    ../LICENSE --title "codacom 0.1.1" --notes-file ../CHANGELOG.md
```

The `.sha256` file is produced by the script; it lets anyone verify the archive
before installing it:

```sh
sha256sum -c harbour-codacom-0.1.1-1.aarch64.rpm.sha256
```

### Chum / Sailfish OBS

Chum builds from source: no prebuilt binary is accepted.
`packaging/obs/make-obs-package.sh` produces the two files to upload to an OBS
package, and derives the spec from `rpm/harbour-codacom.spec` so they cannot
drift:

```sh
cd sailfish
./packaging/obs/make-obs-package.sh
# → harbour-codacom.spec          (Source0 = codacom-0.1.1.tar.gz, adapted %setup)
# → codacom-0.1.1.tar.gz          (whole repository, top level codacom-0.1.0/)
```

The only difference with the original spec: the qmake project lives in
`sailfish/`, so `%build` and `%install` do `cd sailfish` before `%qmake5`.

Then:

1. ask for a **SailfishOS-OBS** account on forum.sailfishos.org (accounts are
   granted by `@lbt` / `@keto`, there is no self-registration);
2. `osc -A https://build.sailfishos.org checkout home:<user>` ;
3. create the package, copy both files in, `osc add` then `osc commit`;
4. once the build is green (aarch64, armv7hl), submit with
   `osc sr home:<user> harbour-codacom sailfishos:chum:testing`.

### Harbour (Jolla store)

`rpm/harbour-codacom.spec` follows the Harbour conventions (`harbour-*` name,
`%qmake5`, `desktop-file-install`, `%license`). Two points are still to be
settled with the Jolla QA:

- calling `ssh`/`ssh-keygen` through `QProcess` is not a standard Sailfish API,
  and it requires `Sandboxing=Disabled` (see Security);
- a Harbour developer account is required, and the RPM must be built by OBS for
  the store target.

### Checklist before publishing

- [x] repository URL filled in (<https://github.com/zx97/codacom>);
- [x] public Git repository + tag `v0.1.1`;
- [ ] neutral screenshots for the Sailfish store listing;
- [ ] bump `Version:`/`Release:` and add an entry to
      `rpm/harbour-codacom.changes`.

## Security

- The private key is generated by `ssh-keygen` in the app private storage
  (`~/.local/share/harbour-codacom/harbour-codacom/ssh/id_ed25519`, mode 0600)
  and is never exposed to QML: only the **public** key text is displayed.
- `ssh` runs with `-F /dev/null` (no user config), `IdentitiesOnly=yes`,
  `BatchMode=yes`, `StrictHostKeyChecking=accept-new` and an app-specific
  `known_hosts`.
- The opencode password is never stored: it is read again on every connection
  by the discovery step (`service.json`). The manual password field was
  removed.
- The opencode service stays on the server loopback; it is reachable only
  through the tunnel.
- Sailjail is **disabled** (`[X-Sailjail] Sandboxing=Disabled`): the SSH
  transport relies on the `ssh` and `ssh-keygen` binaries, which Sailjail's
  `private-bin` does not expose inside the sandbox (only the app binary is
  there). Without this exception the app starts but cannot connect. The
  `Internet` permission stays declared for the store metadata. Consequence:
  Harbour may flag the app as not sandboxed; an in-process SSH transport
  (libssh) would be needed to run sandboxed.

## Architecture

```
sailfish/
├── harbour-codacom.pro      qmake + sailfishapp
├── harbour-codacom.desktop  menu entry; Sailjail disabled (external ssh)
├── icons/{86,108,128,172,256}x*/
├── fonts/                   JetBrains Mono (OFL) embedded as resources
├── translations/            FR source + harbour-codacom-en.ts/.qm
├── rpm/harbour-codacom.spec source spec (Harbour, OBS, sfdk)
├── packaging/
│   ├── build-release-rpm.sh aarch64 RPM for Git releases
│   ├── harbour-codacom-bin.spec  packaging spec for the prebuilt binary
│   └── obs/make-obs-package.sh   source package for Chum/OBS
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
│   ├── appcontroller.{h,cpp}  state, tabs, notifications, restore
│   ├── sshmanager.{h,cpp}     ssh/ssh-keygen through QProcess, tunnel, upload
│   ├── opencodeapi.{h,cpp}    REST + SSE
│   ├── util.{h,cpp}           SSE, discovery, paths, tool summaries
│   └── notifier.{h,cpp}       org.freedesktop.Notifications
└── tests/                     Qt Test (util + real integration)
```

## Known limitations (v0.1)

- SSH calls (discovery, tunnel, upload) briefly block the UI thread; they
  should move to a dedicated `QThread`.
- The camera goes through the Sailfish media picker, not a built-in viewfinder.
- Source strings are French, English is the translation shipped; every other
  locale falls back to English. Another language needs one more `.ts` in
  `TRANSLATIONS`.
- Photos are sent as-is by default (menu **Hosts → pull down → Resize photos**),
  so a HEIC file is uploaded unchanged and decoded by the server, not by the
  phone.
