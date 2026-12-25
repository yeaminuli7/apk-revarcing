# BalaSpeak — source & release build

Android app (Kotlin + Jetpack Compose): AI video dubbing, multi-language subtitle
translation, voice-over and audio-video sync. Package `com.example`,
applicationId `com.aistudio.balaspeak.ytwqzn`, version 1.0.1 (code 100).

- `BalaSpeak-source-cleaned.zip` — the uploaded source archive, unchanged.
- Everything else at the repo root — the same source, unpacked, so it can be built.
- `REPORT.md` — what was cleaned, what was removed, QA checklist.
- `artifacts/` — the built APK (`BalaSpeak-1.0.2-release-universal.apk`).
- `design/` + `tools/make_icons.py` — the vector (SVG) logo and the generator that
  emits every icon size (VectorDrawable, adaptive icon, legacy mipmap PNGs).
- `docs/CRASH-FIX.md` — why 1.0.1 crashed on launch and what fixed it.

## Build

Locally (needs JDK 21 + Android SDK 36):

```bash
./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

Regenerate the icons after editing the mark:

```bash
python3 tools/make_icons.py      # needs pillow: SVG + VectorDrawable + mipmap PNGs
```

On GitHub: **Actions → Build BalaSpeak APK → Run workflow** (also runs on every
push touching `app/`, `gradle/` or the keystore). The workflow runs the startup
smoke tests, builds the R8-minified release APK, verifies the v1/v2/v3
signatures, uploads it as the `BalaSpeak-1.0.2-apk` artifact and attaches it to
the `v1.0.2-slim` release.

**Actions → Emulator smoke** (or bump `ci-emulator-trigger.txt`) boots a real
Android emulator, installs the release APK, launches it and commits logcat /
crash buffer / screenshots to `ci-logs/` — that is how the 1.0.1 crash on launch
was found and verified fixed.

Signing: `keystore/balaspeak-release.p12` (stable key, see `keystore/README.md`).
Override with `KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_ALIAS` / `STORE_TYPE`.
