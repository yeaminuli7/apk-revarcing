# NovaPane

NovaPane is an Android file manager and developer-tools app written in Kotlin/Jetpack Compose.

## Debug build

Requirements:

- JDK 21
- Android SDK Platform 36
- Android Build Tools 36.0.0

From this directory:

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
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
- The overflow menu provides **Jump to path** for direct folder navigation in either panel.
- ZIP/APK/JAR entries can be edited as text, added from a local file, renamed/moved (including internal folders), and deleted. Archive updates are planned and verified in a temporary file before atomic installation; a failed batch leaves the original archive untouched.
- Archive text reads fail explicitly above the 8 MB editor limit instead of silently truncating content. Editing an APK invalidates its signature; use a copy when testing modified APKs.
- The drawer exposes the device storage root and existing public folders such as Download, Documents, Pictures, Music, Movies, and DCIM. The same checked file operations work in those locations after storage access is granted.
- Drawer "Local" now lists physical volumes only (internal, SD card, USB OTG — see `StorageVolumes.kt`); public folders are shortcut rows without duplicated capacity bars.
- SAF document listing is fixed (`buildChildDocumentsUriUsingTree`), and the SAF screen can import files from the phone and download provider files into the device Download folder.
- Privileged access (Settings → Privileged backend) supports **Root (su)** and **Shizuku** (shell UID 2000, no root). Either one enables protected locations such as `Android/data` and `Android/obb` on any volume, plus privileged name search. Other apps' private `/data/user/0` still requires root or a target-app DocumentsProvider. See `STORAGE_REFACTOR_BN.md`.
- First-run all-files access is no longer mandatory: the gate offers "Continue without access" (private workspace + SAF grants), and denying access no longer closes the app. The demo sample-workspace seeding was removed.

See [MT Manager comparison](MT_COMPARISON.md) for the official-workflow audit, implemented equivalents, and remaining gaps. No complete MT Manager clone is claimed.

## Shared storage use

1. Open the drawer and choose **Device Storage**, **Download**, **Documents**, or another public folder.
2. If Android asks for access, choose **Allow device storage access**. On Android 11+, allow **All files access** in system settings; on older versions, allow the legacy storage permission.
3. Return to NovaPane. The selected folder opens automatically, and create, rename, copy/move, trash/restore, and delete operations use the checked repository paths.

The app workspace remains the default location. App-specific folders continue to work without broad storage access. Shared-storage writes remain subject to Android platform restrictions, including protected `Android/data` and `Android/obb` locations. If access is denied, the app reports the permission problem instead of reporting a successful operation.

## Audit notes

- File creation, rename, URI import, ZIP export, and text saving now reject path separators and traversal names instead of allowing writes outside the selected folder.
- Installed APK export uses a package/version-code filename rather than an untrusted display/version string.
- ZIP extraction retains canonical-path (Zip Slip) protection.
- Hex decoding now validates input and only removes a leading `0x` prefix.
- Unused Firebase, Google Services, Room, Moshi, Retrofit, and KSP dependencies were removed from the app build because the source does not use them.
- Incomplete V1 signing, signature-scheme detection, and zipalign fixing code is not exposed in the APK Lab UI. Reliable versions require the platform `apksigner` and `zipalign` tools.
- The HTTP tester should use HTTPS on modern Android versions; cleartext HTTP is not enabled by default for this target SDK.
- Installed-app discovery is subject to Android package-visibility rules and the app's launcher-activity query.

## CI

`.github/workflows/novapane.yml` in the repository root builds the debug app and instrumentation-test APKs, runs unit tests, and publishes the app APK, SHA-256 checksum, and build logs to this session's branch under `artifacts/` and `ci-logs/`. The `novapane-smoke.yml` workflow verifies the published APK checksum, builds matching app/test APKs, grants all-files access in an emulator, runs the shared-storage instrumentation test, exercises the drawer UI, and publishes its log.

## Verification performed

