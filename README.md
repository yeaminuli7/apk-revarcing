# BalaSpeak — source & release build

Android app (Kotlin + Jetpack Compose): AI video dubbing, multi-language subtitle
translation, voice-over and audio-video sync. Package `com.example`,
applicationId `com.aistudio.balaspeak.ytwqzn`, version 1.0.1 (code 100).

- `BalaSpeak-source-cleaned.zip` — the uploaded source archive, unchanged.
- Everything else at the repo root — the same source, unpacked, so it can be built.
- `REPORT.md` — what was cleaned, what was removed, QA checklist.
- `artifacts/` — the built APK (`BalaSpeak-1.0.1-release-universal.apk`) once CI has run it.

## Build

Locally (needs JDK 21 + Android SDK 36):

```bash
./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

On GitHub: **Actions → Build BalaSpeak APK → Run workflow** (also runs on every
push). The workflow builds the R8-minified release APK, verifies the v1/v2/v3
signatures, uploads it as the `BalaSpeak-1.0.1-apk` artifact and attaches it to
the `v1.0.1-slim` release.

Signing: `keystore/balaspeak-release.p12` (stable key, see `keystore/README.md`).
Override with `KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_ALIAS` / `STORE_TYPE`.
