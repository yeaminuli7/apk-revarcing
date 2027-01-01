# Installer ছাড়া সরাসরি Installation — Manual Install গাইড

**প্রশ্ন:** Install সেকশনে গিয়ে install না করে, শুধু কিছু ফাইল pendrive/disk-এ রেখে boot করলেই কি হয়ে যাবে?
**উত্তর: হ্যাঁ, হয়।** Android-x86 জাতীয় সিস্টেমে installer আসলে শুধু তিনটা কাজ করে — (১) ফাইলগুলো একটা folder/partition-এ কপি করে, (২) `/data` রাখার জায়গা বানায়, (৩) একটা GRUB entry লেখে। এই তিনটা কাজ হাতে করলেই installer লাগে না, আর installer-এর *"This is not an EFI System Partition"* চেকটাও bypass হয় (কারণ ESP select করতেই হচ্ছে না)।

> ⚠️ **একটা জরুরি সতর্কতা:** নিচের ফাইলের নাম (`kernel`, `initrd.img`, `system.sfs`/`system.efs`/`system.img`) আর kernel parameter AmdAndro4 ISO-র নিজের layout অনুযায়ী হতে হবে। তুমি পাঠানো আসল `android.cfg` (BlissOS-14.10.3, `provided/android.cfg`) থেকে জানা গেছে এই বিল্ডের `linux` লাইনে `androidboot.hardware=` **নেই** — আছে `root=/dev/ram0 BOOT_IMAGE=<dir>/kernel $src <param>` (`$src` main `grub.cfg` থেকে আসে)। বিস্তারিত ও সঠিক entry-র জন্য দেখো `android-cfg-analysis.md`। **ISO-র নিজের `linux` লাইনের parameter কখনো অনুমান করে বদলাবে না** — শুধু পাথ আর `SRC=` নিজের folder অনুযায়ী সাজাবে।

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
  linux /amdandro/kernel root=/dev/ram0 BOOT_IMAGE=/amdandro/kernel SRC=/amdandro quiet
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

### Variant B — Live Linux pendrive থেকে করলে (ধাপে ধাপে কমান্ড)

> অবস্থা ধরে নেওয়া হচ্ছে: SATA disk-এ Windows আছে, পুরানো Linux partition সরিয়ে **খালি partition তৈরি** (format করা), আর তুমি আলাদা Linux live pendrive থেকে boot করেছো partition edit করার জন্য। `<...>` জায়গাগুলোতে নিজের আসল device নাম বসাবে — অনুমান করবে না, নিচের `lsblk` আউটপুট থেকে দেখে নেবে।

**ধাপ B-1 — Partition গুলো চেনো (কিছু লেখার আগে)**

```bash
lsblk -o NAME,SIZE,FSTYPE,LABEL,MOUNTPOINTS
```

এর থেকে তিনটা চিহ্নিত করো:
- **Target partition** — আগের Linux-এর জায়গা, এখন খালি।উদ্দেশ্য: AmdAndro এখানে বসবে।
- **ESP** — FAT32, ~100–500 MB, ভেতরে `EFI/Microsoft` folder থাকবে।
- **Windows partition** — NTFS, সবচেয়ে বড়টা। এটায় হাত দেবে না।

⚠️ Target partition-এর `FSTYPE` যদি `ntfs`/`exfat`/`vfat` হয় (Windows থেকে format করলে এমনই হয়), Live Linux-এর GParted থেকে এখনই **ext4** করে নাও — খালি partition, হারানোর কিছু নেই। ext4 হলে data folder পদ্ধতি চলবে, তা না হলে `data.img` লাগবে।

**ধাপ B-2 — Target partition mount করে folder বানাও**

```bash
sudo mkdir -p /mnt/target
sudo mount /dev/<TARGET> /mnt/target      # যেমন /dev/sda3 — lsblk দেখে নিশ্চিত হও
ls -la /mnt/target                        # খালি/পরিচিত কিছু দেখাচ্ছে কিনা যাচাই
sudo mkdir -p /mnt/target/amdandro/data
```

**ধাপ B-3 — ISO mount করে ফাইল কপি করো**

ISO-টা যেখানেই থাকুক (Windows partition-এ, অন্য pendrive-এ) প্রথমে সেটা live session-এ mount করতে হবে, তারপর:

