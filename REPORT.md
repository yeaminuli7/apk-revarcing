# BalaSpeak — বিশ্লেষণ ও রিলিজ প্রস্তুতি প্রতিবেদন (v1.0.1)

তারিখ: 2026-12-24 · সোর্স: gofile.io/d/OcZCdE3N (md5 `73097c2ffce88f350f4273a091141681`)

---

## ১. মূল সোর্স কী ছিল

BalaSpeak একটি Android অ্যাপ (Kotlin + Jetpack Compose, package `com.example`,
applicationId `com.aistudio.balaspeak.ytwqzn`) — ভিডিও ডাবিং, সাবটাইটেল অনুবাদ,
ভয়েস-ওভার ও অডিও-ভিডিও সিঙ্ক। প্রাথমিকভাবে যা পাওয়া গিয়েছিল:

- **ডাবিং পাইপলাইন**: সাবটাইটেল → TTS → সিগন্যাল প্রসেসিং (silence-trim,
  WSOLA time-stretch, ওভারল্যাপ-মিক্স) → ফাইনাল WAV
- **সার্ভিস**: `DubbingForegroundService`, Gemini/Groq দিয়ে অনুবাদ ও ট্রান্সক্রিপশন
- **ভয়েস**: ২টি ইঞ্জিন একসাথে চলত — ফোনের নিজস্ব TTS (`SystemTts`) এবং ডাউনলোডযোগ্য
  neural প্যাক (sherpa-onnx kokoro/piper, ONNX Matcha+Vocos — `tts/neural/` + ভয়েস-প্যাক সিস্টেম)
- **ভাষা**: ~১৮টি, English default নয় (Bangla/Hindi প্রথম)
- **কোডে ডিবাগ**: `util/CrashLog.kt` (ফাইলে লগ লেখা), বহু জায়গায় `android.util.Log`,
  CI-তে debug APK + বিল্ড-এরর রিপোর্ট কমিট
- **ভারসাম্যহীনতা**: ২টি টেমপ্লেট টেস্ট, `LAST-BUILD-ERROR.txt`, ইনস্টলার-স্ক্রিপ্টের
  মতো অপ্রয়োজনীয় ফাইল

---

## ২. কোন কোন কাজ হয়েছে (সংক্ষেপে)

| # | কাজ | অবস্থা |
|---|-----|--------|
| ১ | অপ্রয়োজনীয় ফাইল মুছে ফেলা (১০টি: টেমপ্লেট টেস্ট, গ্রিটিং পিএনজি, androidTest ট্রি, LAST-BUILD-ERROR.txt ইত্যাদি) | ✅ সম্পন্ন |
| ২ | English default + অন্য সব ভাষা রাখা (৪০–৫০+ ভাষার তালিকা) | ✅ সম্পন্ন |
| ৩ | ডিপোতে সরানো বিশ্লেষণ: ১৯টি মডেল-ডাউনলোড URL + SHA-256 যাচাই (HTTP 200) | ✅ সম্পন্ন (তথ্য এখন ঐচ্ছিক, নিচে §৫) |
| ৪ | **সিস্টেম TTS ছাড়া অন্য কিছু নয়** — সব অনলাইন/ডাউনলোডেবল ভয়েস-মডেল সম্পূর্ণ অপসারণ | ✅ সম্পন্ন |
| ৫ | **রিলিজ QA** — ডিবাগ/ডিবাগিং ফাইল ও কোড অপসারণ, সম্পূর্ণ যাচাই | ✅ সম্পন্ন |
| ৬ | **ভার্সন**: `versionName = 1.0.1`, `versionCode = 100` | ✅ সম্পন্ন |
| ৭ | মহিলা/পুরুষ (gender) শনাক্তকরণ শক্তিশালীকরণ | ✅ সম্পন্ন (আগেই) |

---

## ৩. ভয়েস সিস্টেম: এখন শুধু ফোনের নিজস্ব মডেল

**নীতি:** কোনো কিছু ডাউনলোড হয় না, কোনো মডেল বান্ডল করা হয় না। ভয়েস আসে ফোনের
নিজস্ব স্পিচ ইঞ্জিন থেকে — Google Speech Services, Samsung TTS ইত্যাদি
(যেগুলো ফোনে আগে থেকেই ইনস্টলড)।

### যা যা সম্পূর্ণ মুছে ফেলা হয়েছে (৩০টি ফাইল)

**Kotlin কোড (১০টি):**
- `tts/neural/NeuralVoiceManager.kt`, `ModelSources.kt`, `VoicePackCatalog.kt`,
  `VoicePackImporter.kt`, `PitchTools.kt`, `WavIo.kt` — পুরো neural/ডাউনলোড ইঞ্জিন
