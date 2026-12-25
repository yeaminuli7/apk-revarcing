# ক্র্যাশ ফিক্স — অ্যাপ ওপেন করলেই বন্ধ হয়ে যাচ্ছিল (v1.0.1 → v1.0.2)

## উপসর্গ

APK ইনস্টল হয়, আইকনে ট্যাপ করলে স্প্ল্যাশ দেখিয়ে সাথে সাথে "BalaSpeak keeps
stopping" — Activity তৈরি হওয়ার আগেই প্রসেস মরে যাচ্ছিল।

## রিপ্রোডিউস + আসল ট্রেস

লোকাল মেশিনে Android SDK/নেটওয়ার্ক না থাকায় GitHub Actions-এ **আসল Android
emulator (API 33, x86_64)**-এ R8-minified APK ইনস্টল করে চালানো হয়েছিল।
`adb shell pidof` খালি ফিরল (প্রসেস নেই), আর `logcat -b crash`-এ:

```
FATAL EXCEPTION: main
Process: com.aistudio.balaspeak.ytwqzn, PID: 3009
java.lang.RuntimeException: Unable to get provider
  com.google.mlkit.common.internal.MlKitInitProvider:
  x40: Unsatisfied dependency for component
  Component<[class com.google.mlkit.nl.translate.internal.zzae]>{0, type=0,
    deps=[Dependency{anInterface=class bj1, ...},
          Dependency{anInterface=class com.google.mlkit.nl.translate.internal.zzq, ...},
          Dependency{anInterface=class android.content.Context, ...}]}: class bj1
    at android.app.ActivityThread.installProvider(ActivityThread.java:7519)
    at com.google.mlkit.common.internal.MlKitInitProvider.onCreate(SourceFile:14)
Caused by: x40: Unsatisfied dependency ... : class bj1
    at fv.i(SourceFile:157)
    at yi1.d(SourceFile:86)
```

## মূল কারণ

`MlKitInitProvider` হলো ML Kit-এর **manifest-declared ContentProvider** — অ্যাপ
শুরুর সময় Android নিজেই একে ইনিশিয়ালাইজ করে, Activity-র অনেক আগে। ML Kit তার
dependency graph (Firebase Components) মেলায় **class object/নাম দিয়ে**, আর সেই
নামগুলো generated component descriptor-এ বেক করা থাকে।

R8 (release build-এর minifier) ML Kit-এর internal ক্লাসগুলো **rename + repackage**
করে দিচ্ছিল — তাই `bj1`-এর মতো abstraction আর তার provider-এর মধ্যে মিল আর থাকছিল
না → `Unsatisfied dependency` → প্রসেস ক্র্যাশ। (ট্রেসে `bj1`, `fv`, `yi1` — কোনো
package নাম নেই, অর্থাৎ R8 সব root package-এ ঠেলে দিয়েছিল।)

কেন আগের ভার্সনে হয়নি: v3.8-এ ML Kit ছাড়া neural TTS ইঞ্জিন ছিল এবং proguard
রুল আলাদা ছিল; 1.0.1-এ "cleaned" সোর্সে শুধু ML Kit-translate ছিল, কিন্তু R8-এর
হাতে ছেড়ে দেওয়া হয়েছিল।

## ফিক্স

`app/proguard-rules.pro`-এ ML Kit / GMS-MLKit / Firebase-Components-কে **সম্পূর্ণ
অক্ষত** রাখা হয়েছে (rename, repackage, remove — কোনোটাই নয়):

```proguard
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep interface com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.firebase.components.** { *; }
-keep interface com.google.firebase.components.** { *; }
-keep class com.google.firebase.** { *; }
-keeppackagenames com.google.mlkit.**,com.google.android.gms.internal.mlkit_**,com.google.firebase.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
```

## ভেরিফিকেশন (emulator)

`.github/workflows/emulator.yml` দুটি ভ্যারিয়েন্ট বানিয়ে emulator-এ চালায়:

| ভ্যারিয়েন্ট | install | launch | pid | crash buffer | স্ক্রিনশট |
|---|---|---|---|---|---|
| A: R8-minified + keep rules | Success | COLD, `topResumedActivity` = MainActivity | 3218 ✔ | **খালি** | UI ঠিকঠাক রেন্ডার |
| B: R8 বন্ধ (`-PnoMinify`) | Success | COLD, resumed | 4482 ✔ | **খালি** | UI ঠিকঠাক |

আগের (বাগি) বিল্ডে একই টেস্টে `pidof` খালি আর crash buffer-এ উপরের FATAL ট্রেস।
এখন **A** (ছোট, minified) বিল্ডটাই শিপ করা হচ্ছে — R8 এখনো size কমাচ্ছে, শুধু
ML Kit-কে আর ঘাঁটাঘাঁটি করছে না।

প্রমাণ: `docs/emulator-after-launch.png` (emulator-এ চলন্ত অ্যাপ)।

## ভবিষ্যতের জন্য

- `build.yml` এখন প্রতিটা বিল্ডে `:app:testDebugUnitTest` চালায়, যার মধ্যে
  `StartupDiagnosticsTest` আছে (ViewModel তৈরি + MainActivity লঞ্চ)।
- `emulator.yml` (Actions → Emulator smoke, অথবা `ci-emulator-trigger.txt`
  বদলে) আসল ডিভাইস-সদৃশ যাচাই চালায় এবং `ci-logs/`-এ logcat/screenshot
  কমিট করে।
