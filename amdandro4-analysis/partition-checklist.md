# টার্গেট PC ডায়াগনস্টিক + সঠিক ইনস্টল চেকলিস্ট

> ⚠️ ধাপ ৩-এ ডিস্কের সব ডাটা মুছে যাবে। ডিস্কে Windows/জরুরি ডাটা থাকলে সেগুলোর ব্যাকআপ নাও, অথবা আলাদা খালি ডিস্ক ব্যবহার করো।

## ধাপ ০ — এখনকার অবস্থা জেনে নাও (কিছু না মুছে)

Installer-এর পার্টিশন স্ক্রিনে যা দেখছ লিখে রাখো:
- [ ] ডিস্কের নাম/সাইজ দেখা যাচ্ছে তো? (দেখা না গেলে → H3: AHCI/ড্রাইভার প্রবলেম, ধাপ ১)
- [ ] পার্টিশনগুলোর সাইজ কত কত? প্রথম পার্টিশনটা ~100 MB–2 GB FAT32 কি?
- [ ] "EFI partition not found / esp_error" — হুবহু কোন লেখাটা আসে?

## ধাপ ১ — BIOS সেটিংস

- [ ] **Secure Boot: OFF**
- [ ] **CSM/Legacy Boot: OFF (UEFI only)** — USB থেকে UEFI মোডে বুট হচ্ছে কিনা নিশ্চিত হও (বুট মেনুতে `UEFI: <USB নাম>` বেছো, শুধু `<USB নাম>` নয়)
- [ ] **SATA Mode: AHCI** (RST / VMD / RAID থাকলে OFF) — এটা না করলে NVMe/SATA ডিস্ক installer-এ অদৃশ্য থাকতে পারে
- [ ] TPM থাকলে OFF (Bliss/Android-x86 ডকুমেন্টেশনের পরামর্শ)

## ধাপ ২ — USB স্টিক ঠিকভাবে বানাও

- Rufus: **Partition scheme = GPT**, **Target system = UEFI (non-CSM)**, লেখার মোড = **ISO image mode** (DD নয়)
- Ventoy ব্যবহার কোরো না (Android-x86-এ সমস্যা হতে পারে)
- অথবা Linux-এ: `dd if=AmdAndro4.iso of=/dev/sdX bs=4M status=progress` (সঠিক ডিভাইস বেছে নাও!)

## ধাপ ৩ — GPT + ESP + ext4 পার্টিশন বানাও (খালি ডিস্কে)

Installer → "Create/Modify partitions" → জিজ্ঞেস করলে **GPT** বেছে নাও:

1. পুরানো সব পার্টিশন ডিলিট করো (সতর্কতা: ডিস্কের সব ডাটা যাবে)
2. **New** → প্রথম সেক্টর ডিফল্ট → Size: `+512M` → Type: **`ef00`** → নাম (যদি চায়): `EFI`
3. ফাঁকা জায়গায় আবার **New** → বাকি পুরোটা → নাম: `ANDROID`
4. **Write → Quit**

(Windows-সহ dual-boot করলে: ধাপ ২-৩ করবে না — Windows-এর ESP (সাধারণত 100–500 MB FAT32) যেমন আছে তেমন রেখে, শুধু ফাঁকা জায়গায় ext4 পার্টিশন বানাও। তবে দু-ডিস্ক সেটআপে installer অন্য ডিস্কের ESP নাও চিনতে পারে — H2 দেখো।)

## ধাপ ৪ — ইনস্টল

1. টার্গেট পার্টিশন সিলেক্ট স্ক্রিনে প্রথমে **ESP পার্টিশন** সিলেক্ট করো (সাধারণত প্রথমটা, ~512 MB)
2. তারপর Android-এর **ext4 পার্টিশন** সিলেক্ট করে **ext4** ফরম্যাট করতে Yes বলো
3. "Do you want to install EFI GRUB2 bootloader?" → **Yes**; ESP ফরম্যাট করতে চাইলে Yes (⚠️ dual-boot-এ Windows-এর ESP ফরম্যাট করলে Windows বুট ভাঙবে — ESP ফরম্যাটে No দাও)
4. "install /system read-write?" → সাধারণত Yes
5. শেষে **Run Android-x86** অথবা Reboot

## ধাপ ৫ — তবুও এরর এলে: প্রমাণ সংগ্রহ

Installer বুট মেনুতে এন্ট্রি সিলেক্ট করে **Tab/e** চেপে কমান্ড লাইনে `DEBUG=2` যোগ করে বুট করো। এরপর যেকোনো শেল (যদি পাও) বা এরর স্ক্রিন থেকে এগুলো নোট/ছবি পাঠাও:

```
lsblk -o NAME,SIZE,FSTYPE,PARTTYPE,LABEL,MODEL
blkid
fdisk -l            (অথবা parted -l)
cat /proc/partitions
dmesg | grep -iE "nvme|mmc|sata|ahci|vmd|raid"
efibootmgr -v
ls /sys/firmware/efi/efivars/ 2>/dev/null; echo "exit=$?"
lsblk -f
```

সবচেয়ে গুরুত্বপূর্ণ তিনটা উত্তর:
1. ডিস্কটা **GPT না MBR**? (`fdisk -l`-এ "Disklabel type: gpt/dos")
2. কোনো পার্টিশনের TYPE `C12A7328-F81F-11D2-BA4B-00A0C93EC93B` (ESP GUID) আছে কি? কোন ডিস্কে?
3. এররটা হুবহু কী লেখে — `esp_error`, "EFI partition not found", GRUB install failed, নাকি অন্য কিছু?

এই তিনটা পেলেই সমস্যা H1/H2/H3/H5-এর কোনটায় আটকে আছে নিশ্চিত হওয়া যাবে, আর ISO-র ভেতরের installer স্ক্রিপ্টের সাথে মিলিয়ে ফিক্স (auto-create ESP patch) লেখা যাবে।
