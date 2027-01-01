<p align="center"><img src="app/src/main/res/drawable/balaspeak_icon_logo_1780646739776.png" alt="BalaSpeak icon" width="128"></p>

# BalaSpeak — Android (v1.1.0, release build)

BalaSpeak একটি Android অ্যাপ (Kotlin + Jetpack Compose) — ভিডিও ডাবিং, সাবটাইটেল অনুবাদ,
ভয়েস-ওভার ও অডিও-ভিডিও সিঙ্ক। বিস্তারিত বিশ্লেষণ: [`REPORT.md`](REPORT.md)

applicationId: `com.aistudio.balaspeak.ytwqzn` · versionName `1.1.0` · versionCode `110`
minSdk 23 · targetSdk / compileSdk 36

## ডাউনলোড (Release APK)

সবচেয়ে সহজ উপায়: [**GitHub Releases → v1.1.0-slim**](https://github.com/yeaminuli7/apk-revarcing/releases/tag/v1.1.0-slim)
থেকে `BalaSpeak-1.1.0-release-universal.apk` নামিয়ে ফোনে ইনস্টল করুন।

> v1.0.1 (ক্র্যাশ করা build) এর উপর এই আপডেট সরাসরি ইনস্টল হলেই হবে।
> ইনস্টল ব্যর্থ হলে পুরোনো BalaSpeak আনইনস্টল করে আবার চেষ্টা করুন,
> তারপর যাচাই করুন: `sha256sum -c SHA256SUMS.txt`

## Build — শুধু Release (Debug নয়)

এই রিপোর CI ([`.github/workflows/build.yml`](.github/workflows/build.yml)) **শুধু
release build করে** — `assembleDebug` / `installDebug` কোথাও চালানো হয় না:

```bash
./gradlew --no-daemon --no-configuration-cache assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```

বিল্ডের পর CI নিজে যাচাই করে: APK-টি release পাথ থেকে এসেছে, v1+v2+v3 সাইন করা,
`versionName='1.1.0'`, এবং `android:debuggable=false`। তারপর একই APK emulator-এ
ইনস্টল করে অ্যাপ **খুলে দেখে** যে ক্রাশ করে না — সেই launch smoke test পাস না
করলে Release প্রকাশই হয় না। সব ঠিক থাকলে APK-টি GitHub Release
`v1.1.0-slim`-এ `SHA256SUMS.txt`-সহ প্রকাশ করে।

GitHub Actions-এ push করলেই (বা manually **Actions → Build BalaSpeak Release APK →
Run workflow**) এই release build হবে।

### Signing

`keystore/balaspeak-release.p12` (alias `upload`) দিয়ে সাইন করা — এটি সোর্সের
সঙ্গে দেওয়া **public sideload key** (`keystore/README.md` দেখুন), যাতে প্রতিটি
release APK-এর সিগনেচার একই থাকে। Google Play-তে দেওয়ার আগে নিজের private
keystore বানিয়ে `KEYSTORE_PATH` / `STORE_PASSWORD` / `KEY_ALIAS` env ব্যবহার করুন।

## রিপোর ফাইলসমূহ

| Path | বিবরণ |
| --- | --- |
| `app/` | Android অ্যাপ সোর্স (Kotlin, package `com.example`) |
| `.github/workflows/build.yml` | **Release-only** GitHub Actions build |
| `keystore/` | Stable release signing key (sideload) |
| `REPORT.md` | v1.1.0 পরিষ্কার/রিলিজ প্রস্তুতির রিপোর্ট (বাংলা) |
| `BalaSpeak-source-cleaned.zip` | এই সোর্সের মূল zip (আর্কাইভ) |
