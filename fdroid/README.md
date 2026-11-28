# F-Droid publication

The recipe ready to submit to `fdroiddata` is `dev.codacom.yml`. It describes a
Gradle build from source, with no prebuilt binary: F-Droid compiles and signs
the APK itself.

## What is already in place

| Item | File |
|---|---|
| Build recipe | `fdroid/dev.codacom.yml` |
| Store metadata (title, descriptions, changelog) | `fastlane/metadata/android/en-US/` (French in `fr-FR/`) |
| GPL-3.0-or-later licence | `LICENSE`, embedded in the APK as `assets/LICENSE` |
| Versioned Gradle wrapper | `gradle/wrapper/` |
| Public repository + tag `v0.1.0` | <https://github.com/zx97/codacom> |
| Neutral screenshots | `fastlane/metadata/android/*/images/phoneScreenshots/` |
| Reproducible build without `local.properties` | verified: `ANDROID_HOME` is enough |
| Output expected by F-Droid | `app/build/outputs/apk/release/app-release-unsigned.apk` |

## Remaining steps (maintainer side)

```mermaid
flowchart LR
    A[fork fdroiddata] --> B[add metadata/dev.codacom.yml]
    B --> C[fdroid lint]
    C --> D[commit + push branch]
    D --> E[merge request]
    E --> F[F-Droid signs and publishes]
```

The repository, the tag, the URL and the commit hash are already set, so the
work is reduced to one merge request:

```sh
git clone https://gitlab.com/fdroid/fdroiddata.git
cp fdroid/dev.codacom.yml fdroiddata/metadata/dev.codacom.yml
cd fdroiddata
fdroid lint dev.codacom          # checks the recipe
fdroid build dev.codacom:1       # full local build, same command as the farm
git checkout -b dev.codacom
git add metadata/dev.codacom.yml
git commit -m "New app: dev.codacom"
# then open a merge request against fdroid/fdroiddata
```

F-Droid requires the **full commit hash** in `commit:`, never a tag name:

```sh
git rev-parse 'v0.1.0^{commit}'
```

## Subsequent releases

`AutoUpdateMode: Version` and `UpdateCheckMode: Tags` with `UpdateCheckData`
let F-Droid propose every new tag automatically, reading `versionCode` and
`versionName` from `app/build.gradle.kts`. That implies:

- incrementing `versionCode` on **every** release (F-Droid refuses two APKs
  with the same code);
- keeping the same tag scheme (`v0.1.0`, `v0.2.0`, …);
- adding `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.

## Notes for the review

- `minSdk 26`, `targetSdk 35`, no proprietary library.
- Only `INTERNET` and `POST_NOTIFICATIONS`; the app talks solely to the SSH host
  configured by the user, through its own tunnel.
- No anti-feature (no tracking, no advertising network, no non-free dependency).
- `sailfish/` is the Sailfish OS client in the same repository: F-Droid does not
  build it, and it contains no versioned binary.
