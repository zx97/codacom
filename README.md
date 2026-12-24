# codacom

*codacom = opencode coding agent session commander.*

Two clients to drive OpenCode sessions remotely:

- **Android** (this document, repository root): `app/`
- **Sailfish OS**: `sailfish/` (Silica/QML + Qt backend, see `sailfish/README.md`)

A small application that connects over SSH to a development machine, finds the
**OpenCode V2** service running there, and shows **one tab per open OpenCode
session**. From the phone you can read the conversation, send a message and
interrupt the agent, in the *same* session as the terminal left on the desktop.

```
┌───────────────────────────┐        SSH (port 22)        ┌───────────────────────────────┐
│ Android phone             │ ──────────────────────────► │ Development machine           │
│                           │                             │                               │
│  codacom                  │   exec: discovery           │  sshd                         │
│   ├─ Compose UI           │   ──────────────────────►   │   └─ ~/.local/state/opencode/ │
│   ├─ SSH client (MINA)    │                             │        service.json           │
│   └─ direct-tcpip tunnel  │   tunnel 127.0.0.1:N ─────►  │  opencode service             │
│       127.0.0.1:port      │ ◄──── HTTP/SSE ───────────► │   (HTTP on 127.0.0.1:N)       │
└───────────────────────────┘                             └───────────────────────────────┘
                                                                     ▲
                                                                     │ local TUI
                                                              ┌──────┴──────┐
                                                              │  opencode   │
                                                              └─────────────┘
```

Both clients (terminal and phone) talk to the **same** OpenCode service:
sessions, history and event streams are shared. Nothing is duplicated, nothing
is replicated.

## What the Android app does

- SSH connection with a **password** or a **private key** (with passphrase), to
  a saved host (name, host, port, user).
- **Automatic discovery** of the OpenCode service on the remote host: port from
  `opencode service status`, password from
  `$XDG_STATE_HOME/opencode/service.json` (or `~/.local/state/opencode/`).
  Both fields remain overridable by hand.
- **Local SSH tunnel** (`direct-tcpip`) to `127.0.0.1:<port>`: the OpenCode
  service keeps listening on the server loopback only.
- **One tab per session**: active sessions open automatically, the others are
  picked from a "Sessions" sheet (search by title or directory, active first).
- **Live conversation**: messages, tool calls (collapsible input/output),
  collapsed reasoning, shell commands, end of turn. Updates arrive through the
  SSE stream `/api/event`, followed by a targeted reload.
- **Sending prompts** and **interrupting** the agent from the phone.
- **Photo attachments**: the camera writes to a private temporary file (some
  OEM camera apps ignore MediaStore URIs), which is then copied into
  `Pictures/codacom/` so the shot lands in the phone gallery; a gallery pick is
  sent as-is without being copied. Photos are uploaded **untouched** by default (menu ⋮ →
  "Resize photos before sending" restores the 1024 px, JPEG q78 downscale),
  pushed over SSH into `~/.cache/codacom/uploads/` on the host, then sent with
  the prompt as `files: [{uri: file://…}]`. Received photos are shown as
  thumbnails in the conversation.
- **Permission requests**: banner with "Once / Always / Reject".
- **Agent questions** (`question` forms): text, number, boolean, single/multi
  choice, `when` conditions, answer sent back to the agent.
- **New session**: pick the remote working directory (tree navigation through
  `fs/list`), then create and open it immediately.
- **Local notifications**: end of turn (success, failure, interruption) and
  pending permission request or question; tapping opens the session directly.
- **Workspace restore**: open tabs and the selected tab are saved per host; on
  the next launch the app reconnects by itself and reopens the same session,
  even if Android killed the process.
- **Automatic reconnection**: when returning to the foreground the tunnel is
  checked (`/api/info`) and re-established without losing tabs or history.
- **Screen kept on** while the workspace is displayed
  (`FLAG_KEEP_SCREEN_ON`): that is what keeps the tunnel alive when the phone
  lies on the desk.
- **Jump to the latest message**: a ↓ floating button appears as soon as you
  scroll up, with a "new message" badge when content arrives while reading.
