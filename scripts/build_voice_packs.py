#!/usr/bin/env python3
"""Turn the downloaded voice models into ready-to-extract ZIP packs.

Why this exists
---------------
The upstream models are `.tar.bz2`. bzip2 is slow to decompress on a phone (a 132 MB
English pack takes ~20-40 s and keeps 8 cores busy), and tar keeps the original nested
folder (`kokoro-int8-multi-lang-v1_0/model.onnx`). Both problems disappear when the
archives are unpacked once here and shipped as plain ZIP files with **normal** deflate
compression (level 6) and a flat layout that mirrors the app's own directory:

    tts/bn/model.onnx, tts/bn/tokens.txt, tts/bn/vocos.int8.onnx
    tts/hi/pratham/{model.onnx,tokens.txt} ...
    tts/en/{model.onnx,voices.bin,tokens.txt,espeak-ng-data/...}

So "unzip into the app folder" is the whole installation step.

Outputs (in --out-dir)
----------------------
    VoicePack-1-Bengali.zip        one zip per language pack  (model + README + pack.json)
    VoicePack-2-Hindi.zip
    VoicePack-3-English.zip
    Model-bn-matcha.zip            one zip per single model file
    Model-bn-vocab.zip
    Model-bn-vocos.zip
    Model-hi-pratham.zip / -rohan / -priyamvada
    Model-en-kokoro.zip
    voice-packs.json               machine-readable manifest (sizes, sha256, voice counts)
    voice-packs.md                 the same as a human table

Usage
-----
    python3 scripts/build_voice_packs.py --models-dir /tmp/models --out-dir /tmp/packs
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sys
import tarfile
import zipfile
from pathlib import Path

COMPRESS_LEVEL = 6  # "normal": deflate level 6, fast to decompress on a phone

# --------------------------------------------------------------------------- metadata

PACKS = [
    {
        "id": 1,
        "zip": "VoicePack-1-Bengali.zip",
        "lang": "bn",
        "name": "Voice Pack 1 — বাংলা (Bengali)",
        "short": "Bengali",
        "engine": "sherpa-onnx Matcha (Indic-Tiny / Rasa) + Vocos vocoder",
        "speakers": 2,
        "female": 1,
        "male": 1,
        "female_ids": ["সিদ্ধি (sid 0)"],
        "male_ids": ["অর্ণব (sid 1)"],
        "roles": 18,
        "role_note": "18 age voices (baby → grandparent, male and female at every stage) are "
                     "rendered from these 2 neural speakers with age/gender shaping.",
        "licence": "CC-BY-4.0 (Indic-Tiny / Rasa), vocoder MIT (Vocos)",
        "source": "huggingface.co/Maximilian228/Geode-TTS-Indic",
        "files": [
            ("bn-model.onnx", "tts/bn/model.onnx"),
            ("bn-tokens.txt", "tts/bn/tokens.txt"),
            ("vocos.int8.onnx", "tts/bn/vocos.int8.onnx"),
        ],
        "archives": [],
        "model_zips": [
            ("Model-bn-matcha.zip", "tts/bn/model.onnx"),
            ("Model-bn-vocab.zip", "tts/bn/tokens.txt"),
            ("Model-bn-vocos.zip", "tts/bn/vocos.int8.onnx"),
        ],
    },
    {
        "id": 2,
        "zip": "VoicePack-2-Hindi.zip",
        "lang": "hi",
        "name": "Voice Pack 2 — हिन्दी (Hindi)",
        "short": "Hindi",
        "engine": "sherpa-onnx VITS / Piper",
        "speakers": 3,
        "female": 1,
        "male": 2,
        "female_ids": ["priyamvada"],
        "male_ids": ["pratham", "rohan"],
        "roles": 18,
        "role_note": "18 age voices are shaped from these 3 speakers; if a speaker is missing "
                     "the app falls back to pratham.",
        "licence": "Piper voice licences (see each pack README)",
        "source": "github.com/k2-fsa/sherpa-onnx releases (tts-models)",
        "files": [],
        "archives": [
            ("vits-piper-hi_IN-pratham-medium-int8.tar.bz2", "tts/hi/pratham"),
            ("vits-piper-hi_IN-rohan-medium-int8.tar.bz2", "tts/hi/rohan"),
            ("vits-piper-hi_IN-priyamvada-medium-int8.tar.bz2", "tts/hi/priyamvada"),
        ],
        "model_zips": [
            ("Model-hi-pratham.zip", "tts/hi/pratham"),
            ("Model-hi-rohan.zip", "tts/hi/rohan"),
            ("Model-hi-priyamvada.zip", "tts/hi/priyamvada"),
        ],
    },
    {
        "id": 3,
        "zip": "VoicePack-3-English.zip",
        "lang": "en",
        "name": "Voice Pack 3 — English (Kokoro)",
        "short": "English",
        "engine": "sherpa-onnx Kokoro v1.0 int8",
        "speakers": 54,
        "female": 15,
        "male": 13,
        "female_ids": [
            "af_heart", "af_alloy", "af_aoede", "af_bella", "af_jessica", "af_kore",
            "af_nicole", "af_nova", "af_river", "af_sarah", "af_sky",
            "bf_alice", "bf_emma", "bf_isabella", "bf_lily",
        ],
        "male_ids": [
            "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam", "am_michael",
            "am_onyx", "am_puck", "am_santa",
            "bm_daniel", "bm_fable", "bm_george", "bm_lewis",
        ],
        "roles": 31,
        "role_note": "28 English speakers (15 female, 13 male) + 26 slots for other languages "
                     "inside the same model file: 18 age voices and 13 characters "
                     "(monster, robot, ghost, vampire, whisper, chipmunk…) come out of them.",
        "licence": "Apache-2.0",
        "source": "github.com/k2-fsa/sherpa-onnx releases (tts-models)",
        "files": [],
        "archives": [
            ("kokoro-int8-multi-lang-v1_0.tar.bz2", "tts/en"),
        ],
        "model_zips": [
            ("Model-en-kokoro.zip", "tts/en"),
        ],
    },
]


# --------------------------------------------------------------------------- helpers

def sha256(path: Path, chunk: int = 1 << 20) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for block in iter(lambda: fh.read(chunk), b""):
            h.update(block)
    return h.hexdigest()


def unpack_tar_bz2(archive: Path, dest: Path) -> None:
    """Extract a .tar.bz2 and flatten a single top-level directory (what the app does)."""
    dest.mkdir(parents=True, exist_ok=True)
    with tarfile.open(archive, "r:bz2") as tar:
        members = tar.getmembers()
        tops = {m.name.split("/")[0] for m in members if m.name and not m.name.startswith(".")}
        if sys.version_info >= (3, 12):
            tar.extractall(dest, filter="data")
        else:
            tar.extractall(dest)
    if len(tops) == 1:
        inner = dest / tops.pop()
        if inner.is_dir():
            for item in list(inner.iterdir()):
                shutil.move(str(item), str(dest / item.name))
            inner.rmdir()


def add_tree(zf: zipfile.ZipFile, root: Path, arc_prefix: str) -> int:
    """Add every file under root (recursively) at arc_prefix/…; returns file count."""
    count = 0
    for path in sorted(root.rglob("*")):
        if not path.is_file():
            continue
        rel = path.relative_to(root).as_posix()
        arc = f"{arc_prefix}/{rel}".lstrip("/") if arc_prefix else rel
        with path.open("rb") as fh:
            data = fh.read()
        info = zipfile.ZipInfo(arc)
        info.compress_type = zipfile.ZIP_DEFLATED
        info.date_time = (2026, 1, 1, 0, 0, 0)
        info.external_attr = 0o644 << 16
        zf.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED,
                    compresslevel=COMPRESS_LEVEL)
        count += 1
    return count


def add_file(zf: zipfile.ZipFile, path: Path, arc: str) -> None:
    info = zipfile.ZipInfo(arc)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.date_time = (2026, 1, 1, 0, 0, 0)
    info.external_attr = 0o644 << 16
    with path.open("rb") as fh:
        zf.writestr(info, fh.read(), compress_type=zipfile.ZIP_DEFLATED,
                    compresslevel=COMPRESS_LEVEL)


def readme_for(pack: dict) -> str:
    female = ", ".join(pack["female_ids"]) or "—"
    male = ", ".join(pack["male_ids"]) or "—"
    return f"""{pack['name']}
{'=' * len(pack['name'])}

