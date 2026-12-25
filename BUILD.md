# BalaSpeak 1.0.2 — build report / বিল্ড রিপোর্ট

**অবস্থা:** ✅ সফল — APK তৈরি, স্বাক্ষরিত, **emulator-এ চালিয়ে যাচাই করা** (ক্র্যাশ ফিক্সসহ)।

## ডেলিভারেবল

| ফাইল | আকার | SHA-256 |
|---|---|---|
| `artifacts/BalaSpeak-1.0.2-release-universal.apk` | ~29 MB | `artifacts/SHA256SUMS.txt` দেখুন (প্রতি বিল্ডে hash বদলায়) |

- GitHub Release (সরাসরি ডাউনলোড): https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.0.2-slim
- Actions: Build (`.github/workflows/build.yml`), Emulator smoke (`.github/workflows/emulator.yml`)

## APK-তে যা আছে (যাচাই করা)

```
package      com.aistudio.balaspeak.ytwqzn
versionName  1.0.2        versionCode 101
minSdk       23 (Android 6.0)     targetSdk 36
ABI          arm64-v8a, armeabi-v7a, x86, x86_64   (universal)
dex          classes.dex (R8-minified)
signature    v1 (META-INF/CERT.SF + CERT.RSA) → v2 → v3, stable release key
icons        vector (SVG-derived VectorDrawable) + adaptive icon + themed (monochrome)
```

## ১. ক্র্যাশ ফিক্স (মূল কাজ)

অ্যাপ ওপেন করলেই বন্ধ হয়ে যাচ্ছিল। কারণ ও ফিক্সের বিস্তারিত: **[`docs/CRASH-FIX.md`](docs/CRASH-FIX.md)**।

সংক্ষেপে — R8 মিনিফায়ার ML Kit-এর DI ক্লাস rename/repackage করছিল, ফলে অ্যাপ
শুরুতেই `MlKitInitProvider` ক্র্যাশ করত:

```
Unable to get provider com.google.mlkit.common.internal.MlKitInitProvider:
Unsatisfied dependency for component Component<[class ...zzae]>: class bj1
```

ফিক্স: `app/proguard-rules.pro`-এ ML Kit / Firebase-Components ক্লাস ও package
নাম keep করা। এরপর আসল emulator-এ (API 33) টেস্ট — minified বিল্ড **install →
launch → resumed, crash buffer খালি**, স্ক্রিনশট: `docs/emulator-after-launch.png`।

## ২. আইকন/লোগো এখন ভেক্টর (SVG)

আগে ১০২৪×১০২৪ PNG (৩২৫ KB) ছিল, আর `ic_launcher_foreground` ছিল PNG-র
`layer-list` — বড়/ছোট করলে পিক্সেলেট হতো। এখন **একটাই জ্যামিতি** থেকে সব কিছু
জেনারেট হয়:

| ফাইল | কী |
|---|---|
| `design/balaspeak-logo.svg` | ভেক্টর সোর্স (সাদা গ্লিফ, transparent) |
| `design/balaspeak-logo-tile.svg` | ভেক্টর সোর্স (নেভি গ্রেডিয়েন্ট টাইল + গ্লিফ) |
| `tools/make_icons.py` | জেনারেটর — SVG, VectorDrawable, সব density-র PNG বানায় |
| `app/src/main/res/drawable/balaspeak_logo.xml` | VectorDrawable (API 23 fallback, solid) |
| `app/src/main/res/drawable-v24/balaspeak_logo.xml` | একই, গ্রেডিয়েন্ট টাইল |
| `.../drawable/ic_launcher_foreground.xml` | Adaptive icon foreground (ভেক্টর) |
| `.../drawable/ic_launcher_background.xml` | Adaptive icon background (গ্রেডিয়েন্ট) |
| `.../drawable/ic_launcher_monochrome.xml` | Themed icon (Android 13+) |
| `.../mipmap-*/ic_launcher{,_round}.png` | পুরনো ডিভাইসের জন্য — **একই জ্যামিতি থেকে** রেন্ডার করা |

- হেডারের লোগো এখন `balaspeak_logo` ভেক্টর (আগে Material আইকন) — যেকোনো সাইজে
  ক্রিস্প।
- আইকন বদলাতে চাইলে: `tools/make_icons.py`-র জ্যামিতি (BARS / BUBBLE / রঙ)
  এডিট করে `python3 tools/make_icons.py` চালান — SVG, ভেক্টর ও সব PNG একসাথে
  আপডেট হবে। অর্থাৎ "সাইজ বদলালেও ভেক্টর随着 স্কেল করবে", আর নতুন সাইজ লাগলে
  নতুন করে জেনারেট করা যায়।

## ইনস্টল করার নিয়ম

1. আগের BalaSpeak থাকলে **আনইনস্টল করে** তারপর ইনস্টল করুন (সাইনিং কী একই, তবে
   পুরনো ক্র্যাশিং ভার্সন থাকলে ঝামেলা এড়াতে)।
2. `BalaSpeak-1.0.2-release-universal.apk` ট্যাপ → "Install unknown apps" অনুমতি।
3. ভয়েসের জন্য ফোনে Google Speech Services সক্রিয় থাকতে হবে (কোনো মডেল
   ডাউনলোড হয় না)।

## কীভাবে বিল্ড হলো

| ধাপ | কী |
|---|---|
| সোর্স | `BalaSpeak-source-cleaned.zip` → রুটে আনপ্যাক |
| টুলচেইন | JDK 21 (temurin) + Android SDK 36.1 + build-tools 36.0.0 |
| Gradle | wrapper 9.3.1, AGP 9.1.1, Kotlin 2.2.10 |
| টেস্ট | `:app:testDebugUnitTest` — `StartupDiagnosticsTest` (ViewModel + Activity লঞ্চ, Robolectric) |
| টাস্ক | `./gradlew assembleRelease` (R8 minify + resource shrink) |
| স্বাক্ষর | `keystore/balaspeak-release.p12` (stable key) |
| যাচাই | emulator API 33: install → launch → pid → crash buffer → screenshot |
| আউটপুট | `artifacts/` + GitHub release asset |

লোকালি: `./gradlew assembleRelease` (JDK 21 + Android SDK 36 থাকলে)।

> নোট: এই স্যান্ডবক্স থেকে Google Maven / Gradle distribution / artifact blob
> ব্লকড, তাই বিল্ড ও emulator টেস্ট GitHub Actions-এ চলে; ফলাফল (APK, logcat,
> screenshot) CI নিজেই ব্রাঞ্চে কমিট করে।