- **Paginated history**: "Load older messages" walks back through the session
  in pages of 50 (API cursors), without losing pagination on refresh.
- **Font size**: four levels in the ⋮ menu (small to larger), applied to the
  whole interface through the density scale and remembered across launches.
- **Terminal font**: bundled JetBrains Mono (OFL), covering the whole box
  drawing block, so ASCII diagrams and tables stay aligned.
- **Tables and ASCII diagrams as images**: an aligned block (Markdown or
  ASCII table, tree, box drawing) is detected and drawn as a picture scaled to
  the screen width instead of being wrapped; tapping it opens a pinch-zoom
  viewer (up to 6×). The same applies to aligned tool output.
- **Embedded licence**: the GPL text is copied into the APK assets at build
  time and readable through **Menu ⋮ → About** (and the ⓘ icon of the home
  screen).
- **SSH host key pinning** (TOFU): the first fingerprint is remembered, any
  different fingerprint blocks the connection with an explicit message.

## Server prerequisites

1. An SSH server reachable from the phone (port 22 by default).
2. OpenCode V2 running (`opencode` in TUI, or `opencode serve`), with the
   `opencode` CLI available in the `PATH` of the SSH account. It provides the
   service URL: `opencode service status`.
3. A POSIX shell (`sh`, `sed`, `base64`) — true of any common Linux
   distribution.

If the CLI is not in the non-interactive `PATH`, the application also tries
`~/.opencode/bin/opencode`, `~/.local/bin/opencode`, `/usr/local/bin/opencode`
and `/usr/bin/opencode`.

## Dedicated SSH key for the phone

One key per device beats a shared password: it can be revoked with a single
line in `authorized_keys`.

```sh
# 1. Generate the pair (ed25519, no passphrase)
ssh-keygen -t ed25519 -C "codacom-$(hostname)" \
  -f ~/.ssh/codacom_phone_ed25519 -N ""

# 2. Authorise the public key for the target account
cat ~/.ssh/codacom_phone_ed25519.pub >> ~/.ssh/authorized_keys
chmod 600 ~/.ssh/authorized_keys

# 3. Check it before copying it to the phone
ssh -i ~/.ssh/codacom_phone_ed25519 -o IdentitiesOnly=yes \
  you@127.0.0.1 'echo ok'
```

Without a passphrase, **the key file is the secret**: anyone who reads it can
open a shell on the machine. Keep it for a host that is not exposed to the
Internet, and store it in a password manager rather than in clear text on the
phone. The application keeps a copy in its private storage (`files/keys/`,
AES-GCM encryption with a Keystore key) after import, so the copy in
`Documents/` can be deleted.

In the app: *Host → Private key → Import a key…*. Leave the passphrase field
empty for an unencrypted key.

Revoking access means deleting the matching line (the `codacom-…` comment is
the marker) from `~/.ssh/authorized_keys`.

## Build and install

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

AGP 8.7 requires a **JDK 21** (JDK 27 is not supported): export
`JAVA_HOME=/path/to/jdk-21` before `./gradlew`. The Android SDK is found
through `ANDROID_HOME` or a local `local.properties` (`sdk.dir=...`, not
versioned).

For a signed release, create a `keystore.properties` (not versioned):

```properties
storeFile=/path/to/codacom.jks
storePassword=...
keyAlias=codacom
keyPassword=...
```

then `./gradlew :app:assembleRelease`. Without that file the release variant is
unsigned (it stays installable in debug).

Unit tests (SSE parser, discovery, JSON models):

```sh
./gradlew :app:testDebugUnitTest
```

On-device integration test (SSH + tunnel + API + SSE + Keystore): it skips
itself when the test SSH server is not listening.

```sh
# Fixture: local SSH server on 127.0.0.1:2222, password "codacom",
# forwarding allowed (see app/src/androidTest/.../StackTest.kt).
adb reverse tcp:2222 tcp:2222
./gradlew :app:connectedDebugAndroidTest
```

## Usage

1. **Host** → fill in name, host/IP, user, SSH port, authentication mode.
   - Password: entered once, stored encrypted.
   - Private key: "Import a key…" button (PEM/OpenSSH), optional passphrase.
