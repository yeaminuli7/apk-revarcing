#!/usr/bin/env python3
"""
extract-and-analyze.py — AmdAndro4.iso (Android-x86 জাতীয় ISO) বিশ্লেষক।

শুধু Python স্ট্যান্ডার্ড লাইব্রেরি ব্যবহার করে, কোনো এক্সটার্নাল টুল
(xorriso/7z/mtools) লাগে না। যা যাচাই করে:

  1. ISO9660 + El Torito বুট ক্যাটালগ (BIOS 0x00 / EFI 0xEF ভ্যালিডেশন এন্ট্রি)
  2. EFI বুট ইমেজের (El Torito / efiboot.img) ভেতরের FAT ফাইলসিস্টেম:
     EFI\BOOT\BOOTX64.EFI, grubx64.efi, mmx64.efi, shim, grub.cfg আছে কিনা
  3. ISO-র ভেতরের সব .cfg/.conf/.txt/.lst আর আকারে ছোট স্ক্রিপ্ট
  4. initrd.img (gzip/xz হলে ডিকম্প্রেস করে) ভেতরের cpio আর্কাইভের
     installer/init স্ক্রিপ্টে ESP/EFI খোঁজার লজিক (esp/ef00/vfat/
     efibootmgr/grub-install/parted/blkid ইত্যাদি লাইন-সহ)
  5. grub.cfg-এর এন্ট্রিগুলো (root=/kernel পাথ ভুল থাকলে বুট ফেইলের কারণ)

ব্যবহার:
  python3 extract-and-analyze.py AmdAndro4.iso
  python3 extract-and-analyze.py AmdAndro4.iso -o report.md --extract-dir out/
  python3 extract-and-analyze.py ./extracted-iso-dir/   # ডিরেক্টরি মোডও চলে

আউটপুট: Markdown রিপোর্ট (ডিফল্ট: <iso নাম>.amdandro4-report.md) + কনসোল সামারি।
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import lzma
import os
import re
import struct
import sys
import zlib
from pathlib import Path

SECTOR = 2048
MAX_TEXT = 5 * 1024 * 1024          # এর চেয়ে বড় ফাইল টেক্সট হিসেবে পড়ি না
MAX_REPORT_TEXT_PER_FILE = 6000
KEYWORDS = re.compile(
    r"(esp|efi|ef00|efibootmgr|grub-install|grub2|bootx64|bootia32|"
    r"parted|fdisk|sgdisk|gdisk|\bgpt\b|vfat|fat32|blkid|"
    r"/proc/partitions|mount.*efi|efivars|secure.?boot)", re.IGNORECASE)
TEXT_SUFFIXES = {".cfg", ".conf", ".txt", ".lst", ".sh", ".menu", ".theme"}
SCRIPT_HINTS = ("install", "init", "grub", "efi", "esp", "boot")


def sha256_of(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def le16(b: bytes, off: int) -> int:
    return struct.unpack_from("<H", b, off)[0]


def le32(b: bytes, off: int) -> int:
    return struct.unpack_from("<I", b, off)[0]


# ---------------------------------------------------------------- ISO9660
class Iso9660:
    def __init__(self, data: bytes):
        self.data = data
        self.joliet = False
        self.pvd = None
        self.svd = None  # Joliet Supplementary Volume Descriptor (থাকলে)
        self._find_descriptors()

    def _sector(self, n: int) -> bytes:
        return self.data[n * SECTOR:(n + 1) * SECTOR]

    def _find_descriptors(self):
        for sec in range(16, 64):
            d = self._sector(sec)
            if len(d) < 7 or d[1:6] != b"CD001":
                continue
            if d[0] == 1 and self.pvd is None:
                self.pvd = d
            elif d[0] == 2:  # supplementary volume descriptor
                # Joliet escape sequences start with %/@, %/C, %/E at offset 88
                esc = d[88:91]
                if esc in (b"%/@", b"%/C", b"%/E"):
                    self.joliet = True
                    self.svd = d
            elif d[0] == 255:
                break
        if self.pvd is None:
            raise ValueError("Primary Volume Descriptor পাওয়া যায়নি — এটা ISO9660 ISO নয়?")

    def volume_id(self) -> str:
        raw = self.pvd[40:72]
        return raw.decode("utf-8", "replace").strip()

    # -- directory records -------------------------------------------------
    def _parse_name(self, raw: bytes, rr_name: str | None, mode: str = "primary") -> str:
        if rr_name:
            return rr_name
        if mode == "joliet":
            try:
                name = raw.decode("utf-16-be")
                return name.split(";")[0].rstrip(".")
            except Exception:
                pass
        name = raw.decode("ascii", "replace")
        name = name.split(";")[0]
        if name.endswith("."):
            name = name[:-1]
        return name.lower()

    @staticmethod
    def _rock_ridge_name(rec: bytes) -> str | None:
        """Directory record-এর system-use অংশ থেকে NM রেকর্ড (লম্বা নাম) বের করো।"""
        name_len = rec[32]
        off = 33 + name_len
        if off % 2:
            off += 1
        chunks = []
        while off + 5 <= len(rec):
            sig = rec[off:off + 2]
            length = rec[off + 2]
            if length < 5 or off + length > len(rec) + 5:
                break
            if sig == b"NM":
                flags = rec[off + 5]
                payload = rec[off + 6:off + length]
                if flags & 0x01:        # CONTINUE — পরের NM-এও আছে
                    chunks.append(payload)
                else:
                    chunks.append(payload)
                    if flags & 0x02:    # CURRENT ('.') — নাম নয়
                        return None
                    if flags & 0x04:    # PARENT ('..')
                        return None
                    break
            off += length
        if chunks:
            return b"".join(chunks).decode("utf-8", "surrogateescape")
        return None

    def _read_dir(self, extent: int, size: int, mode: str = "primary") -> list[dict]:
        entries = []
        start = extent * SECTOR
        buf = self.data[start:start + size]
        pos = 0
        while pos + 34 <= len(buf):
            reclen = buf[pos]
            if reclen == 0:
                # পরের সেক্টরে skip
                pos += SECTOR - (pos % SECTOR)
                continue
            rec = buf[pos:pos + reclen]
            if len(rec) < 34:
                break
            f_extent = le32(rec, 2)
            f_size = le32(rec, 10)
            flags = rec[25]  # 18..24 recording date (7), 25 = file flags
            name_len = rec[32]
            raw_name = rec[33:33 + name_len]
            if raw_name not in (b"\x00", b"\x01"):  # '.' / '..' বাদ
                rr = self._rock_ridge_name(rec) if mode == "primary" else None
                entries.append({
                    "name": self._parse_name(raw_name, rr, mode),
                    "extent": f_extent,
                    "size": f_size,
                    "is_dir": bool(flags & 0x02),
                    "_rr": bool(rr),
                    "_mode": mode,
                })
            pos += reclen
        return entries

    def _walk_descriptor(self, desc: bytes, mode: str) -> list[dict]:
        root_rec = desc[156:190]
        root_extent, root_size = le32(root_rec, 2), le32(root_rec, 10)
        out: list[dict] = []
        seen_dirs: set[int] = set()

        def recurse(extent: int, size: int, prefix: str, depth: int):
            if depth > 16 or extent in seen_dirs:
                return
            seen_dirs.add(extent)
            for e in self._read_dir(extent, size, mode):
                path = f"{prefix}{e['name']}"
                out.append(dict(e, path=path))
                if e["is_dir"]:
                    recurse(e["extent"], e["size"], path.rstrip("/") + "/", depth + 1)

        recurse(root_extent, root_size, "/", 0)
        return out

    def walk(self) -> list[dict]:
        """Primary (ASCII+RockRidge) আর Joliet ট্রি — দুটোই পড়ে extent অনুযায়ী
        মার্জ করো; নামের অগ্রাধিকার: RockRidge > Joliet > primary 8.3।"""
        merged: dict[tuple, dict] = {}
        rank = {}
        order = []
        trees = [(self.pvd, "primary")]
        if self.svd is not None:
            trees.append((self.svd, "joliet"))
        for desc, mode in trees:
            for e in self._walk_descriptor(desc, mode):
                key = (e["extent"], e["size"], e["is_dir"])
                r = 3 if e.get("_rr") else (2 if mode == "joliet" else 1)
                if key not in merged:
                    merged[key] = e
                    rank[key] = r
                    order.append(key)
                elif r > rank[key]:
                    # ভালো নাম পেলে path-টাও বদলাও; সাব-ফাইলগুলোর path prefix
                    # পুরানো নামে থেকে যেতে পারে — সেটা নিচে পুনর্নির্মাণ করা হবে
                    merged[key] = e
                    rank[key] = r
        # path পুনর্নির্মাণ: extent->নাম ম্যাপ দিয়ে সব এন্ট্রির ঠিকানা সাজাও
        by_extent = {k[0]: v["name"] for k, v in merged.items() if v["is_dir"]}
        result = []
        for key in order:
            e = dict(merged[key])
            # subtree prefix-এর জন্য parent chain আন্দাজ করা কঠিন; তাই
            # walk-এর সময়কার path-ই রাখি, শুধু নামটা ভালোটা দিয়ে বদলাই
            parent = e["path"].rsplit("/", 1)[0]
            e["path"] = (parent + "/" + e["name"]) if parent else "/" + e["name"]
            result.append(e)
        return result

    def read_file(self, extent: int, size: int) -> bytes:
        start = extent * SECTOR
        return self.data[start:start + size]


# ---------------------------------------------------------------- El Torito
def parse_el_torito(data: bytes) -> list[dict]:
    entries = []
    for sec in range(16, 64):
        d = data[sec * SECTOR:(sec + 1) * SECTOR]
        if len(d) < 7 or d[1:6] != b"CD001":
            continue
        if d[0] == 255:
            break
        if d[0] != 0:
            continue
        cat_lba = le32(d, 71)
        cat = data[cat_lba * SECTOR:(cat_lba + 1) * SECTOR]
        if len(cat) < 64:
            continue
        platform_names = {0x00: "BIOS/x86", 0x01: "PPC", 0x02: "SPARC",
                          0xEF: "EFI", 0xF0: "EFI (truncated?)"}
        # Validation entry (0): byte1 = platform ID — এর পরের initial/default
        # entry-র platform এটাই (section header-এর আগের এন্ট্রিগুলো এর অন্তর্গত)।
        validation_platform = cat[1] if len(cat) > 1 else 0
        current_platform = validation_platform
        remaining_in_section = None
        pos = 0
        while pos + 32 <= len(cat):
            e = cat[pos:pos + 32]
            ind = e[0]
            pos += 32
            if pos == 32:
                continue  # validation entry
            if ind == 0x91 or ind == 0x90:          # section header
                count = le16(e, 2)
                current_platform = e[7]
                remaining_in_section = count
                entries.append({
                    "kind": "section_header",
                    "platform": current_platform,
                    "platform_name": platform_names.get(current_platform, hex(current_platform)),
                    "entry_count": count,
                })
                continue
            if ind == 0x88:                          # bootable entry
                entries.append({
                    "kind": "boot_entry",
                    "platform": current_platform,
                    "platform_name": platform_names.get(current_platform, "?"),
                    "media": e[1],
                    "load_segment": hex(le16(e, 2)),
                    "system_type": e[4],
                    "sector_count": le16(e, 6),
                    "load_lba": le32(e, 8),
                })
                if remaining_in_section is not None:
                    remaining_in_section -= 1
                    if remaining_in_section <= 0:
                        current_platform = validation_platform
                        remaining_in_section = None
                continue
            if ind == 0x00 and remaining_in_section is None and pos > 64:
                # section ছাড়া trailing শূন্য এন্ট্রি — catalog শেষ
                if e == b"\x00" * 32:
                    break
        break  # প্রথম boot record-ই যথেষ্ট
    return entries


# ---------------------------------------------------------------- FAT (EFI image)
class FatImage:
    """efiboot.img / El Torito EFI ইমেজের জন্য minimal FAT12/16/32 রিডার।"""

    def __init__(self, data: bytes):
        if len(data) < 512 or data[510:512] not in (b"\x55\xaa", b"\x55\xaa"):
            # GPT/FAT ইমেজে বুট সিগনেচার না-ও থাকতে পারে; BPB দেখে সিদ্ধান্ত নিই
            pass
        self.data = data
        self.bps = le16(data, 11) or 512
        self.spc = data[13] or 1
        self.reserved = le16(data, 14)
        self.nfats = data[16] or 2
        self.root_entries = le16(data, 17)
        fat32_total = le32(data, 32)
        self.fat_size = le32(data, 36) if le32(data, 36) else le16(data, 22)
        self.is_fat32 = self.root_entries == 0 and fat32_total > 0
        self.root_cluster = le32(data, 44) if self.is_fat32 else 0
        self.fat_start = self.reserved * self.bps
        if self.is_fat32:
            self.data_start = self.fat_start + self.nfats * self.fat_size * self.bps
        else:
            root_secs = ((self.root_entries * 32) + (self.bps - 1)) // self.bps
            self.root_start = self.fat_start + self.nfats * self.fat_size * self.bps
            self.data_start = self.root_start + root_secs * self.bps
        self.oem = data[3:11].decode("ascii", "replace").strip()

    def _fat_entry(self, cluster: int) -> int:
        if cluster < 2:
            return 0
        if self.is_fat32:
            off = self.fat_start + cluster * 4
            return le32(self.data, off) & 0x0FFFFFFF
        if self.fat_size * self.bps >= 0x10000 * 2:  # FAT16 ধরি
            off = self.fat_start + cluster * 2
            return le16(self.data, off)
        # FAT12
        off = self.fat_start + cluster * 3 // 2
        val = le16(self.data, off)
        return (val >> 4) if (cluster & 1) else (val & 0x0FFF)

    def _cluster_bytes(self, cluster: int) -> bytes:
        if self.is_fat32 or True:
            off = self.data_start + (cluster - 2) * self.spc * self.bps
        return self.data[off:off + self.spc * self.bps]

    def _chain(self, start: int, size: int) -> bytes:
        out = bytearray()
        c = start
        guard = 0
        while 2 <= c < 0x0FFFFFF0 and guard < 100000:
            out += self._cluster_bytes(c)
            nxt = self._fat_entry(c)
            if nxt >= (0x0FFFFFF0 if self.is_fat32 else 0xFFF8):
                break
            c = nxt
            guard += 1
        return bytes(out[:size]) if size else bytes(out)

    def list_dir(self, cluster_or_offset: int, is_root: bool = False) -> list[dict]:
        if is_root and not self.is_fat32:
            raw = self.data[self.root_start:self.root_start + self.root_entries * 32]
        else:
            raw = self._chain(cluster_or_offset, 0)
        entries = []
        lfn_parts: list[str] = []
        for i in range(0, len(raw) - 31, 32):
            e = raw[i:i + 32]
            if e[0] == 0x00:
                break
            if e[0] == 0xE5:
                lfn_parts = []
                continue
            attr = e[11]
            if attr == 0x0F:  # LFN
                seq = e[0] & 0x1F
                chars = (e[1:11] + e[14:26] + e[28:32]).decode("utf-16-le", "replace")
                chars = chars.split("\x00")[0].replace("\uffff", "")
                while len(lfn_parts) < seq:
                    lfn_parts.append("")
                if 1 <= seq <= len(lfn_parts):
                    lfn_parts[seq - 1] = chars
                continue
            short = e[0:8].decode("ascii", "replace").strip()
            ext = e[8:11].decode("ascii", "replace").strip()
            name = "".join(lfn_parts).strip() or (short + ("." + ext if ext else ""))
            lfn_parts = []
            cluster = le16(e, 26) | (le16(e, 20) << 16 if self.is_fat32 else 0)
            entries.append({
                "name": name,
                "is_dir": bool(attr & 0x10),
                "size": le32(e, 28),
                "cluster": cluster,
            })
        return entries

    def walk(self) -> list[dict]:
        out: list[dict] = []

        def recurse(cluster: int, is_root: bool, prefix: str, depth: int):
            if depth > 8:
                return
            for e in self.list_dir(cluster, is_root):
                if e["name"] in (".", ".."):
                    continue
                path = prefix + e["name"]
                out.append(dict(e, path=path))
                if e["is_dir"] and e["cluster"] >= 2:
                    recurse(e["cluster"], False, path + "/", depth + 1)

        recurse(self.root_cluster if self.is_fat32 else 0, True, "/", 0)
        return out

    def read_file(self, cluster: int, size: int) -> bytes:
        return self._chain(cluster, size)


# ---------------------------------------------------------------- cpio (initrd)
def parse_newc_cpio(data: bytes) -> list[dict]:
    files = []
    off = 0
    while off + 110 <= len(data):
        if data[off:off + 6] != b"070701":
            break
        try:
            fields = [int(data[off + 6 + i * 8:off + 14 + i * 8], 16) for i in range(13)]
        except ValueError:
            break
        (_ino, _mode, _uid, _gid, _nlink, _mtime, fsize,
         _maj, _min, _rmaj, _rmin, namesize, _chk) = fields
        name_start = off + 110
        name = data[name_start:name_start + namesize - 1].decode("utf-8", "replace")
        data_start = name_start + namesize
        data_start += (4 - data_start % 4) % 4
        body = data[data_start:data_start + fsize]
        if name != "TRAILER!!!":
            files.append({"name": name, "size": fsize, "data": body})
        off = data_start + fsize
        off += (4 - off % 4) % 4
        if name == "TRAILER!!!":
            break
    return files


def decompress_maybe(raw: bytes) -> bytes:
    for fn in (gzip.decompress, lzma.decompress, zlib.decompress):
        try:
            out = fn(raw)
            if out:
                return out
        except Exception:
            continue
    return raw


# ---------------------------------------------------------------- helpers
def decode_text(raw: bytes) -> str:
    return raw.decode("utf-8", "replace")


def is_text_candidate(name: str, size: int) -> bool:
    p = Path(name.lower())
    if p.suffix in TEXT_SUFFIXES:
        return size <= MAX_TEXT
    base = p.name.split(";")[0]
    if "." not in base and size <= MAX_TEXT:
        return any(h in p.as_posix() for h in SCRIPT_HINTS)
    return False


def keyword_hits(text: str, max_hits: int = 60) -> list[str]:
    hits = []
    for i, line in enumerate(text.splitlines(), 1):
        if KEYWORDS.search(line):
            hits.append(f"{i}: {line.strip()[:200]}")
            if len(hits) >= max_hits:
                hits.append("… (আরও hits আছে, extract-dir-এ ফুল ফাইল দেখো)")
                break
    return hits


# ---------------------------------------------------------------- main analysis
def analyze(source: Path, extract_dir: Path | None) -> str:
    lines: list[str] = []
    add = lines.append
    add(f"# AmdAndro4 analysis — {source.name}\n")
    add(f"- Source: `{source}`")
    if source.is_file():
        add(f"- Size: {source.stat().st_size:,} bytes ({source.stat().st_size / 1e9:.2f} GB)")
        add(f"- SHA-256: `{sha256_of(source)}`\n")
    else:
        add("- Mode: extracted directory (size/SHA-256 প্রযোজ্য নয়)\n")

    if source.is_dir():
        files = []
        for p in sorted(source.rglob("*")):
            if p.is_file():
                files.append({"path": "/" + p.relative_to(source).as_posix(),
                              "size": p.stat().st_size,
                              "_fs": p,
                              "is_dir": False})
        label = "extracted directory"
        iso = None
        eltorito: list[dict] = []
    else:
        data = source.read_bytes()
        iso = Iso9660(data)
        label = "ISO9660"
        add(f"- Volume ID: `{iso.volume_id()}`  Joliet: **{'হ্যাঁ' if iso.joliet else 'না'}**")
        eltorito = parse_el_torito(data)
        files = iso.walk()
        for f in files:
            if not f["is_dir"]:
                f["_fs"] = None

    add(f"- Mode: {label}\n")

    def read_iso_file(entry: dict) -> bytes:
        if entry.get("_fs") is not None:
            return Path(entry["_fs"]).read_bytes()
        return iso.read_file(entry["extent"], entry["size"])

    # ---- El Torito ------------------------------------------------------
    add("## 1. El Torito বুট ক্যাটালগ\n")
    if eltorito:
        for e in eltorito:
            if e["kind"] == "section_header":
                add(f"- Section: platform `0x{e['platform']:02x}` ({e['platform_name']}), entries={e['entry_count']}")
            else:
                add(f"  - boot entry [{e['platform_name']}]: load_lba={e['load_lba']}, "
                    f"sector_count={e['sector_count']}, media={e['media']}, "
                    f"segment={e['load_segment']}, system_type=0x{e['system_type']:02x}")
    else:
        add("- ⚠️ El Torito ক্যাটালগ পাওয়া যায়নি (directory mode-এ এটা জানা সম্ভব নয়)।")
    efi_entries = [e for e in eltorito if e.get("platform") == 0xEF and e["kind"] == "boot_entry"]
    bios_entries = [e for e in eltorito if e.get("platform") == 0x00 and e["kind"] == "boot_entry"]
    add(f"- BIOS বুট এন্ট্রি: **{'আছে' if bios_entries else 'নেই'}** · "
        f"EFI বুট এন্ট্রি: **{'আছে' if efi_entries else 'NEI — UEFI বুট হবে না!'}**\n")

    # ---- file tree ------------------------------------------------------
    add("## 2. ISO-র ভেতরের ফাইলসমূহ\n")
    add("```")
    for f in files[:600]:
        add(f"{f['size'] if not f['is_dir'] else '<dir>':>12}  {f['path']}")
    if len(files) > 600:
        add(f"… আরও {len(files) - 600}টি এন্ট্রি")
    add("```\n")

    # ---- EFI FAT images ---------------------------------------------------
    add("## 3. EFI বুট ইমেজ (FAT) যাচাই\n")
    fat_images: list[tuple[str, bytes]] = []
    if iso is not None:
        for e in efi_entries:
            start = e["load_lba"] * SECTOR
            fat_images.append((f"ElTorito-EFI@{e['load_lba']}",
                               iso.data[start:start + max(e["sector_count"] * 512, 0)]))
    for f in files:
        low = f["path"].lower()
        if not f["is_dir"] and (low.endswith("efiboot.img") or low.endswith("efi.img")):
            fat_images.append((f["path"], read_iso_file(f)))

    efi_findings: dict[str, bool] = {}
    grub_cfg_texts: list[tuple[str, str]] = []
    seen_fat_hashes: set[str] = set()
    for name, blob in fat_images:
        blob_hash = hashlib.sha256(blob).hexdigest()
        if blob_hash in seen_fat_hashes:
            add(f"- (একই EFI ইমেজ আবার: `{name}` — El Torito ও ফাইল হিসেবে একই, skip করা হলো)\n")
            continue
        seen_fat_hashes.add(blob_hash)
        add(f"### `{name}` ({len(blob):,} bytes)")
        try:
            fat = FatImage(blob)
        except Exception as ex:
            add(f"- ⚠️ FAT পার্স করা যায়নি: {ex}\n")
            continue
        add(f"- OEM: `{fat.oem}` · {'FAT32' if fat.is_fat32 else 'FAT12/16'} · "
            f"bytes/sector={fat.bps}, sectors/cluster={fat.spc}")
        tree = fat.walk()
        add("```")
        for t in tree:
            add(f"{'<dir>' if t['is_dir'] else t['size']:>10}  {t['path']}")
        add("```")
        for t in tree:
            low = t["path"].lower()
            for key in ("bootx64.efi", "grubx64.efi", "mmx64.efi", "bootaa64.efi",
                        "shimx64.efi", "fbx64.efi"):
                if low.endswith("/" + key) or low == "/" + key:
                    efi_findings[key] = True
                    raw = fat.read_file(t["cluster"], t["size"])
                    pe = raw[:2] == b"MZ"
                    add(f"- `{t['path']}`: {t['size']:,} bytes, PE/MZ header: **{'হ্যাঁ' if pe else 'না ⚠️'}**")
            if low.endswith("grub.cfg") and not t["is_dir"]:
                grub_cfg_texts.append((f"{name}:{t['path']}",
                                       decode_text(fat.read_file(t["cluster"], t["size"]))))
        add("")
    if not fat_images:
        add("- ⚠️ কোনো EFI বুট ইমেজ পাওয়া যায়নি (ISO-তে El Torito EFI এন্ট্রি নেই এবং efiboot.img-ও নেই)।\n")
    for key, label2 in (("bootx64.efi", "BOOTX64.EFI (UEFI ফলব্যাক লোডার)"),
                        ("grubx64.efi", "grubx64.efi (GRUB EFI)")):
        add(f"- {label2}: **{'আছে ✓' if efi_findings.get(key) else 'নেই ✗'}**")
    add("")

    # ---- text files in ISO root tree --------------------------------------
    add("## 4. grub.cfg / কনফিগ ফাইলসমূহ\n")
    text_files: list[tuple[str, str]] = list(grub_cfg_texts)
    for f in files:
        if f["is_dir"]:
            continue
        low = f["path"].lower()
        if low.endswith("grub.cfg") or low.endswith("syslinux.cfg") or low.endswith("isolinux.cfg"):
            text_files.append((f["path"], decode_text(read_iso_file(f)[:MAX_TEXT])))
            if extract_dir:
                dest = extract_dir / f["path"].lstrip("/")
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(read_iso_file(f))
    if text_files:
        for name, text in text_files:
            add(f"### `{name}`")
            add("```")
            add(text[:MAX_REPORT_TEXT_PER_FILE])
            add("```")
    else:
        add("- কোনো grub.cfg/syslinux.cfg পাওয়া যায়নি ⚠️\n")

    # ---- initrd / installer scan -------------------------------------------
    add("## 5. initrd-র ভেতরের installer লজিক (ESP খোঁজা)\n")
    installer_hits_found = False
    for f in files:
        if f["is_dir"]:
            continue
        low = f["path"].lower()
        base = Path(low).name
        if not (base.startswith("initrd") or "ramdisk" in base or base == "initrd.img"):
            continue
        add(f"### initrd: `{f['path']}` ({f['size']:,} bytes)")
        raw = read_iso_file(f)
        plain = decompress_maybe(raw)
        add(f"- decompress-এর পর: {len(plain):,} bytes, cpio magic: "
            f"**{'হ্যাঁ' if plain[:6] == b'070701' else 'না (cpio নাও হতে পারে)'}**")
        if plain[:6] == b"070701":
            members = parse_newc_cpio(plain)
            add(f"- cpio-তে {len(members)}টি ফাইল")
            add("```")
            for m in members[:200]:
                add(f"{m['size']:>10}  {m['name']}")
            add("```")
            for m in members:
                if m["size"] == 0 or m["size"] > MAX_TEXT:
                    continue
                name_low = m["name"].lower()
                if not (any(h in name_low for h in SCRIPT_HINTS) or "." not in Path(name_low).name):
                    continue
                try:
                    text = decode_text(m["data"])
                except Exception:
                    continue
                hits = keyword_hits(text)
                esp = [h for h in hits if re.search(r"esp|ef00|vfat|fat32", h, re.I)]
                if hits:
                    installer_hits_found = True
                    add(f"- `{m['name']}` ESP/EFI-সংক্রান্ত লাইনসমূহ:")
                    for h in (esp or hits)[:40]:
                        add(f"  - `{h}`")
                    if extract_dir:
                        dest = extract_dir / "initrd" / m["name"].lstrip("/")
                        dest.parent.mkdir(parents=True, exist_ok=True)
                        dest.write_bytes(m["data"])
            if not installer_hits_found:
                add("- installer স্ক্রিপ্টে ESP-সংক্রান্ত লাইন পাওয়া যায়নি (অথবা initrd cpio নয়)।")
        add("")

    # ---- plain text scan (fallback, initrd না থাকলেও) ----------------------
    if not installer_hits_found:
        add("## 6. ISO-র টেক্সট/স্ক্রিপ্ট ফাইলে ESP/EFI স্ক্যান\n")
        any_hit = False
        for f in files:
            if f["is_dir"] or not is_text_candidate(f["path"], f["size"]):
                continue
            text = decode_text(read_iso_file(f))
            hits = keyword_hits(text, max_hits=40)
            esp = [h for h in hits if re.search(r"esp|ef00|vfat", h, re.I)]
            if esp:
                any_hit = True
                add(f"- `{f['path']}`:")
                for h in esp[:30]:
                    add(f"  - `{h}`")
                if extract_dir:
                    dest = extract_dir / f["path"].lstrip("/")
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_bytes(read_iso_file(f))
        if not any_hit:
            add("- কোনো টেক্সট ফাইলে esp/ef00/vfat লাইন পাওয়া যায়নি — installer লজিক সম্ভবত initrd-র ভেতরে "
                "(gzip cpio ডিকম্প্রেস করা যায়নি), অথবা বাইনারির ভেতরে। extract-dir-এ initrd-টা বের করে "
                "ম্যানুয়ালি `zcat initrd.img | cpio -idmv` দিয়ে দেখতে হবে।")
        add("")

    # ---- verdict ------------------------------------------------------------
    add("## 7. রায় (H1–H5-এর সাথে মিলিয়ে)\n")
    add(f"- El Torito EFI বুট এন্ট্রি: **{'আছে' if efi_entries else 'নেই'}** "
        f"→ নেই হলে H4 (USB UEFI বুটই হবে না; Rufus GPT/UEFI মোডে আবার লিখতে হবে)।")
    add(f"- BOOTX64.EFI: **{'আছে' if efi_findings.get('bootx64.efi') else 'নেই'}** · "
        f"grubx64.efi: **{'আছে' if efi_findings.get('grubx64.efi') else 'নেই'}** "
        f"→ না থাকলে ESP-তে GRUB লেখার ইমেজই ISO-তে নেই (installer-এর বাগ)।")
    add(f"- grub.cfg পাওয়া গেছে: **{'হ্যাঁ (' + ', '.join(n for n, _ in text_files) + ')' if text_files else 'না'}** "
        f"→ grub.cfg-এর `search --file` / `root=` পাথ ISO-র ভেতরের ফোল্ডার নামের সাথে মেলে কিনা ম্যানুয়ালি যাচাই করো।")
    add(f"- installer ESP-লজিক পাওয়া গেছে: **{'হ্যাঁ' if installer_hits_found else 'না (initrd চেক করো)'}** "
        f"→ পেলে দেখো: ef00 GUID চায় কিনা, vfat চায় কিনা, একই ডিস্কে ESP চায় কিনা, ESP না থাকলে auto-create করে কিনা (করে না হলে H1 নিশ্চিত)।")
    add("- ডিস্ক-সাইড কারণ (H2/H3: GPT/MBR, ESP GUID, RST/VMD মোড, NVMe/eMMC ড্রাইভার) "
        "এই রিপোর্ট থেকে জানা যায় না — `partition-checklist.md` ধাপ ০/৫-এর তথ্য লাগবে।")
    add("\n---\n_Auto-generated by extract-and-analyze.py — AmdAndro4 analysis_")
    return "\n".join(lines) + "\n"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="AmdAndro4.iso বিশ্লেষক (EFI/ESP যাচাই)")
    ap.add_argument("source", help="ISO ফাইলের পাথ অথবা extracted ISO ডিরেক্টরি")
    ap.add_argument("-o", "--out", help="রিপোর্ট আউটপুট পাথ (ডিফল্ট: <source>.amdandro4-report.md)")
    ap.add_argument("--extract-dir", help="grub.cfg + installer স্ক্রিপ্ট বের করে রাখার ডিরেক্টরি")
    args = ap.parse_args(argv)

    source = Path(args.source)
    if not source.exists():
        print(f"পাওয়া যায়নি: {source}", file=sys.stderr)
        return 2
    extract_dir = Path(args.extract_dir) if args.extract_dir else None

    try:
        report = analyze(source, extract_dir)
    except ValueError as ex:
        print(f"ত্রুটি: {ex}", file=sys.stderr)
        return 1

    out = Path(args.out) if args.out else source.with_suffix(source.suffix + ".amdandro4-report.md")
    if source.is_dir():
        out = Path(args.out) if args.out else source / "amdandro4-report.md"
    out.write_text(report, encoding="utf-8")
    print(report)  # কনসোলেও সামারি/ফুল রিপোর্ট
    print(f"\n[রিপোর্ট সংরক্ষিত: {out}]", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
