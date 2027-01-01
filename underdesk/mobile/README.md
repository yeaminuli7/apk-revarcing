# Underdesk for Android

An offline Android app with five tools in one place:

- **Chat**: runs small AI models on the phone's own processor. After a model is
  downloaded once, chats work with no internet connection. A **role** bar picks
  the job — Assistant, Code, Security review, Fix & patch, Reverse engineering,
  Images, Course builder, Java / Kotlin — and each role changes the instruction
  the model is given and points at the model that suits it best here. With
  "Let the app choose" the role follows the wording of the question.
- **Code**: an agent that runs commands to finish a task you
  describe. It works inside the app's own folder, one action at a time.
- **Models**: picks the right weights for *this* phone and shows how much memory
  each model will need before you download it. Every model carries the jobs it is
  good at, and the device card shows the best model for each job on this phone.
- **Files**: a file manager for Underdesk's folder on the phone. Create, rename,
  copy, delete, edit text, search, and add files from the phone's storage.
- **Terminal**: a command line for the files and the assistant (`ls`, `cd`,
  `cat`, `write`, `cp`, `mv`, `rm`, `find`, `ask`, `remember`, `models`,
  `device`, `settings`, and more). Type `help` for the full list.

## It adjusts itself to the phone

Every setting the model needs is derived from what the phone can actually give,
so the same build behaves sensibly on a 2 GB handset and on an 8 GB one:

| What it measures | Where from | What it changes |
| --- | --- | --- |
| Memory | `navigator.deviceMemory`, else the WebAssembly memory limit | weight format, context window, reserve |
| Cores | `navigator.hardwareConcurrency` | thread count, speed expectations |
| SIMD | a compiled WebAssembly probe | whether 8-bit weights will run at all |
| Threads | `SharedArrayBuffer` + cross-origin isolation | whether more than one thread is used |
| Live heap | `performance.memory` | whether to unload the model before Android kills it |

The phone class decides the starting numbers:

| Class | Memory | Context | Weights | Reserve for Android |
| --- | --- | --- | --- | --- |
| Very low | ≤ 2 GB or ≤ 2 cores | 1024 tokens | 4-bit | 700 MB |
| Low | < 4 GB | 2048 tokens | 4-bit | 850 MB |
| Mid | < 8 GB | 4096 tokens | 8-bit | 1100 MB |
| High | 8 GB and up | 8192 tokens | 8-bit | 1400 MB |

A model that would not fit is labelled in the list before you spend the
download, and the app warns once before loading something too large. Every
number here can also be overridden in **Settings**, or from the terminal with
`set`, and the memory figure can be typed in by hand for phones that report the
wrong one.

## Build the APK

You need Node.js 24 (for the Capacitor CLI), JDK 21, and the Android SDK
(platform 37, build-tools 37.0.0).

    npm install
    npm run build                  # web bundle into dist/
    npx cap sync android           # copy the bundle into the Android project
    cd android && ./gradlew assembleDebug

## Release build

The app is released, not debugged: `assembleRelease`, signed with the app's own
key (`keystore/underdesk-release.jks`), `android:debuggable=false`,
`versionName 1.8` (versionCode 9).

The build runs on GitHub Actions — `.github/workflows/build-underdesk-release.yml`
— because that is where the Android SDK is. It never runs `assembleDebug`,
verifies the result before publishing (`apksigner verify`, `aapt2 dump badging`,
"no `android:debuggable`"), and publishes the APK to the release tag
`v1.8-underdesk`:

<https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.8-underdesk>

Earlier builds are at `v1.2-underdesk` and `v1.1-underdesk`.

To build it yourself:

```bash
cd mobile
npm ci --ignore-scripts
npm run build            # tsc + vite + ONNX runtime into public/ort
npx cap sync android     # copies the web bundle and plugin list
cd android && ./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

`npm run apk` still runs `assembleDebug` for local testing; that build is never
published.

`npm run build` copies the ONNX runtime into `public/ort`: exactly
`ort-wasm-simd-threaded.mjs` and `ort-wasm-simd-threaded.wasm`, the plain
single-threaded SIMD build (13.6 MB). The worker pins those two filenames in
`env.backends.onnx.wasm.wasmPaths` before anything is loaded — leaving it unset
makes the bundled runtime reach for `…asyncify.mjs`, which is not in the APK,
and every model then fails with "no available backend found". The asyncify build
is a further 25.6 MB and is only used by the WebGPU path this app never takes,
so it is left out; the copy script fails the build if the two plain files are
missing, and the release workflow fails if they are not inside the APK.

## Use it on a phone

1. Install the APK and allow installs from this source when Android asks.
2. Open **Models** and download the suggested model while on Wi-Fi.
3. Go back to **Chat**. Everything after that works offline.

Smaller models answer faster and need less memory. On phones with 2 GB of memory
the suggested model is SmolLM2 360M at 4-bit; on larger phones the app offers
Qwen3 0.6B and up.

**Chat opens in agent mode.** The switch is in the Chat header; the model can run
the shell commands in `src/lib/shell.ts` against the app's own folder. Turning it
off gives plain chat, and the choice is remembered.

**Pictures.** The image button in the composer opens the gallery, shrinks the
picture to 1024 px on its long side, and sends it to a vision model
(`AutoProcessor` + `AutoModelForImageTextToText`, called by hand in the worker
because transformers.js has no image pipeline for this; the prompt is rendered
with the model's own chat template so each family gets its own image marker). If
the current model is not a vision model, picking a picture switches to the best
vision model that fits the phone. With the real download sizes measured from the
repositories (SmolVLM 486 MB q4, Qwen2.5-VL 3.1 GB q4) that is SmolVLM 500M on
every phone up to 8 GB and Qwen2.5-VL 3B at 12 GB. The best vision model per
phone is decided by the same recommender as everything else, so there is no
second list to keep in step.

## Roles and model choice

Two new files carry this, and neither touches the engine, so both can be tested
on their own:

| File | What it does |
| --- | --- |
| `src/lib/capabilities.ts` | What a model is good at (`code`, `review`, `patch`, `reverse`, `vision`, `course`, `writing`, `reasoning`, `bangla`, `tools`, `uncensored`), the roles, and `guessRole` for "auto" |
| `src/lib/recommend.ts` | For this phone and a role: what fits, what can do the job, which is best, why, and what a bigger phone would manage |

The rules, in order: **does it fit** (the device budget decides) → **can it do
the job** (the role's first capability is the defining one; without it the model
is a weak match however well it fits) → **which is best among those** (a score
that counts coverage, fit, kind preference and size).

`src/lib/catalog.ts` holds the 20 shipped models, each one checked against its
repository: public, and publishing a weight format this engine can run (`q4`,
`q8`, `fp32`). A repository that only ships `fp16` or `q4f16` cannot run in the
WebAssembly build; `onnx-community/Qwen3-4B-ONNX` is in the list only so the app
can say so out loud, and the recommender never picks it.

`docs` for the full category-by-category list with repository names:
`../AGENT-CATEGORIES.md`.

## Layout

| Path | What it does |
| --- | --- |
| `src/worker/llm.worker.ts` | Runs the model off the main thread (ONNX Runtime, WebAssembly) |
| `src/lib/engine.ts` | Queues requests to the worker, streams replies (text and pictures), guards memory |
| `src/lib/device.ts` | Measures the phone and decides the starting numbers |
| `src/lib/capabilities.ts` | Model capabilities, the roles, and picking a role from a question (`roleForMessage` forces `vision` when a picture is attached) |
| `src/lib/recommend.ts` | Ranking and explaining the best model for this phone and role |
| `src/lib/catalog.ts` | The models offered in the app, and what each one needs |
| `src/lib/agent.ts` | The agent loop: one command per step, bounded and checked |
| `src/lib/tools.ts` | How the agent's `RUN:` lines are read and handed to the shell |
| `src/lib/shell.ts` | Terminal commands |
| `src/lib/files.ts` | File storage: Capacitor Filesystem on the phone, IndexedDB in a browser |
| `src/lib/markdown.tsx` | Renders replies: headings, lists, tables, code, quotes |
| `src/components/ui.tsx` | Shared controls: buttons, sheets, sliders, switches, fit bars |
| `src/components/icons.tsx` | Icons as inline SVG, so nothing is fetched |
| `scripts/copy-wasm.mjs` | Copies the runtime files into `public/ort` so nothing is fetched at start-up |

## Limits

- Models run on the phone's processor, so speed depends on the phone. Expect a
  few words a second on low-end phones, faster on high-end ones.
- The agent is deliberately small. It works inside the app's own folder and
  nothing else: not the phone's other folders, not contacts, messages or other
  apps. Every action is limited to the tools listed in `src/lib/tools.ts`.
- **Image models are listed but not wired up yet.** `SmolVLM 500M` and
  `Qwen2.5-VL 3B` are in the Models screen with correct sizes and fit bars, but
  the engine still calls `pipeline("text-generation")`, which takes text only.
  Sending a picture needs an `image-text-to-text` path and an upload control.
- The capabilities are hand-written, not benchmarked. They are a reasonable
  statement of what each model is trained for, not a measurement on this phone.
- A small model follows instructions loosely. The agent stops after six steps,
  stops when it repeats an action three times, and only reports success for work
  that actually ran — the app checks, rather than trusting the model's claim.
- There is no image generation. The engine this app uses (`transformers.js`)
  has no text-to-image pipeline at all, and a phone's processor could not run one
  at a usable speed even if it did.
- Files are kept in the app's own folder. Android doesn't let an app write
  freely to every folder without extra permission.
- This phone app is standalone. It doesn't use the accounts, the database or the
  web server from the main Underdesk project.
