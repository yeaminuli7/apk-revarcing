# AmdAndro4.iso — ইনস্টলেশন প্রবলেম বিশ্লেষণ

**তারিখ:** 2027-01-01 · **ISO:** `AmdAndro4.iso` (2.1 GB, Gofile: <https://gofile.io/d/HnmwnzaP>, আপলোড 31 Dec 2026)
**স্থায়ী স্টোরেজ:** Google Drive ফোল্ডার `AmdAndro4-ISO-Archive` (starred, <https://drive.google.com/drive/folders/1IHCytwGR9Eu0i5fDXc53h_x9C9QsTiq4>) + Dropbox `/AmdAndro4-ISO-Archive` — বিস্তারিত `ISO-MANIFEST.txt`-এ।

> ⚠️ **সৎ কথা আগে:** এই স্যান্ডবক্স থেকে `gofile.io`-তে সরাসরি কানেকশন নেটওয়ার্ক লেভেলে ব্লক করা (শুধু github/npm/pypi allow-listed), তাই 2.1 GB ISO-টা আমি এখনো ডাউনলোড করে ভেতরে ঢুকে দেখতে পারিনি। লিংকটা যাচাই করা হয়েছে — ফাইলটা আছে, নাম `AmdAndro4.iso`, 2.1 GB। ISO-টা হাতে পাওয়ার জন্য `ISO-MANIFEST.txt`-এ ৩টা উপায় দেওয়া আছে (সবচেয়ে সহজ: পরের মেসেজে ISO-টা সরাসরি অ্যাটাচ করে দেওয়া)। হাতে পেলেই `extract-and-analyze.py` চালিয়ে ভেতরের EFI বুট ইমেজ, GRUB কনফিগ আর installer-এর ESP খোঁজার কোড **সরাসরি পরীক্ষা** করে এই রিপোর্টের অনুমানগুলো নিশ্চিত/বাতিল করা হবে।

---

---

## 🔴 আপডেট (2027-01-01, তোমার উত্তরের পর): এররটা হুবহু চেনা গেছে

তুমি জানালে: partition select করলে installer বলে **"এটি EFI partition নয়"**, অথচ ওই partition-এর ভেতরেই Windows-এর ফাইল আছে, Linux-এর bootable/EFI ফাইলও আছে। টার্গেট ডিস্ক **SATA**, তাতে **Windows আছে** (GPT/MBR জানা নেই)।

Android-x86/Bliss installer-এর `make_esp()` ফাংশনে হুবহু এই dialog-ই আছে — `"This is not an EFI System Partition, please check again"` — এবং একই অভিজ্ঞতার রিপোর্ট আছে: partition select করার পর "this is not an EFI partition" বলে installer restart হয়ে যায়, কারণ কোডটা partition-এর **type** চেক করে [1](https://www.reddit.com/r/Androidx86/comments/1h2sjzm/uefi_system_detected_cannot_install_bliss_os/)। মূল স্ক্রিপ্টের ওই অংশটা `installer-esp-check-reference.sh`-এ রাখা আছে (BlissOS/bootable_newinstaller, commit bec189c, লাইন 1004–1049)।

**চেকটা ঠিক এইরকম (সারসংক্ষেপ):**

```sh
ESP_CHECK_GPT=$(fdisk -l | grep "EFI System"         | grep "/dev/$1" | awk '{print $1}')
ESP_CHECK_MBR=$(fdisk -l | grep "EFI (FAT-12/16/32)" | grep "/dev/$1" | awk '{print $1}')
# দুটোর একটাও "/dev/$1"-এর সমান না হলে → "This is not an EFI System Partition"
```

মানে installer **partition-এর ভেতরের ফাইল দেখে না মোটেও** — Windows/Linux EFI ফাইল থাকা না-থাকা এখানে অপ্রাসঙ্গিক। সে শুধু দেখে `fdisk -l`-এর আউটপুটে ওই partition-এর পাশে এই দুটো লেখার একটা আছে কিনা:

- **GPT ডিস্ক:** partition-এর type GUID `ef00` (…C12A7328…) হলেই fdisk লেখে `EFI System`।
- **MBR ডিস্ক:** partition-এর type byte `0xEF` হলেই fdisk লেখে `EFI (FAT-12/16/32)`।

### তোমার কেসে সম্ভাব্য কারণ (নতুন ranking)

1. **Partition type ঠিক `ef00`/`0xEF` নয় (সবচেয়ে সম্ভাব্য)।** GPT-তে Windows ESP সাধারণত `ef00` হয়, কিন্তু partition-টা যদি `Microsoft basic data` (EBD0A0A2…) বা অন্য GUID-এ টাইপ করা থাকে — ভেতরে যতই Windows/Linux EFI ফোল্ডার থাকুক — fdisk `Microsoft basic data` ছাপবে, `EFI System` নয় → রিজেক্ট। MBR ডিস্ক হলে একই ঘটনা: FAT32 partition type `0x0C` ("W95 FAT32 (LBA)") হলে fdisk `EFI (FAT-12/16/32)` ছাপে না → রিজেক্ট। *ফাইল প্রমাণ করে না partition-টা ESP-type — type GUID/byte-ই প্রমাণ।*
2. **এই ISO-র `fdisk`-এর আউটপুট ফরম্যাট আলাদা।** Installer initrd-তে busybox fdisk থাকলে তার `-l` আউটপুটে "EFI System" লেখাই নাও থাকতে পারে — তাহলে আসল ESP থাকলেও সবসময় রিজেক্ট করবে। এটা হলে দোষ ISO-র installer-এর, তোমার ডিস্কের নয়। ISO হাতে পেলেই (GitHub Release থেকে) নিশ্চিত হওয়া যাবে কোন fdisk আর কোন চেক AmdAndro4 ব্যবহার করে।
3. fdisk `/dev/sdaN` নামে ছাপে না / তুমি যে partition select করছ সেটা আসলে অন্য disk-এর (USB stick-এর নিজের EFI partition-টা ভুলে select করা ইত্যাদি)।

### ১ মিনিটে নিশ্চিত হওয়ার উপায় (Windows থেকেই, কিছু মুছে না)

Windows-এ PowerShell (Admin) চালাও:

```powershell
Get-Disk | Format-Table Number,FriendlyName,PartitionStyle,Size
Get-Partition -DiskNumber 0 | Format-List PartitionNumber,Type,GptType,MbrType,Size
```

- `PartitionStyle: GPT` আর ওই partition-এর `GptType: {c12a7328-f81f-11d2-ba4b-00a0c93ec93b}`, `Type: System` → partition আসল ESP-ই। তাহলে কারণ অবশ্যই (2) — ISO-র installer/fdisk বাগ।
- `GptType` অন্য GUID (`ebd0a0a2-…` basic data) অথবা `PartitionStyle: MBR` আর `MbrType: 12` (0x0C) → কারণ (1)। Type বদলে `ef00`/`0xEF` করলেই installer চিনবে, **ডাটা না মুছেই** — ধাপগুলো `partition-checklist.md`-এর নতুন "ধাপ ০.৫"-এ আছে (সাবধানে, সঠিক disk/partition নম্বর বেছে)।

Installer-এর নিজের shell থেকেও দেখা যায় (ESP select স্ক্রিনে "Open command-line shell"):

```sh
fdisk -l | grep -E "Disklabel|EFI|FAT|Microsoft"
blkid /dev/sda*
```

fdisk ওই partition-এর পাশে কী লেখে, সেটাই আসল উত্তর।

### ISO পাঠানোর উপায় (তুমি বেছে নিয়েছ: GitHub Release)

1. <https://github.com/yeaminuli7/apk-revarcing/releases/new> → Tag: `amdandro4-iso-v1` (Create new tag) → Title: `AmdAndro4.iso` → নিচে asset হিসেবে `AmdAndro4.iso` attach করে **Publish release**।
2. ⚠️ GitHub-এর asset লিমিট **ফাইলপ্রতি 2 GB**। Gofile-এ সাইজ 2.1 GB দেখাচ্ছে — যদি upload error দেয়, ফাইলটা ভাগ করে দাও: `split -b 900M -d AmdAndro4.iso AmdAndro4.iso.part-` (Linux/Git-Bash) — part গুলো একই release-এ attach করো, নামের ক্রমটা এখানে বলে দিও, আমি জোড়া লাগিয়ে SHA-256 যাচাই করব।
3. Release-এর লিংকটা এই চ্যাটে পেস্ট করো — আমি sandbox থেকে download করে `extract-and-analyze.py` চালাব, installer-এর নিজের ESP-check কোডটা বের করে (1) নাকি (2) সেটা চূড়ান্তভাবে বলব, দরকার হলে patched installer স্ক্রিপ্টও বানিয়ে দেব।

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
| `partition-checklist.md` | টার্গেট PC-তে BIOS→USB→পার্টিশন→ইনস্টল ধাপে ধাপে + ডিবাগ কমান্ড (lsblk/blkid/fdisk/efibootmgr) + Windows PowerShell থেকে GPT/MBR ও ESP type যাচাই |
| `installer-esp-check-reference.sh` | Bliss/Android-x86 installer-এর `make_esp()` চেকের excerpt (commit bec189c) — "This is not an EFI System Partition" এররটা ঠিক কোন শর্তে আসে তার প্রমাণ |
| `manual-install-no-installer.md` | Installer ছাড়া সরাসরি install: pendrive-এই persistent system / hard disk-এ folder+data.img manual install (ESP check bypass) / whole-disk manual — template GRUB entry-সহ (আসল parameter ISO পেলে চূড়ান্ত হবে) |
| `provided/android.cfg` + `android-cfg-analysis.md` | তুমি পাঠানো আসল GRUB script (BlissOS-14.10.3 2024-10-12 ভিত্তিক) বিশ্লেষণ: `$kdir/$src/$live` চলক, সঠিক manual GRUB entry (`BOOT_IMAGE=`-সহ, `androidboot.hardware=` নেই), Installation entry-র শর্ত (`install.img`), Windows chainload |
| `iso/` | ISO-টা এখানে রাখার জায়গা (`.gitkeep` সহ; `.iso` ফাইল git-এ যাবে না — সাইজ >100 MB বলে GitHub নেবে না, স্থায়ী কপি Drive-এ) |

## এরপর কী লাগবে (তুমি দিলেই কাজ এগিয়ে যাবে)

1. ~~ঠিক কোন এররটা আসে?~~ ✅ পাওয়া গেছে: *"This is not an EFI System Partition"* জাতীয় লেখা (উপরে আপডেট দেখো)।
2. **GitHub Release-এর লিংক** (`amdandro4-iso-v1`) — উপরের নির্দেশ অনুযায়ী ISO (অথবা <900 MB করে split part) attach করে লিংকটা এই চ্যাটে দাও।
3. **Windows PowerShell-এর আউটপুট** (১ মিনিটের কাজ, উপরে কমান্ড আছে): `Get-Disk` + `Get-Partition` — GPT নাকি MBR, আর ওই partition-এর `GptType`/`MbrType` কী। এটাই (1) vs (2) কারণ আলাদা করে দেবে।
4. টার্গেট মেশিন: ✅ **SATA ডিস্ক, Windows আছে** (GPT/MBR অজানা — উপরের নং ৩-এই জানা যাবে)।

ISO হাতে পেলে আমি যেগুলো **নিশ্চিতভাবে** যাচাই করব: ISO hybrid কিনা, El Torito-তে EFI বুট ইমেজ আছে কিনা, EFI ইমেজে `BOOTX64.EFI` + `grubx64.efi` + `grub.cfg` ঠিক আছে কিনা (grub.cfg-এর root পার্টিশন পাথ ভুল থাকলে ESP সিলেক্ট করেও বুট ফেইল করে), installer স্ক্রিপ্ট ESP খোঁজে কোন শর্তে (`ef00` GUID? vfat? esp ফ্ল্যাগ? শুধু একই ডিস্কে?), কার্নেলে NVMe/eMMC ড্রাইভার আছে কিনা, আর Secure Boot সাইনিং-এর অবস্থা।
