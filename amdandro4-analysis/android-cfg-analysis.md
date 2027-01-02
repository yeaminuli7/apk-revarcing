# `android.cfg` বিশ্লেষণ — AmdAndro4-এর ভেতরের GRUB লজিক

**ফাইল:** `provided/android.cfg` (তুমি পাঠিয়েছো, 2027-01-01)
**SHA-256:** `599935e32a06cf82334ae7d30e9b015c3044d68ddd2df322fde816c6e092da84` · 157 লাইন, 4906 bytes
**পরিচয়:** লাইন ২১-এ title hardcode করা — `BlissOS-14.10.3 2024-10-12`। মানে AmdAndro4 ISO-টা (সম্ভবত) **BlissOS 14.10.3 (build 2024-10-12)** ভিত্তিক / repackage। ISO-র root listing আর main `grub.cfg` পেলে এটা চূড়ান্তভাবে নিশ্চিত করা যাবে।

---

## 1. এই ফাইলটা আসলে কী করে

এটা ISO-র GRUB-এর menu বানানোর script (সাধারণত main `grub.cfg` এটাকে `source` করে)। মূল ফাংশনদুটো:

```grub
function add_boot_entry {          # লাইন 5-15
  menuentry "$2" "$@" --class android-x86 {
    set root=$android
    if [ ! -e $2/kernel ]; then search --no-floppy --set root -f $2/kernel; fi
    set kd=$2
    shift 3
    linux $kd/kernel root=/dev/ram0 BOOT_IMAGE=$kd/kernel $src $@
    initrd $kd/initrd.img
  }
}
function add_entry {               # লাইন 19-24
  set title="BlissOS-14.10.3 2024-10-12 $1"
  add_boot_entry "$kdir" "$title" "$@"
}
```

**সবচেয়ে গুরুত্বপূর্ণ লাইন ১৩:** আসল boot parameter হলো
`root=/dev/ram0 BOOT_IMAGE=<dir>/kernel < $src > <entry-এর parameter>`
— এখানে **`androidboot.hardware=` নেই!** আগের guide-এর template-এ আমি এই parameter-টা অনুমান করে বসিয়েছিলাম; আসল ফাইলে নেই, তাই manual entry-তেও **যোগ করো না** (যদি না main `grub.cfg`-এর `$src`-এ থাকে — সেটা দেখতে main `grub.cfg` লাগবে)।

### variable গুলো কোথা থেকে আসে

| Variable | মানে | কোথায় set হয় |
|---|---|---|
| `$kdir` | kernel/initrd/system যে folder-এ (ISO-তে খালি/রুট হলে `/kernel`) | main `grub.cfg` (এখনো পাইনি) |
| `$live` | menu title-এর prefix | main `grub.cfg` |
| `$src` | system কোথা থেকে নেবে — hard disk boot-এ `SRC=...`, Ventoy/ISO-scan হলে লাইন ৮৮ অনুযায়ী `iso-scan/filename=$isofile` হয়ে যায় | main `grub.cfg` / এই ফাইলের লাইন ৮৭-৮৯ |
| `$android` | `/kernel` খুঁজে পাওয়া partition (লাইন ৯১: `search --set android -f $kdir/kernel`) | এই ফাইল, লাইন ৯১ |

### menu-তে যা যা তৈরি হয়