```bash
sudo mkdir -p /mnt/iso
sudo mount -o loop /path/to/AmdAndro4.iso /mnt/iso
ls /mnt/iso                               # kernel, initrd.img, system.* নামগুলো নোট করো
cat /mnt/iso/boot/grub/grub.cfg           # kdir/src/live variable আর linux লাইন হুবহু নোট করো
```

কপি (নামগুলো `ls` দেখে মিলিয়ে নাও — `system.sfs`/`system.efs`/`system.img` যেটা আছে):

```bash
sudo cp -av /mnt/iso/kernel /mnt/iso/initrd.img /mnt/target/amdandro/
sudo cp -av /mnt/iso/system.* /mnt/target/amdandro/
ls -lh /mnt/target/amdandro/              # সব ফাইল এসেছে কিনা, sync হতে দাও
sync
```

(`/mnt/iso/ramdisk.img` আলাদা থাকলে সেটাও কপি করো — নতুন Android-এ system-এর ভেতরে merge থাকলে লাগবে না।)

**ধাপ B-4 — Disk-এর ESP-তে GRUB বসাও (installer-এর ESP check এখানে bypass)**

প্রথমে নিশ্চিত হও live Linux-টা **UEFI mode-এ boot** হয়েছে (Legacy-তে হলে reboot করে BIOS boot menu থেকে `UEFI: <pendrive>` বেছে নাও), তারপর:

```bash
sudo mkdir -p /mnt/esp
sudo mount /dev/<ESP_PART> /mnt/esp       # যেমন /dev/sda1 (FAT32)
ls /mnt/esp/EFI                           # Microsoft, Boot দেখা উচিত — এটাই সঠিক ESP-র প্রমাণ
sudo mkdir -p /mnt/esp/EFI/amdandro
# ISO-র GRUB EFI ফাইলগুলো কপি করো (আগে /mnt/iso-তে find করে দেখো কোথায় আছে):
#   find /mnt/iso -iname "grubx64.efi" -o -iname "BOOTX64.EFI" -o -iname "*efi*.img"
sudo cp -av /mnt/iso/efi/boot/* /mnt/esp/EFI/amdandro/   # পাথটা find-এর আউটপুট অনুযায়ী
```

ESP-তে নিজের `grub.cfg` বানাও (`/mnt/esp/EFI/amdandro/grub.cfg`) — তুমি পাঠানো আসল `android.cfg`-এর লাইন ১৩ অনুযায়ী (`androidboot.hardware=` এই বিল্ডে নেই, `BOOT_IMAGE=` আছে; বিস্তারিত `android-cfg-analysis.md`):

```
set timeout=5
menuentry "AmdAndro4" {
  search --no-floppy --file --set=root /amdandro/kernel
  linux /amdandro/kernel root=/dev/ram0 BOOT_IMAGE=/amdandro/kernel SRC=/amdandro quiet
  initrd /amdandro/initrd.img
}
```

Windows-এর `EFI\Microsoft` আর `EFI\BOOT\BOOTX64.EFI`-তে হাত দেবে না — নতুন folder শুধু যোগ হচ্ছে।

**ধাপ B-5 — UEFI boot entry বানাও**

```bash
sudo ls /sys/firmware/efi/efivars >/dev/null && echo "UEFI OK"   # Legacy boot হলে এটা ফেইল করবে
sudo efibootmgr -c -d /dev/<DISK> -p <ESP_partition_no> -L "AmdAndro4" -l '\EFI\amdandro\grubx64.efi'
sudo efibootmgr -v                  # Windows entry এখনো আছে কিনা + নতুন entry দেখো
sync
sudo umount /mnt/esp /mnt/target /mnt/iso
```

**ধাপ B-6 — Test boot**

Pendrive খুলে reboot → BIOS boot menu (সাধারণত F12/F8) থেকে **AmdAndro4** entry বেছে boot করো। প্রথম boot-এ setup wizard আসা উচিত। Windows boot menu-তেও আগের মতোই থাকবে — boot order বদলাতে চাইলে BIOS-এ করে নেবে।

**আটকালে:** `Detecting Android-x86...`-এ আটকালে ধরে নাও target filesystem ext4 নয় অথবা `SRC=` পাথ ভুল — B-1/B-3 যাচাই করো। Logo-তে bootloop হলে `data/` folder সরিয়ে একই folder-এ `data.img` বানাও (`truncate -s 12G data.img && sudo mkfs.ext4 -F data.img`)। এই ধাপগুলোর আউটপুট (`lsblk`, ISO-র `ls`, ISO-র `grub.cfg`-এর linux লাইন) agent-কে পাঠালে সঠিক final GRUB entry বানিয়ে দেওয়া যাবে।

