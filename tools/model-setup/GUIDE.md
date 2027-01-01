# Qwen2.5 Coder 3B (4-bit ONNX) — setup guide

## Important: will this run on an 8 GB phone?

Not reliably. The estimate in the app for Qwen2.5 Coder 3B is about 6.6 GB at
loading peak, which is above the app's 75% safety limit on an 8 GB phone, so the
app will refuse to load it. This script is useful for a PC or for a future
phone with more RAM.

## What you need

- A Hugging Face account (you already have one).
- A **read** token from https://huggingface.co/settings/tokens. Keep it private.
  Do not paste it into chat.
- Python 3.10 or newer.
- About 4 GB of free disk space for the 4-bit files.
- Linux, macOS, or WSL on Windows. On Windows, run the script inside WSL.

## Steps

1. Open a terminal in this folder (`tools/model-setup`).
2. Set your token for this terminal session only:
   ```bash
   export HF_TOKEN=hf_your_token_here
   ```
3. Run the script:
   ```bash
   bash setup_qwen25_coder_3b.sh
   ```
   It creates `.venv`, installs the Python packages, and downloads the files
   into `models/Qwen2.5-Coder-3B-Instruct-ONNX`.
4. When it finishes, it prints the folder size. Check that `config.json`,
   the tokenizer files, and `onnx/*q4*.onnx` are there.

## Running it on a PC (optional test)

```bash
source .venv/bin/activate
python - <<'EOF'
from transformers import AutoTokenizer
tok = AutoTokenizer.from_pretrained("models/Qwen2.5-Coder-3B-Instruct-ONNX")
print(tok.apply_chat_template([{"role": "user", "content": "hello"}], tokenize=False))
EOF
```

This checks that the tokenizer loads. It does not run the full model.

## Notes

- The script downloads an existing ONNX conversion from `onnx-community`. It does
  not train the model. Training a new model needs a large dataset and a GPU, and
  it is a separate project.
- The sandbox where this was written cannot reach Hugging Face, so the download
  has **not** been tested. Run the script on your own machine and report any error
  text.
- Only the 4-bit files are downloaded. If you need 8-bit files, change the
  `--include` pattern from `onnx/*q4*` to `onnx/*q8*`.
