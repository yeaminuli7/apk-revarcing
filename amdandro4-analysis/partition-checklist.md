# টার্গেট PC ডায়াগনস্টিক + সঠিক ইনস্টল চেকলিস্ট

> ⚠️ ধাপ ৩-এ ডিস্কের সব ডাটা মুছে যাবে। ডিস্কে Windows/জরুরি ডাটা থাকলে সেগুলোর ব্যাকআপ নাও, অথবা আলাদা খালি ডিস্ক ব্যবহার করো।

## ধাপ ০ — এখনকার অবস্থা জেনে নাও (কিছু না মুছে)

Installer-এর পার্টিশন স্ক্রিনে যা দেখছ লিখে রাখো:
- [ ] ডিস্কের নাম/সাইজ দেখা যাচ্ছে তো? (দেখা না গেলে → H3: AHCI/ড্রাইভার প্রবলেম, ধাপ ১)
- [ ] পার্টিশনগুলোর সাইজ কত কত? প্রথম পার্টিশনটা ~100 MB–2 GB FAT32 কি?
- [ ] "EFI partition not found / esp_error" — হুবহু কোন লেখাটা আসে?

## ধাপ ০.৫ — Windows থেকেই যাচাই করো partition-টা আসল ESP-type কিনা ⭐ (সবচেয়ে জরুরি)

> installer-এর `"This is not an EFI System Partition"` চেকটা শুধু `fdisk -l`-এর লেখা দেখে — partition-এর **ভেতরের ফাইল** দেখে না। তাই ভেতরে Windows/Linux EFI ফাইল থাকলেও, partition-এর **type** `ef00` (GPT) / `0xEF` (MBR) না হলে রিজেক্ট করবে। Windows-এই এখনই জানা যায়:

**PowerShell (Admin) চালিয়ে:**

```powershell
Get-Disk | Format-Table Number,FriendlyName,PartitionStyle,Size
Get-Partition -DiskNumber 0 | Format-List PartitionNumber,Type,GptType,MbrType,Size
```

(ডিস্ক নম্বরটা `Get-Disk`-এর আউটপুট থেকে নাও — সাধারণত Windows-ওয়ালা ডিস্ক 0।)

ফলাফল পড়ো:

| দেখলে | মানে | করণীয় |
|---|---|---|
| `PartitionStyle: GPT`, partition-এর `Type: System`, `GptType: {c12a7328-f81f-11d2-ba4b-00a0c93ec93b}` | Partition আসলেই ESP | তোমার ডিস্ক ঠিক আছে — কারণ ISO-র installer/fdisk (ধাপ ৫-এর fdisk আউটপুট পাঠাও)। Type বদলাবে না! |
| GPT, কিন্তু `GptType: {ebd0a0a2-b9e5-4433-87c0-68b6b72699c7}` (Microsoft Basic Data) বা অন্য GUID | ভেতরে EFI ফাইল থাকলেও partition-টা ESP-type নয় — **এটাই সম্ভবত তোমার কেস** | নিচের "type বদলানো" ধাপ করো (ডাটা মুছবে না) |
| `PartitionStyle: MBR`, `MbrType: 12` (0x0C, W95 FAT32) | একই, MBR সংস্করণ | নিচের MBR ধাপ করো |
| `MbrType: 239` (0xEF) | MBR-এ আসল EFI type আছে | installer-এর fdisk আউটপুট মিলছে না — ধাপ ৫ |

### Type বদলানো (শুধু type বদলায়, ফাইল/ডাটা অক্ষত থাকে) ⚠️ সঠিক disk/partition বেছে নাও

**GPT হলে** — Linux live USB shell থেকে (installer-এর "Open command-line shell" অথবা যেকোনো Linux live USB):

```sh
sgdisk --typecode=1:EF00 /dev/sda   # 1 = partition নম্বর, sda = তোমার SATA ডিস্ক — যাচাই করে নাও!
sgdisk -p /dev/sda                  # EF00 দেখাচ্ছে কিনা নিশ্চিত হও
```

অথবা Windows diskpart থেকে (GPT ডিস্কে):

```
diskpart
list disk
select disk 0
list partition
select partition 1
detail partition        ← Gpt Type GUID দেখে নিশ্চিত হও এটাই সেই partition
gpt type=c12a7328-f81f-11d2-ba4b-00a0c93ec93b
```

**MBR হলে** — Linux থেকে partition type byte `0xEF` করো:

```sh
sfdisk --part-type /dev/sda 1 ef    # disk ও partition নম্বর যাচাই করে!
fdisk -l /dev/sda                   # এখন "EFI (FAT-12/16/32)" লেখে কিনা দেখো
```

> ⚠️ **সতর্কতা:** (ক) Disk/partition নম্বর ভুল বাছলে অন্য partition-এর type বদলে গিয়ে অন্য OS বুট ভাঙতে পারে — প্রথমে `detail partition` / `fdisk -l` দিয়ে partition-এর সাইজ আর ভেতরের ফাইল (Windows ফোল্ডার) মিলিয়ে নিশ্চিত হও। (খ) যেই partition থেকে Windows UEFI মোডে বুট হয়, সেটার type এমনিতেই `ef00` হতে বাধ্য — সেটার type বদলানোর দরকার নেই, বদলাবে না। (গ) এটা করার আগে পার্টিশনের ছবি/আউটপুট নোট রাখো, প্রয়োজনে ফেরত আনা যায় একই কমান্ডে পুরানো GUID/byte দিয়ে।

### Installer-এর নিজের shell থেকেও দেখতে পারো

ESP select স্ক্রিনে **"Open command-line shell"** আছে। সেখানে:

```sh
fdisk -l | grep -E "Disklabel|EFI|FAT|Microsoft"
blkid /dev/sda*
```

তুমি যে partition select করেছিলে, fdisk তার পাশে কী লেখে — "EFI System" নাকি "Microsoft basic data" / "W95 FAT32" — সেটাই installer-এর সিদ্ধান্তের কারণ। এই আউটপুটটা agent-কে পাঠালে সমস্যা চূড়ান্তভাবে বন্ধ করা যাবে।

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
