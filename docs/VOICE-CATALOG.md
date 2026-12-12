# Where the voice models live (and how to mirror them)

The APK never needs a server: the **built-in** build carries every model, the **lean** build
carries one model per language, and anything else is a normal in-app download. This page is
about keeping your **own** copy of those files — on gofile, Dropbox, Drive, anywhere —
so you can rebuild or re-install months later.

## The whole list

| Language | File | Size | Where it comes from | Licence |
|---|---|---|---|---|
| engine | `sherpa-onnx-1.13.8.aar` | ~48 MB | k2-fsa/sherpa-onnx releases | Apache-2.0 |
| English | `kokoro-int8-multi-lang-v1_0.tar.bz2` | ~150 MB | k2-fsa/sherpa-onnx releases | Apache-2.0 |
| Bengali | `bn/model.onnx` | 36,729,033 B | HF `Maximilian228/Geode-TTS-Indic` | CC-BY-4.0 (Rasa / Indic-Tiny) |
| Bengali | `bn/tokens.txt` | 504 B | same | CC-BY-4.0 |
| Bengali | `vocos.int8.onnx` | 14,836,355 B | same | MIT (Vocos) |
| Hindi | `vits-piper-hi_IN-pratham-medium-int8.tar.bz2` | ~18 MB | k2-fsa/sherpa-onnx releases | Piper voice licence |
| Hindi | `vits-piper-hi_IN-rohan-medium-int8.tar.bz2` | ~18 MB | same | Piper voice licence |
| Hindi | `vits-piper-hi_IN-priyamvada-medium-int8.tar.bz2` | ~18 MB | same | Piper voice licence |

The machine-readable version is **`scripts/voice-catalog.json`** — the same data the upload
scripts read, so the two can never drift apart.

## Mirroring to gofile

I cannot upload from the build sandbox (its network only reaches GitHub and PyPI), so the
upload is a one-command job on your PC:

```
powershell -ExecutionPolicy Bypass -File scripts\upload-to-gofile.ps1
```

or on macOS/Linux/Git Bash:

```
bash scripts/upload-to-gofile.sh
```

Both scripts download every file in `voice-catalog.json` (~250 MB total), upload one file at a
time to `upload.gofile.io/uploadfile` into a single folder (the first upload creates a guest
account + folder, the returned `folderId` and `guestToken` are reused for the rest), and print:

* the **folder link** (`https://gofile.io/d/…`) — share this one,
* `gofile-links.txt` — per-file links, in the same order as the catalog.

Useful switches (PowerShell):

```
-FolderId "<uuid>"            upload into a folder you already have
-Token    "<token>"           use your own gofile account instead of a guest
-OnlyFiles "bn-model.onnx"    upload just some files (comma separated names)
-OutDir   "D:\models"          keep the downloaded files somewhere permanent
```

Uploading a 150 MB English tarball over a home connection takes a while; the script keeps
finished files in `%TEMP%\balaspeak-models`, so re-running it resumes where it stopped.

Paste the folder link into `scripts/voice-catalog.json` →

```json
"sources": { "gofile": "https://gofile.io/d/XXXXXX" }
```

⚠️ gofile deletes free files after ~10 days without a download. Keep the GitHub release
assets (or your own Drive) as the permanent copy; gofile is the convenient mirror.

## Which models come with which build

| Build | Bundled | Downloads at runtime |
|---|---|---|
| `builtin` (v3.6, 338,449,450 B) | en Kokoro · bn Matcha · hi ×3 | nothing |
| `lean` (v3.6) | en Kokoro · bn Matcha · hi pratham — **739 model libs, 293,482,695 B** | hi rohan/priyamvada (36 MB) if you want those exact speakers |
| `slim` | none | each language pack, ~52–150 MB |
| phone voices (📱) | — | nothing, uses the installed TTS engine |

In the lean build the missing Hindi speakers fall back to `pratham` with age/gender shaping,
so nothing ever goes silent — and `Settings → AI Voice Packs` downloads the full pack when
you want the real ones.

## The GitHub mirror (models-v1)

CI downloads every file in the catalog and publishes it as a release asset, so the models can be
grabbed without Hugging Face or the sherpa-onnx release pages:

```
GET https://github.com/yeaminuli7/apk-revarcing/releases/download/models-v1/<file>
```