- `ui/VoicePackDialog.kt`, `ui/AddVoicePackDialog.kt`, `ui/ModelDownloadDialog.kt` —
  ভয়েস-প্যাক ডাউনলোড ডায়ালগ
- `util/CrashLog.kt` — ডিবাগ লগ ফাইল সিস্টেম

**অ্যাসেট (২টি):** `assets/tts/model-sources.json`, `assets/tts/bn_vocab.json`

**স্ক্রিপ্ট (৭টি):** `fetch_builtin_voices.sh`, `prepare_builtin_assets.sh`,
`build_voice_packs.py`, `fetch_sherpa_onnx_aar.sh`, `upload-to-gofile.sh/.ps1`,
`voice-catalog.json`, `verify_apk.sh`

**CI (২টি):** `.github/workflows/mirror-models.yml`, `pack-models.yml`

**ডকুমেন্ট (৪টি):** `docs/VOICE-CATALOG.md`, `ADD-VOICE-PACK.md`, `NEURAL_VOICES.md`,
`VOICE-MODELS-2026.md`

**অন্যান্য:** `dist/BUILTIN-INFO.txt`, `VOICE-MODEL-MIGRATION.md`

### কোড-পরিবর্তন (রিলিজ আর্কিটেকচার)

- **`TextToSpeechManager`** — পুরোটাই সিস্টেম TTS-এ পুনর্বিন্যস্ত:
  - `pickSystemVoiceId(lang, gender)` — ভাষা + লিঙ্গ অনুযায়ী সেরা ইনস্টলড ভয়েস বাছে
    (অফলাইন ভয়েসে +২৫ বোনাস, দেশভিত্তিক +২০, কোয়ালিটি ×১০)
  - `scoreSystemVoice()` — অফলাইন > নেটওয়ার্ক, পছন্দের দেশ, কোয়ালিটি
  - `speakViaSystem()` — পুরনো `cast:` ভয়েস-আইডি (সেভ করা) ভাঙ্গার পরিবর্তে তাদের
    ভাষা+লিঙ্গ অনুযায়ী ফোনের ভয়েসে রেন্ডার করে, রোলের pitch/rate আকৃতি বজায় রাখে
  - `compileSubtitlesToWav` — একটিমাত্র সিস্টেম-TTS পাথ (প্রতিটি সেগমেন্ট), আগের
    "cast id পড়লেই সেগমেন্ট বাদ" বাগ সরানো হয়েছে
  - পড়া-শোনার পথে **MediaPlayer reference যোগ** — এখন Pause/Stop সত্যিই অডিও থামায়
    (আগে থামাত না); **SPEAKING state সেট** হয় — একাধিক বাক্য একে একে চলে
- **`SystemTts`** — ভয়েস তালিকায় এখন **নেটওয়ার্ক-ভিত্তিক Google ভয়েসও যুক্ত**
  (শুধু `KEY_FEATURE_NOT_INSTALLED` বাদ); অফলাইন আগে সাজানো; `speak`/`synthesizeToWav`-এ
  নতুন `langCode` fallback (ভয়েস না পেলেও ভাষা ঠিক থাকে)
- **`VoiceCast`** — নতুন পাবলিক হেল্পার: `langOfVoiceId`, `roleOfVoiceId`,
  `genderOfVoiceId`; `preferredCountry` পাবলিক
- **`SettingsDialog`** — "AI Voice Packs" সেকশন সরানো → এখন "📱 Phone voice settings"
  (সিস্টেম TTS সেটিংসে যায়)
- **`DocumentViewModel`** — "ভয়েস প্যাক নেই" ওয়ার্নিং ব্লক দুটো সরানো
- **UI টেক্সট** — ভয়েস পিকারের হেডার/খালি-অবস্থার টেক্সট নতুন অবস্থা অনুযায়ী
  ("ফোনের নিজস্ব ভয়েস… Google Speech Services ইনস্টল থাকলেই দেখা যাবে")
- **Gemini/Groq API** — **থাকবে**: এগুলো ভয়েস-মডেল নয়, অনুবাদ ও ট্রান্সক্রিপশনের
  ফিচার। ML Kit-এর offline **translation** language pack-ও থাকবে (সেটাও অনুবাদ-ফিচার)।

### ভয়েস-বাছাইয়ের নিয়ম (মূল কোডে যা আছে)

1. ভাষার কাছাকাছি ভয়েস (`lang` match)
2. লিঙ্গ ম্যাচ (♀/♂ — role-ঘোষণা প্রথমে, তারপর PersonaSpec, তারপর নাম-হিউরিস্টিক)
3. অফলাইন ভয়েস অগ্রাধিকার (+২৫) — কারণ সবসময় কাজ করে
4. পছন্দের দেশ (+২০, যেমন bn→BD, hi→IN), en-GB (+৮)
5. ইঞ্জিন কোয়ালিটি ×১০

