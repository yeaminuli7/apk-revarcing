// Copies the ONNX runtime files into public/ so the app never needs the internet
// to start, and so the Android app can run fully offline once a model is saved.
//
// Only the plain single-threaded SIMD build is copied. The `.asyncify` build is
// 27 MB and is only used by the WebGPU path, which this app does not take: every
// reply runs on the phone's processor. Leaving it out keeps the APK small enough
// for phones with little free storage. Set UNDERDESK_WEBGPU=1 to include it.
import { copyFileSync, mkdirSync, readdirSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const from = join(root, "node_modules", "onnxruntime-web", "dist");
const to = join(root, "public", "ort");

const webgpu = process.env.UNDERDESK_WEBGPU === "1";
const wanted = webgpu
  ? /^ort-wasm-simd-threaded(\.asyncify)?\.(mjs|wasm)$/
  : /^ort-wasm-simd-threaded\.(mjs|wasm)$/;

rmSync(to, { recursive: true, force: true });
mkdirSync(to, { recursive: true });
let count = 0;
let bytes = 0;
for (const file of readdirSync(from)) {
  if (wanted.test(file)) {
    copyFileSync(join(from, file), join(to, file));
    count++;
    bytes += (await import("node:fs")).statSync(join(from, file)).size;
  }
}
console.log(
  `Copied ${count} ONNX runtime files (${(bytes / 1048576).toFixed(1)} MB) to public/ort` +
    (webgpu ? "" : " — plain build only; set UNDERDESK_WEBGPU=1 for the WebGPU build"),
);
