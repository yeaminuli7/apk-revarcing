#!/usr/bin/env bash
# Sets up a Python environment and downloads the Qwen2.5 Coder 3B Instruct
# ONNX files (4-bit) that the Underdesk app uses.
#
# Usage:
#   export HF_TOKEN=hf_xxxxxxxxxxxx      # your own read token, never paste it in chat
#   bash setup_qwen25_coder_3b.sh
#
# Output: ./models/Qwen2.5-Coder-3B-Instruct-ONNX
set -euo pipefail

REPO="onnx-community/Qwen2.5-Coder-3B-Instruct"
ROOT="$(cd "$(dirname "$0")" && pwd)"
VENV="$ROOT/.venv"
DEST="$ROOT/models/Qwen2.5-Coder-3B-Instruct-ONNX"

echo "==> Checking Python"
if ! command -v python3 >/dev/null 2>&1; then
  echo "python3 was not found. Install Python 3.10 or newer, then run this again." >&2
  exit 1
fi
python3 -c 'import sys; sys.exit(0 if sys.version_info >= (3, 10) else 1)' || {
  echo "Python 3.10 or newer is needed." >&2
  exit 1
}

echo "==> Creating virtual environment in $VENV"
python3 -m venv "$VENV"
# shellcheck disable=SC1091
source "$VENV/bin/activate"

echo "==> Installing Python packages"
python -m pip install --upgrade pip
python -m pip install --upgrade "huggingface_hub>=0.24" "transformers>=4.45" "onnxruntime>=1.18"

if [[ -z "${HF_TOKEN:-}" ]]; then
  echo "Note: HF_TOKEN is not set. The download will work only if the repository is public."
fi

echo "==> Downloading $REPO (4-bit files and tokenizer/config)"
mkdir -p "$DEST"
HF_CLI="hf"
command -v hf >/dev/null 2>&1 || HF_CLI="huggingface-cli"
"$HF_CLI" download "$REPO" \
  --local-dir "$DEST" \
  --include "config.json" "generation_config.json" "tokenizer*" "special_tokens_map.json" \
            "vocab.json" "merges.txt" "chat_template*" "onnx/*q4*" \
  ${HF_TOKEN:+--token "$HF_TOKEN"}

echo "==> Checking the download"
if [[ ! -f "$DEST/config.json" ]]; then
  echo "config.json is missing. The download failed." >&2
  exit 1
fi
if ! ls "$DEST"/onnx/*q4*.onnx >/dev/null 2>&1; then
  echo "No q4 ONNX file found under $DEST/onnx. Check the repository file list." >&2
  exit 1
fi

du -sh "$DEST"
echo "Done. Files are in: $DEST"
echo "Next: copy this folder to a place the app can read, or upload it to your own Hugging Face repo."