---

## ৪. ডিবাগ অপসারণ (রিলিজ QA)

| যা সরানো হয়েছে | বিবরণ |
|---|---|
| `util/CrashLog.kt` + সব call site | ফাইলে ডিবাগ-লগ লেখা বন্ধ (`MainActivity`, `SystemTts`, `TextToSpeechManager` থেকে সরানো) |
| proguard `-assumenosideeffects android.util.Log` | R8 release বিল্ডে **সব `Log.*` কল কাটা যায়** — ইউজারের কাছে কোনো লগ যায় না |
| CI debug APK | `build.yml` থেকে debug build/আপলোড সরানো — শুধু R8 release |
| CI বিল্ড-এরর কমিট | `dist/LAST-BUILD-ERROR.txt` কমিট করা বন্ধ |
| ডিবাগ/ডেটা ফাইল | `LAST-BUILD-ERROR.txt`, `BUILTIN-INFO.txt`, টেমপ্লেট টেস্ট ইত্যাদি আগেই মুছেছে |

**রাখা হয়েছে (ইচ্ছাকৃত):** ৪টি আসল ইউনিট টেস্ট (LanguageDetector, SubtitleParser,
SrtTimestampFormat, SubtitleTextProtector), রিলিজ keystore (`keystore/balaspeak-release.p12`
+ password — CI স্বাক্ষরের জন্য প্রয়োজন)।

---

## ৫. ভার্সন ও বিল্ড

- `versionCode = 100`, `versionName = "1.0.1"` (`app/build.gradle.kts`)
- CI artifact: `BalaSpeak-1.0.1-release-universal.apk`, রিলিজ ট্যাগ `v1.0.1-slim`
- Gradle থেকে সরানো: `sherpa-onnx AAR` (হার্ড-ফেইল চেকসহ), `onnxruntime-android`,
  `commons-compress` — ফলে APK অনেক ছোট ও দ্রুত বিল্ড হবে
- ইনস্টল নোট: আগের ভার্সন থাকলে আগে আনইনস্টল করুন (আগের স্বাক্ষর-কী ভিন্ন হতে পারে)

---

## ৬. ডিপো-সরানোর জন্য তথ্য (ঐচ্ছিক, ভবিষ্যতে)

ভয়েস-মডেল ডিপোতে সরানোর কাজ বর্তমানে বাতিল (সব অনলাইন-মডেল তো মুছেই ফেলা হয়েছে)।
তবু মূল জিপ থেকে যাচাইকৃত তথ্য সংরক্ষিত ছিল: ১৯টি URL (৮টি GitHub releases
k2-fsa/sherpa-onnx v1.13.8, ১১টি mirror `github.com/yeaminuli7/apk-revarcing/releases`)
সবই ২০২৪-১২-২৪ তারিখে HTTP 200 + বাইট-সঠিক সাইজে যাচাই হয়েছিল। প্রয়োজন হলে
মূল zip-এর `docs/` ও `scripts/voice-catalog.json` থেকে ফিরে নেওয়া যায়।

---

## ৭. যা যাচাই করা হয়েছে (QA checklist)

- ✅ সব মুছে ফেলা ক্লাসের রেফারেন্স শেষ পর্যন্ত grep — শূন্য (কম্পাইল-স্তরে ঝুলে থাকা কিছু নেই)
- ✅ সব `.kt` ফাইলের ব্রেস/স্ট্রিং ব্যালান্স চেক (৩৯টি ফাইল OK)
- ✅ কোডে কোনো ডাউনলোড URL নেই (huggingface/github/gofile কিছু নেই)
- ✅ Gradle ও CI থেকে sherpa/onnx/মডেল-প্যাকের ধারা সরানো
- ✅ `compileSubtitlesToWav`, preview, read-aloud — তিনটি অডিও-পথই শুধু SystemTts-এ
- ✅ পুরনো সেভ-করা `cast:` ভয়েস-আইডি ভাঙে না — ভাষা+লিঙ্গ বুঝে ফোনের ভয়েসে চলে
- ✅ পড়া-শোনায় Pause/Stop/Skip কাজ করে (MediaPlayer থামে)
- ✅ ৫২ ভাষার অনুবাদ-তালিকা + ৩৫+ ভাষার ডিটেকশন + English default অক্ষত
- ✅ Gender: রোল-ঘোষণা → PersonaSpec → নাম/টেক্সট হিউরিস্টিক ক্রম অক্ষত
