# NovaPane — Storage System Audit ও Refactor (বাংলা)

তারিখ: 2026-12-29 · আগের প্রজেক্ট: `NovaPane.zip` (Kotlin + Jetpack Compose, targetSdk 36)

এই ডকুমেন্টে কী ভাঙা ছিল, কী ঠিক করা হয়েছে, কী সরানো হয়েছে এবং
`Android/data` অ্যাক্সেস আসলে কীভাবে কাজ করবে — সব পরিষ্কার করে লেখা আছে।

---

## ১. অডিটে পাওয়া বাগ ও সমস্যা

| # | সমস্যা | কোথায় ছিল |
|---|--------|-----------|
| 1 | **SAF ফোল্ডার লিস্ট ভাঙা:** `listChildren()` child-documents URI-এর বদলে document URI query করত, তাই granted SAF ফোল্ডারে ঢুকলে নিজের ফোল্ডারের রেকর্ডটাই ফিরত — ভেতরের ফাইল দেখা যেত না। | `DocumentStorageRepository.kt` |
| 2 | **Drawer-এ স্টোরেজের হিজিবিজি:** Internal storage-এর root, Download/Documents/Pictures ইত্যাদি প্রতিটি public folder, এমনকি `/` Root Directory-ও আলাদা "storage device" হিসেবে capacity bar সহ দেখানো হতো। একই ডিস্কের capacity বারবার দেখাত। | `WorkspaceRepository.getStorageStats()` + `NavDrawerContent` |
| 3 | **Physical volume চেনা যেত না:** SD card ও USB OTG আলাদা করে label করা ছিল না; শুধু primary-এর বাইরের সবকিছু "SD Card (uuid)" হয়ে যেত। | ঐ একই জায়গায় |
| 4 | **প্রাইভেট ওয়ার্কস্পেসে demo ফাইল:** প্রথম চালানেই fake `Documents/`, `Projects/sample_app`, sample DB ও ZIP তৈরি হতো। আসল ফাইল ম্যানেজারে এটা আবর্জনা। | `bootstrapWorkspaceIfNeeded()` (~190 লাইন) |
| 5 | **Startup-এ জোর করে অ্যাপ বন্ধ:** All-files access deny করলেই অ্যাপ exit হয়ে যেত, আর cold start-এ অটোমেটিক সিস্টেম সেটিংস খুলত। MT-র মতো আচরণ না। | `MainActivity` permission flow |
| 6 | **Android/data শুধু Root দিয়ে:** Shizuku ছিলই না। Root backend-এর dispatch প্রতিটা মেথডে ছড়িয়ে ছিল, আর protected path-এ search একদমই কাজ করত না (java.io শূন্য ফেরত দিত)। | `WorkspaceRepository`, `RootShellRepository` |
| 7 | **সব volume-এর Android/data চেনা হতো না:** শুধু `/storage/emulated/0/Android/data` privileged হিসেবে ধরা হতো; SD/USB-এর Android/data স্বাভাবিক পথ ভেবে ব্যর্থ হতো। | `isPrivilegedPath()` |
| 8 | **SAF আলাদা দ্বীপ:** SAF স্ক্রিন থেকে Local-এ কপি, Local থেকে SAF-এ আপলোড — কোনো bridge ছিল না। | `DocumentStorageScreen` |
| 9 | **অপ্রয়োজনীয় বোঝা:** ব্যবহৃত হয় না এমন Room/Retrofit/Firebase/Camera/Coil ইত্যাদি dependencies ও catalog entries, KSP/Secrets/Google-Services plugin aliases, `.env.example`, আর targetSdk 36-এ অকার্যকর `requestLegacyExternalStorage`। | `gradle/libs.versions.toml`, `build.gradle.kts`, Manifest |

## ২. নতুন Storage Architecture (MT-এর মতো আচরণ, নিজস্ব কোড)

```
Drawer "Local"
 ├─ Physical volumes (StorageVolumes.kt — একটাই source of truth)
 │   ├─ Internal storage   (/storage/emulated/0)
 │   ├─ SD card            (removable volume, uuid সহ)
 │   └─ USB storage        (USB OTG volume, uuid/description সহ)
 ├─ Quick folders          (Download, Documents, Pictures, Music, Movies, DCIM — shortcut মাত্র)
 ├─ SAF granted folders    (DocumentsProvider roots, persisted URI permission)
 ├─ Add SAF storage folder (visible button)
 └─ Privileged shortcuts   (শুধু backend ON থাকলে: Root "/", Android/data)

Dual panels → যেকোনো দুই local path একসাথে (Internal ↔ SD ↔ USB ↔ workspace ↔ archive)
Privileged backend (Root অথবা Shizuku) → Android/data, /system ইত্যাদি protected path
```

- `StorageVolumes.list()` — `StorageManager.storageVolumes` থেকে mounted
  volume গুলো নেয়, প্রতিটাকে INTERNAL / SD_CARD / USB হিসেবে classify করে,
  StatFs দিয়ে total/free আনে। `getStorageStats()` এখন শুধু এটাই ডাকে।
