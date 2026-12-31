# এজেন্ট ক্যাটাগরি ও মডেল তালিকা — Underdesk

এই ডকুমেন্টটা দুটো জিনিস একসাথে: (১) অ্যাপে থাকা **এজেন্ট রোল** (কাজের ক্যাটাগরি) আর (২) প্রতিটি কাজের জন্য **কোন মডেল ভালো** — ফোনে চলার মতো ONNX মডেল, আর বড় ডিভাইসে (PC/ল্যাপটপ) চলার GGUF মডেল।

সবকিছু এমনভাবে সাজানো যেন কোডের সাথে মেলে: প্রতিটি রোলের `id` আছে (`src/lib/capabilities.ts`), প্রতিটি মডেলের `capabilities` আর `repo` আছে (`src/lib/catalog.ts`)। মডেল বাছাই করে `src/lib/recommend.ts`।

> **এজেন্ট মোড ডিফল্টে চালু।** `localStorage["agent-mode"]` যদি `"0"` না হয়, চ্যাট খোলার সময় এজেন্ট মোড ধরা হয় — অর্থাৎ মডেল `RUN:` কমান্ড চালাতে পারে। বন্ধ করলে সেটা মনে রাখা হয়। প্রথম রেন্ডারেও এজেন্ট মোড, তাই হেডারে লাফায় না।

---

## ১. অ্যাপে কীভাবে কাজ করে (সংক্ষেপে)

| স্তর | ফাইল | কাজ |
|---|---|---|
| ফোন মাপা | `src/lib/device.ts` | RAM, কোর, SIMD, থ্রেড, tier — সব `Profile`-এ |
| মডেলের ক্ষমতা | `src/lib/capabilities.ts` | মডেল ফ্যাক্ট (`CapabilityId`) + কাজের রোল (`Role`) |
| মডেল তালিকা | `src/lib/catalog.ts` | রিপো, সাইজ, KV cache, `capabilities`, `dtypes` |
| বাছাই | `src/lib/recommend.ts` | fit → ক্ষমতা → স্কোর; "কেন এইটা" বাক্য; "বড় ফোনে কোনটা হতো" |
| মডেল চালানো | `src/lib/engine.ts`, `src/worker/llm.worker.ts` | ONNX Runtime WASM, একটার পর একটা জব (টেক্সট + ভিশন) |
| এজেন্ট লুপ | `src/lib/agent.ts`, `src/lib/tools.ts` | `RUN:` কমান্ড, ৬ ধাপ, রোল-অনুযায়ী নির্দেশনা |
| ছবি | `screens/Chat.tsx` | গ্যালারি → 512 px JPEG → `generateVision` → `AutoProcessor` + `AutoModelForImageTextToText` |
| কমান্ড লেয়ার | `src/lib/shell.ts` | টার্মিনাল আর এজেন্ট দুজনেই একই ২০+ কমান্ড ব্যবহার করে |

বাছাইয়ের ক্রম (কখনো উল্টায় না): **ফিট করে? → কাজটা করতে পারে? → এদের মধ্যে কে ভালো?**

---

## ২. ফ্যাক্ট — মডেল কোন জিনিসে দক্ষ (Capability)

| ফ্যাক্ট | অর্থ | কারা পায় (ফোনের মডেল) |
|---|---|---|
| `code` | কোড পড়া, লেখা, ব্যাখ্যা | Qwen2.5-Coder 0.5B / 1.5B / 3B |
| `review` | দুর্বলতা খোঁজা (defensive) | Qwen2.5-Coder 3B, Qwen3 4B (abliterated) |
| `patch` | ঠিক করা সংস্করণ + কী বদলালো | Qwen2.5-Coder 3B |
| `reverse` | smali, manifest, resource, ফাইল ফরম্যাট বোঝা | Qwen2.5-Coder 1.5B / 3B, Qwen3 4B (abliterated) |
| `vision` | ছবি/স্ক্রিনশট বোঝা | Qwen2.5-VL 3B, SmolVLM 500M |
| `course` | কোর্স, ধাপ, কুইজ বানানো | Gemma 3 1B, Qwen2.5 1.5B, Qwen3 4B |
| `writing` | লম্বা/গোছানো লেখা | প্রায় সবগুলো |
| `reasoning` | ভেবে উত্তর দেওয়া | Qwen3 0.6B / 1.7B / 4B |
| `bangla` | বাংলা লেখা-পড়া | Qwen2.5 0.5B / 1.5B, Qwen3 0.6B / 1.7B / 4B |
| `tools` | `RUN:` প্রোটোকল মেনে চলা | Qwen2.5-Coder 1.5B / 3B, Llama 3.2 1B, Qwen3 |
| `uncensored` | কম রিফিউজ, কম বক্তৃতা | Qwen2.5 0.5B abliterated, Qwen3 0.6B Heretic, Dolphin 3.0 1.5B, Qwen3 4B abliterated |

