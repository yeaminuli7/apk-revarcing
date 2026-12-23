# ভয়েস প্যাক যোগ করা / adding voice packs

তিনটা জায়গা আছে যেখানে লিংক বসানো যায় — যেকোনো একটা বদলালেই হবে।

## ১. সোর্স কোডে (যেখানে কমেন্ট দিয়ে লেখা আছে)

`app/src/main/java/com/example/tts/neural/VoicePackCatalog.kt`

```kotlin
// লাইন ৪৩ — সব প্যাকের ঠিকানা এক জায়গায়
private const val RELEASE = "https://github.com/YOUR-NAME/YOUR-REPO/releases/download/v1"

// লাইন ৭০, ৮২, ৯৪ — প্রতিটা প্যাকের জিপ
zipUrl = "$RELEASE/VoicePack-1-Bengali.zip",
zipUrl = "$RELEASE/VoicePack-2-Hindi.zip",
zipUrl = "$RELEASE/VoicePack-3-English.zip",
```

সোর্সের একেবারে উপরে একটা বড় কমেন্ট-বক্স আছে (ফাইলের ১–৪৫ লাইন) যেটা ঠিক এটাই বলছে।

## ২. রিবিল্ড ছাড়াই — JSON

`app/src/main/assets/tts/model-sources.json` (লাইন ২১, ৩৭, ৫৪)

```json
"packs": [
  {
    "id": 1,
    "lang": "bn",
    "name": "ভয়েস প্যাক ১ — বাংলা",
    "zip": "https://github.com/YOUR-NAME/YOUR-REPO/releases/download/v1/VoicePack-1-Bengali.zip",
    "bytes": 43976825
  }
]
```

`lang` (bn / hi / en), `female_names`, `male_names`, `roles`, `licence` — এগুলো বদলালে
প্যাক-কার্ডে নতুন সংখ্যা দেখাবে।

## ৩. অ্যাপের ভেতরেই

**Settings → 🎙️ AI Voice Packs → 🌐 লিংক** — একই JSON পেস্ট করে সেভ। "ডিফল্ট" চাপলে
আবার APK-র ভেতরের লিংকে ফিরে যায়।

## প্যাক যোগ করার তিনটি উপায় (অ্যাপে)

**Settings → 🎙️ AI Voice Packs → ➕ প্যাক**

1. কার্ডে **⬇ ডাউনলোড** — `VoicePackCatalog`/JSON-এর লিংক থেকে নামায়, খোলে, ইনস্টল করে।
2. **📁 ফোন থেকে জিপ ফাইল বাছুন** — আগে নামানো `VoicePack-1-Bengali.zip` সরাসরি বেছে নিন
   (ডাউনলোড ফোল্ডার, Drive, SD কার্ড — যেখানেই থাকুক)।
3. **🔗 নিজের লিংক বসান** — যেকোনো `https://….zip` লিংক (GitHub release, Dropbox `?dl=1`)।

তিনটাই একই কাজ করে: `VoicePackImporter` জিপটা খোলে, ভেতরের `tts/<lang>/…` ফাইলগুলো
`filesDir/tts/<lang>/`-এ বসায়, তারপর `NeuralVoiceManager.refreshInstalled(lang)` ইঞ্জিন
রিফ্রেশ করে — সাথে সাথেই কণ্ঠগুলো পিকারে চলে আসে।

## জিপের ভেতরে যা থাকতে হবে

```
pack.json                 {"lang":"bn", …}      ← ভাষা বুঝতে (না থাকলে tts/<lang>/ দেখে বুঝবে)
tts/bn/model.onnx
tts/bn/tokens.txt
tts/bn/vocos.int8.onnx
```

`scripts/build_voice_packs.py` ঠিক এই ছাঁচেই জিপ বানায় (Voice Pack 1/2/3)।
