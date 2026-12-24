# Changelog

## Unreleased

- Android and Sailfish: tables and ASCII diagrams are rendered as an image
  scaled to the screen width instead of being wrapped; tap to open a zoomable
  full-size view. Applies to message text, fenced blocks and tool output.
- Android: rename a session and colour its tab (long-press on the tab).

## 0.1.2 — 2026-12-11

- Android: photos taken with the app are saved in the phone gallery under
  `Pictures/codacom/`; gallery picks are sent without being copied.
- Android and Sailfish: photos are sent untouched by default; the 1024 px
  downscale is now an option.
- Android: font size setting, image viewer, queued prompts while the agent
  works, and a conversation that follows the latest message.
- Android: update check at startup and from the menu (GitHub releases).

- Android: photos taken with the app are saved in the phone gallery under
  `Pictures/codacom/` (the camera writes to a temporary file first, which is
  copied to the gallery afterwards); gallery picks are sent without being copied.
- Android and Sailfish: photos are sent **untouched** by default. The former
  1024 px downscale is now an option ("Resize photos before sending").
- Sailfish: the upload keeps the original file name and no longer deletes the
  source file when nothing was re-encoded.
- Android: font size setting (menu ⋮ → Font size), four levels, applied to the
  whole UI and remembered.

## 0.1.1 — 2026-11-29

- Sailfish: the app connects again — Sailjail's private-bin hid `ssh` and
  `ssh-keygen`, so the sandbox is now opted out for this application.
- Sailfish: the session page loads without QML property errors, and the SSH
  tunnel is stopped when the app quits (no more orphan processes).
- Android: English is now the default language; French stays available in
  `values-fr/`.
- Android: clearer private-key state in the host editor (import/replace,
  "key stored").
- Licence: canonical GNU GPL-3.0 text, recognised as GPL-3.0 by code forges.
- F-Droid: build recipe and neutral store screenshots (English, French).

## 0.1.0 — 2026-11-28

First release.

- Android and Sailfish OS clients that drive OpenCode sessions over SSH.
- Automatic discovery of the OpenCode service (port and password), local SSH
  tunnel, one tab per session.
- Live conversation, tool calls, reasoning, permissions and agent forms.
- Photo attachments, local notifications, screen kept on, workspace restore.
- Bilingual UI: English by default, French translation.
- GPL-3.0-or-later, licence text embedded in both applications.