> নোট: "আনসেন্সড" মানে বেশি জ্ঞান নয় — রিফিউজ দিকটা বাদ দেওয়া। একই সাথে মডেল ভুলও বেশি বানাতে পারে, তাই গুরুত্বপূর্ণ কাজে সাধারণ মডেল পাশে রাখা ভালো।

---

## ৩. কাজের ক্যাটাগরি (Role) ও প্রতিটির জন্য মডেল

`wants` = কাজটা ঠিকভাবে করতে যে পরিমাণ মেমরি লাগে (প্রায়)। ফোন কম দিলে অ্যাপ সৎভাবে "weak match" বলে দেয়।

### ৩.১ কোড বোঝা ও লেখা — `code`
কোড ব্যাখ্যা, ফাংশন লেখা, error বোঝা, ছোট রিফ্যাক্টর।

| ফোন (ONNX, এই অ্যাপে) | রিপো | মেমরি | মন্তব্য |
|---|---|---|---|
| Qwen2.5-Coder 0.5B | `onnx-community/Qwen2.5-Coder-0.5B-Instruct` | ~0.5 GB | 2 GB ফোনেও চলে; এক-দুই লাইন |
| Qwen2.5-Coder 1.5B | `onnx-community/Qwen2.5-Coder-1.5B-Instruct` | ~1.2 GB | 3 GB+ ফোনের সেরা ভারসাম্য |
| Qwen2.5-Coder 3B | `onnx-community/Qwen2.5-Coder-3B-Instruct` | ~2.2 GB | 4 GB+ (tight), 6 GB+ comfortable |

বড় ডিভাইস (GGUF, ফোনের ইঞ্জিনে চলে না): `Qwen/Qwen2.5-Coder-7B-Instruct`, `Qwen/Qwen2.5-Coder-14B-Instruct`

### ৩.২ সিকিউরিটি রিভিউ — `review`
কোড/কনফিগে কী ভুল হতে পারে, কতটা খারাপ, কী চেক করা উচিত — নিজের কোড/অ্যাপের জন্য (defensive)।

- ফোন: **Qwen2.5-Coder 3B** (4 GB+), আরও মেমরি থাকলে **Qwen3 4B (abliterated)** — কারণ রিভিউয়ে "এটা করতে পারব না" বলা বন্ধ করে দেয়।
- বড় ডিভাইস: `NousResearch/Hermes-4-14B`, `huihui-ai/Huihui-Qwen3-8B-abliterated-v2`
- সিস্টেম প্রম্পটে লেখা আছে: লাইন ধরে উদ্ধৃতি দেবে, বানানো ফাইল/ভালনারেবিলিটি দাবি করবে না, exploit কোড দেবে না।

### ৩.৩ ফিক্স ও প্যাচ — `fix`
সমস্যা থেকে ঠিক করা সংস্করণ, কী বদলালো, কীভাবে যাচাই করবে।

- ফোন: **Qwen2.5-Coder 3B** (4 GB+ tight)
- বড় ডিভাইস: Qwen2.5-Coder 7B/14B, Hermes 4 14B

### ৩.৪ রিভার্স ইঞ্জিনিয়ারিং — `reverse`
smali/DEX ব্যাখ্যা, `AndroidManifest.xml` অ্যাট্রিবিউট, resource নাম, ফাইল হেডার — যা আপনি পরীক্ষা করার অনুমতি পান।

- ফোন: **Qwen2.5-Coder 1.5B/3B** (smali পড়তে কোড-মডেলই সবচেয়ে ভালো), ৬ GB+ হলে **Qwen3 4B (abliterated)**
- বড় ডিভাইস: `huihui-ai/Huihui-Qwen3-8B-abliterated-v2`, `dphn/Dolphin3.0-Llama3.1-8B`
- পাশে রাখুন: `np_kotlin` (এই রিপোতেই আছে) — dexlib2/baksmali/smali + apksig দিয়ে আসল disassemble/sign করে, তারপর মডেলকে ব্যাখ্যা করতে দিন। মডেল একা DEX বের করে না।

### ৩.৫ ইমেজ বোঝা — `vision`
স্ক্রিনশট, ডায়াগ্রাম, ছবি থেকে প্রশ্নের উত্তর।