2. **Connect**: the app connects, discovers OpenCode, opens the tunnel and
   shows the host and the service version.
3. Running sessions open as tabs. The **+** button opens the full list.
4. Type in the bottom field, send. The square button interrupts the agent.
5. **⋮** menu: forget the SSH host key (re-pinning) or disconnect.

## Security

| Data | Handling |
|---|---|
| SSH password, key passphrase, OpenCode password | AES-256-GCM encrypted with an **Android Keystore** key, stored in the app private preferences |
| Imported private key | file in the app private storage (`files/keys/`), restricted permissions |
| OpenCode HTTP traffic | never exposed: only through the SSH tunnel, on `127.0.0.1` (`network_security_config.xml` only allows cleartext for loopback) |
| SSH host key | SHA-256 fingerprint pinned on first contact (TOFU), refused on change |
| Android backup | disabled (`allowBackup=false`) |

The OpenCode password is **not** stored: it is read again on every connection.
Known limitation: encryption protects secrets at rest, not against a rooted or
unlocked device.

## Code architecture

```
app/src/main/java/dev/codacom/
├── MainActivity.kt          Compose entry point, notification deep link
├── api/
│   ├── Models.kt            minimal DTOs (sessions, messages, permissions, events)
│   ├── SseParser.kt         incremental text/event-stream parser
│   └── OpenCodeClient.kt    HTTP + SSE on the tunnel port
├── notif/Notifier.kt        channels, notifications, PendingIntent to the session
├── data/
│   ├── Profile.kt           host + editing draft
│   ├── ProfileStore.kt      preferences, imported keys, host fingerprints
│   └── SecretStore.kt       Keystore AES/GCM encryption
├── ssh/
│   ├── SshTunnel.kt         MINA SSHD session, exec, direct-tcpip tunneling, TOFU
│   └── Discovery.kt         POSIX script to discover port + password
└── ui/
    ├── AppViewModel.kt      connection / tabs / messages state machine
    ├── CodacomApp.kt        routes between connection screen and workspace
    ├── Format.kt            short paths, relative time, tool summaries
    ├── Images.kt                     sampled image decoding (previews)
    ├── components/Messages.kt
    ├── components/Forms.kt           form rendering and submission
    ├── screens/ConnectScreen.kt
    ├── screens/DirectoryBrowser.kt   working directory picker for a new session
    ├── screens/WorkspaceScreen.kt
    └── theme/Theme.kt
```