| File | Bytes | SHA-256 |
|---|---|---|
| bn-model.onnx | 36,729,033 | 1dc70a2d782f449c5523c10524e384f462286bd0509e5ff07a92f7d0353cecf4 |
| bn-tokens.txt | 504 | e1c004919d3e0da9ab82cb4e170168b7b86011399c0557a8745b95bf1dd2527a |
| vocos.int8.onnx | 14,836,355 | a13cedf2e04dc58a2745a58f275bf575489d64233e8ad39ef31dc86d483f35cc |
| vits-piper-hi_IN-pratham-medium-int8.tar.bz2 | 20,987,965 | 20f568c56207c13b9a0d9478aec8b7d1449122e618aeebc7211f6abc942b58b7 |
| vits-piper-hi_IN-rohan-medium-int8.tar.bz2 | 21,064,499 | b306822fe16516d3c882e070a7205d781524bd9e8f2d121c3da3e504afe20e05 |
| vits-piper-hi_IN-priyamvada-medium-int8.tar.bz2 | 21,097,319 | 2997c7bbc211e524af83dfdffe7712942f10bd76c079a526af2e09d1f36a92f2 |
| kokoro-int8-multi-lang-v1_0.tar.bz2 | 132,353,410 | 72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653 |
| sherpa-onnx-1.13.8.aar | 50,129,134 | 633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96 |

`model-links.txt` on that release repeats this table with full URLs.

## How the app finds a URL

`app/src/main/assets/tts/model-sources.json`:

```json
{
  "base": "https://github.com/yeaminuli7/apk-revarcing/releases/download/models-v1/",
  "files": {
    "tts/bn/model.onnx": "https://.../bn-model.onnx",
    "tts/en/kokoro-int8-multi-lang-v1_0.tar.bz2": "https://.../kokoro-int8-multi-lang-v1_0.tar.bz2"
  }
}
```

* `files[key]` wins; `key` is the destination path the app uses (`tts/<lang>/...`).
* Otherwise `base` + the original file name is used.
* Otherwise the URL that used to be hard-coded is the last resort.

In the app: **Settings -> AI Voice Packs -> the link button** edits exactly this JSON
(stored in SharedPreferences; the default button restores the shipped file). When you mirror the
models to your own gofile folder, paste the individual file links there - a folder link alone is
not enough, because gofile serves downloads from per-file pages.

## ZIP packs (voice-packs-v1)

Release: https://github.com/yeaminuli7/apk-revarcing/releases/tag/voice-packs-v1

The `.tar.bz2` sources are unpacked once by CI, flattened to the app's own layout
(`tts/<lang>/...`) and recompressed with **deflate level 6** — a phone unpacks a zip in
seconds, while bzip2 keeps every core busy for 20-40 s on the English pack.

| ZIP | Contents | Voices | Roles | Bytes |
|---|---|---|---|---|
| `VoicePack-1-Bengali.zip` | `tts/bn/` Matcha + tokens + Vocos | 2 (1 F / 1 M) | 18 | 43,976,825 |
| `VoicePack-2-Hindi.zip` | `tts/hi/{pratham,rohan,priyamvada}/` | 3 (1 F / 2 M) | 18 | 67,329,634 |
| `VoicePack-3-English.zip` | `tts/en/` Kokoro v1.0 int8 + espeak data | 54 (15 F / 13 M English) | 31 | 132,963,530 |

Every pack also carries `README.txt` (Bengali + English: what is inside, how many female/male
speakers, licence, install steps) and `pack.json` (the same as data).

Single-model ZIPs: `Model-bn-matcha.zip` (33,231,058), `Model-bn-vocab.zip` (415),
`Model-bn-vocos.zip` (10,743,669), `Model-hi-pratham.zip` (22,388,127),
`Model-hi-rohan.zip` (22,422,511), `Model-hi-priyamvada.zip` (22,508,468),
`Model-en-kokoro.zip` (132,958,344).

SHA-256 for every ZIP is in `voice-packs.md` on the release, and `voice-packs.json` is the
machine-readable manifest.

Rebuild them any time: `gh workflow run pack-models.yml` (or push a commit containing `[packs]`),
or locally `python3 scripts/build_voice_packs.py --models-dir <models> --out-dir <out>`.
