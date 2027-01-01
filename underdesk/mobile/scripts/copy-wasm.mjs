// Copies the ONNX runtime files into public/ort so the app never needs the
// internet to start, and so the Android app can run fully offline once a model
// is saved.
//
// Only the plain build is copied, and `llm.worker.ts` pins it by full filename
// before anything is loaded:
//
//     env.backends.onnx.wasm.wasmPaths = {
//       mjs:  "<origin>/ort/ort-wasm-simd-threaded.mjs",
//       wasm: "<origin>/ort/ort-wasm-simd-threaded.wasm",
//     };
//
// That pin matters. Left unset, the copy of onnxruntime-web bundled inside
// transformers.js hardcodes `ort-wasm-simd-threaded.asyncify.mjs` as the
// factory it imports. That file was not copied here, so the WebView asked
// https://localhost/ort/…asyncify.mjs for a file that was not in the app,
// reported "no available backend found", and no model could run at all — which
// looked, on the phone, like a download that had not finished.
//
// The asyncify build is a 25.6 MB file that only the WebGPU path uses; every
// reply in this app runs on the phone's processor, so it is left out to keep
// the APK small enough to fetch on a slow connection. If the plain files are
// ever missing, this script fails the build instead of shipping an app that
// cannot start.
import { copyFileSync, mkdirSync, readdirSync, rmSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const from = join(root, "node_modules", "onnxruntime-web", "dist");
const to = join(root, "public", "ort");

// Exactly the two files the worker names in `wasmPaths`.
const wanted = ["ort-wasm-simd-threaded.mjs", "ort-wasm-simd-threaded.wasm"];

rmSync(to, { recursive: true, force: true });
mkdirSync(to, { recursive: true });

let bytes = 0;
for (const file of readdirSync(from)) {
  if (wanted.includes(file)) {
    copyFileSync(join(from, file), join(to, file));
    bytes += statSync(join(from, file)).size;
  }
}

const missing = wanted.filter((f) => !readdirSync(to).includes(f));
if (missing.length) {
  console.error(
    `ERROR: the ONNX runtime files ${missing.join(", ")} were not found in ${from}.\n` +
      "The app would start and then fail with \"no available backend found\" on every model.",
  );
  process.exit(1);
}

console.log(
  `Copied the plain ONNX runtime (${(bytes / 1048576).toFixed(1)} MB) to public/ort — ` +
    "the two files llm.worker.ts pins in wasmPaths",
);