## OpenCode API used

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/info` | check authentication, version |
| GET | `/api/session?parentID=null` | recent sessions (sub-agents are filtered out) |
| GET | `/api/session/active` | sessions currently running |
| GET | `/api/session/{id}/message` | history |
| POST | `/api/session/{id}/prompt` | send a message |
| POST | `/api/session/{id}/interrupt` | stop the agent |
| GET | `/api/permission/request` | pending permissions |
| POST | `/api/session/{id}/permission/{rid}/reply` | answer (`once`/`always`/`reject`) |
| GET | `/api/event` | SSE stream |

Authentication is *Basic* (`opencode:<service password>`), and the working
directory is sent through the `x-opencode-directory` header (URL-encoded), as
the official client does.

## Notifications

Two channels, created at startup:

| Channel | Importance | Trigger |
|---|---|---|
| Turn endings | low | `session.execution.succeeded/failed/interrupted` |
| Permissions and questions | high (vibration) | `permission.asked`, `form.created` |

Rules: only root sessions notify (not sub-agents), and nothing is shown when
the session is already on screen. Tapping a notification opens the session tab
directly (`dev.codacom.extra.SESSION_ID` extra, `singleTop` activity). Android
13+ asks for the `POST_NOTIFICATIONS` permission on first launch.

## Accepted limitations (v1)

- Partial Markdown rendering: code blocks are recognised, aligned tables and
  ASCII diagrams are drawn as an image scaled to the screen width (tap to
  zoom), the rest is shown as selectable text. Only images are supported as
  attachments (no PDF, no arbitrary files).
- Images are stored **as base64 in every message** by the server: history is
  therefore limited to the last 40 messages and refreshed at most every 600 ms
  to avoid saturating the tunnel. Full-size photos make each message much
  heavier; the resize option exists for that reason.
- The camera is the system one (no built-in preview, no `CAMERA` permission
  needed: a `FileProvider` shares the file).
- No PTY terminal.
- No foreground service: if Android kills the process the tunnel drops, and
  reconnection happens when the app returns to the foreground (not in the
  background).
- The form shown is the one of the current tab; other sessions signal their
  question through a notification.
- `gradle.properties` and `local.properties` are specific to this machine.

## Next steps

1. Foreground service to keep the tunnel alive and notify in the background.
2. Last-message preview in the notification.
3. Additional translations (`values-de`, `values-es`, …): the whole catalogue
   is already isolated in `values/strings.xml`.
4. Open the fdroiddata merge request (recipe ready, build verified).

## Licence

codacom is distributed under the **GNU GPL v3.0 or later** (see `LICENSE`).
Third-party components and their licences are listed in `THIRD-PARTY.md`; the
bundled font (JetBrains Mono) stays under SIL OFL 1.1.

## Publication

### Distribution channels

GitHub and GitLab releases, plus the F-Droid main repository. Do not submit
this project to Codeberg or IzzyOnDroid.

Continuous integration runs on GitHub Actions: tests and lint on every push,
and a signed release (`codacom.apk` plus its checksum) when a `v*` tag is
pushed. Credentials come from repository secrets, never from the source.


### Repositories

| Remote | URL | Role |
|---|---|---|
| `origin` | <https://github.com/zx97/codacom> | reference repository (F-Droid points here) |
| `gitlab` | <https://gitlab.com/zx97/codacom> | mirror |

A release is pushed to both:

```sh
git push origin main --tags && git push gitlab main --tags
```

### Android — F-Droid

| Item | Status |
|---|---|
| English by default (`values/`), French translation (`values-fr/`) | ✅ 163 strings, per-app language picker (`localeConfig`, Android 13+) |
| `fastlane/metadata/android/{en-US,fr-FR}/` | ✅ |
| Build recipe `fdroid/dev.codacom.yml` (URL + v0.1.1 hash) | ✅ |
| F-Droid-style build verified (no `local.properties`, `ANDROID_HOME` only) | ✅ produces `app-release-unsigned.apk` |
| `./gradlew :app:lintDebug` | ✅ 0 errors |
| Public Git repository + tag | ✅ <https://github.com/zx97/codacom> (`v0.1.1`) |
| Neutral screenshots (`images/phoneScreenshots/`, 3 × FR/EN) | ✅ |

F-Droid builds and signs the app itself: no signing key has to be provided. The
recipe requires a **full commit hash** (never a tag name) and the real
repository URL; the steps and the `fdroid build dev.codacom:1` command are in
`fdroid/README.md`.

```mermaid
flowchart LR
    A[values/strings.xml<br/>English default] --> C[assembleRelease]
    B[values-fr/strings.xml<br/>French] --> C
    C --> D[app-release-unsigned.apk]
    D --> E[f-droid signs and publishes]
```

### Sailfish OS — RPM, Chum/OBS, Harbour

| Route | What it needs | Command |
|---|---|---|
| Git release (immediate) | nothing beyond a public repository | `sailfish/packaging/build-release-rpm.sh` |
| Chum / Sailfish OBS | OBS account (forum, `@lbt`) | `sailfish/packaging/obs/make-obs-package.sh` |
| Harbour (Jolla store) | developer account + QA | spec already compliant, to be validated |

The release RPM is built from the cross-compiled artefacts and installed on the
device with `pkcon install-local --allow-untrusted` (or `devel-su rpm -Uvh`).
Chum builds from source: the script produces the spec and the
`codacom-<version>.tar.gz` archive ready for `osc`.

Details, flow diagram and checklist:
`sailfish/README.md#rpm-package-and-publication`.

```mermaid
flowchart LR
    SRC[public Git repository + tag] --> A[Android: Gradle + fastlane → F-Droid]
    SRC --> B[Sailfish: aarch64 build]
    B --> C[release RPM<br/>GitHub/GitLab]
    B --> D[OBS source package<br/>Chum]
    D --> E[sailfishos:chum:testing]
```
