# BalaSpeak 1.0.1 — build report / বিল্ড রিপোর্ট

**অবস্থা:** ✅ সফল — APK তৈরি হয়েছে, স্বাক্ষরিত, যাচাই করা হয়েছে।

## ডেলিভারেবল

| ফাইল | আকার | SHA-256 |
|---|---|---|
| `artifacts/BalaSpeak-1.0.1-release-universal.apk` | 29 MB (প্রতি বিল্ডে hash বদলায় — `artifacts/SHA256SUMS.txt` দেখুন) | `7fbeb40a7ced9cc69a2f16fdb3651f7afba28c3be4784607576eb65cc91deacf` |

- GitHub Release (সরাসরি ডাউনলোড): https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.0.1-slim
- Actions run: https://github.com/yeaminuli7/apk-revarcing/actions/runs/51699508878

## APK-তে যা আছে (যাচাই করা)

```
package      com.aistudio.balaspeak.ytwqzn
versionName  1.0.1        versionCode 100
minSdk       23 (Android 6.0)     targetSdk 36
ABI          arm64-v8a, armeabi-v7a, x86, x86_64   (universal)
dex          classes.dex (4.2 MB, R8-minified)
signature    v1 (META-INF/CERT.SF + CERT.RSA) → v2 → v3, stable release key
zip          integrity OK — 329 entries
```

- `zipfile.testzip()` → কোনো corrupt entry নেই
- manifest-এ `MainActivity`, `DubbingForegroundService`, `FileProvider`,
  `mlkitinitprovider` — সব প্রত্যাশিত মতো
- `Log.*` কল R8-এ stripped (`proguard-rules.pro` → `-assumenosideeffects`)
- ৩০টি neural/ডাউনলোড ভয়েস-ফাইল বাদ দেওয়ার পরও কোনো dangling reference নেই
  (grep: `NeuralVoiceManager|ModelSource|VoicePack|CrashLog|sherpa|onnx` → ০ ম্যাচ)

## ইনস্টল করার নিয়ম

1. ফোনে আগের কোনো BalaSpeak ভার্সন থাকলে **আগে আনইনস্টল করুন**
   (পুরনো ভার্সনের সাইনিং কী আলাদা হতে পারে → "App not installed" আসবে)।
2. `BalaSpeak-1.0.1-release-universal.apk` ফোনে কপি করে ট্যাপ করুন।
3. "Install unknown apps" অনুমতি দিন (Android 8+)।
4. অ্যাপে গিয়ে ভয়েস ব্যবহার করতে **Google Speech Services** (Settings → System →
   Languages & input → Text-to-speech output) ইনস্টল/সক্রিয় থাকতে হবে — অ্যাপটি
   কোনো মডেল ডাউনলোড করে না, ফোনের নিজস্ব TTS ইঞ্জিনই ব্যবহার করে।

## কীভাবে বিল্ড হলো

| ধাপ | কী |
|---|---|
| সোর্স | `BalaSpeak-source-cleaned.zip` (রিপোতে আপলোড করা) → রুটে আনপ্যাক |
| টুলচেইন | JDK 21 (temurin) + Android SDK 36.1 + build-tools 36.0.0 |
| Gradle | wrapper 9.3.1, AGP 9.1.1, Kotlin 2.2.10 (সোর্সেই পিন করা) |
| টাস্ক | `./gradlew assembleRelease` (R8 minify + resource shrink) |
| স্বাক্ষর | `keystore/balaspeak-release.p12` (স্টেবল key) |
| আউটপুট | `app/build/outputs/apk/release/app-release.apk` → `artifacts/` + release asset |

লোকালি বিল্ড করতে (নিজের মেশিনে JDK 21 + Android SDK 36 থাকলে):

```bash
./gradlew assembleRelease
```

GitHub-এ আবার বিল্ড করতে: **Actions → Build BalaSpeak APK → Run workflow**
(`app/`, `gradle/`, `keystore/` বা বিল্ড ফাইল বদলালে অটোমেটিকও চলে)।

> নোট: এই স্যান্ডবক্স থেকে Google Maven / Gradle distribution / artifact blob
> হোস্টে নেটওয়ার্ক বন্ধ, তাই লোকাল Gradle বিল্ড সম্ভব নয় — বিল্ডটি GitHub
> Actions রানারে হয়েছে এবং APK-টি CI নিজেই ব্রাঞ্চে `artifacts/`-এ কমিট করেছে।