- Build CI `52331189875` at source commit `dbbcab9`: debug app assembly, instrumentation-test assembly, and `:app:testDebugUnitTest` passed.
- Regression tests cover safe names, name filters, archive path traversal, staged transfers, recursive content comparison, ZIP self-exclusion, extraction safety, trash/restore, and atomic ZIP entry updates/adds/moves/deletes.
- Emulator smoke `52331189876` passed `OK (2 tests)`, `STORAGE_OPERATIONS_OK`, `ARCHIVE_OPERATIONS_OK`, `STORAGE_BROWSE_OK`, `STORAGE_PUBLIC_BROWSE_OK` for Download/Documents/Pictures, and `STORAGE_PATH_JUMP_OK`.
- The final APK ZIP structure, manifest, classes.dex, checksum, Android v2 signing block, and GitHub release size/digest were checked: 20,248,731 bytes; SHA-256 `526fb741a34a280e8d85d3dc564a965b6611940da200c89d89a8ae44957fa655`.

## Original-feature boundary

The app provides dual-panel file management, archives, viewers/editors, comparison, hashing, and developer tools. It does not claim to be a complete MT Manager clone: DEX/ARSC editing, root-only system access, network mounts, plugins, advanced signing, multi-file editor retention, and folder-tree archive adds are separate or future work. Archive updates rebuild the ZIP container rather than performing MT Manager's incremental in-place update.


## Built-in Media Players (Media3 / ExoPlayer)

- Tap any **video** file (MP4, MOV, WebM, MKV, 3GP, HLS `.m3u8`, DASH `.mpd`, …) to play it in the
  full-screen internal player (fullscreen, PiP, ±10s double-tap seek, speed control, playlist).
- Tap any **audio** file (MP3, AAC/M4A, FLAC, WAV, OGG/Opus, …) to open the music player
  (queue list, shuffle/repeat, ±10s seek).
- Playback runs in a foreground **MediaSessionService** (`mediaPlayback`), so audio keeps
  playing in the background — screen off, app minimised or swiped away — with media
  notification / lock-screen controls. Closing the player screen does not stop playback.
- Unsupported codecs show an error card with an "open with external player" fallback.
- SAF (DocumentsProvider) folders: tapping audio/video also plays in-app (content URIs).
- Archive entries: extract first, then play (streaming from inside ZIP is not wired).

### Professional player controls

- **Video gestures:** vertical swipe on the left half = brightness, right half = volume
  (with on-screen % HUD), double-tap left/right = -10s/+10s seek, tap = show/hide controls.
- **Resize modes:** Fit / Fill / Zoom cycle button above the video surface.
- **Screen lock:** lock button freezes orientation and hides every control/gesture;
  tap the unlock button (bottom-right) to restore.
- **Fullscreen:** sensor-landscape + immersive bars; PiP supported.
- **Speed:** 0.5x-2x selector; **Ended state:** play button restarts from 0.
- **Network drops:** ExoPlayer retries transient load errors 6x with backoff;
  the error card also offers Retry + external-player fallback.
- **Artwork/metadata:** local files contribute embedded title/artist/album/cover art
  to the player UI and the media notification.

### Launching the player from your own code

In this app (ViewModel route):

```kotlin
// Local file
viewModel.openScreen(AppScreen.VideoPlayer("/storage/emulated/0/Movies/a.mp4", "a.mp4"))
viewModel.openScreen(AppScreen.AudioPlayer("/storage/emulated/0/Music/song.mp3", "song.mp3"))

// Streaming URL (MP4 / HLS / DASH / MP3 ...) — filePath accepts http(s):// too
viewModel.openScreen(AppScreen.VideoPlayer("https://example.com/master.m3u8", "Live stream"))
viewModel.openScreen(AppScreen.AudioPlayer("https://example.com/song.mp3", "Podcast"))

// With a folder playlist: pass sibling media paths/names
AppScreen.AudioPlayer(path, name, playlistPaths = allAudioPaths, playlistNames = allAudioNames)
```

Or use the composables directly anywhere:

```kotlin
VideoPlayerScreen(filePath = uriOrUrl, displayName = "Video", onBack = { /* ... */ })
AudioPlayerScreen(filePath = uriOrUrl, displayName = "Song", onBack = { /* ... */ })
```

`filePath` accepts a filesystem path, a `content://` URI string (SAF), or an
`http(s)://` URL. Playback runs in `PlaybackService` (MediaSessionService), so
it continues in the background regardless of the UI lifecycle.
