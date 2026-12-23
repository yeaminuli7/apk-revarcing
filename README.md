<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/fca6caf0-1c3f-41a5-9902-925c6c36b64d

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Debug builds no longer require `debug.keystore`. A release build is signed only if `my-upload-key.jks` (or `KEYSTORE_PATH`) exists.
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.

---

## 📦 Built APK (v2.7, arm64)

| | |
|---|---|
| File | `dist/BalaSpeak-v2.7-release-arm64.apk` |
| Size | 50.0 MiB (52 462 506 B) |
| SHA-256 | `7cdff9fed2a4004d043d2a8025bc3abfb588d9a58780ba0f288e8ce5cab266f7` |
| Package | `com.aistudio.balaspeak.ytwqzn` · versionName 2.7 · versionCode 18 |
| Requires | Android 7.0+ (minSdk 24), **arm64-v8a** device (most phones since 2017) |
| Signing | APK Signature Scheme v2 (sideload-ready) |

**Install:** copy the APK to the phone → tap it → allow "Install unknown apps" for your
file manager → Install. Or over USB: `adb install -r dist/BalaSpeak-v2.7-release-arm64.apk`.
If an older build signed with a different key is already installed, uninstall it first.

**First run:**
1. Grant microphone / storage / notification permissions.
2. `Settings → API keys` — paste a **Gemini** key (translation + transcription) and,
   optionally, a **Groq** key (fast Whisper transcription). No key is baked into the APK.
3. `Settings → 🎙️ AI Voice Packs` — download Bangla (~114 MB), Hindi (~60 MB) or
   English (~132 MB) for the offline neural voices. Everything else works without them.

A full source analysis and build report is in **[ANALYSIS.md](ANALYSIS.md)**.
Which voice models are worth switching to in 2026 — **[docs/VOICE-MODELS-2026.md](docs/VOICE-MODELS-2026.md)**.

## ➕ v3.8 — voice packs you can add yourself (ZIP, file picker, or any link)

**Where the links live:** one place in the code, `VoicePackCatalog.kt` (`RELEASE` on line 43,
`zipUrl` on lines 70/82/94) — the file starts with a comment box telling you exactly what to
paste. For link changes without a rebuild: `assets/tts/model-sources.json → "packs"`, or
Settings → 🎙️ AI Voice Packs → 🌐 লিংক. Details: [docs/ADD-VOICE-PACK.md](docs/ADD-VOICE-PACK.md).

**Three ways to add a pack** (Settings → 🎙️ AI Voice Packs → ➕ প্যাক):

1. tap **⬇ ডাউনলোড** on a pack card (Voice Pack 1 — বাংলা · ২ কণ্ঠ (১ মেয়ে, ১ ছেলে) · ১৮ রোল),
2. **📁 ফোন থেকে জিপ ফাইল বাছুন** — pick `VoicePack-1-Bengali.zip` you downloaded yourself,
3. **🔗 নিজের লিংক বসান** — paste any `https://….zip` (GitHub release, Dropbox `?dl=1`).

All three run the same importer: download/pick → unzip (`java.util.zip`, no bzip2) → copy
`tts/<lang>/…` into `filesDir/tts/<lang>/` → `refreshInstalled(lang)` → the voices appear in
the picker immediately. The ZIP's own `pack.json` says which language it is.

