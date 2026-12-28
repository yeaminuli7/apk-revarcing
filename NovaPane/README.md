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

## File-manager improvements

The file manager has its own Kotlin implementation; it does not copy MT Manager's source or UI.

- Side-by-side, stacked, and single-panel layouts now apply the saved preference. Permission badges and compact density also affect real rows.
- Both panels support visible-item selection, invert selection, same-type selection, category filters, and name filters. Name filters support plain text, `!exclude`, `/regex`, and `!/negated-regex`.
- Copy/move operations validate the whole batch, protect folders from transfers into themselves, stage copies beside the destination, and preserve an existing destination until replacement is ready.
- Delete, trash, restore, and empty-bin operations check filesystem failures instead of reporting false success.
- Folder comparison is recursive and compares file bytes, with a 5,000-entry safety limit.
- ZIP creation writes to a temporary file, excludes the output/temp files from the archive, and installs the completed archive atomically where the filesystem supports it.
- ZIP extraction validates every selected entry before writing, rejecting absolute paths, traversal, ambiguous backslashes, and drive paths.

## Audit notes

- File creation, rename, URI import, ZIP export, and text saving now reject path separators and traversal names instead of allowing writes outside the selected folder.
- Installed APK export uses a package/version-code filename rather than an untrusted display/version string.
- ZIP extraction retains canonical-path (Zip Slip) protection.
- Hex decoding now validates input and only removes a leading `0x` prefix.
- Unused Firebase, Google Services, Room, Moshi, Retrofit, and KSP dependencies were removed from the app build because the source does not use them.
- Incomplete V1 signing, signature-scheme detection, and zipalign fixing code is not exposed in the APK Lab UI. Reliable versions require the platform `apksigner` and `zipalign` tools.
- The app workspace remains the default location. The drawer also exposes Device Storage and existing public folders such as Download, Documents, Pictures, Music, Movies, and DCIM.
- On Android 11+, device-storage browsing requests **All files access** through system settings. On older supported versions it requests legacy read/write storage permissions. Grant access only if you want to manage shared storage; app-specific folders continue to work without it.
- Shared-storage writes remain subject to Android platform restrictions (for example, some `Android/data` locations). If access is denied, the app shows a permission message instead of pretending the operation succeeded.
- The HTTP tester should use HTTPS on modern Android versions; cleartext HTTP is not enabled by default for this target SDK.
- Installed-app discovery is subject to Android package-visibility rules and the app's launcher-activity query.

## CI

`.github/workflows/novapane.yml` in the repository root builds the debug APK, runs unit tests, and publishes the APK, SHA-256 checksum, and build logs to this session's branch under `artifacts/` and `ci-logs/`. The `novapane-smoke.yml` workflow also installs and launches the APK on an Android emulator and publishes its logcat output.

## Verification performed

- Debug APK assembly and `:app:testDebugUnitTest` completed successfully in GitHub Actions.
- Regression tests cover safe names, name filters, archive path traversal, staged transfers, recursive content comparison, ZIP self-exclusion, extraction safety, and trash/restore.
- The APK ZIP structure, manifest, checksum, and Android v2 signing block were checked.
- The emulator smoke workflow verifies the APK checksum before installing it, launches `MainActivity`, and confirms a running process without a fatal exception.

## Original-feature boundary

The app provides dual-panel file management, archives, viewers/editors, comparison, hashing, and developer tools. It does not claim to be a complete MT Manager clone: DEX/ARSC editing, root-only system access, network mounts, plugins, and advanced signing are separate or future work.
