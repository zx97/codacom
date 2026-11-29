# Merge request description (fdroiddata template)

The `fdroiddata` merge request must follow
`.gitlab/merge_request_templates/Default.md`. The first submission did not, and
was closed on 2026-11-29 with three reasons:

1. merge request template not followed;
2. the app must have been actively developed for at least 3 months
   (inclusion policy, Quality point 6);
3. no unique value over existing apps (Quality point 5).

The repository has been public since 2026-11-28, so the 3-month requirement is
met from **2027-02-28** onward, provided the project stays active.

Use the text below as the description of the resubmission (fill in the
screenshot links and any user numbers once available).

---

## Abstract for new app inclusion

### Functions and usage

codacom is an Android client that drives **OpenCode** sessions over SSH. It
connects to a development machine, discovers the OpenCode V2 service running
there (port and password read from the remote `service.json`), opens a local
SSH tunnel, and shows one tab per open session: conversation, tool calls,
reasoning, shell output, permission prompts, agent forms, photo attachments
and local notifications.

Screenshots (English, French) are in
`fastlane/metadata/android/en-US/images/phoneScreenshots/` and
`fastlane/metadata/android/fr-FR/images/phoneScreenshots/`.

### Why this app, and what is unique

- No application in the repository speaks the **OpenCode V2 API**. The SSH
  clients that exist give a terminal; codacom gives session-level features on
  top of SSH: one tab per session, live SSE stream, permission answers
  (once/always/reject), agent forms, photo attachments pushed over SFTP-like
  exec, and turn-end notifications.
- It is not a generic remote shell wrapper: it cannot run arbitrary commands
  outside what the discovery and attachment upload require, and the OpenCode
  password is never stored.
- Pure-Java SSH transport (Apache MINA SSHD), so no NDK, no bundled native
  binary.

## Checklist

### Policy

* [x] The app complies with the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy).
  _Quality point 6: the repository has been public and maintained since
  2026-11-28; resubmitted after 2027-02-28._
* [x] The original app author has been notified — the MR author is the author.
* [x] The upstream repository contains Fastlane metadata (summary,
  description, changelog, screenshots) with the `en-US` locale.

### Docs

* [x] The [guide](https://gitlab.com/fdroid/fdroiddata/-/blob/master/CONTRIBUTING.md) was read.
* [x] The metadata follows the [templates](https://gitlab.com/fdroid/fdroiddata/tree/master/templates).
* [x] The [Build Metadata Reference](https://f-droid.org/docs/Build_Metadata_Reference/) was read and the metadata is valid
  (`fdroid lint` and `fdroid rewritemeta` are clean).
* [x] The [Quick Start Guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/) was read.

### Merge Request Setup

* [x] Title follows `New app: codacom`.
* [x] The fork is public and the branch is not protected.
* [x] Only one app is submitted in this MR.

### Metadata

* [x] Metadata is in `metadata/dev.codacom.yml`.
* [x] It is valid YAML, LF line endings.
* [x] No summary/description/changelog/images are duplicated here: they come
  from the upstream `fastlane/` folder.
* [x] Releases are tagged (`v0.1.0`, `v0.1.1`) and `AutoUpdateMode` /
  `UpdateCheckMode` are enabled.