ভয়েস প্যাক {pack['id']} — {pack['short']}

ভেতরে কী আছে
-------------
* ভাষা মডেল: {pack['lang']}
* ভয়েস ইঞ্জিন: {pack['engine']}
* মোট ভয়েস/স্পিকার: {pack['speakers']}
* মেয়ে কণ্ঠ: {pack['female']}  ({female})
* ছেলে কণ্ঠ: {pack['male']}  ({male})
* অ্যাপে ব্যবহারযোগ্য রোল: {pack['roles']}
* লাইসেন্স: {pack['licence']}
* উৎস: {pack['source']}

{pack['role_note']}

ইনস্টল করার নিয়ম
-----------------
1. জিপটা খুলুন (কোনো টুল লাগবে না, ফোনের ফাইল ম্যানেজারেই হবে)।
2. ভেতরের `tts/` ফোল্ডারটা অ্যাপের ডেটা ফোল্ডারে বসান, ঠিক একই নামে:
   Android/data/<app>/files/tts/{pack['lang']}/
   (এই জিপটা সরাসরি অ্যাপ ফোল্ডারে "extract here" করলেও কাজ করবে)
3. অ্যাপ বন্ধ করে আবার খুলুন। Settings → 🎙️ AI Voice Packs-এ ✅ দেখাবে।

