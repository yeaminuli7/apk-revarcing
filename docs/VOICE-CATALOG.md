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