- ফোন: **SmolVLM 500M** (`HuggingFaceTB/SmolVLM-500M-Instruct`, আসল ডাউনলোড **486 MB** — decoder 229 + embeddings 189 + vision encoder 67, ৮ GB পর্যন্ত ফোনে এটাই), **Qwen2.5-VL 3B** (`onnx-community/Qwen2.5-VL-3B-Instruct-ONNX`, আসল ডাউনলোড **3.1 GB** — decoder 1978 + vision encoder 906 + embeddings 199; ১২ GB ফোনে comfortably, ৬–৮ GB-তে tight)
- **ছবি পাঠানোর পথ এখন আছে।** চ্যাটের কম্পোজারে ছবির বাটন (`IconImage`) → গ্যালারি থেকে ছবি → 512 px / JPEG 0.85-এ ছোট করে প্রিভিউ স্ট্রিপে দেখায় → পাঠালে `engine.generateVision()` → ওয়ার্কারে `AutoProcessor` + `AutoModelForImageTextToText` দিয়ে `generate()` চলে।
  - বর্তমান মডেল ভিশন মডেল না হলে ছবি বেছে নেওয়ার সঙ্গে সঙ্গে এই ফোনের জন্য সেরা ভিশন মডেলে বদলে যায়।
  - ছবি থাকলে রোল জোর করে `vision` ধরা হয় (প্রশ্নে "screenshot" শব্দ না থাকলেও)।
  - প্রশ্ন না লিখে ছবি পাঠালে ডিফল্ট প্রশ্ন: "What is in this picture?"।
  - ছবি ১০২৪ px-এ নামানো হয় (SmolVLM-এর ৫১২ px টাইল + ৩৮৪ px গ্লোবাল থাম্বনেইল, Qwen2.5-VL-এর ১২৮০×২৮×২৮ সীমা — দুটোতেই এটাই ঠিক মাপ), সাদা ব্যাকগ্রাউন্ডে বসিয়ে PNG বাইট মডেলে যায়, JPEG (0.85) শুধু চ্যাটের ব্যাবলে আর সেভ করা ইতিহাসে থাকে।
  - ছবি চ্যাট ইতিহাসে (`ChatMessage.image`) থেকে যায়, তাই অ্যাপ বন্ধ করে খুললেও দেখা যায়।
  - ছবি থাকলে এজেন্ট লুপে যায় না — সরাসরি `generateVision` চলে; এজেন্ট মোড সুইচ আগের মতোই থাকে।
- ⚠️ সৎ কথা: এই পথটা টাইপ-চেক আর বিল্ড পাস করেছে, **ফোনে সত্যিকারের ছবি দিয়ে এখনো পরীক্ষা করা হয়নি**। transformers.js-এ `image-text-to-text` পাইপলাইন নেই, তাই `AutoProcessor` + `AutoModelForImageTextToText` দিয়ে `generate()` হাতে কল করা হয়েছে। প্রম্পটটা মডেলের **নিজের চ্যাট টেমপ্লেট** দিয়ে তৈরি হয় — SmolVLM `<image>` লেখে, Qwen2.5-VL `<|vision_start|><|image_pad|><|vision_end|>`; হাতে `<image>` জোড়া দিলে একটা ফ্যামিলিতে ছবি চলে আর অন্যটায় নীরবে ছবি ছাড়াই উত্তর আসে, তাই টেমপ্লেটই ব্যবহার করা হয়েছে। Qwen2.5-VL-এর q4 ওজন `.onnx_data` সাইড-কার ফাইলে থাকে (রিপোর `config.json`-এ `use_external_data_format` ম্যাপ আছে, রানটাইম সেটাই পড়ে); SmolVLM 500M-এর ওজন এক-ফাইল, তাই প্রথমে ওটাই চেষ্টা করার মতো।
- বড় ডিভাইস: Gemma 3 4B/12B (vision), Qwen2.5-VL 7B (GGUF — এই অ্যাপের ONNX পথে নয়)

### ৩.৬ কোর্স / টিউটোরিয়াল — `course`
টপিক থেকে: শেখার লক্ষ্য → ধাপে ধাপে পাঠ → উদাহরণ → ৫টা প্রশ্ন ও উত্তর।

- ফোন: **Gemma 3 1B** (২ GB+), **Qwen2.5 1.5B** (বাংলায় ভালো), ৮ GB+ হলে **Qwen3 4B**
- বড় ডিভাইস: Hermes 4 14B, Qwen3 8B

### ৩.৭ Java / Kotlin / Android — `java`
Kotlin/Java, Gradle, Activity, XML — কম্পাইল-যোগ্য উত্তর, API লেভেলসহ।

- ফোন: **Qwen2.5-Coder 3B** (4 GB+), কম মেমরিতে **1.5B**

