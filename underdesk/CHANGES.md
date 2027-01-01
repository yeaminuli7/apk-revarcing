# Underdesk — what changed

Everything below is in `mobile/` (the Android app). The web app in the root of
the project is untouched.

## 1. The app now measures the phone instead of guessing

A new file, `src/lib/device.ts`, reads what the phone can actually do and turns
it into one profile object that the rest of the app uses:

| Measurement | Source | What it controls |
| --- | --- | --- |
| Memory | `navigator.deviceMemory`, else the WebAssembly heap limit | weight format, context window, reserve |
| Cores | `navigator.hardwareConcurrency` | threads, speed expectations |
| SIMD | a tiny WebAssembly probe (compiled and validated) | whether 8-bit weights can run |
| Threads | `SharedArrayBuffer` + cross-origin isolation | whether to use more than one thread |
| Live heap | `performance.memory` | whether to unload the model before Android kills it |

From that, one of four classes is chosen and the numbers follow:

| Class | Memory | Context | Weights | Reserve for Android | Idle unload |
| --- | --- | --- | --- | --- | --- |
| Very low | ≤ 2 GB or ≤ 2 cores | 1024 tokens | 4-bit | 700 MB | 3 min |
| Low | < 4 GB | 2048 tokens | 4-bit | 850 MB | 5 min |
| Mid | < 8 GB | 4096 tokens | 8-bit | 1100 MB | 8 min |
| High | 8 GB+ | 8192 tokens | 8-bit | 1400 MB | 10 min |

Every number can be overridden in Settings, or from the terminal with `set`, and
the memory figure can be typed in by hand for phones that report the wrong one.

## 2. Optimisations for weak phones

- **Smaller first.** The model worker now tries the requested weight format,
  then every other format from smallest to largest, and stops after the first
  out-of-memory failure instead of working upwards through 1.2 GB formats.
- **The runtime files were the big cost.** The ONNX runtime ships three
  WebAssembly builds; two of them are for the graphics card (27 MB each) and this
  app never uses them. `scripts/copy-wasm.mjs` now copies only the plain
  single-threaded SIMD build, and `vite.config.ts` drops the unused ones from the
  bundle. That takes the built app from **41 MB to 15 MB**.
- **The runtime is now pointed at the right place.** The worker used to resolve
  its WebAssembly files from `src/ort/` (a 404), and the browser fell back to a
  slower build. It is now told the path from the page before anything loads.
- **No more crash loops.** The old code retried formats on failure, so a model
  that did not fit kept trying and the page ran out of memory. A missing file is
  still a soft skip; out of memory ends the attempt.
- **Memory guard.** When the heap passes 88% of its limit the model unloads
  itself and says so, instead of letting Android kill the app.
- **Prompts are trimmed before every reply**, oldest turns first, so a long
  conversation cannot overflow the context window on a small phone.
- **Idle unload** frees the model after a few minutes of no use.
- **`kvMbPer1k` per model** means the memory estimate includes the conversation,
  not just the weights.

## 3. The UI was rebuilt

New files: `src/components/ui.tsx` (buttons, sheets, sliders, switches, fit
bars, confirm dialogs, spinners), `src/components/icons.tsx` (30 inline SVG
icons — nothing is fetched), `src/lib/markdown.tsx` (a dependency-free markdown
renderer for replies, with a thinking-block panel), `src/lib/format.ts`,
`src/lib/theme.ts`.

`src/styles/app.css` is now a single design system: one palette of named
colours, two sets of values (light and dark), a text-size switch, and shared
classes (`.card`, `.btn`, `.field`, `.chip`, `.tabbar`, `.bubble-*`, `.sheet`…).
Every screen reads the names, so dark mode is a change of values and nothing
else.

- **Chat**: suggestion chips, a streaming bubble with tokens/second and
  first-token time, a stop button, markdown rendering, a collapsible thinking
  panel, copy buttons, a model picker sheet, and a warning when the chosen model
  is too large for this phone.
- **Models**: a device card at the top, search and kind filters, a "fits my
  phone" filter, per-model weight format, a fit bar with a plain-language
  verdict, download progress, custom repositories, remembered facts, and a
  confirmation before downloading something that will not fit.
- **Files**: folder browser with crumbs, search, new folder/file, upload from
  the phone, per-row menus, and view/edit sheets.
- **Terminal**: the same command set, restyled, with a quick-command strip,
  history with the arrow keys, Ctrl+C to stop, and new commands (`device`,
  `settings`, `set`, `theme`, `addmodel`, `unload`).
- **Settings**: sections for this phone, the model, appearance, storage and
  about; everything the engine uses is here, including a live memory read-out.

## 4. Smaller things

- `index.html`: proper title, description, theme colour, and a first-paint style
  so the app does not flash white.
- `vite.config.ts`: `base: "./"`, the Android preview host is allowed, and the
  unused runtime builds are dropped.
- `README.md`: rewritten, including the phone classes and what each measurement
  changes.

---

# Second pass — the Code agent

## What was added

- **`src/screens/Code.tsx`** — a new **Code** tab. You describe a task, the agent
  works through it, and each step shows what it wrote and what the tool
  returned. Six steps maximum.
- **`src/lib/agent.ts`** — the loop: one turn per step, every action in a turn
  runs in order, and the loop is bounded.
- **`src/lib/tools.ts`** — seven tools: `ls`, `read`, `write`, `mkdir`, `find`,
  `du`, `rm`. All of them work on the app's own folder and nothing else.
  (Superseded in section 3: the agent now runs whole command lines instead.)

## Three bugs found by measuring, not by reading

Each of these was found by running a real model through the loop and watching it
fail. The fixes are the only parts of this code that were not guessable.

1. **JSON tool calls never worked.** A 360M model given a JSON instruction
   produced valid JSON roughly never; given a one-line `TOOL: name key=value`
   instruction it produced a valid action four times in five. The protocol
   changed, and the parser follows it.
2. **Placeholders are copied literally.** `path=<path>` in the instructions made
   the model emit `TOOL: create folder<folder_name> …`. Concrete examples only.
3. **The `done` example was the bug.** Shown as an example, the model copied it
   and reported success having done nothing. It is now named in the tool list but
   never shown, and the app counts the tools that actually ran before it will
   accept a finish.

Two more came out of the same runs:

4. **History has to stay short.** Replaying four exchanges made the model
   recite the guide's examples forever. One exchange works. `KEEP_STEPS` is 1.
5. **The loop detector counts every attempt, not consecutive ones.** A stuck
   model cycles — read, write, read, write — so consecutive counting missed it.

## What was fixed in the existing app

