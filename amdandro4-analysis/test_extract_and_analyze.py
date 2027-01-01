#!/usr/bin/env python3
"""extract-and-analyze.py-র regression test (directory-mode fixture + FAT পার্সার)।
চালানো:  python3 -m unittest amdandro4-analysis/test_extract_and_analyze.py
অথবা:    python3 amdandro4-analysis/test_extract_and_analyze.py"""
import gzip
import hashlib
import importlib.util
import pathlib
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("analyzer", HERE / "extract-and-analyze.py")
analyzer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(analyzer)


def _newc(name: str, data: bytes = b"") -> bytes:
    fields = [1, 0o100755, 0, 0, 1, 0, len(data), 0, 0, 0, 0, len(name) + 1, 0]
    h = b"070701" + b"".join(b"%08x" % f for f in fields) + name.encode() + b"\x00"
    h += b"\x00" * ((4 - len(h) % 4) % 4)
    return h + data + b"\x00" * ((4 - len(data) % 4) % 4)


def _build_fixture(root: pathlib.Path) -> None:
    (root / "boot/grub").mkdir(parents=True)
    (root / "boot/grub/grub.cfg").write_text(
        'menuentry "Android" {\n  linux /android/kernel quiet\n  initrd /android/initrd.img\n}\n')
    (root / "android").mkdir()
    script = (b"#!/bin/sh\n"
              b"# ESP = GPT ef00 + vfat\n"
              b'[ -n "$ESP" ] || die "esp_error: EFI system partition not found"\n'
              b"grub-install --target=x86_64-efi --efi-directory=$ESP_MNT\n")
    cpio = _newc("init", b"#!/bin/sh\nexec /install\n") + _newc("install", script) + _newc("TRAILER!!!")
    (root / "android/initrd.img").write_bytes(gzip.compress(cpio))


class DirectoryModeTest(unittest.TestCase):
    def test_finds_grub_cfg_and_installer_esp_logic(self):
        with tempfile.TemporaryDirectory() as td:
            root = pathlib.Path(td) / "iso"
            _build_fixture(root)
            report = analyzer.analyze(root, None)
            self.assertIn("/boot/grub/grub.cfg", report)
            self.assertIn("esp_error", report)
            self.assertIn("grub-install", report)
            self.assertIn("cpio-তে 2টি ফাইল", report)


class FatParserTest(unittest.TestCase):
    def test_fat32_listing_and_pe(self):
        import struct
        bps, spc, reserved, nfats, fat_secs = 512, 1, 32, 2, 8
        img = bytearray(bps * (reserved + nfats * fat_secs + 64))
        img[0:3] = b"\xeb\x58\x90"
        img[3:11] = b"MSDOS5.0"
        struct.pack_into("<H", img, 11, bps)
        img[13] = spc
        struct.pack_into("<H", img, 14, reserved)
        img[16] = nfats
        struct.pack_into("<I", img, 32, reserved + nfats * fat_secs + 64)
        struct.pack_into("<I", img, 36, fat_secs)
        struct.pack_into("<I", img, 44, 2)
        img[510:512] = b"\x55\xaa"
        fat_start = reserved * bps
        data_start = fat_start + nfats * fat_secs * bps

        def coff(c):
            return data_start + (c - 2) * spc * bps

        def set_fat(c, v):
            for f in range(nfats):
                struct.pack_into("<I", img, fat_start + f * fat_secs * bps + c * 4, v)

        def dirent(n11, attr, cluster, size):
            e = bytearray(32)
            e[0:11] = n11
            e[11] = attr
            struct.pack_into("<H", e, 26, cluster & 0xFFFF)
            struct.pack_into("<H", e, 20, (cluster >> 16) & 0xFFFF)
            struct.pack_into("<I", e, 28, size)
            return bytes(e)

        for c in (2, 3, 4, 5):
            set_fat(c, 0x0FFFFFFF)
        bootx = b"MZ" + b"\x00" * 510
        img[coff(5):coff(5) + len(bootx)] = bootx
        img[coff(4):coff(4) + 32] = dirent(b"BOOTX64 EFI", 0x20, 5, len(bootx))
        img[coff(3):coff(3) + 32] = dirent(b"BOOT       ", 0x10, 4, 0)
        img[coff(2):coff(2) + 32] = dirent(b"EFI        ", 0x10, 3, 0)

        fat = analyzer.FatImage(bytes(img))
        self.assertTrue(fat.is_fat32)
        paths = [t["path"] for t in fat.walk()]
        self.assertIn("/EFI/BOOT/BOOTX64.EFI", paths)
        entry = [t for t in fat.walk() if t["path"].endswith("BOOTX64.EFI")][0]
        self.assertEqual(fat.read_file(entry["cluster"], entry["size"])[:2], b"MZ")


if __name__ == "__main__":
    unittest.main(verbosity=2)
