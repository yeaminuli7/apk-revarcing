# AmdAndro4.iso — ইনস্টলেশন প্রবলেম বিশ্লেষণ

**তারিখ:** 2027-01-01 · **ISO:** `AmdAndro4.iso` (2.1 GB, Gofile: <https://gofile.io/d/HnmwnzaP>, আপলোড 31 Dec 2026)
**স্থায়ী স্টোরেজ:** Google Drive ফোল্ডার `AmdAndro4-ISO-Archive` (starred, <https://drive.google.com/drive/folders/1IHCytwGR9Eu0i5fDXc53h_x9C9QsTiq4>) + Dropbox `/AmdAndro4-ISO-Archive` — বিস্তারিত `ISO-MANIFEST.txt`-এ।

> ⚠️ **সৎ কথা আগে:** এই স্যান্ডবক্স থেকে `gofile.io`-তে সরাসরি কানেকশন নেটওয়ার্ক লেভেলে ব্লক করা (শুধু github/npm/pypi allow-listed), তাই 2.1 GB ISO-টা আমি এখনো ডাউনলোড করে ভেতরে ঢুকে দেখতে পারিনি। লিংকটা যাচাই করা হয়েছে — ফাইলটা আছে, নাম `AmdAndro4.iso`, 2.1 GB। ISO-টা হাতে পাওয়ার জন্য `ISO-MANIFEST.txt`-এ ৩টা উপায় দেওয়া আছে (সবচেয়ে সহজ: পরের মেসেজে ISO-টা সরাসরি অ্যাটাচ করে দেওয়া)। হাতে পেলেই `extract-and-analyze.py` চালিয়ে ভেতরের EFI বুট ইমেজ, GRUB কনফিগ আর installer-এর ESP খোঁজার কোড **সরাসরি পরীক্ষা** করে এই রিপোর্টের অনুমানগুলো নিশ্চিত/বাতিল করা হবে।

---

## তুমি যা বললে (সংক্ষেপে)

> ISO-র মধ্যে অনেক প্রবলেম আছে, সেগুলো খুঁজে বের করো। মেইন প্রবলেম: পার্টিশন বুঝতে পারে না — ইনস্টলেশনে গেলে **EFI পার্টিশন খুঁজে পায় না**, আর পেলেও **সিলেক্ট করে দিলে তবুও বলে…** *(মেসেজটা এখানে কেটে গেছে — ঠিক কোন এরর/লেখাটা আসে সেটা জানা দরকার, নিচে প্রশ্ন আছে।)*

## প্রধান সমস্যা: "EFI partition খুঁজে পায় না + সিলেক্ট করলেও এরর" — সম্ভাব্য কারণ, ranked

Android-x86 জাতীয় ISO-র installer (UEFI মোডে) নিজে থেকে ESP (EFI System Partition) **বানায় না** — ডিস্কে আগে থেকে `ef00` টাইপের FAT32 ESP থাকলে সেটা খোঁজে, না থাকলে `esp_error` দেয়। একই ধরনের installer-এ ঠিক এই বাগ রিপোর্ট করা আছে: ডিস্কে EFI পার্টিশন না থাকলে, ফাঁকা জায়গা থাকলেও installer `esp_error` রিপোর্ট করে এবং ESP অটো-ডিটেক্ট/ক্রিয়েট করার সুবিধা চাওয়া হয়েছে [4](https://github.com/mateusseiboth/android_device_pc_x86_64/issues/361)। কারণগুলো, সম্ভাবনা অনুযায়ী:

### H1 — ডিস্কে ESP-ই নেই (সবচেয়ে সম্ভাব্য)
- ডিস্ক **MBR/msdos** পার্টিশন টেবিলের, অথবা **GPT কিন্তু কোনো `ef00` পার্টিশন নেই** (শুধু একটা ext4/NTFS পার্টিশন)।
- Installer শুধু *খোঁজে*, তৈরি করে না → "EFI partition পায় না"; ফাঁকা জায়গা থাকলেও লাভ নেই।
- **সমাধান (installer ঠিক না করে):** আগে থেকে GPT + 512 MB FAT32 ESP (`ef00`) + বড় ext4 পার্টিশন বানিয়ে দিতে হবে। ধাপে ধাপে নির্দেশ `partition-checklist.md`-এ।
- **সমাধান (স্থায়ী, ISO ঠিক করে):** installer-এ auto-create ESP যোগ করা — ISO-র initrd-র installer স্ক্রিপ্টটা পেলেই patch লেখা যাবে।

### H2 — ESP আছে, কিন্তু installer চিনতে পারে না
- GPT type GUID `ef00` (C12A7328-F81F-11D2-BA4B-00A0C93EC93B) নয় — যেমন Windows-এর "MSR" বা সাধারণ Basic Data GUID থাকলে অনেক installer ESP হিসেবে গণ্য করে না।
- ESP-এর ফাইলসিস্টেম FAT32/vfat নয়, অথবা ESP-এ জায়গা প্রায় শেষ / BitLocker চালু।
- **দুটো ডিস্ক** থাকলে: ESP এক ডিস্কে (Windows-এর), Android ইনস্টল করছ অন্য ডিস্কে — বেশিরভাগ installer শুধু **টার্গেট ডিস্কের** ESP খোঁজে।
- ESP অন্য OS-এর সাথে শেয়ার করলে সেটা ফরম্যাট করতে চাইবে — "সিলেক্ট করলেও বলে" এর একটা কারণ হতে পারে।

### H3 — টার্গেট ডিস্কটাই installer দেখতে পায় না
- BIOS-এ SATA মোড **RST/VMD/RAID** ON → লিনাক্স কার্নেল ডিস্কই দেখে না। **AHCI** করতে হয় [3](https://docs.blissos.org/installation/install-from-bootable-usb/)।
- NVMe/eMMC ড্রাইভার পুরোনো কার্নেলে নেই → পার্টিশন লিস্ট ফাঁকা।
- এই ক্ষেত্রে "EFI পায় না" আসলে "কোনো পার্টিশনই পায় না"-র লক্ষণ।

### H4 — USB বুট মাধ্যম ভুলভাবে তৈরি
- Rufus-এ **MBR + BIOS/CSM** মোডে ISO লিখলে UEFI বুটই হয় না; installer legacy পথ নেয়, পরে EFI GRUB2 বেছে নিলে `esp_error` আসে। **GPT + UEFI** মোডে "ISO image mode"-এ লিখতে হবে।
- Ventoy দিয়ে Android-x86 বুটে সমস্যা হয় বলে Bliss OS ডকুমেন্টেশনে সতর্ক করা আছে [3](https://docs.blissos.org/installation/install-from-bootable-usb/)।

### H5 — সিলেক্ট করার পরেও এরর (তোমার কাটা-পড়া লাইনটা সম্ভবত এটা)
- ESP mount করে GRUB ইনস্টল করতে গিয়ে ফেইল: `grub-install --target=x86_64-efi` এরর, efibootmgr নেই/ফেইল, Secure Boot ON থাকলে সাইন-না-করা GRUB রিফিউজ, অথবা ESP FAT32 corrupted হলে mount ফেইল।
- ঠিক কোন লেখাটা আসে জানলেই H1/H2/H5 আলাদা করা যাবে — **এটাই এখন সবচেয়ে জরুরি তথ্য।**

## তুমি এখনই করে দেখতে পারো (ISO ঠিক করার আগের workaround)

1. BIOS: **Secure Boot OFF, SATA = AHCI** (RST/VMD/RAID বন্ধ), TPM অফ থাকলে ভালো [3](https://docs.blissos.org/installation/install-from-bootable-usb/)।
2. USB: Rufus-এ **GPT + UEFI (non-CSM)**, ISO image mode। Ventoy নয়।
3. ইনস্টলার-এ "Create/Modify partitions" → ডিস্ক মুছে (⚠️ সব ডাটা যাবে) দুটো পার্টিশন: প্রথমে **512 MB, type `ef00`, FAT32** (নাম `EFI`), তারপর বাকি জায়গা ext4 (`ANDROID`) [3](https://docs.blissos.org/installation/install-from-bootable-usb/) [1](https://groups.google.com/g/android-x86/c/_-6td0QEoxQ)।
4. এবার টার্গেট হিসেবে প্রথমে **ESP সিলেক্ট** করো (সাধারণত ~500 MB–2 GB-র প্রথম পার্টিশন), তারপর Android-এর ext4 পার্টিশন সিলেক্ট করে ext4 ফরম্যাট → "Install EFI GRUB2 = Yes" [3](https://docs.blissos.org/installation/install-from-bootable-usb/)।
5. তবুও এরর এলে: installer বুট মেনুতে **DEBUG=2** যোগ করে চালাও, এরর স্ক্রিনের ছবি/লেখা আর `/tmp/log` পাঠাও — পুরো ডায়াগনস্টিক `partition-checklist.md`-এ।

## এই ফোল্ডারে যা আছে

| ফাইল | কাজ |
|---|---|
| `ISO-MANIFEST.txt` | ISO-র সোর্স, স্থায়ী স্টোরেজ (Drive/Dropbox), ডাউনলোড/আর্কাইভের উপায় |
| `download-gofile.sh` | তোমার নিজের PC-তে চালালে Gofile লিংক থেকে ISO ডাউনলোড (resumable) + SHA-256 |
| `extract-and-analyze.py` | ISO পেলেই চালাও: El Torito EFI বুট আছে কিনা, `BOOTX64.EFI`/`grubx64.efi` আছে কিনা, grub.cfg, initrd-র ভেতরের installer স্ক্রিপ্টে ESP খোঁজার লজিক — সব যাচাই করে রিপোর্ট বানায় (শুধু Python, কোনো এক্সটার্নাল টুল লাগে না) |
| `partition-checklist.md` | টার্গেট PC-তে BIOS→USB→পার্টিশন→ইনস্টল ধাপে ধাপে + ডিবাগ কমান্ড (lsblk/blkid/fdisk/efibootmgr) |
| `iso/` | ISO-টা এখানে রাখার জায়গা (`.gitkeep` সহ; `.iso` ফাইল git-এ যাবে না — সাইজ >100 MB বলে GitHub নেবে না, স্থায়ী কপি Drive-এ) |

## এরপর কী লাগবে (তুমি দিলেই কাজ এগিয়ে যাবে)

1. **ঠিক কোন এররটা আসে?** স্ক্রিনের লেখা হুবহু, বা একটা ছবি। (তোমার মেসেজ "তবুও বলে…" বলে থেমে গেছে।)
2. **ISO-টা এই চ্যাটে অ্যাটাচ** করে দাও (সবচেয়ে সহজ), অথবা GitHub Release-এ দিয়ে লিংক দাও — `ISO-MANIFEST.txt`-এর Option A/B।
3. টার্গেট মেশিন: ডিস্ক NVMe না SATA না eMMC? ডিস্কে GPT না MBR? Windows আগে থেকে ছিল কিনা, ESP আছে কিনা (`partition-checklist.md` ধাপ ০–২ দেখে নাও)।

ISO হাতে পেলে আমি যেগুলো **নিশ্চিতভাবে** যাচাই করব: ISO hybrid কিনা, El Torito-তে EFI বুট ইমেজ আছে কিনা, EFI ইমেজে `BOOTX64.EFI` + `grubx64.efi` + `grub.cfg` ঠিক আছে কিনা (grub.cfg-এর root পার্টিশন পাথ ভুল থাকলে ESP সিলেক্ট করেও বুট ফেইল করে), installer স্ক্রিপ্ট ESP খোঁজে কোন শর্তে (`ef00` GUID? vfat? esp ফ্ল্যাগ? শুধু একই ডিস্কে?), কার্নেলে NVMe/eMMC ড্রাইভার আছে কিনা, আর Secure Boot সাইনিং-এর অবস্থা।
