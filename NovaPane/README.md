# NovaPane

NovaPane is an Android file manager and developer-tools app written in Kotlin/Jetpack Compose.

## Debug build

Requirements:

- JDK 21
- Android SDK Platform 36
- Android Build Tools 36.0.0

From this directory:

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The debug APK is automatically signed with the standard Android debug key:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Release build

A release build needs the owner's own keystore. The Gradle configuration expects the key alias `upload` and these environment variables:

```bash
export KEYSTORE_PATH=/absolute/path/to/upload-key.jks
export STORE_PASSWORD='your-store-password'
export KEY_PASSWORD='your-key-password'
./gradlew :app:assembleRelease
```

Do not commit a release keystore or its passwords. If no keystore is present, the release variant is unsigned; use the debug variant for an installable test build. The debug APK and a release APK are not interchangeable: installing an update requires the same signing certificate.

## Audit notes

- File creation, rename, URI import, ZIP export, and text saving now reject path separators and traversal names instead of allowing writes outside the selected folder.
- Installed APK export uses a package/version-code filename rather than an untrusted display/version string.
- ZIP extraction retains canonical-path (Zip Slip) protection.
- Hex decoding now validates input and only removes a leading `0x` prefix.
- Unused Firebase, Google Services, Room, Moshi, Retrofit, and KSP dependencies were removed from the app build because the source does not use them.
- Incomplete V1 signing, signature-scheme detection, and zipalign fixing code is not exposed in the APK Lab UI. Reliable versions require the platform `apksigner` and `zipalign` tools.
- The app uses internal/app-specific storage and the Android Storage Access Framework. It does not request broad shared-storage access.
- The HTTP tester should use HTTPS on modern Android versions; cleartext HTTP is not enabled by default for this target SDK.
- Installed-app discovery is subject to Android package-visibility rules and the app's launcher-activity query.

## CI

`.github/workflows/novapane.yml` in the repository root builds the debug APK, runs unit tests, and publishes the APK, SHA-256 checksum, and build logs to this session's branch under `artifacts/` and `ci-logs/`. The `novapane-smoke.yml` workflow also installs and launches the APK on an Android emulator and publishes its logcat output.

## Verification performed

- Debug APK assembly and the unit-test task completed successfully in GitHub Actions.
- The APK ZIP structure and Android v2 signing block were checked.
- The emulator smoke test installed the APK, launched `MainActivity`, and confirmed a running process without a fatal exception.
