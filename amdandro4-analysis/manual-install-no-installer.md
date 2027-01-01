# Installer ছাড়া সরাসরি Installation — Manual Install গাইড

**প্রশ্ন:** Install সেকশনে গিয়ে install না করে, শুধু কিছু ফাইল pendrive/disk-এ রেখে boot করলেই কি হয়ে যাবে?
**উত্তর: হ্যাঁ, হয়।** Android-x86 জাতীয় সিস্টেমে installer আসলে শুধু তিনটা কাজ করে — (১) ফাইলগুলো একটা folder/partition-এ কপি করে, (২) `/data` রাখার জায়গা বানায়, (৩) একটা GRUB entry লেখে। এই তিনটা কাজ হাতে করলেই installer লাগে না, আর installer-এর *"This is not an EFI System Partition"* চেকটাও bypass হয় (কারণ ESP select করতেই হচ্ছে না)।

> ⚠️ **একটা জরুরি সতর্কতা:** নিচের ফাইলের নাম (`kernel`, `initrd.img`, `system.sfs`/`system.efs`/`system.img`) আর kernel parameter (`androidboot.hardware=...`, `SRC=...`) AmdAndro4 ISO-র নিজের layout অনুযায়ী হতে হবে। ISO হাতে না পাওয়া পর্যন্ত এগুলো **template** — ISO পেলেই `extract-and-analyze.py` দিয়ে আসল নাম আর আসল `linux` লাইনের parameter বের করে এই গাইড চূড়ান্ত করা হবে। **ISO-র নিজের `grub.cfg`-এর `linux` লাইনের parameter কখনো অনুমান করে বদলাবে না** — শুধু পাথ আর `SRC=` নিজের folder অনুযায়ী সাজাবে।

তিনটা ভ্যারিয়েন্ট আছে — উদ্দেশ্য অনুযায়ী বেছে নাও:

---

## Variant A — Pendrive-ই installed system (hard disk-এ কিছুই হবে না)

Pendrive-এ ফাইল রেখে boot করলে Android চলবে, আর data-ও pendrive-এই save হবে। Pendrive খুলে ফেললে PC আগের Windows-মতোই boot হবে — hard disk untouched।

**Pendrive layout (GPT পেনড্রাইভের উদাহরণ):**

```
Partition 1 (FAT32, ESP):              Partition 2 (ext4):
  EFI/BOOT/BOOTX64.EFI  ← grubx64.efi-এর কপি   amdandro/
  EFI/BOOT/grub.cfg                             ├── kernel
                                                ├── initrd.img
grub.cfg-এর entry:                              ├── system.sfs (নাম ISO দেখে নিশ্চিত করো)
  search --file --set=root /amdandro/kernel     └── data/        ← খালি folder বানিয়ে রাখো
  linux /amdandro/kernel <ISO-এর আসল parameter> SRC=/amdandro
  initrd /amdandro/initrd.img
```

কেন এভাবে: ext4 partition-এ `data` folder থাকলে সেখানেই apps/settings persist করে (ext4-এ folder পদ্ধতিই recommended)। GRUB ext4 পড়তে পারে, তাই kernel/initrd ওই partition থেকেই লোড হবে। `BOOTX64.EFI` fallback থাকায় firmware pendrive-এর UEFI entry না থাকলেও boot করবে।

> Diskpart/সাধারণ ডিস্ক টুলস দিয়ে pendrive-এ ext4 partition বানানো যায় না — Linux live USB (GParted) বা এই ISO-র live session থেকেই বানাতে হবে। ঝামেলা মনে হলে Variant B ব্যবহার করো (hard disk-এ ext4 partition থাকলে একই layout সেখানে)।

## Variant B — Hard disk-এ manual folder install (⭐ তোমার কেসের জন্য recommended)

Windows রেখে, SATA disk-এর একটা partition-এ folder আকারে AmdAndro4 বসানো। Installer-এর ESP check এখানে আসেই না।

### ধাপ ১ — ফাইলগুলো কপি করো

ISO-টা 7-Zip দিয়ে খুলে root থেকে এই ফাইলগুলো একটা folder-এ কপি করো (নাম ISO অনুযায়ী মিলিয়ে নাও):

```
kernel
initrd.img
system.sfs  অথবা system.efs  অথবা system.img   ← যেটা ISO-এ আছে
ramdisk.img  ← আলাদা থাকলে (Android 10+ এ system-এর ভেতরে merge করা থাকে, তখন লাগে না)
```