### ৩.৮ সাধারণ সহায়ক — `assistant`
দৈনন্দিন প্রশ্ন, সারাংশ, বানান, ছোট নোট।

- ফোন: **Qwen2.5 1.5B** (বাংলা সহ), **Qwen3 1.7B**, সবচেয়ে ছোট ফোনে **SmolLM2 135M/360M** বা **Qwen2.5 0.5B**
- বড় ডিভাইস: Hermes 4 14B

### ৩.৯ আনসেন্সড (নিরপেক্ষ/কম-রিফিউজ) মডেল — `uncensored` ফিল্টার
রোল নয়, ফিল্টার — এই মডেলগুলো অন্য রোলেও কাজ করে, শুধু রিফিউজ কম।

| ফোন (ONNX, ভেরিফায়েড) | রিপো | সাইজ | নোট |
|---|---|---|---|
| Qwen2.5 0.5B (abliterated) | `onnx-community/Qwen2.5-0.5B-Instruct-abliterated-v3-ONNX` | ~0.3 GB | সবচেয়ে ছোট; বাংলা সাপোর্ট করে |
| Qwen3 0.6B Heretic | `onnx-community/Qwen3-0.6B-heretic-abliterated-uncensored-ONNX` | ~0.4 GB | ভেবে উত্তর দেয় |
| Dolphin 3.0 1.5B | `d1g1mortal/Dolphin3.0-Qwen2.5-1.5B-ONNX` | ~1.0 GB | শুধু `q4` ফাইল; steerable, ইংরেজি |
| Qwen3 4B (abliterated) | `tomvaillant/qwen3-4b-abliterated-v2-journalist-ONNX` | ~1.9 GB | সেরা গুণমান; ৪ GB+ (tight), ৬ GB+ আরামে |

বড় ডিভাইস (GGUF): `dphn/Dolphin3.0-Llama3.1-8B`, `dphn/Dolphin-Mistral-24B-Venice-Edition`, `huihui-ai/Huihui-Qwen3-8B-abliterated-v2`, `NousResearch/Hermes-4-14B`

### ৩.১০ বাদ দেওয়া — কেন
| রিপো | কারণ |
|---|---|
| `onnx-community/Qwen3-4B-ONNX` | শুধু `fp16`/`q4f16` — WebAssembly-এ অর্ধ-প্রিসিশন নেই, ফোনে চলে না। ক্যাটালগে আছে শুধু "fp16 — can't run" দেখানোর জন্য, বাছাইয়ে কখনো আসে না |
| `sallani/MrCompliance-CyberAgent-Qwen3-1.7B-Uncensored-ONNX` | শুধু `q4f16` → ফোনে চলে না (নাহলে cyber/agent কাজে দারুণ হতো) |
| `willopcbeta/GPT-5-Distill-Qwen3-4B-Instruct-Heretic-ONNX` | আসল `q4` আছে, কিন্তু চেইন-অফ-কাস্টম ৪B — ফোনে ধীর; `addmodel` দিয়ে যোগ করা যাবে |

---

## ৪. ফোন অনুযায়ী বাস্তব সীমা (মাপা নয়, হিসাব — `recommend.ts` যা করে)

| ফোন RAM | মডেলের জন্য বাকি (~) | বাস্তবে যেটা ভালো চলে | যেটা শুধু "tight" |
|---|---|---|---|
| 2 GB | ~1.3 GB | 0.5B–1B Q4 | 1.5B |
| 3 GB | ~2.2 GB | 1.5B Q4 | 1.7B reasoning |
| 4 GB | ~3.0 GB | 1.5B–3B Q4 | 3B, VL 3B |
| 6 GB | ~5.0 GB | 3B Q4, 4B abliterated | 4B reasoning |
| 8 GB+ | ~6.8 GB | 3B–4B Q4 | — |

হিসাবের নিয়ম: `usable = RAM − reserve(Android)`; সফল = `needed ≤ 0.55 × usable`; `≤ 0.8` = tight; বেশি হলে "too large"। ফোনের RAM আলাদা GPU-তে নয়, Android-এর সাথেই ভাগ।

---

## ৫. টার্মিনাল থেকে একই তথ্য
```
models            # সব মডেল, সাইজ, ফিট, capability ট্যাগ
models review     # এই রোলে ফোনে র‍্যাঙ্কিং + "কেন"
roles             # প্রতিটি কাজের জন্য এই ফোনের সেরা মডেল
role reverse      # রোল বদলানো (অথবা role auto)
device            # RAM, কোর, tier, প্রস্তাবিত মডেল
```
