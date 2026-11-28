# Licensing

codacom is released under the **GNU General Public License v3.0 or later**
(see `LICENSE`). All bundled dependencies are compatible with that licence:
Apache-2.0 components are GPLv3-compatible, Qt/Silica are linked dynamically
under the LGPL, and the font keeps its own OFL terms.

# Third-party components

| Component | Licence | Usage |
|---|---|---|
| JetBrains Mono (Regular) | SIL Open Font License 1.1 | terminal font embedded in both apps |
| Apache MINA SSHD | Apache License 2.0 | SSH client on Android |
| OkHttp | Apache License 2.0 | HTTP/SSE client on Android |
| kotlinx.serialization / coroutines | Apache License 2.0 | JSON and async plumbing on Android |
| AndroidX (Compose, Lifecycle, Core) | Apache License 2.0 | Android UI |
| Qt 5 / QML | LGPL v3 (dynamic linking) | Sailfish UI and networking |
| Sailfish Silica | LGPL v2.1+ | Sailfish UI toolkit |

The full text of the font licence is in `licenses/OFL-JetBrainsMono.txt`
(also shipped in `sailfish/fonts/OFL.txt`). Licence files for the other
components are provided by their packages.