| | |
|---|---|
| **Lean (280 MiB)** | [`v3.8-lean`](https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.8-lean) — 293,521,678 B · sha256 `eb8b6533256125d852a4a4bb786eb2c591fa78f4209e3a35929bd9b913de4785` |
| **Built-in (323 MiB)** | [`v3.8-builtin`](https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.8-builtin) — 338,488,428 B · sha256 `168ec0ada99697c1f32dd01238801911425d0e265a5023a90db383febced6b2d` |
| **Slim (78 MiB)** | [`v3.8-slim`](https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.8-slim) — 81,726,414 B |
| **Voice packs (ZIP)** | [`voice-packs-v1`](https://github.com/yeaminuli7/apk-revarcing/releases/tag/voice-packs-v1) |
| Version | 3.8 (versionCode 29) · minSdk 23 · targetSdk 36 · v1+v2+v3 · installs over v2.8 → v3.7 |

## 🔗 v3.7 — the models have a mirror, and the app downloads from a link list

**Two problems solved:** the model files were only reachable from the upstream release pages,
and the download URLs were compiled into the Kotlin code.

* **Mirror release:** [models-v1](https://github.com/yeaminuli7/apk-revarcing/releases/tag/models-v1)
  carries every file the app can use as a plain asset — sizes, SHA-256 and direct links in
  `model-links.txt`. Download them from there, re-upload them anywhere (gofile, Drive), and
  the APK can be pointed at your copy.
* **Links are data, not code:** `app/src/main/assets/tts/model-sources.json` maps
  `tts/bn/model.onnx` → a URL. `ModelSources` resolves every download through it, so
  **Settings → 🎙️ AI Voice Packs → 🌐 লিংক** can swap the host at runtime (paste your own JSON,
  restore the default with one tap). No rebuild.
* **"Download first" prompt:** in the speaker picker the Bengali/English/Hindi chips show ⬇
  when that model is not on the phone; tapping the chip opens a dialog with the size, a
  Download button, live progress, retry, and the current source host.
* `scripts/upload-to-gofile.ps1` still mirrors everything to gofile in one command
  (PowerShell 5.1 compatible); the resulting links go straight into that JSON.

| | |
|---|---|
| **Lean (280 MiB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.7-lean — `BalaSpeak-v3.7-lean-allvoices-universal.apk`, 293,494,121 B, sha256 `86bdab6b7dee14ab472c3e3fde3400a1fdc25937ccf864ed0ea444999e104eba` |
| **Built-in (323 MiB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.7-builtin — 338,460,862 B, sha256 `d26adbb050907a84136e7658c86e343b8f8c500646ef4983579f0f4b1e56ad02` |
| **Slim (78 MiB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.7-slim — 81,724,277 B |
| **Models mirror** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/models-v1 (9 files, ~282 MB) |
| **ZIP packs** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/voice-packs-v1 — Voice Pack 1/2/3 (deflate, flat `tts/` layout) + one ZIP per single model |
| Version | 3.7 (versionCode 28) · minSdk 23 · targetSdk 36 · v1+v2+v3 · installs over v2.8 → v3.6 |

## 📦 v3.6 — a smaller APK: one model per language inside, the rest on the mirror

**Why:** v3.5 shipped every Hindi speaker (pratham + rohan + priyamvada) inside the APK.
Shipping all of them is waste — most people pick one. v3.6 bundles **exactly one model per
language** and keeps the full catalogue (all 54 Kokoro, all 3 Piper, both Matcha speakers)
downloadable.

| | v3.5 built-in | **v3.6 lean** |
|---|---|---|
| Model libraries in the APK | 1,457 | **739** |
| APK size | 338,449,503 B (323 MiB) | **293,482,695 B (280 MiB)** |
| Bengali | Matcha (2 speakers) | Matcha (2 speakers) — unchanged |
| English | Kokoro (54 speakers) | Kokoro (54 speakers) — unchanged |
| Hindi | 3 × Piper (pratham, rohan, priyamvada) | **pratham only** |

* Hindi remains fully usable: `rohan` / `priyamvada` requests are rendered with **pratham**
  plus age/gender shaping, or downloaded on demand.
* Everything else is byte-identical to v3.5: install-time placement (`jniLibs`), universal
  ABIs, `minSdk 23`, v1+v2+v3 signature that installs over v2.8 → v3.5.
* The whole model catalogue now lives in one machine-readable file,
  [`scripts/voice-catalog.json`](scripts/voice-catalog.json), with sizes, licences and URLs —
  and can be mirrored to a free file host with one command
  (`powershell -ExecutionPolicy Bypass -File scripts\upload-to-gofile.ps1`).

| | |
|---|---|
| **Lean release (280 MiB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.6-lean |
| Asset | `BalaSpeak-v3.6-lean-allvoices-universal.apk` — 293,482,695 B |
| SHA-256 | `38e3855cad6fd6afa88bf1f99a26a58c5204a605249b7e45a3ebfb88a67eaba2` |
| Version | 3.6 (versionCode 27) · minSdk 23 · targetSdk 36 · v1+v2+v3 · 4 ABIs |

## 🌍 v3.5 — male + female at every age, in all three languages, on every phone

| | English | বাংলা | हिन्दी |
|---|---|---|---|
| Engine | Kokoro v1.0 int8 | **Indic-Tiny → Matcha** (new) | Piper / VITS |
| Real speakers | 54 (28 English) | **2 — female + male** | 3 |
| Age voices in the picker | 31 (18 ages + 13 characters) | 18 ages | 18 ages |
| Model size | 114 + 28 MB | **36.7 + 14.8 MB** (was 114 MB) | 3 × 18 MB |

* **Bengali finally has a male voice.** `Maximilian228/Geode-TTS-Indic` packs Indic-Tiny (Rasa,
  CC-BY-4.0, CER 3.1) as a sherpa-onnx **Matcha** model with `sid 0 = female`, `sid 1 = male`,
  plus a shared Vocos vocoder — smaller than the single MMS voice it replaces.
* **Ages are the same everywhere:** baby, toddler, child, teen, young, adult, middle-aged,
  elderly, grandfather/grandmother — male **and** female at each stage (18 per language).
* **Universal APK:** `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`; `minSdk 23` (Android 6.0).
* **Phone voices are back as an option:** the picker lists the voices already installed on the
  device as `📱 …` (offline voices only) — preview them, or dub a whole video with one.
  On 32-bit/x86 phones, where the installer cannot pre-place the arm64 model libraries, this
  is what makes the app useful with **zero downloads**.
* Still one APK, still install-time placement: models travel as `lib/arm64-v8a/libvNNNN.so`,
  the package manager extracts them, first launch only links them.

| | |
|---|---|
| **Built-in (323 MB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.6-builtin |
| Asset / size | `BalaSpeak-v3.6-builtin-allvoices-universal.apk` — 338,449,450 B |
| SHA-256 | `77f203ec9d626bbd35be099e0982ef2b8bc32769609ce485c9bc2d54c3499e8f` |
| **Slim (81 MB)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.6-slim |
| Version | v3.5 features, rebuilt as 3.6 (versionCode 27) · minSdk 23 · v1+v2+v3 · installs over v2.8 → v3.6 |

> Note: models are pre-placed for **arm64** only. A 32-bit or x86 device installs and runs, uses
> the phone's voices instantly, and downloads a neural pack when it wants one — shipping the
> 400 MB of models once per ABI would make the APK 1.4 GB.

## 🎙 v3.4 — saved voices (one tap instead of searching) + the render button you could not see

**Why “Render dub” seemed to be missing:** the screen was one non-scrolling column — title,
video (210 dp), player, block navigator, block editor, lock row *and* the action bar. On a
phone that is taller than the screen, and a `Column` clips at the bottom, so the button was
pushed past the edge. It is now **pinned**: the player, the block editor and the block list
scroll inside the middle, the action bar always sits at the bottom, and the video preview
collapses with the 👁 button (which buys ~180 dp). When the button is disabled it says
*why*: “🎬 ভিডিও দিন…” / “📝 সাবটাইটেল দিন…”.

**Saved voices** — set a character once, tap it forever:

| Where | What it does |
|---|---|
| Voice picker → **⭐ Save “Amelia” for one-tap reuse** | names the character and saves it |
| Voice picker → **⭐ chips** at the top | one tap = that voice on **every** block |
| Dubber V2 header → **⭐ Voices / Change** | apply, rename, delete, or turn the lock off |
| Header → **Lock all 🔒** | re-applies the saved voice to the blocks in front of you |
| Loading the **next video / subtitle** | the saved voice is the default for all new blocks |

Stored in `balaspeak_studio_prefs` (`pref_voice_presets`, `pref_voice_preset_active`) with
`VoicePresetStore`, so it survives restarts and updates.

| | |
|---|---|
| **v3.4 built-in** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.4-builtin |
| Asset / size | `BalaSpeak-v3.4-builtin-allvoices-arm64.apk` — 340,441,514 B |
| SHA-256 | `88a55f62811b67f3d4c0468e56b2cef88db1956611f0d5bcc4770c2d191ecda4` |
| Version | 3.4 (versionCode 25) · v1+v2+v3 · installs over v2.8 → v3.3 |

## ⚡ v3.3 — nothing runs at first launch: the installer places the models

The old flow copied 414 MB into the app's folder the first time you opened it — slow, and
the step that kept failing. Now the models ship as **native libraries**:

* `scripts/prepare_builtin_assets.sh` unpacks every archive and writes each file as
  `app/src/main/jniLibs/arm64-v8a/libvNNNN.so`, plus a manifest
  `assets/tts/libmap.tsv` (`lang ⇥ relative-path ⇥ lib-name`);
* the manifest sets `android:extractNativeLibs="true"` and Gradle uses
  `jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" }`, so the
  **package manager itself** extracts all ~414 MB into `/data/app/…/lib/arm64/` while
  installing the APK;
* on first launch `materializeBundledPack()` only creates **symlinks** from
  `files/tts/<lang>/…` to those files — about 1,456 links, well under a second, no data
  copy. If a device refuses symlinks it copies from the lib dir, and if the libs were
  never extracted it streams them out of the APK — but there is no "preparing voices"
  wait any more.

Install takes a little longer (that is the point — it is the step that now does the work),
and the app opens with every voice ready.

| | |
|---|---|
| **Built-in** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.3-builtin |
| Asset | `BalaSpeak-v3.3-builtin-allvoices-arm64.apk` — 340,417,734 B (325 MiB) |
| SHA-256 | `6d5480e625c3ad7fef3203acc3e34228c1349968d994ffc98002562097bb29ae` |
| Contents | 1,455 model libs + `assets/tts/libmap.tsv` · `extractNativeLibs=true` (verified in the built APK) |
| **Slim** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.3-slim (22,454,958 B) |
| Version | 3.3 (versionCode 24) · same key as v2.8–v3.2 |

## 🩺 v3.2 — the real reason English/Hindi never worked (and the crash on टेस्ट)

**Root cause found.** `findFirst()` matched *files* only:

```kotlin
private fun findFirst(dir: File, suffix: String) =
    dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(suffix) }
```

but `espeak-ng-data` is a **directory**. So `isInstalled("en")` / `isInstalled("hi")` were
always `false`, every copy ended with *"Pack files missing after extraction"*, and the
engine was handed `dataDir = ""`. Only Bangla (which has no espeak data) ever installed —
exactly the "one voice model copied, the rest error" behaviour. Fixed with a
directory-aware `findDirNamed()` used by install-detection, `filesStatus()` and the
engine config; Kokoro/Piper now get a real `dataDir` (and a nested `dict`).

**Crash on টেস্ট.** Three hardening changes:

* every voice hot path catches `Throwable`, not `Exception` — OOM and
  `UnsatisfiedLinkError` no longer escape into a coroutine and kill the app;
* the MMS engine no longer feeds a hardcoded `"x"` tensor: it asks the model for its
  input name, and the 114 MB direct-ONNX model is excluded from auto warm-up;
* a rolling diagnostics log (`com.example.util.CrashLog`, uncaught-exception handler +
  explicit entries) is readable in **Settings → 🎙️ AI Voice Packs → লগ**.

Auto warm-up is now off (`autoWarmup = false`): loading 100–140 MB of model immediately
after writing 400+ MB was the main memory-pressure crash.

| | |
|---|---|
| **Built-in** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.2-builtin |
| Asset | `BalaSpeak-v3.2-builtin-allvoices-arm64.apk` — 433,527,759 B (414 MiB) |
| SHA-256 | `fcd3c016893970359d88532fe4958b5c351e4bd8752f533955f377a80a6e8bc8` |
| **Slim** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.2-slim (52,677,567 B, sha256 `e5ea41f5…8725e`) |
| Version | 3.2 (versionCode 23) · same key as v2.8–v3.1 |

## 🔧 v3.1 — the picker can no longer be empty, and the app explains itself

v3.0 unbundled the bzip2 step, but three things could still leave the voice list empty
or the app silent with no explanation. All three are fixed:

1. **A failed engine warm-up erased the whole cast.** `isReady()` was
   `isInstalled() && state !is Failed`; the automatic warm-up after provisioning sets
   `Failed` when a small phone runs out of memory, which removed **all 31 English
   characters** from the picker. Readiness now depends on the files only — a warm-up
   problem is shown as a warning, never as a missing voice.
2. **The list only contained *ready* languages.** Now every language the APK ships
   (`assets/tts/extracted/<lang>` or a bundled model file) is listed immediately, with a
   "⏳ মডেল কপি হচ্ছে" badge until its files land. Voices exist from the first frame.
3. **Provisioning could fail silently.** Copying now checks free storage first, reports
   `Preparing(copied, total)` progress, is single-flight per language, and can be
   restarted from the UI — including by simply tapping a voice, which now triggers the
   copy instead of doing nothing.

**Settings → 🎙️ AI Voice Packs** is now a diagnostics panel: per language it shows state,
`n ফাইল / x MB` on disk, where the files come from (bundled vs download), the exact pack
path, the missing-file list, the last error, plus **এখনই কপি করুন** (re-provision) and
**টেস্ট** (synthesise one sentence and report `✅ ms/KB` or `❌ reason`).

| | |
|---|---|
| **Built-in** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.1-builtin |
| Asset | `BalaSpeak-v3.1-builtin-allvoices-arm64.apk` — 433,527,754 B (414 MiB) |
| SHA-256 | `6d4ba93180862605825ab6a3834b62575bf9a7d3360e595ca7a17dc4593586f7` |
| **Slim** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.1-slim (52,661,195 B, sha256 `c146ccda…d0a7d`) |
| Version | 3.1 (versionCode 22) · same signing key as v2.8–v3.0 |

## 📦 v3.0 — models pre-unpacked inside the APK (no bzip2 on the phone)

v2.8/v2.9 shipped the models as `.tar.bz2` archives: on first launch the phone copied
132 MB + 3×21 MB into its private folder and then spent minutes running bzip2, which is
both slow and the most fragile step on low-storage devices. Now the archives are unpacked
**on the build machine** and the APK carries the ready-made tree:

```
assets/tts/bn/model.onnx                      (plain file, as before)
assets/tts/extracted/en/…                     Kokoro: model.int8.onnx, voices.bin,
                                              tokens.txt, lexicon-*.txt, espeak-ng-data/
assets/tts/extracted/hi/{pratham,rohan,priyamvada}/…
```

`NeuralVoiceManager.ensurePacksInstalled()` / `downloadPack()` check
`assets/tts/extracted/<lang>` first and, when it exists, just **copy** that tree into
`filesDir` — no download, no decompression, no temporary archive, so nothing can fail
half-way. The slim build has no such folder and keeps the download+bzip2 path unchanged.
`scripts/prepare_builtin_assets.sh` does the unpacking and deletes the archives, so the
APK never carries the models twice.

| | |
|---|---|
| **Built-in (all models inside)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.0-builtin |
| Asset | `BalaSpeak-v3.0-builtin-allvoices-arm64.apk` — 433,527,779 B (414 MiB) · versionCode 21 |
| SHA-256 | `d48d6950f0501c4a0a8cd041253b379b857880a0bcc6e49dbcf9e35e5787ead9` |
| Bundle | 1,456 voice files · **no `.tar.bz2` inside** (CI asserts it) |
| **Slim (packs on demand)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v3.0-slim |
| Slim asset | `BalaSpeak-v3.0-release-arm64.apk` — 52,661,185 B, sha256 `65ffcd36…a1416` |
| Storage | APK is 414 MB (models uncompressed). Budget ~1 GB free for the install plus the one-time copy. Before, the phone additionally held 294 MB of archives and needed room to unzip them — that transient step is gone |

## 🆕 v2.9 — the character voices are now selectable

v2.8 shipped the 31 English characters inside the APK, but the picker stayed empty: the voice
list was a **one-shot snapshot** taken in the ViewModel constructor (`getFriendlyVoicesList()`),
while the bundled models are unpacked **asynchronously** on first launch. v2.9 makes the list
reactive, so it fills itself in as packs become ready:

| | |
|---|---|
| **Built-in (all models inside)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v2.9-builtin |
| Asset | `BalaSpeak-v2.9-builtin-allvoices-arm64.apk` — 365,571,324 B · versionCode 20 |
| SHA-256 | `1acfb252b1ec3606659ac064868963aabd166eff878d6e8d45bde2be33344165` |
| **Slim (packs on demand)** | https://github.com/yeaminuli7/apk-revarcing/releases/tag/v2.9-slim |
| Asset | `BalaSpeak-v2.9-release-arm64.apk` (52,500,113 B, sha256 `ca67618a…e36a4`) + unminified `debug` |
| Verified | `versionName 2.9 / versionCode 20`, v1+v2+v3 signatures, both pickers contain the new empty-state text |

What changed in code: `NeuralVoiceManager.readyLangsFlow` (StateFlow derived from the pack
states) → `TextToSpeechManager.voicesFlow` → `DocumentViewModel.friendlyVoicesList`. The picker
now says *"Preparing the voices…"* while the first-launch unpack runs instead of pretending no
packs exist. Updates install straight over v2.8 — same signing key.

## 🎙️ Built-in voices APK v2.8 (all models inside, fully offline)

**Download:** https://github.com/yeaminuli7/apk-revarcing/releases/tag/v2.8-builtin

| | |
|---|---|
| Asset | `BalaSpeak-v2.8-builtin-allvoices-arm64.apk` |
| Size | 365,571,316 B (349 MiB) · versionCode 19 |
| SHA-256 | `ba829400873a40bd47334d3e2314d35ef222620519de6b29cc7217a51abe2616` |
| Signature | v1 + v2 + v3, **stable key** (see [keystore/README.md](keystore/README.md)) |
| Voices | **English 31 characters**, Bangla 6, Hindi 6 — all inside the APK |
| Engine | Neural only — the Android system TTS engine is never used |
| Built with | `-PnoMinify` (no R8) so character voices cannot be mangled |

### English character cast (v2.8)

Built from the 28 real English speakers in Kokoro v1.0 with per-voice pitch, speed and DSP
timbres — 31 selectable voices, no robotic system voice anywhere:

**Ages** — baby boy/girl, toddler boy/girl, child boy/girl, teen boy/girl, young man/woman,
adult man/woman, middle-aged man/woman, elderly man/woman, grandfather, grandmother.
**Characters** — narrator, hero, villain, **monster**, **demon**, giant, vampire, **robot**,
**alien**, **ghost**, whisper, witch, chipmunk.

Timbre effects live in `PitchTools.applyFx()`: `GROWL` (ring modulation + saturation) for
monster/demon/giant/vampire/witch/villain, `METAL` (ring mod + bit reduction) for robot/alien,
`WHISPER` (low-pass + tremolo) for ghost/whisper.

The slim equivalent (models downloaded on demand) is on the **v2.8-slim** release, which also
carries an unminified `debug` APK for troubleshooting. Install problems → **[INSTALL.md](INSTALL.md)**.

## 🔁 How the APK is built (CI)

`.github/workflows/build.yml` runs on every push to any branch:

1. JDK 21 + Android SDK (`platforms;android-36.1`, `build-tools;36.0.0`)
2. `scripts/fetch_sherpa_onnx_aar.sh` → `app/libs/sherpa-onnx-1.13.8.aar` (48 MB, not on Maven)
3. throwaway release keystore → `assembleDebug` + `assembleRelease` (R8)
4. both APKs as workflow artifacts; the signed release APK is committed to `dist/`

The build machine needs ~50 MB of Maven downloads, so the first run takes ~7 minutes.
To rebuild locally, install Android Studio (or JDK 21 + `ANDROID_HOME`) and run:

```bash
bash scripts/fetch_sherpa_onnx_aar.sh
./gradlew assembleRelease          # add -PnoMinify to skip R8 shrinking
```