---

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

---

## Format / resize করে আগের ফাইলগুলো ফেরত রাখলে আগের মতো চলবে?

**হ্যাঁ, চলবে — যদি নিচের শর্তগুলো মেলে।** Partition-এর পরিচয় (নম্বর, UUID, সাইজ) আসলে গুরুত্বপূর্ণ নয়; গুরুত্বপূর্ণ হলো ভেতরে কী আছে আর কোন filesystem-এ আছে:

| জিনিস | Format/resize-এর প্রভাব |
|---|---|
| **System ফাইল** (`kernel`, `initrd.img`, `system.*`) | কোনো প্রভাব নেই। একই path-এ (`/amdandro/` বা root) একই filesystem-এ (ext4) ফেরত রাখলেই আগের মতো boot হবে |
| **Data** (apps/settings, `data/` folder বা `data.img`) | Backup **সম্পূর্ণ আর permission-সহ** হতে হবে (নিচে সঠিক পদ্ধতি)। শুধু system ফাইল ফেরত রাখলে fresh install-এর মতো চলবে, পুরানো apps/settings থাকবে না |
| **GRUB entry** | আমাদের `search --file /amdandro/kernel` entry UUID/partition নম্বরের ওপর নির্ভর করে না, তাই format (নতুন UUID) বা partition নম্বর বদলালেও চলবে। কিন্তু কোথাও `(hd0,gpt3)` বা `--fs-uuid` hard-code করা থাকলে সেটা ভাঙবে — entry আপডেট করতে হবে |
| **Partition সাইজ** | বড় করা নিরাপদ। ছোট করা যায় শুধু ফাঁকা জায়গা থাকলে, আর ছোট করার পরেও system+data+ভবিষ্যতের apps-এর জন্য যথেষ্ট ফাঁকা জায়গা থাকতে হবে। ব্যবহৃত জায়গার চেয়ে ছোট করা যায় না |
| **Filesystem type** | একই রাখতে হবে। ext4 → ext4 হলে উপরের সব প্রযোজ্য। ext4 → NTFS/FAT32 করলে `data/` folder পদ্ধতি ভাঙবে, `data.img` লাগবে (permissions Linux filesystem ছাড়া ঠিকমতো থাকে না) |

### সঠিক backup/restore পদ্ধতি (Live Linux থেকে)

Windows দিয়ে NTFS/FAT32-এ কপি করলে Linux permission, ownership আর symlink নষ্ট হয় — ফাইল দেখতে একই থাকলেও Android-এর data ভাঙতে পারে (app crash/bootloop)। তাই Live Linux থেকেই tar দিয়ে করো:

```bash
# Backup (target partition mount করা অবস্থায়, root হিসেবে — permission সংরক্ষণের জন্য)
sudo tar --xattrs --acls -czpf /mnt/backup/amdandro-backup.tar.gz -C /mnt/target amdandro

# Format/resize-এর পর নতুন partition-এ restore
sudo mount /dev/<TARGET> /mnt/target
sudo tar --xattrs --acls -xzpf /mnt/backup/amdandro-backup.tar.gz -C /mnt/target

# যাচাই — filesystem ঠিক আছে কিনা, ফাইলগুলো এসেছে কিনা
sudo e2fsck -fn /dev/<TARGET>     # resize-এর পর অবশ্যই, unmounted অবস্থায়
ls -lh /mnt/target/amdandro/
```

সতর্কতা: (ক) Resize/format শুধু **unmounted** target partition-এ করবে, কখনো ESP বা Windows partition-এ নয় — এই প্রশ্নের প্রেক্ষাপট হলো শুধু AmdAndro-এর নিজের partition। (খ) Format করলে নতুন UUID তৈরি হয় — কোনো config-এ UUID লেখা থাকলে আপডেট করো (আমাদের `search --file` entry-তে লাগে না)। (গ) Restore-এর পর path হুবহু আগের মতো হতে হবে — `SRC=/amdandro` থাকলে ফাইল আবার `/amdandro/`-তেই রাখতে হবে, root-এ ফেললে entry মিলবে না।