এই জিপে deflate (normal) কম্প্রেশন, bzip2 নয় — তাই ফোনে খুলতে কয়েক সেকেন্ড লাগে।

Inside (English)
---------------
Language model: {pack['lang']} · engine: {pack['engine']}
Speakers: {pack['speakers']} ({pack['female']} female, {pack['male']} male) · {pack['roles']} roles in the app
Licence: {pack['licence']}
Source: {pack['source']}
Extract the archive and copy the `tts/` tree into the app folder shown above; nothing else to do.
"""


def pack_json(pack: dict, members: list) -> dict:
    return {
        "pack": pack["id"],
        "name": pack["name"],
        "lang": pack["lang"],
        "engine": pack["engine"],
        "speakers": pack["speakers"],
        "female": pack["female"],
        "male": pack["male"],
        "female_ids": pack["female_ids"],
        "male_ids": pack["male_ids"],
        "roles": pack["roles"],
        "role_note": pack["role_note"],
        "licence": pack["licence"],
        "source": pack["source"],
        "compression": f"deflate level {COMPRESS_LEVEL} (zip), flat layout",
        "install": f"unzip, then copy tts/ into Android/data/<app>/files/tts/{pack['lang']}/",
        "members": members,
    }


# --------------------------------------------------------------------------- main

def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--models-dir", required=True, help="folder with the downloaded model files")
    ap.add_argument("--out-dir", required=True, help="where the zips are written")
    args = ap.parse_args()

    models = Path(args.models_dir)
    out = Path(args.out_dir)
    out.mkdir(parents=True, exist_ok=True)
    work = out / "_work"
    work.mkdir(exist_ok=True)

    manifest = {"version": 1, "compression": COMPRESS_LEVEL, "packs": [], "entries": []}

    for pack in PACKS:
        stage = work / pack["lang"]
        if stage.exists():
            shutil.rmtree(stage)
        stage.mkdir(parents=True)

        for src_name, arc_dest in pack.get("files", []):
            src = models / src_name
            if not src.exists():
                print(f"!! missing {src}")
                return 2
            target = stage / arc_dest
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, target)

        for src_name, arc_dest in pack.get("archives", []):
            src = models / src_name
            if not src.exists():
                print(f"!! missing {src}")
                return 2
            print(f"unpacking {src_name} -> {arc_dest}")
            unpack_tar_bz2(src, stage / arc_dest)

        members = []
        for path in sorted(stage.rglob("*")):
            if path.is_file():
                members.append({
                    "path": path.relative_to(stage).as_posix(),
                    "bytes": path.stat().st_size,
                })

        (stage / "pack.json").write_text(
            json.dumps(pack_json(pack, members), ensure_ascii=False, indent=2), encoding="utf-8"
        )
        (stage / "README.txt").write_text(readme_for(pack), encoding="utf-8")

        zip_path = out / pack["zip"]
        with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED,
                             compresslevel=COMPRESS_LEVEL) as zf:
            add_tree(zf, stage, "")
        print(f"{pack['zip']}: {zip_path.stat().st_size:,} bytes")

        manifest["packs"].append({
            "id": pack["id"],
            "zip": pack["zip"],
            "bytes": zip_path.stat().st_size,
            "sha256": sha256(zip_path),
            "lang": pack["lang"],
            "name": pack["name"],
            "speakers": pack["speakers"],
            "female": pack["female"],
            "male": pack["male"],
            "roles": pack["roles"],
            "licence": pack["licence"],
            "files": members,
        })

        for zip_name, arc_prefix in pack.get("model_zips", []):
            target = stage / arc_prefix
            mzip = out / zip_name
            if target.is_dir():
                with zipfile.ZipFile(mzip, "w", zipfile.ZIP_DEFLATED,
                                     compresslevel=COMPRESS_LEVEL) as zf:
                    add_tree(zf, target, arc_prefix)
            elif target.is_file():
                with zipfile.ZipFile(mzip, "w", zipfile.ZIP_DEFLATED,
                                     compresslevel=COMPRESS_LEVEL) as zf:
                    add_file(zf, target, arc_prefix)
            else:
                print(f"!! cannot build {zip_name}: {arc_prefix} not found")
                continue
            print(f"{zip_name}: {mzip.stat().st_size:,} bytes")
            manifest["entries"].append({
                "zip": zip_name,
                "pack": pack["id"],
                "lang": pack["lang"],
                "target": arc_prefix,
                "bytes": mzip.stat().st_size,
                "sha256": sha256(mzip),
            })

    (out / "voice-packs.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8"
    )

    md = ["# Voice packs (ready-to-extract ZIPs)", "",
          f"Compression: deflate level {COMPRESS_LEVEL} (zip) — bzip2 is not used, so a phone "
          "unpacks these in seconds.", "",
          "| Pack | Contents | Voices | Roles | ZIP | Bytes |", "|---|---|---|---|---|---|"]
    for p in manifest["packs"]:
        md.append(
            f"| {p['id']} · {p['name']} | {p['lang']} | {p['speakers']} "
            f"({p['female']} F / {p['male']} M) | {p['roles']} | `{p['zip']}` | {p['bytes']:,} |"
        )
    md += ["", "## Single-model ZIPs", "", "| ZIP | Pack | Target | Bytes |", "|---|---|---|---|"]
    for e in manifest["entries"]:
        md.append(f"| `{e['zip']}` | {e['pack']} | `{e['target']}` | {e['bytes']:,} |")
    md += ["", "## SHA-256", "", "```"]
    for p in manifest["packs"]:
        md.append(f"{p['sha256']}  {p['zip']}")
    for e in manifest["entries"]:
        md.append(f"{e['sha256']}  {e['zip']}")
    md += ["```", ""]
    (out / "voice-packs.md").write_text("\n".join(md), encoding="utf-8")

    shutil.rmtree(work, ignore_errors=True)
    print("\n".join(md))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