- Four model repositories had been removed from Hugging Face and returned 404,
  so those downloads failed: `TinyLlama-1.1B`, `SmolLM2-1.7B`, `Qwen2.5-3B`,
  `gemma-2-2b`. Replaced with live ones: `TinyLlama-1.1B-Chat-v1.0-ONNX`,
  `HuggingFaceTB/SmolLM2-1.7B-Instruct`, `Qwen3-4B-ONNX`, `gemma-3-1b-it-ONNX`.
- `Phi-3.5-mini` was dropped. Its repository publishes only a `q4f16` file, which
  this build of the engine cannot request, so the download could never succeed.
- `Models` now shows a format only when the repository actually publishes it, and
  a format chosen in Settings is ignored when the model does not have it.

## What is not here, and why

- **No uncensored or abliterated models.** Not added, not searched for.
- **No image generation.** The engine (`transformers.js 4.3.2`) has no
  text-to-image pipeline — no `AutoModelForTextToImage`, `UNet`, `VAE` or
  `Scheduler` exists in the bundle — and a phone's processor could not run one at
  a usable speed even if it did.
- **No device access.** The agent cannot read the phone's other folders, contacts,
  messages, photos or other apps. Every command runs inside the app's own folder.

## 3. Every model is an agent, and every command is available

Two things were wrong with the first agent, and both are fixed.

**The agent was only on the Code tab.** Now any model can work in agent mode.
Chat has a terminal button in its header: turn it on and the model stops
answering in prose and starts doing the job — creating files, editing them,
running commands — with each step shown as a card above the input. The choice is
remembered, so it stays on until it is turned off.

**The agent had a fixed list of seven tools.** That was the real problem. A tool
list is a language the model has to learn, and a small model learns it badly: it
copies the example, invents arguments, and reports success without doing
anything. The agent now speaks the same language as the Terminal. An action is a
whole command line:

```
RUN: mkdir notes
RUN: write notes/todo.txt buy milk
RUN: ls notes
RUN: cat notes/todo.txt
RUN: du notes
RUN: find report
```

`src/lib/tools.ts` no longer implements anything. It parses the line, hands the
words to `run()` in `src/lib/shell.ts` — the same function the Terminal calls —
and captures what comes back. So the agent can do everything the Terminal can:
`pwd`, `ls`, `cd`, `cat`, `mkdir`, `touch`, `write`, `rm`, `mv`, `cp`, `du`,
`find`, `echo`, `help`, `models`, `device`, `settings`, `set`, `theme`,
`remember`, `notes`, `forget`.

Five commands are withheld, and only because they act on the agent itself:
`ask` (would start a second reply inside the first), `use` and `addmodel`
(would swap or download a model mid-task), `unload` (would free the model that
is running) and `stop` (would stop itself). Everything that touches files or the
phone's settings is available.

The folder the agent is in is carried from one step to the next, so `cd` works
the way it does in the Terminal instead of being reset every step.

The safety boundary did not move. Commands still run against the app's own
folder through `src/lib/files.ts`, never the phone's storage, and the loop is
still bounded at six steps with a stop after the same action is attempted three
times.

### What was measured

- All eighteen Terminal commands were run in the browser against the new
  backend: `mkdir`, `write` (including `>>` to append), `ls`, `ls -l`, `cat`,
  `du`, `find`, `cd`, `pwd`, `touch`, `mv`, `cp`, `rm`, `rm -r`, `help`. Every
  one returned the right output, and the files it created were visible on the
  Files screen.
- The reply parser was tested against eleven cases, including quoted arguments,
  `run:` in lower case, a dash before the line, and the five withheld commands.
  All pass.
- A model could not be downloaded in this sandbox to run a full agent task: the
  browser's renderer is killed at about 1.2 GB of memory and the machine has
  2 GB. That is a limit of the test machine, not of the app — the same download
  on a phone with 3 GB or more is the normal path. The command layer the agent
  calls was tested directly instead, which is the part that changed.

---

# Third pass — models as agents, by job

Everything below is in `mobile/`. The web app in the root is untouched.

## 1. A model is now a set of facts, not just a size

`src/lib/capabilities.ts` (new) holds two lists:

- **`CapabilityId`** — what a model is good at: `code`, `review`, `patch`,
  `reverse`, `vision`, `course`, `writing`, `reasoning`, `bangla`, `tools`,
  `uncensored`. Written by hand next to each entry in `catalog.ts`, because no
  measurement on a phone can tell you whether a 1.7B model is better at smali
  than at Python.
- **`Role`** — a job the person picks: `assistant`, `code`, `review`, `fix`,
  `reverse`, `vision`, `course`, `java`, plus `auto` which reads the question and
  picks the job itself (`guessRole`). Each role carries a system prompt for
  chat, an extra paragraph for the agent guide, the capabilities it needs in
  priority order, and the memory it wants before it is worth attempting.

`src/lib/recommend.ts` (new) joins them. For the phone in hand and the role that
was picked it answers "which model actually does this job here":

1. **Does it fit?** `phoneFit` uses the device profile's budget.
2. **Can it do the job?** `verdictFor`: the first capability a role lists
   defines the job; a model without it is `weak` however well it fits.
3. **Which is best among those?** A score, then ranking.

It also produces the sentence that says *why* (`explain`), and `wantedFor`: what
would be good on this job that this phone cannot hold, so the screen can say "a
6 GB phone would manage X" instead of silently offering the weak option.

## 2. The catalog was rebuilt around real ONNX repositories

20 models, each checked against the repository before it was added (exists,
public, ships a format this engine can read):

- **Uncensored / abliterated**: Qwen2.5 0.5B abliterated-v3, Qwen3 0.6B Heretic,
  Dolphin 3.0 1.5B (`d1g1mortal/Dolphin3.0-Qwen2.5-1.5B-ONNX`), Qwen3 4B
  abliterated (`tomvaillant/qwen3-4b-abliterated-v2-journalist-ONNX`, real `q4`
  at 1.9 GB).
- **Coding**: Qwen2.5-Coder 0.5B / 1.5B / 3B. The 3B one is the first coding
  model in the list that is useful for whole files.
- **Vision** (new kind): SmolVLM 500M, Qwen2.5-VL 3B.
- **Kept**: SmolLM2 135M/360M/1.7B, Qwen2.5 0.5B/1.5B, Qwen3 0.6B/1.7B/4B,
  Llama 3.2 1B, Gemma 3 1B, TinyLlama 1.1B (id typo `tinylama` fixed).

### Two `fp16` traps, fixed

The transformers.js dtype table maps `q8` to the suffix `_quantized` and `q4` to
`_q4`, but there is no suffix for plain `fp32`, so a repository that publishes
neither would download `model.onnx` and fail late. Separately, `fp16` cannot run
in the WebAssembly build at all. Three repositories only publish `fp16`/`q4f16`:

- `onnx-community/Qwen3-4B-ONNX` — kept in the catalog marked plainly
  "needs fp16, cannot run on a phone", because the app currently *suggests* it
  as the top model and then fails at load.
- `sallani/MrCompliance-CyberAgent-Qwen3-1.7B-Uncensored-ONNX` — left out.
- `willopcbeta/GPT-5-Distill-Qwen3-4B-Instruct-Heretic-ONNX` — left out (4B).

`engine.resolved()` and the worker's `dtypeChain()` no longer pick or fall back to
`fp16`; the worker's `SIZE_ORDER` is `q4, q8, fp32`.

## 3. Every model can be an agent — and the role changes its instruction

- **Chat** has a role bar under the header. Tap it, pick a job; the choice is
  saved in `settings.role`. `auto` reads the message and picks.
- When the phone has a better model for the chosen job than the one in use, the
  bar says so and offers a one-tap switch. When the current model is a weak
  match for the job, it says that instead.
- `agent.ts` and `tools.ts` take a `Role`: the guide gets the role's paragraph
  (for review: "quote the exact line, do not invent, never produce exploit
  code"), and the task turn gets the role's purpose.
- The **Code** tab runs as `role: "code"` whatever Chat is set to.

## 4. Agent reliability fixes found by testing the parser directly

- `write >> notes/todo.txt text` (the form the agent guide shows) **never
  worked**: the shell only accepted `write notes/todo.txt >> text`. Both are now
  accepted through one pure `writeArgs()` function, with a test.
- `tokenize` kept the `"` on the next word when a quote was unbalanced
  (`write x.txt "hello world` → argument `"hello`). A quote now only starts a
  quoted word at the beginning of a word; `don't` survives, `"hello world` splits.
- `cleanLine` / `parseCall` now recover `**RUN:** x`, `` `RUN: x` ``, `Run - x`,
  `ACTION: x`, a shell prompt in front, and a trailing `.`.
- The terminal `unload` now says the files are still saved, so nobody thinks a
  model has to be downloaded again.
- **A model added by hand could not be used from Chat.** `addmodel org/repo`
  saved it, `models` listed it, and then Chat looked it up in the shipped list
  only and showed "No model chosen". `resolveModel()` now finds a shipped id, a
  repository id, or a `custom:org/repo` key, and the Code tab's downloaded-models
  list strips the dtype from the end instead of splitting on the first colon
  (which broke on the `custom:` prefix).
- New terminal commands: `roles`, `role <id|auto>`, and `models <role>` (ranking
  with reasons). `models` now prints capability tags and, for an fp16-only repo,
  "needs fp16 — cannot run on a phone" instead of a misleading "too-large".

## 5. The screen

`Models.tsx`: capability badges with tooltips, a "Good for: …" line per model
computed for *this* phone, filters built from the catalog plus "Fits my phone",
"Coding", "Uncensored", and a "Best for each job here" block on the device card
(one row per role, with the reason). `Settings` has a **The job** section for the
default role.

## 6. What is verified, and what is not

- `tsc --noEmit` and `npm run build` pass. `dist` is 15 MB including the 13.6 MB
  runtime; the two 27 MB WebGPU builds are still dropped.
- The recommender was run against simulated 2/3/4/6/8/12 GB profiles and the
  parser against the line shapes above. Two ranking bugs were found that way and
  fixed: `best`/`good` were being sorted ahead of fit (so a tight 1.5B beat an
  easy 0.5B on a 2 GB phone), and the 0.5B coder was rated `good` for a security
  review because it shared the word "code".
- **Not verified on a device**: no phone was available in this sandbox, and a
  model cannot be downloaded here (the bundle's renderer is memory-limited). The
  vision entries were listed and sized correctly at this point; the engine
  gained an image path in the fourth pass (below).
- New hand-written tags are a judgement, not a benchmark. `done` is still the
  weak point: the loop detector and the "you have not written anything yet"
  guard remain the only things stopping a model from claiming work it did not do.

# Fourth pass — pictures, and agent mode by default

## 1. A picture can now be sent to a vision model

The third pass listed the two image models but the engine could not send an
image to anything: `pipeline("text-generation")` has no image input. The
transformers.js build in this app has no `image-text-to-text` pipeline either, so
the vision path was written by hand, using the two exported pieces it does have:

- `AutoProcessor.from_pretrained(repo)` — the processor that turns a picture and
  a question into the tensors the model expects (`Idefics3Processor` for
  SmolVLM, `Qwen2VLProcessor` for Qwen2.5-VL).
- `AutoModelForImageTextToText.from_pretrained(repo, { dtype, device: "wasm" })`
  — the model itself, with `generate()` called directly.

Threading: `llm.worker.ts` gained `load(..., vision)` and a `generateVision`
message; `engine.ts` gained `generateVision({ model, prompt, image, onToken,
signal })` (the picture as PNG bytes) with the same queue, abort and progress
contract as `generate`. Inside the worker the bytes are read with
`RawImage.fromBlob`, which the main thread's canvas has already prepared — the
worker never has to decode an image itself.

The prompt is rendered with the model's **own chat template**, not a guessed
marker. That turned out to matter: SmolVLM's template writes the picture as
`<image>`, while Qwen2.5-VL's writes
`<|im_start|>user\n<|vision_start|><|image_pad|><|vision_end|><|im_end|>` —
so appending `<image>` by hand works for one family and silently answers
without a picture for the other. `renderImagePrompt()` sends the message as a
content list (`[{type:"text"}, {type:"image"}]`), which is the shape both
templates are written for, and falls back to `<image>` only if the template
rejects it.

On the screen (`Chat.tsx`): an image button next to the attach row opens a
hidden `<input type="file" accept="image/*">`. `prepareImage()` scales the
picture to 1024 px on its long side for a vision model (512 px otherwise),
fills a white background so a transparent PNG does not turn black, draws it to a
canvas, and produces two things from it: PNG bytes for the model, and a JPEG at
0.85 for the chat bubble and the saved history. 1024 px is the size the models
want — SmolVLM splits the image into 512 px tiles plus one 384 px global
thumbnail, and Qwen2.5-VL caps itself at 1280 × 28 × 28 pixels. The preview is a
thumbnail strip above the input with a remove button, and the user bubble shows
the picture.

Smaller pieces of the same work:

- If the current model is not a vision model, picking a picture switches to the
  best vision model that fits this phone (`suggestModel(findRole("vision"), …)`),
  and says so if none fits.
- A picture with no typed question defaults to "What is in this picture?".
- The role is forced to `vision` whenever a picture is attached
  (`roleForMessage()` in `capabilities.ts`) — otherwise "what does this error
  dialog say" was read as a code question and sent to the code prompt.
- `ChatMessage` can carry the picture (`image?: string`) so it is still there
  after the app is reopened; the last 4 turns of history are replayed to text.

### Catalog corrections — from the repositories themselves

- `onnx-community/SmolVLM-500M-Instruct` is not a repository. Corrected to
  `HuggingFaceTB/SmolVLM-500M-Instruct`. Its q4 files are single files, no
  side-cars: decoder 229 MB, embeddings 189 MB, vision encoder 67 MB = **486 MB
  at q4** (543 MB at q8).
- `onnx-community/Qwen2.5-VL-3B-Instruct` corrected to
  `onnx-community/Qwen2.5-VL-3B-Instruct-ONNX`. Its q4 weights are larger than
  the parameter count suggests, because the vision encoder is published in a
  different precision: decoder 1,978 MB + vision encoder 906 MB + embeddings
  199 MB = **3,083 MB at q4** (5,106 MB at q8). Its `config.json` records this
  as `transformers.js_config.use_external_data_format`, which is also what the
  runtime uses to fetch the `.onnx_data` side-cars.
- Both vision entries therefore declare their measured sizes in the catalog
  (`weightsMb`), because the parameter-based estimate was wrong by 2–4× for
  them. With the real numbers SmolVLM 500M is the image model on every phone up
  to 8 GB, and Qwen2.5-VL 3B only becomes the comfortable choice at 12 GB.

### The chat template files, as fetched

- SmolVLM: renders `[{"type":"text"},{"type":"image"}]` as the text followed by
  `<image>`, and adds `Assistant:` when `add_generation_prompt` is set. Its
  processor (`Idefics3Processor`) expands that one `<image>` into the
  `<fake_token_around_image><global-img>…` prompt, so one image gives one
  `<image>` plus one `<global-img>` block — which is what `processor(text,
  [image])` expects.
- Qwen2.5-VL: renders the same content list as
  `<|vision_start|><|image_pad|><|vision_end|>`; `Qwen2VLProcessor` replaces
  every `<|image_pad|>` with as many pads as the image's grid needs.

## 2. Agent mode is now the default

`localStorage["agent-mode"]` was read only as `=== "1"`, so a fresh install
started in plain chat. It is now read as `!== "0"`: the app opens in agent mode,
and turning it off is remembered. The first render is agent mode too, so there
is no flash of the plain-chat header before the saved value is read.

## 3. What is still not verified

- The vision path is type-checked and built, not run. No phone and no model
  download were possible in the sandbox, so the first real picture on a device
  is the first real test.
- Qwen2.5-VL's `.onnx_data` side-cars are fetched by the runtime from the
  repository's `transformers.js_config.use_external_data_format` map, which was
  read and is correct (q4: 1 decoder chunk, 1 encoder chunk, 1 embeddings
  chunk). It has still not been seen loading on a phone, and it is 3.1 GB, so
  SmolVLM 500M (486 MB, single files) is the one to try first.
- The role name shown in the composer while a picture is attached is forced to
  `vision`, but the rest of the agent/chat switch is unchanged: a picture is
  answered by `generateVision` directly, not through the agent loop.

# Fifth pass — the release APK

## 1. Release, not debug

The app now builds as a **release** APK: signed, `android:debuggable=false`,
`versionName 1.1` (`versionCode 2`).

- `mobile/keystore/underdesk-release.jks` — the app's own upload key (alias
  `underdesk`, password in `keystore/password.txt`). It is dedicated to this app,
  so every build signs with the same certificate and installs over the previous
  version. The release build reads it from `signingConfigs.release` in
  `android/app/build.gradle`; the password can be overridden with the
  `UNDERDESK_STORE_PASSWORD` / `UNDERDESK_KEY_PASSWORD` /
  `UNDERDESK_KEY_ALIAS` environment variables.
- `minifyEnabled false` on purpose. R8 breaks Capacitor's reflection-based
  bridge and plugin loader, and that kind of breakage only shows up on a
  device. The web bundle is already minified by Vite, which is where the size
  is (the 13.6 MB wasm is the bulk of the 7.6 MB APK's compressed size).
- `minSdk 26` is what Capacitor 9 declares, so AGP signs with **v2/v3** and
  omits the v1 JAR signature. That is correct for Android 8+; the old "must have
  v1" rule only applies to minSdk < 24.

## 2. The APK is built on GitHub Actions

This sandbox has no Java, no Android SDK, and `dl.google.com` / Maven Central
are not reachable — so the APK cannot be compiled here. GitHub's runners have
the SDK, so `.github/workflows/build-underdesk-release.yml` does it:

1. Node 24 (Capacitor CLI 9 declares `engines.node >= 24`; on Node 22 `cap sync`
   refuses to run), JDK 21, Android SDK platform 37 + build-tools.
2. `npm ci --ignore-scripts`, `npm run build` (tsc + vite, ONNX runtime copied
   into `public/ort`), `npx cap sync android`.
3. `./gradlew assembleRelease` — **release only**. The workflow never calls
   `assembleDebug`, `installDebug` or `build`.
4. Verification before publishing: `apksigner verify` (v2 scheme, signer DN
   `CN=Underdesk`), `aapt2 dump badging` (package `com.underdesk.app`,
   `versionName 1.1`), and a check that `android:debuggable` is absent/false.
5. Uploads `Underdesk-1.1-release.apk` + `SHA256SUMS.txt` to the release tag
   **`v1.1-underdesk`** and as a workflow artifact.

The release: <https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.1-underdesk>
(7.3 MB APK).

## 3. What is in the APK

Everything from the previous four passes: agent mode on by default, the
per-job agent roles (`code`, `review`, `fix`, `reverse`, `vision`, `course`,
`java`), the 20-model ONNX catalog with per-phone recommendations, and the
picture path for SmolVLM 500M / Qwen2.5-VL 3B. The web assets are inside the
APK (`assets/public/`), and the WebAssembly ONNX runtime is bundled, so after
the first model download the app runs offline.

## 4. What is still not verified

- The APK has not been installed on a phone here: this sandbox has no emulator
  and no device. What *was* checked is what CI can check — signature, package,
  version, not-debuggable, and that the release build completes.
- Vision still has not seen a real picture (see the fourth pass).
- If an older Underdesk signed with a different key is installed, it has to be
  uninstalled first; Android refuses to update across signing keys.

---

# Sixth pass — what the first install on a real phone found

The release APK was installed on an 8 GB Android phone and used. Four problems
showed up that no build check could catch. All four are fixed here, and the
version is now **1.2** (versionCode 3).

## 1. The "Assistant" chip turned the whole screen black

Opening the role list crashed the app. `capabilities.ts` defines

```ts
export const PICKABLE_ROLES = ROLES.filter((r) => r.id !== "auto");
```

so `"auto"` is **not** in `PICKABLE_ROLES`, but the role sheet in `Chat.tsx`
built its list with

```ts
[PICKABLE_ROLES.find((r) => r.id === "auto")!, ...PICKABLE_ROLES]
```

The first entry was therefore `undefined`, and the very next `.map((r) => r.id)`
threw `TypeError: Cannot read properties of undefined (reading 'id')`. An
unhandled render error unmounts the whole React tree, which is a black screen
with nothing to tap. The list now starts from `findRole("auto")`.

A second line of defence was added as well: `components/ErrorBoundary.tsx`
wraps each tab, so any future render error shows a readable message and a
"Try again" button (and switching tab clears it) instead of a black screen.

## 2. The chat home screen said too much

The home screen was four blocks of explanation above the suggestions. It is now
just the heading and the suggestion rows: the "Everything stays on this phone"
paragraph, the amber agent-mode notice and the "fits comfortably at Q4 weights"
line are gone. (Agent mode is still a button in the header, with its state in the
dot and the label.)

## 3. "Use" on a model did nothing

On the Models screen, the suggested model and the per-job "best for each job"
rows only remembered a choice — `saveModelId` — with no check that the model was
actually on the phone and no visible change. On a fresh install, with nothing
downloaded, tapping "Use" did nothing anyone could see, and the chat still said
"No model chosen".

Now each of those rows says which state it is in:

| State | What the row says | What the button does |
| --- | --- | --- |
| Not downloaded | "Not on this phone yet · 412 MB to download" | **Download** — starts the download (or asks first if the model is too large) |
| Downloaded | "Already on this phone" | **Use** — makes it the model in use |
| In use | "Ready and in use" | **In use** |
| Downloading | "Downloading… 42%" | disabled |

Related fixes on the same path:

- The chat model picker listed all 20 catalog models and let any of them be
  chosen. Choosing one that had not been downloaded closed the sheet and changed
  nothing visible. It now lists what is on the phone, and lists the rest under
  "Not on this phone" pointing at the Models screen.
- The "X is the better pick for this job" link in the chat header also switched
  to undownloaded models. It now checks first and goes to the Models screen.
- **Errors on a fresh chat were invisible.** The error/notice block lived inside
  the non-empty branch of the message list, so on an empty chat — exactly when
  "Choose a model first" is shown — nothing was drawn. It is now rendered under
  both branches.
- **"Loading the model… 0%" could stay forever.** Nothing read the engine's
  error state, so a failed load left the progress bar up with no explanation.
  The engine's error is now shown in the chat.
- `Code.tsx` parsed `downloaded-models` with the wrong default (`"{}"` for a
  list), so its "Nothing downloaded yet" hint never appeared, and its picker
  resolved ids without the hand-added model list.

## 4. The status bar was drawn over the app

`index.html` asks for `viewport-fit=cover`, which makes the page responsible for
keeping its content clear of the status bar and the camera cutout. Only the
bottom of the tab bar was padded (`safe-bottom`); `.safe-top` existed in the CSS
but was never used, so every screen's header ran under the clock and the battery.

- `App.tsx` now pads the main area with `safe-top`.
- `capacitor.config.ts` asks the SystemBars plugin for `insetsHandling: "css"`
  and `initialViewportFitValueHint: "cover"`. In `css` mode the plugin publishes
  `--safe-area-inset-top/right/bottom/left` on `documentElement`; the padding
  rules read that variable first and fall back to `env(safe-area-inset-*)`, so it
  works whether or not the phone's WebView reports the insets itself.

## 5. What is verified

- `npx tsc --noEmit` clean, `npm run build` succeeds (46 modules).
- The crash was reproduced in isolation (`undefined` → `.id` TypeError) and the
  replacement list was run against the real `capabilities.ts`/`recommend.ts`:
  `auto, assistant, code, review, fix, reverse, vision, course, java` — nine
  entries, none undefined.
- The suggested model per role on an 8 GB (high tier) phone was checked the same
  way: Qwen3 1.7B for assistant, Qwen2.5 Coder 3B for code/review/fix/reverse,
  SmolVLM 500M for vision, Qwen2.5 1.5B for course.
- Not verified here: the APK on a device (no emulator in this sandbox). The safe
  area in particular needs a real install to confirm.

## 6. The build

Release: <https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.2-underdesk>
— `Underdesk-1.2-release.apk`, 7,635,943 bytes, versionCode 3, signed with the
same upload key as 1.1. CI green on run `52976429458`; the workflow's own
checks (`apksigner verify`, `aapt2 dump badging`, no `android:debuggable`)
passed before it published.

---

# Seventh pass — the second install on the phone

Three more problems came back from the phone, and each one had a concrete cause
in the code rather than a guess. The version is now **1.3** (versionCode 4).

## 1. A coding model crashed the app while it was loading

The person downloaded a code model, pressed it, and the app closed during
"Loading the model… 0%".

Two numbers in the catalog were wrong, in opposite directions:

- **The weights were estimated, not measured.** `sizeMb()` computed
  `params × bytes-per-weight`. For the Qwen2/Qwen3 repositories that is off by
  a factor of two to three: `onnx-community/Qwen2.5-Coder-3B-Instruct` publishes
  a 1,098 MB `model_q4.onnx` **plus** a 2,093 MB `model_q4.onnx_data` file, so
  its 4-bit download is 3.2 GB, not the 1.6 GB the estimate gave. Every qwen2 /
  qwen3 model with an external-data file was under-counted the same way.
- **The memory check used the wrong figure.** `neededMb()` was
  weights + KV cache + 150 MB — that is the model *once loaded*. Loading peaks
  far higher: the weight bytes are held as a buffer, then the ORT runtime builds
  its own session from them, and both exist at once. The peak is about twice the
  weights. A model reported as "fits comfortably" on an 8 GB phone was therefore
  killed by Android at the start of loading: an out-of-memory kill in a WebView
  shows nothing, it just closes.

What changed:

- `device.ts` has `peakNeededMb()` (2 × weights + KV + 150 MB) and
  `catalog.ts`'s `neededMb()` now uses it, so every fit decision — the card, the
  suggestion, the role bar — is made against the peak.
- The real sizes were read from each repository's `onnx/` folder and written
  into `weightsMb` for the models where the estimate is wrong (SmolLM2 135M/360M,
  Qwen2.5 0.5B/1.5B, the uncensored 0.5B/0.6B/1.5B/4B, Qwen2.5-Coder
  0.5B/1.5B/3B, Qwen3 0.6B/1.7B, Llama-3.2-1B).
- `engine.ts` has `memoryVerdict()`, checked before a model is **loaded for
  use**: if it does not fit, the load is refused with a sentence naming the two
  numbers, instead of starting and letting the WebView die. Downloading is still
  allowed (`load(..., { downloadOnly: true })`) because the files are worth
  keeping; it is only *running* that is refused.

On an 8 GB phone the honest list is now: Qwen2.5-Coder-3B (peak ≈ 7.0 GB) and
Qwen2.5-VL-3B (≈ 6.8 GB) are too large, Qwen2.5-Coder-1.5B and Qwen3-1.7B are a
tight fit, and Qwen2.5 1.5B is the suggested assistant.

## 2. The uncensored models would not download

Three separate reasons, all fixed:

- **Dolphin 3.0 names its graph differently.** `d1g1mortal/Dolphin3.0-Qwen2.5-1.5B-ONNX`
  publishes exactly one file: `onnx/decoder_model_merged_q4.onnx`.
  transformers.js looks for `onnx/model_q4.onnx` for a decoder-only model, so the
  request was a 404 every time. `ModelInfo` now has `modelFile` and the worker
  passes it to transformers.js as `model_file_name`.
- **A model the phone cannot run could not be downloaded at all.** The "Too
  large for this phone" confirm was the path for those, and the profile also
  blocked the download in `engine.ts`. Downloading is now allowed for them, the
  dialog says plainly that it can be downloaded but will be refused when used,
  and the card says the same thing.
- **The Heretic build has no chat template in `tokenizer_config.json`.** Its
  template lives in a separate `chat_template.jinja` file, which the
  text-generation pipeline never reads, so `apply_chat_template()` throws
  *"tokenizer.chat_template is not set"* the first time a message is sent. The
  worker now falls back to ChatML (which every Qwen-family model here uses) and
  finishes the assistant turn by hand, and only on that fallback path so a real
  Gemma/Llama template is never touched.

And the error message was unhelpful: a failed load always ended as *"That model
isn't available for a phone processor"*, whether the phone was out of memory or
the file had not downloaded. The worker now keeps both reasons apart and reports
the actual one — "the download did not finish …" versus "this repository has no
weight file this engine can load".

## 3. What is verified

- `npx tsc --noEmit` clean, `npm run build` succeeds (46 modules).
- The fit table was recomputed from the real sizes: on 8 GB, 19 of 20 models are
  classified, with Qwen2.5-Coder-3B (peak 6,984 MB) and Qwen2.5-VL-3B
  (6,836 MB) refused and Qwen3-4B refused for the old reason (fp16 only).
- The repo layouts behind the download fixes were read from the Hugging Face API
  (`/api/models/<repo>/tree/main/onnx`), not assumed.
- Not verified here: the APK on a device (no emulator in this sandbox).

---

# Eighth pass — the download that would not stay downloaded (1.4)

The phone showed two things after 1.3: the download finished, then started
again from 0%, again and again, and after all that the app could still say
*"The model isn't on this phone yet. Download it from the Models screen while
you have a connection."* Both came from the same place — a download that was
never checked.

## 1. Why the download looped

`load()` in the worker tried the weight formats in turn: the one asked for,
then the rest of `q4, q8, fp32`, on the theory that a repository might not
publish the first one. Only an out-of-memory error stopped that chain. Every
*other* failure — a dropped connection, a truncated body, a bad cache entry —
fell through to the next format, and each format is another multi-hundred-MB
download. One flaky connection therefore meant: q4 downloads, fails, q8
downloads, fails, fp32 downloads, fails.

Worse, the failure was invisible: `isMissingFile()` matched `failed to fetch`,
`Unexpected token` and `invalid response`, so a transfer that had simply been
cut off was read as "this repository does not publish this format" — a reason
to start the next download.

And the download itself could throw everything away: transformers.js reads a
file into one buffer and stores it in the cache only after the last byte, so a
~2 GB weight file peaks at ~4 GB. On a small phone that allocation fails *after*
the download had finished, nothing is cached, and the next attempt downloads the
same file again.

What changed:

- **One file at a time, streamed into the cache.** `downloadFiles()` asks
  `ModelRegistry.get_files()` which files the format needs and fetches each one
  with `fetch()`, piping the body straight into
  `cache.put(url, new Response(stream))`. Memory holds one chunk, not the
  whole file, and the Cache API only commits the entry when the stream ends — a
  half-downloaded file can no longer look like a whole one. The cache key is the
  file's URL, which is the key transformers.js looks it up under, so the engine
  then loads from the phone with no network involved.
- **A finished file stays finished.** Each file is cached as it completes, so
  retrying a model continues with whatever is still missing.
- **Only a real 404 moves to the next format.** `isMissingFile()` now matches
  only a genuine 404 / "Could not locate file", and a fetch that was
  interrupted is reported as exactly that ("The download did not finish … the
  files already on the phone are kept") instead of silently starting another
  download.
- **The load fallback is limited to what is on the phone.** After the download,
  only the format just fetched plus smaller formats already in the cache are
  tried. Losing to a bigger format would otherwise re-download gigabytes again.
- **A stop button.** The card's button becomes *Stop downloading* during a
  transfer; it aborts the request on the wire, keeps every file that already
  arrived, and marks the model as not finished.
- **One progress bar for all the files.** The percentage covers every file in
  the model, and the line under the bar names the file currently arriving.

## 2. Why it still said "not on this phone yet"

The Models screen records finished downloads in `localStorage` under
`${model.id}:${dtype}`, where `dtype` was the format it *asked* the worker for.
The worker can end up on a different one (a repository that publishes only one
format), so a completed download could be recorded under a name the check never
looks for — `Chat.tsx` asks whether any key starts with `${id}:`. The download
was done, and the app still said it was not there.

- The worker now reports the format it actually loaded, and the Models screen
  records that one.
- "Is this model here?" is answered by the worker from the cache itself
  (`ModelRegistry.is_cached_files`), not from the localStorage list. The list is
  a shortcut, not the truth: `Chat.tsx` only refuses to send when the files
  really are absent.
- `friendly()` no longer turns a *404* into "download it from the Models
  screen" — a repository with no loadable weight file is not something another
  download will fix. A damaged or incomplete file now says which it is, and
  what to do about it.

## 3. GGUF

The engine is transformers.js on ONNX Runtime WebAssembly; it can only load
ONNX graphs. A GGUF file needs llama.cpp or ONNX Runtime GenAI, neither of
which is in this app or can be dropped in without a native library — so GGUF
files cannot be downloaded *or* run here, uncensored or not. The same models
are available in ONNX form, which is what the catalog lists.

## 4. What is verified

- `npx tsc --noEmit` clean, `npm run build` succeeds (46 modules, worker chunk
  560 kB).
- The file list the download depends on (`onnx/model_q4.onnx`, `_data` shards,
  `config.json`, tokenizer files) is the one `ModelRegistry.get_files` returns,
  which is also the list transformers.js loads from — so the cache keys match
  by construction.
- Not verified here: the APK on a device (no emulator in this sandbox); the
  download loop is reasoned from the source and the sizes read from the
  Hugging Face API.

---

# Ninth pass — a download that survives, and three more uncensored models (1.5)

A 1–3 GB model on a phone connection gets cut off: the phone sleeps, the person
walks out of Wi-Fi, the app is closed. Until now the work was lost — the next
attempt began at byte 0, and the cache held nothing at all until the very last
byte. That was the "download restarts from the beginning" complaint, and it is
the one that matters most for the uncensored models, which run 1.5–2.3 GB.

## 1. Resuming, at the level of bytes

- **A file is fetched in 16 MB slices.** Every slice that arrives whole is
  stored in `transformers-cache` under `url#0`, `url#1`, … and the size of the
  file is recorded beside it (`url#meta`). The cache is the phone's own storage:
  it is not cleared when the app closes, the phone restarts or days pass. Only
  *Delete every downloaded model* removes it.
- **A slice is stored only when its length is exactly right.** A connection that
  dies inside a slice leaves nothing behind, so a resume can never stitch a
  short read into a file and call it whole.
- **Asking again continues.** `fetchResumable()` checks each slice in turn: the
  ones already there are skipped, and the first missing one is requested with
  `Range: bytes=…`. Each slice is retried five times with a short back-off
  before the download is reported as interrupted.
- **Once the last slice is in, the pieces are joined** into the single entry the
  engine reads (`transformers-cache`, key = the file's URL) and the pieces are
  deleted to give the space back. The engine then loads with no network at all.
- **Servers that ignore `Range`** fall back to one streamed download, which still
  cannot leave a half file in the cache because the entry commits only at the end.
- The Models screen asks the worker, when it opens, how much of each paused
  download is on the phone and shows **"Continue (62% done)"** on the button plus
  a line explaining that those bytes will not be fetched twice. That number is
  read from the cache alone, with no network.

## 2. An audit of the rest of the app

- **`contextFor()` counted against the steady-state size.** `neededMb` uses the
  loading peak (≈ 2× the weights) but the context window was chosen as if only
  the loaded size mattered, so a long context could push the peak over the line
  and get the app killed. It now reserves the same 2× the weights.
- **`if (!simd) budget.dtype = "q8"` was backwards.** A WebView without SIMD runs
  the quantised kernels several times slower; the old line made those phones
  load the *larger* file. It is `q4` now, the smallest.
- **The fp16-only Qwen3 4B entry is gone.** No phone can run fp16 under
  WebAssembly, so the entry could only ever download ~3 GB and fail. The
  abliterated Qwen3 4B (real q4 files) stays.
- **`checkFiles` asked Hugging Face for a file list per model.** Opening the
  Models screen therefore sent a request for every model, and an offline phone
  claimed nothing was on it. It reads the phone's cache now (the file list the
  download writes is the manifest), and only falls back to the library's own
  lookup for a model downloaded by an older version, once, not for a list.
- **The "better pick for this job" button in Chat** trusted the remembered list
  alone; it now checks the cache before saying a model is not on the phone.
- A card for a model whose repository ships fp16 only already explained itself
  in 1.3; that path is now unreachable for the shipped catalog.

## 3. Three more uncensored models

Checked against each repository before being added (file list, `config.json`
and the chat template):

| model | repo | format | size | fit on 8 GB |
|---|---|---|---|---|
| Qwen2.5 1.5B (abliterated) | `onnx-community/Qwen2.5-1.5B-abliterated-ONNX` | q4 / q8 | 815 / 603 MB | easy |
| Gemma 3 270M (uncensored coder) | `onnx-community/Gemma3-Prompt.Coder.it.Uncensored-270m-ONNX` | q4 / q8 | 801 / 417 MB | easy |
| Qwen3 1.7B CyberAgent (uncensored) | `sallani/MrCompliance-CyberAgent-Qwen3-1.7B-Uncensored-ONNX` | q4 (6 shards) | 2,322 MB | too large |

Rejected after checking: `acidsound/LFM2.5-2.6B-Uncensored-ONNX` and the
`bobber` Qwen3.5 vision repos (their `model_type`s need runtime paths that are
not confirmed in 4.3.2), `litod-ai` 8B/12B (too large for any phone here),
`acidsound` LFM2.5 (6 shards, `lfm2` arch unverified). The fork was checked
against the installed runtime: `qwen3`, `qwen2`, `gemma3_text` are all in
`MODEL_TYPE_MAPPING`.

## 4. What is verified

- `npx tsc --noEmit` clean, `npm run build` succeeds (46 modules, worker chunk
  565 kB).
- The slice loop was simulated against a fake Cache and a server that drops
  after 20 of 40 bytes: the retry fetched exactly 1 slice, not the whole file.
- The fit table was recomputed with the new context rule (8 GB phone, usable
  6,792 MB): 16 of 22 models easy or tight, Qwen3 1.7B and above too large.
- The new repositories were read from the Hugging Face API (tree, `config.json`,
  `transformers.js_config.use_external_data_format`) and the chunk count for
  MrCompliance's 6-shard q4 was checked against `getExternalDataChunkNames`.
- Not verified here: the APK on a device, and the app inside an emulator — this
  sandbox has neither. The Android `Cache` API is a WebView implementation
  detail; if the phone's cache refuses the pieces, the download falls back to a
  plain streamed transfer with an error rather than a silent loop.

---

# Tenth pass — the error message that lied (1.6)

The screenshot from the phone showed the Models screen itself with a red alert
under the Download button:

> The model isn't on this phone yet. Download it from the Models screen while
> you have a connection.

On the Models screen. With the Download button right below it. That message is
the one from `friendly()`, and it means the app has *no idea* what went wrong.

## 1. Why it said the wrong thing

`friendly()` is the rewriter that turns raw runtime errors into sentences for
the person. Its catch-all is:

```ts
if (/fetch|network|Failed to load/i.test(text)) return "The model isn't on this phone yet. …";
```

Everything the worker throws passes through it — **including errors that had
already been written in plain words**. A failed download says *"The download
did not finish (Failed to fetch https://huggingface.co/… status 502)…"*. It
contains the word `fetch`, so the rewriter replaced it with the sentence about
downloading the model from the Models screen — advice that is absurd when the
person is looking at the download they just tapped, and that hides the real
cause (a 502 from the server, a VPN in the way, no route at all).

What changed:

- `load()` no longer passes its own errors through `friendly()`; they are
  already written for the person, so they are forwarded as they are.
- `friendly()` keeps a list of its own messages (`isOurOwnMessage`) and leaves
  them alone, so a double pass can never rewrite them again.
- The top-level handler only rewrites errors from `generate`/`generateVision`
  (those really do come out of the runtime raw: *"Failed to fetch … Session run
  failed"*). A `load` error is posted as written.

## 2. The connection the screenshot came from

The status bar showed a VPN and 0.43 KB/s. A slow link through a VPN is exactly
where the probe that ran before the download could fail:

- **`inspect()` used HEAD alone.** Many VPNs, proxies and captive portals answer
  HEAD with a redirect, an error, or no length at all — and the old code threw
  "Failed to fetch (status …)" before a single byte was fetched, which
  `friendly()` then turned into "not on this phone yet". It now falls back to a
  one-byte GET and reads the total from `Content-Range: bytes 0-0/123456`, and
  both probes carry a 30-second timeout so a dying connection cannot hang the
  screen.
- **A server that ignores `Range`** (answering 200 with the whole file) used to
  produce a type error on a middle slice. It is now accepted on the first slice
  and, on any later slice, reported as: *"This connection cannot resume a
  download (the server answered 200 instead of a byte range). Try a different
  network or turn the VPN off."*
- **A captive portal's page is no longer saved as a model.** An answer of
  `text/html` or `text/plain` on the streaming path is refused, with what to do
  about it (open the browser, sign in to the network, turn the VPN off). Before,
  the page would be cached as `model_q4.onnx`.
- **Each slice fetch now has a 90-second timeout** and six attempts with
  back-off (600 ms, 1.2 s, 1.8 s … capped at 6 s), so a 0.4 KB/s link gives up
  on one dead request instead of hanging on it forever.
- **After a failed download the card re-measures what did arrive**, so it can
  offer "Continue (12% done)" rather than looking like nothing happened.

## 3. What is verified

- `npx tsc --noEmit` clean, `npm run build` succeeds.
- The error path was simulated with the four real messages: before, three of
  them came out as "The model isn't on this phone yet"; after, all four are
  shown as written.
- Not verified here: the APK on a device (no emulator in this sandbox), and a
  real VPN. The three network cases are reasoned from the code and from what the
  screenshot shows (VPN on, 0.43 KB/s, the "not on this phone yet" alert).

---

# Eleventh pass — progress you can see (1.7)

Every problem in 1.6 was about messages. This one is about a 2 GB download that
starts with nothing on screen for a long time.

- **The bar moved only when a whole 16 MB piece was saved.** The pieces were
  added in 1.5 to make a download resumable; the cost is that a piece is not
  written until all 16 MB arrived. On a slow link (0.4 KB/s in the screenshot)
  that is hours of a bar sitting at 0%. `fetchSlice` now reads the body in
  chunks and reports bytes as they arrive — every 256 KB — so the percentage
  climbs from the first second.
- **The slice reader now bounds itself.** It writes into an array of exactly
  the declared size: a short body is an error, a body longer than declared is
  cut at the declared size. Before, the whole body was read first and its
  length trusted afterwards.
- **"Download complete — loading the model into memory…".** After the last
  piece the runtime still has to build its session from the file on disk, which
  takes a while on a phone and used to show as a progress bar frozen at 100%.
  The worker now posts a `stage` message as soon as the transfer is done, and
  the card says what is happening.

## Verified

- `npx tsc --noEmit` clean, `npm run build` succeeds.
- The slice reader was checked on three bodies: exact, short (refused, 16 of 20
  bytes) and over-long (truncated to 20 bytes, last byte from the second chunk).
- Not verified on a device: no emulator here.

---

# Twelfth pass — the engine could never start (1.8)

The error on the phone was not a download problem. It read:

> The download did not finish (no available backend found. ERR: [wasm] TypeError:
> Failed to fetch dynamically imported module:
> https://localhost/ort/ort-wasm-simd-threaded.asyncify.mjs)

Two separate faults sat behind that one red box.

- **The runtime file the engine asks for was never in the app.** The copy of
  `onnxruntime-web` bundled inside transformers.js 4.3.2 hardcodes
  `ort-wasm-simd-threaded.asyncify.mjs` as the factory it imports.
  `scripts/copy-wasm.mjs` copied only the plain build
  (`ort-wasm-simd-threaded.{mjs,wasm}`) and deliberately left `.asyncify` out to
  save 25.6 MB. So the WebView requested a file that did not exist inside the
  APK, the backend never registered, and every model — downloaded or not — failed
  with "no available backend found". This has been true of every build so far.
- **A directory was handed to a runtime that wanted two filenames.**
  `env.backends.onnx.wasm.wasmPaths` was set to a string (`https://localhost/ort/`),
  which leaves the runtime to resolve the factory itself — and its bundled
  logic picks the asyncify name. It is now set to an object naming both files
  outright, at the worker's module top level and again in the `configure`
  handler, so the choice is explicit and the names are the ones the app ships.
- **`isInterrupted()` swallowed the failure.** Its regex matches
  `failed to fetch`, which matched the runtime's
  `Failed to fetch dynamically imported module`, so an engine that never started
  was reported as a download that had not finished. A new `isRuntimeFailure()`
  is checked first and says the engine could not start, with what to do about
  it; `isOurOwnMessage()` keeps that text out of `friendly()`'s `/fetch/` rule.
- **The build can no longer publish this.** The verify step now fails if
  `assets/public/ort/ort-wasm-simd-threaded.{mjs,wasm}` is missing from the APK,
  and fails if the bundled worker does not pin those two names.

## Verified

- The plain pair was booted in Node with the exact `wasmPaths` object the worker
  now sets: the runtime initialised and reached model parsing
  ("Failed to load model because protobuf parsing failed" on a dummy buffer),
  which is the expected end of a successful start.
- Error classification checked on six real strings: the ORT asyncify failure and
  "WebAssembly backend initializing failed due to timeout" route to the new
  runtime message; "TypeError: Failed to fetch" and "The operation was aborted"
  stay interrupted; a 404 and out-of-memory stay on their own paths.
- `friendly()` leaves the new runtime message verbatim.
- `npx tsc --noEmit` clean, `npm run build` succeeds, and the built worker bundle
  contains both pinned filenames.
- The APK-check shell block was syntax-checked (`bash -n`) locally.
- **Not verified on a device**: no emulator here, and the release CDN is not
  reachable from the sandbox, so the APK was not re-downloaded and inspected.
- Size note: the plain build is 13.6 MB; the asyncify build (25.6 MB) is left
  out on purpose. The worker pins the plain pair, so it is never requested.
