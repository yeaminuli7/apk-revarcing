import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";
import { defineConfig, type Plugin } from "vite";

// The ONNX runtime ships several WebAssembly builds. The WebGPU ones are 27 MB
// each and this app never uses them: every reply runs on the phone's processor
// through the plain single-threaded SIMD build that `scripts/copy-wasm.mjs`
// copies into public/ort. Vite still emits them because the runtime refers to
// them with `new URL(...)`, so they are dropped here to keep the APK small.
function dropUnusedOrtBuilds(): Plugin {
  return {
    name: "underdesk:drop-unused-ort-builds",
    apply: "build",
    generateBundle(_options, bundle) {
      if (process.env.UNDERDESK_WEBGPU === "1") return;
      for (const key of Object.keys(bundle)) {
        if (/ort-wasm-simd-threaded\.(asyncify|jsep|jspi)/.test(key)) delete bundle[key];
      }
    },
  };
}

export default defineConfig({
  plugins: [react(), tailwindcss(), dropUnusedOrtBuilds()],
  base: "./",
  server: {
    // The app is served from a preview host as well as from localhost.
    allowedHosts: true,
  },
  build: {
    outDir: "dist",
    target: "es2022",
    // The model worker is large; keep it as its own file.
    chunkSizeWarningLimit: 4000,
    // One 14 MB runtime file should not be inlined as a data URI.
    assetsInlineLimit: 0,
  },
  worker: { format: "es" },
});