- **ext4 partition হলে:** partition-এর root-এ `amdandro/` folder বানিয়ে সেখানে রাখো, সাথে খালি `amdandro/data/` folder।
- **NTFS (Windows-এর C:) হলে:** `C:\amdandro\`-এ রাখো, কিন্তু `data/` folder-এর বদলে **`data.img`** বানাও (ধাপ ২) — NTFS-এ data folder দিলে bootloop হতে পারে।

### ধাপ ২ — data-এর জায়গা বানাও (একটা বেছে নাও, দুটো একসাথে না)

- **ext4 folder পদ্ধতি:** `amdandro/data/` — partition-এর ফাঁকা জায়গা যত আছে তত ব্যবহার করবে।
- **data.img পদ্ধতি (NTFS/FAT32 তে বাধ্যতামূলক):** Linux/WSL থেকে:
  ```bash
  truncate -s 12G data.img
  mkfs.ext4 -F data.img
  ```
  data.img-টা `kernel`/`initrd.img`-এর পাশেই রাখো। 12G sparse file — আসল ডাটা লেখা না হওয়া পর্যন্ত ডিস্কে জায়গা নেবে না।

### ধাপ ৩ — Bootloader entry বানাও (তিনটার একটা)

**(i) Linux GRUB থাকলে** — `/etc/grub.d/40_custom`-এর শেষে যোগ করে `sudo update-grub`:

```
menuentry "AmdAndro4" {
  search --no-floppy --file --set=root /amdandro/kernel
  linux /amdandro/kernel quiet root=/dev/ram0 androidboot.hardware=android_x86_64 SRC=/amdandro
  initrd /amdandro/initrd.img
}
```

**(ii) শুধু Windows থাকলে** — ISO-র `EFI\BOOT\grub\` (grubx64.efi-সহ) ফোল্ডারটা ESP-তে কপি করো, তারপর EasyUEFI দিয়ে নতুন UEFI entry বানিয়ে সেটাকে `grubx64.efi`-তে point করো আর উপরে তোলো:

```powershell
mountvol X: /s     # ESP-কে X: ড্রাইভ লেটার দাও (Admin CMD/PowerShell)
# এখন Explorer-এ X:\ খুলে EFI\amdandro\ নামে folder বানিয়ে ISO-র grub ফাইলগুলো কপি করো
# (Windows-এর EFI\Microsoft ফোল্ডার মুছো/বদলাবে না!)
mountvol X: /D
```

তারপর EasyUEFI → Create entry → File path-এ `\EFI\amdandro\grubx64.efi` বেছে উপরে নাও। Secure Boot **OFF** রাখো, নইলে unsigned GRUB লোড হবে না।

**(iii) Grub2Win টুল দিয়েও (ii)-এর কাজটা GUI-তে হয়** — Windows থেকে GRUB2Win install করে Custom entry যোগ করা যায়।

### ধাপ ৪ — Boot করে যাচাই

Reboot → bootloader menu থেকে **AmdAndro4** → প্রথম boot-এ setup wizard আসবে, system file unpack/খাপ খাওয়াতে কয়েক মিনিট লাগতে পারে। Wizard শেষ হলে apps/settings `data` folder / `data.img`-এ persist করবে — reboot করেও থাকবে।

## Variant C — পুরো Disk wipe করে manual (শুধু Android চলবে)

Windows লাগবে না হলে: disk GPT করে প্রথমে 512 MB `ef00` FAT32 ESP বানাও, সেখানে `EFI\BOOT\BOOTX64.EFI` (= grubx64.efi কপি) + `grub.cfg`; বাকি ext4 partition-এর root-এ Variant A-এর মতো `amdandro/` folder + `data/`। Disk থেকে UEFI boot করলেই চলবে। Installer-এর চেয়ে বেশি কাজ, সুবিধা শুধু একটাই: কোনো installer check-ই নেই।

---

## Troubleshooting (সাধারণ সমস্যা)

| লক্ষণ | কারণ | সমাধান |
|---|---|---|
| `Detecting Android-x86...` এ আটকে থাকে | kernel ওই filesystem পড়তে পারছে না (NTFS folder) | ফাইলগুলো ext4 partition-এ নাও, অথবা `data` folder-এর বদলে `data.img` ব্যবহার করো |
| Bootloop (logo-তে আটকে বারবার restart) | data folder সমস্যা | `data/` মুছে `data.img` (12G, mkfs.ext4) বানিয়ে একই folder-এ রাখো |
| কালো স্ক্রিন / GPU সমস্যা | graphics driver | GRUB entry-এর `linux` লাইনে `nomodeset` যোগ করে দেখো; AMD/Intel অনুযায়ী ISO-র নিজের entry-এর parameter ব্যবহার করো |
| Windows boot হয় না আর | ESP-তে overwrite হয়ে গেছে | ESP থেকে শুধু নিজের `EFI\amdandro\` folder মুছো; `EFI\Microsoft` ছোঁয়া হয়নি এমন নিশ্চিত করো। EasyUEFI দিয়ে Windows Boot Manager entry আগের জায়গায় ফেরত নাও |
| `SRC=` ভুলে system পায় না | folder path মেলে না | `linux` লাইনের `SRC=/amdandro` আর আসল folder-এর পাথ হুবহু এক হতে হবে; `search --file` যে partition খুঁজছে সেটাই ঠিক আছে কিনা নিশ্চিত হও |

## কোনটা তোমার জন্য

- **Pendrive থেকেই চালাতে চাও, disk ছোঁবে না** → Variant A
- **Windows রেখে SATA disk-এ স্থায়ীভাবে বসাতে চাও (ESP-check bypass)** → **Variant B** ⭐
- **শুধু Android, Windows ফেলে দেবে** → Variant C

ISO-টা GitHub Release থেকে পেলেই এই গাইডের template-এর জায়গায় আসল ফাইলের নাম, আসল `linux` parameter আর সঠিক `grub.cfg` entry বসিয়ে চূড়ান্ত সংস্করণ দেওয়া হবে।