- Drawer-এ public folder গুলো এখন capacity bar ছাড়া সাধারণ shortcut row —
  এক ডিস্কের হিসাব একবারই দেখায়।

## ৩. Android/data অ্যাক্সেস — কীভাবে কাজ করে

Android 11+ থেকে `Android/data` ও `Android/obb` অন্য অ্যাপের জন্য বন্ধ।
কোনো normal অ্যাপই Root/Shizuku ছাড়া এটা খুলতে পারে না — MT Manager-ও না।
NovaPane-তে ৩টি পথ একসাথে রাখা হয়েছে:

| Mode | কী লাগবে | কী পাওয়া যাবে |
|------|----------|----------------|
| **Off (default)** | কিছু না | Internal/SD/USB (All-files access থাকলে), SAF grant করা ফোল্ডার |
| **Shizuku** | Shizuku অ্যাপ চালু থাকতে হবে (Wireless debugging দিয়ে start), তারপর NovaPane-কে Shizuku-তে authorise | Shell UID 2000 হিসেবে `Android/data`, `Android/obb`, `/system` পড়া/লেখা (সীমিত: অন্য অ্যাপের private `/data/user/0` shell দিয়েও পড়া যায় না) |
| **Root** | Magisk/KernelSU `su` | UID 0 — পুরো filesystem, অন্য অ্যাপের private data সহ |

**ব্যবহার:**
1. Settings → **Privileged backend** → `Root` অথবা `Shizuku` chip বেছে নাও → confirm dialog থেকে Verify করো।
2. সফল হলে drawer-এ "Root directory /" ও "Android/data" shortcut আসবে, অথবা পথ লিখে Jump to path দিয়ে যাও।
3. Shizuku mode-এ Shizuku বন্ধ থাকলে অ্যাপ gracefully `NONE`-এ ফিরে যাবে, normal storage কাজ করতেই থাকবে।

**Implementation:** `RootShellRepository` এখন একটা `ShellBackend` interface-এর
পেছনে Root (`su -c`) ও Shizuku (AIDL UserService: `IFileShellService`) দুটোকে
এক করে। list/stat/mkdir/mv/cp/rm ছোট কমান্ড হিসেবে যায়; ফাইলের content
Root-এ Base64 হয়ে আর Shizuku-তে `ParcelFileDescriptor` stream হয়ে যায়,
তাই বড় ফাইল Binder limit-এ আটকে না। Protected path-এ search-ও এখন
privileged shell দিয়ে হয়।

## ৪. SAF ফিক্স

- Child listing ঠিক করা হয়েছে (`buildChildDocumentsUriUsingTree`) — এখন granted ফোল্ডারের ভেতরের ফাইল সত্যিই দেখা যাবে।
- SAF স্ক্রিনে **Import** (ফোনের যেকোনো ফাইল SAF ফোল্ডারে পাঠানো) ও
  **Download** বোতন (SAF ফাইল Internal/Download-এ সেভ) যোগ হয়েছে —
  দ্বিমুখী bridge।
- Binary ফাইল কপির সময় MIME type ঠিকভাবে ধরে (আগে সব `text/plain` হতো)।

> বাকি সীমা: SAF ফোল্ডার এখনো Dual-Panel-এর ভেতরে panel হিসেবে খোলে না,
> আলাদা স্ক্রিনে খোলে। Panel unification (URI-based FileEntry) পরের phase-এর
> কাজ — এই ধাপে SAF স্ক্রিনটাই ঠিক করে কার্যকর করা হয়েছে।

## ৫. যা সরানো হয়েছে

- Sample-workspace bootstrap পুরোপুরি (fake demo ফাইল আর তৈরি হবে না)।
- Unused dependencies ও version-catalog entries (Room, Retrofit, Moshi,
  Firebase, CameraX, Coil, Navigation, Accompanist, Play Services ইত্যাদি),
  KSP/Secrets/Google-Services plugin alias, `.env.example`।
- `requestLegacyExternalStorage` (targetSdk 36-এ ignored)।
- Drawer-এর duplicate capacity rows ও ভুয়া "Root Directory" volume row
  (Root row এখন শুধু privileged backend ON থাকলে shortcut হিসেবে আসে)।
- Startup force-exit + cold-start-এ auto settings খোলা। এখন gate থেকে
  "Continue without access" দিয়েও অ্যাপে ঢোকা যায়।

**ইচ্ছাকৃতভাবে রাখা হয়েছে:** `TargetAppProviderScreen` (MT-injected
DocumentsProvider ওয়ালা অ্যাপের advanced path)। এটা generic SAF-এর বাইরে
একটা optional advanced feature; drawer-এর মূল SAF flow এটা ছাড়াই চলবে।
চাইলে পরের ধাপে এটাও সরানো যাবে — সিদ্ধান্ত তোমার।

## ৬. Build ও টেস্ট

```bash
# দরকার: JDK 21, Android SDK Platform 36, Build-Tools 36.0.0
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

যোগ করা টেস্ট: `androidDataIsPrivilegedOnEveryVolume` — SD/USB সহ সব
volume-এর `Android/data` privileged হিসেবে চেনে, সাধারণ Download/DCIM নয়।
