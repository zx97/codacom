# Release signing

The Android release is signed with a project key that lives **outside the
repository**. This document records where it is, how it is backed up and what
happens if it is lost.

## The key

| Item | Value |
|---|---|
| Keystore | `~/.android-keys/codacom-release.jks` (mode `600`) |
| Alias | `codacom` |
| Algorithm | RSA 4096, self-signed, valid until 2054-04-17 |
| Certificate SHA-256 | `4D:21:3B:75:F8:71:8F:D6:31:93:D6:96:C7:80:E5:CF:A6:35:FA:9E:8E:66:4F:A8:EB:AC:3E:9C:C0:EF:90:D3` |
| Passwords | `keystore.properties` at the repository root (mode `600`, git-ignored) |

Both the keystore and `keystore.properties` are ignored by git
(`keystore.properties`, `*.jks`, `*.keystore` in `.gitignore`). They must never
be committed, and the keystore must never be published.

The certificate SHA-256 above is the identity users rely on for updates: it
must stay identical for every release. `apksigner verify --print-certs`
recomputes it.

## Signing a release

```sh
export JAVA_HOME=/path/to/jdk-21 ANDROID_HOME=/path/to/Android/Sdk
./gradlew :app:assembleRelease
# → app/build/outputs/apk/release/app-release.apk

apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

`keystore.properties` has this shape (values are the real ones, on disk only):

```properties
storeFile=/home/<user>/.android-keys/codacom-release.jks
storePassword=…
keyAlias=codacom
keyPassword=…
```

Without that file the release variant stays unsigned
(`app-release-unsigned.apk`), which is what F-Droid builds and re-signs with
its own key.

## Backup

Three copies, two kinds of media, one off-site:

1. the working keystore in `~/.android-keys/` (this machine);
2. an **attachment** in the KeePass database (KDBX), entry `codacom release
   key`, together with the passwords — export the `.jks` from KeePass when a
   machine is rebuilt;
3. an encrypted archive (`age -p` or `gpg -c`) on a USB stick or a private
   path of a personal site, **outside the web root**.

A backup that was never restored is not a backup: at least once, export the
attachment to a temporary directory, run `keytool -list -keystore …`, sign a
build with it, then delete the temporary copy.

## Publishing a release

Pushing a `v*` tag runs `.github/workflows/release.yml`, which builds the signed
APK, verifies it and publishes `codacom.apk` and `codacom.apk.sha256` on the
GitHub release. The workflow reads the key from the `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` repository secrets.

To do it by hand instead:

```sh
cp app/build/outputs/apk/release/app-release.apk codacom.apk
sha256sum codacom.apk | sed 's| .*/| |' > codacom.apk.sha256
gh release create v0.1.1 codacom.apk codacom.apk.sha256 \
    --title "codacom 0.1.1" --notes-file CHANGELOG.md
```

The Gradle output keeps its default name (`app-release.apk`,
`app-release-unsigned.apk`): the F-Droid recipe expects the latter. Only the
published asset is renamed. The Sailfish RPM is still built locally with
`sailfish/packaging/build-release-rpm.sh` and attached by hand.

Third-party repositories require APKs signed with exactly this key; they check
the signature against the previously published one.

## If the key is lost

- Users who installed an APK signed with this key can no longer receive
  updates: they must uninstall and reinstall. Android refuses an update signed
  by a different key.
- The application ID stays the same, but the certificate changes, so the
  update path is broken until users reinstall.
- F-Droid is unaffected: it signs its own builds with its own key.

This is why the backup rule matters more than the password strength.