- **Main entry গুলো:** Live (শুধু `quiet`), Default w/FFMPEG, PC-Mode, PC-Mode w/FFMPEG
- **Installation entry** — শুধু যদি kernel-এর পাশে `install.img` থাকে (লাইন ১০১-১০৩): `INSTALL=1` দিয়ে installer চালু হয়। ⚠️ এটাই সেই installer যেটা ESP check-এ আটকায় — **manual install-এর জন্য এই entry select করবে না।**
- **VM Options / Debugging submenu:** `nomodeset HWACCEL=0` (No HW Acceleration), `DEBUG=2` (Debug), `GRALLOC=gbm/minigbm/...` — GPU সমস্যায় এগুলো fallback হিসেবে কাজে লাগবে।
- **Advanced options:** `SETUPWIZARD=0`, `AUTO_INSTALL=0` (Auto Install to specified harddisk), `AUTO_INSTALL=update`
- **অন্য OS chainload** (লাইন ১৩৯-১৫০): ESP-তে `EFI/Microsoft/Boot/bootmgfw.efi` থাকলে **Windows entry** নিজে থেকেই menu-তে আসে (শর্ত: ESP হতে হবে `hd0/hd1`-এর `gpt1/gpt2` বা `msdos1/msdos2`-তে) [1](https://unix.stackexchange.com/questions/686813/problem-adding-android-bliss-os-to-grub)।
- শেষে `custom.cfg` সোর্স করে (লাইন ১৫৩-১৫৭) — নিজের entry যোগ করার জন্যে ওইটাই অফিসিয়াল হুক।

## 2. এই ফাইল থেকে পাওয়া manual install-এর সঠিক entry

Target partition-এ ফাইলগুলো `/amdandro/` folder-এ রাখলে (ext4), ESP-র GRUB-এ এই entry-ই যথেষ্ট — partition নম্বর লাগবে না, `search` নিজে খুঁজে নেবে:

```
menuentry "AmdAndro4" {
  search --no-floppy --file --set=root /amdandro/kernel
  linux /amdandro/kernel root=/dev/ram0 BOOT_IMAGE=/amdandro/kernel SRC=/amdandro quiet
  initrd /amdandro/initrd.img
}
```

ভ্যারিয়েন্ট (প্রয়োজন হলে `quiet`-এর জায়গায়/পাশে):
- PC-Mode চাইলে: `... SRC=/amdandro PC_MODE=1 quiet`
- কালো স্ক্রিন হলে: `... SRC=/amdandro nomodeset HWACCEL=0 quiet`
- সমস্যা ধরতে: `... SRC=/amdandro DEBUG=2`

## 3. দুটো পথ — কোনটা এখন নেবে

**পথ ১ (সহজ, স্টক ফাইল ব্যবহার করে):** Target partition-এর **root-এ** ফাইলগুলো রাখো (`/kernel`, `/initrd.img`, `/system.*`, `/data/` folder), ESP-তে ISO-র পুরো EFI boot folder-এর সব ফাইল (grubx64.efi + সব module + `grub.cfg` + এই `android.cfg`) একটা নতুন `EFI/amdandro/` folder-এ কপি করো, `efibootmgr` entry বানাও। Stock `grub.cfg` + `android.cfg` নিজে `/kernel` খুঁজে menu বানাবে — Windows chainload entry-টাও আসতে পারে। `install.img` কপি করলে "Installation" entry-ও আসবে, কিন্তু সেটা **select করবে না** (ESP check আবার আসবে)।

**পথ ২ (custom entry):** ফাইলগুলো `/amdandro/` folder-এ রেখে উপরের §2-এর entry ব্যবহার করো। ESP-তে GRUB-এর module ফাইলগুলোও কপি করতে হবে যাতে `grubx64.efi` module খুঁজে পায় — শুধু `.efi` ফাইল একা কপি করলে চলবে না।

দুটো ক্ষেত্রেই ESP-তে Windows-এর `EFI\Microsoft\` আর `EFI\BOOT\BOOTX64.EFI`-তে হাত দেবে না। Secure Boot OFF রাখো।

## 4. এখনো যা লাগবে (Live Linux থেকে ১ মিনিটের কাজ)

এই `android.cfg` ছাড়াও main `grub.cfg` থাকে, যেটা `$kdir`/`$live`/`$src` set করে — পাথ ১ ঠিকমতো চলবে কিনা সেটা জানতে ওটা লাগবে। ISO mount করা অবস্থায়:

```bash
ls /mnt/iso                      # system.efs নাকি system.sfs নাকি system.img — আসল নাম
cat /mnt/iso/boot/grub/grub.cfg  # kdir/src/live সেটিং দেখতে
ls /mnt/iso/efi/boot/            # ESP-তে কী কী কপি করতে হবে (grubx64.efi, *.mod, ...)
```

এই তিনটার আউটপুট পাঠালে পথ ১/২-এর কোনটা তোমার ISO-র জন্য ঠিক, এবং হুবহু ready entry বানিয়ে দেওয়া যাবে।

## 5. কোন folder-এ কোন config file? (ESP layout)

GRUB EFI boot-এর নিয়মটা এক লাইনে: **firmware → `grubx64.efi` লোড করে → GRUB তার নিজের folder-এ (prefix) `grub.cfg` খোঁজে → সেই `grub.cfg` প্রয়োজনে একই folder-এর `android.cfg`-কে source করে → তারপর kernel-এর partition খুঁজে kernel/initrd লোড করে।** তাই config-এর জায়গা নির্ভর করে কোন `.efi` ফাইলটা firmware লোড করছে তার ওপর, আলাদা করে কোনো partition-এ `boot` folder লাগবে তার ওপর নয়।

### তোমার setup-এর জন্য সঠিক layout (Windows-এর disk ESP)

```
ESP (FAT32, /mnt/esp হিসেবে mount করা):
  EFI/
    Microsoft/Boot/bootmgfw.efi     ← Windows, ছোঁবে না
    BOOT/BOOTX64.EFI                ← Windows fallback, ছোঁবে না
    amdandro/                       ← তুমি নতুন folder বানাবে
      grubx64.efi
      grub.cfg                      ← GRUB অটো-লোড করে (নাম হুবহু grub.cfg, ছোট হাতের)
      android.cfg                   ← স্টক grub.cfg এটাকে source করে
      *.mod, *.lst, fonts/, theme/  ← ISO-র EFI boot folder থেকে সবকিছু, শুধু .efi একা নয়
```

এবং `efibootmgr` entry-টা এই folder-টাই point করবে: `-l '\EFI\amdandro\grubx64.efi'`। GRUB ওই folder-কেই prefix হিসেবে ব্যবহার করবে, তাই একই folder-এ `grub.cfg` + `android.cfg` + module থাকলেই হলো।

### "boot" নামের folder কখন লাগে?

| পরিস্থিতি | config কোথায় যায় |
|---|---|
| **নিজের pendrive/USB থেকে UEFI boot** (firmware fallback মোড) | `EFI\BOOT\`-এর ভেতরে: `BOOTX64.EFI` (=grubx64.efi-এর কপি) + `grub.cfg` + `android.cfg` + module — USB-র নিজের ESP হলে folder-এর নাম `BOOT` হতে হবে, কারণ firmware ওই পাথটাই খোঁজে |
| **Windows-এর disk ESP থেকে নিজের entry-তে boot** (তোমার কেস) | `EFI\amdandro\`-এ (উপরের layout) — `BOOT` folder লাগবে না, Windows-এর `EFI\BOOT\` অপরিবর্তিত থাকবে |
| **Legacy/BIOS boot** | partition-এর root-এ `boot/grub/` folder-এ: GRUB core-এর পরের ধাপে `boot/grub/grub.cfg` লোড হয় (এই `android.cfg`-এর ৮৩-৮৫ লাইনে ISO loop boot-এ `prefix=/boot/grub` সেট করা আছে) |

### একের অধিক config file থাকলে সমস্যা?

**সাধারণত না — সমস্যা হয় শুধু নির্দিষ্ট কয়েকটা ক্ষেত্রে:**

- ✅ **নিরাপদ:** ভিন্ন ভিন্ন folder-এ ভিন্ন `grub.cfg` (যেমন `EFI\Microsoft\` পাশে `EFI\amdandro\grub.cfg`, পুরানো `EFI\ubuntu\grub.cfg`) — boot-এর সময় GRUB শুধু **তার নিজের prefix folder-এর** `grub.cfg`-টাই লোড করে, বাকিগুলো পড়ে থাকে, কোনো conflict হয় না।
- ✅ **নিরাপদ:** একই folder-এ `grub.cfg` + `android.cfg` + `custom.cfg` — এটা স্টক Bliss layout-ই (main `grub.cfg` → `android.cfg` source করে, শেষে `custom.cfg` source হয়, লাইন ১৫৩-১৫৭)।
- ⚠️ **সমস্যা:** `grub.cfg` খুঁজে না পাওয়া — config অন্য folder-এ রাখলে (যেমন grubx64.efi আছে `EFI\amdandro\`-তে, কিন্তু `grub.cfg` রাখলে target ext4 partition-এ) GRUB menu ছাড়াই `grub>` prompt / rescue-তে আটকাবে। **Config সবসময় grubx64.efi-এর ঠিক একই folder-এ।**
- ⚠️ **সমস্যা:** দুটো main config দুইভাবে `$kdir`/`$src` set করে দুটোই source করে দিলে — শেষেরটাই কার্যকর হয়, আগের entry গুলো ভুল পাথ নিয়ে তৈরি হতে পারে। এক folder-এ একটাই `grub.cfg` রাখো; বাড়তি entry লাগলে `custom.cfg`-এ যোগ করো।
- ⚠️ **মনোযোগ:** একই folder-এ দুটো `grub.cfg` নামের ফাইল রাখা যায় না (filesystem একই নাম দুবার নেয় না) — "একাধিক config" বলতে ভিন্ন নামের ফাইল (`android.cfg`, `custom.cfg`) বা ভিন্ন folder-এর কথা বোঝায়, দুটোতেই উপরের নিয়ম।

**সারসংক্ষেপ:** Target (ext4) partition-এ শুধু Android-এর ফাইল (`kernel`, `initrd.img`, `system.*`, `data/`) — কোনো config সেখানে লাগবে না। সব GRUB config ESP-র `EFI\amdandro\` folder-এ, `grubx64.efi`-এর ঠিক পাশে।

### ESP-তে ফাইল কপি না হলে (সাধারণত: জায়গা শেষ)

Windows-এর ESP প্রায়ই মাত্র 100 MB হয় আর প্রায় ভর্তি থাকে, তাই পুরো ISO EFI folder (module + theme-সহ) কপি করতে গিয়ে `No space left on device` আসতে পারে। ক্রম অনুযায়ী চেষ্টা করো:

**1. প্রথমে কারণটা নিশ্চিত করো:**

```bash
df -h /mnt/esp                          # Avail কত আছে?
sudo du -sh /mnt/esp/EFI/*              # কোন folder কত জায়গা নিচ্ছে?
mount | grep esp                        # read-only mount হয়ে আছে কিনা
```

`Avail` প্রায় 0 হলে জায়গার সমস্যা। Mount `ro` (read-only) দেখালে: `sudo mount -o remount,rw /mnt/esp`।

**2. পুরানো Linux-এর অবশিষ্টাংশ পরিষ্কার করো (থাকলে):** আগের Linux সরিয়ে দিলেও ESP-তে `EFI\ubuntu\` folder আর তার boot entry থেকে যেতে পারে। দরকার না হলে সেটা মুছে (আগে অন্য জায়গায় backup) কয়েক–বিশ MB জায়গা মিলবে। `EFI\Microsoft\` আর `EFI\BOOT\BOOTX64.EFI`-তে হাত দেবে না।

**3. আগে minimal সেট কপি করে দেখো:** শুধু `grubx64.efi` (কয়েক MB) + `grub.cfg` + `android.cfg` কপি করে test boot করো। GRUB যদি module না পেয়ে এরর দেয় (`normal.mod` ইত্যাদি), তখন শুধু `*.mod` ফাইলগুলো যোগ করো — theme/font folder সাধারণত সবার আগে বাদ দেওয়া যায়। ISO-র EFI folder-এর সাইজ আগে দেখে নেবে: `du -sh /mnt/iso/efi/boot/*`।

**4. তাও না হলে: আলাদা নতুন ESP partition বানাও (সবচেয়ে নিরাপদ বড় সমাধান)।** হ্যাঁ, এটা করা যায় এবং Windows ESP-র কোনো ক্ষতি হয় না — firmware যেকোনো ESP partition-এর entry boot করতে পারে:

- Live Linux-এর GParted-এ target ext4 partition-টা **512 MB ছোট** করো (অথবা আগে সরানো Linux partition-এর বাকি unallocated জায়গা থাকলে সেটাই ব্যবহার করো)।
- নতুন **512 MB, FAT32, flag: `esp`** partition বানাও (label `AMDESP` দিলে চিনতে সুবিধা)।
- সেখানে mount করে `EFI/amdandro/` folder বানিয়ে সব GRUB ফাইল কপি করো।
- Entry বানাও নতুন partition নম্বর দিয়ে: `sudo efibootmgr -c -d /dev/sda -p <নতুন_no> -L "AmdAndro4" -l '\EFI\amdandro\grubx64.efi'`

**5. বিদ্যমান ESP বড় করা (শেষ অবলম্বন, ঝুঁকিপূর্ণ):** ESP সাধারণত disk-এর প্রথম partition, তার ঠিক পরেই MSR/Windows partition থাকায় ESP বড় করতে হলে পরের partition গুলো সরাতে হয় — GParted-এ ধীর আর ঝুঁকিপূর্ণ কাজ। ESP-র সব ফাইল আগে backup নেওয়া ছাড়া করবে না। নতুন আলাদা ESP (ধাপ ৪) প্রায় সব ক্ষেত্রে এর চেয়ে ভালো।

> উন্নত বিকল্প (ঐচ্ছিক): `grub-install --target=x86_64-efi --efi-directory=/mnt/esp --boot-directory=/mnt/target/boot` দিয়ে শুধু `grubx64.efi` ESP-তে রেখে module/config target ext4 partition-এর `boot/grub/`-এ রাখা যায় — কিন্তু live pendrive-এর GRUB version-এর সাথে mismatch-এর ঝুঁকি আছে, প্রথমবারের জন্য ধাপ ৪-ই সহজ।
