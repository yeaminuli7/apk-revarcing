/// <reference lib="webworker" />
// Runs the model off the main thread so the screen stays responsive while a
// phone CPU is busy writing.
//
// Everything here is tuned for a phone with little memory: one thread, the
// smallest weight format that works, a context window the phone can actually
// hold, and a plain error when the model does not fit instead of a silent crash.
import {
  AutoProcessor,
  AutoModelForImageTextToText,
  env,
  ModelRegistry,
  pipeline,
  RawImage,
  TextStreamer,
} from "@huggingface/transformers";
import type { Dtype } from "../lib/device";

// The WebView isn't cross-origin isolated, so threads are unavailable. The main
// thread sends the real number, and where the runtime files live, before the
// first model is asked for. Both are defaults until then.
let threads = 1;

env.backends.onnx.wasm!.numThreads = threads;
env.backends.onnx.wasm!.proxy = false;
env.backends.onnx.wasm!.simd = true;
// Runtime files ship inside the app. `scripts/copy-wasm.mjs` puts them in
// public/ort, which is served from the root of the app.
//
// This must name the factory and the binary, as an object — not a directory.
// With a directory string the ONNX runtime resolves the factory itself and, in
// the build bundled inside transformers.js, that name is hardcoded to
// `ort-wasm-simd-threaded.asyncify.mjs`. That file was never copied into the
// app, so the WebView asked for https://localhost/ort/…asyncify.mjs, got
// nothing, and reported "no available backend found" — while the app sat there
// showing it as a download that had not finished.
//
// The plain build is pinned here because it is half the size of the asyncify
// one (13.6 MB vs 25.6 MB) and this app never uses WebGPU, so every reply runs
// on the phone's processor. `scripts/copy-wasm.mjs` copies exactly these two
// files and fails the build if either is missing.
const ortDir = new URL("ort/", self.location.origin + "/").href;
env.backends.onnx.wasm!.wasmPaths = {
  mjs: `${ortDir}ort-wasm-simd-threaded.mjs`,
  wasm: `${ortDir}ort-wasm-simd-threaded.wasm`,
};
env.useBrowserCache = true;

type Generator = Awaited<ReturnType<typeof pipeline<"text-generation">>>;
type Message = { role: "system" | "user" | "assistant"; content: string };

/**
 * A vision-language model is loaded as three pieces: the processor (image
 * scaler + tokenizer), the model, and a tokenizer for decoding. There is no
 * `image-text-to-text` pipeline in transformers.js, so the prompt and the pixel
 * tensor are built here and the same `generate` call as the text pipeline is
 * used — which also means replies stream the same way.
 */
type Vision = {
  processor: Awaited<ReturnType<typeof AutoProcessor.from_pretrained>>;
  model: Awaited<ReturnType<typeof AutoModelForImageTextToText.from_pretrained>>;
  tokenizer: Generator["tokenizer"];
};

type Current = {
  repo: string;
  dtype: Dtype;
  /** Present for text models. */
  generator: Generator | null;
  /** Present for vision models. */
  vision: Vision | null;
  isVision: boolean;
  contextTokens: number;
  loadedAt: number;
};

let current: Current | null = null;
let busy = false;
const stopRequested = new Set<number>();
/** One abort controller per running job, so a download can be cut off mid-file. */
const aborts = new Map<number, AbortController>();

type In =
  | {
      type: "configure";
      wasmPaths: string | { mjs: string; wasm: string };
      threads: number;
    }
  | {
      type: "load";
      id: number;
      repo: string;
      dtypes: Dtype[];
      threads: number;
      contextTokens: number;
      vision?: boolean;
      /** Base name of the graph inside onnx/, when it is not `model`. */
      modelFile?: string;
    }
  | {
      type: "generate";
      id: number;
      messages: Message[];
      maxNewTokens: number;
      temperature: number;
      topP: number;
      topK: number;
      repetitionPenalty: number;
      contextTokens: number;
      direct: boolean;
      /** A prompt already rendered by the main thread (streamed while it wrote it). */
      prepared?: { prompt: string; tokens: number };
    }
  | {
      type: "generateVision";
      id: number;
      prompt: string;
      image: Uint8Array;
      maxNewTokens: number;
      temperature: number;
      topP: number;
      topK: number;
      repetitionPenalty: number;
      contextTokens: number;
    }
  | {
      type: "checkFiles";
      id: number;
      repo: string;
      dtypes: Dtype[];
      modelFile?: string;
      /** Never touch the network: used when one screen asks about many models. */
      offline?: boolean;
    }
  | { type: "stop"; id: number }
  | { type: "unload"; id: number }
  | { type: "info"; id: number };

/** Messages the worker sends back that the engine listens for. */
export type Out = { type: "stage"; id: number; stage: "loading"; dtype: Dtype };

const post = (message: unknown) => self.postMessage(message);

function heapMb(): number | null {
  const memory = (performance as Performance & { memory?: { usedJSHeapSize?: number } }).memory;
  return memory?.usedJSHeapSize ? Math.round(memory.usedJSHeapSize / 1048576) : null;
}

/**
 * The formats that can actually run on a phone's processor.
 *
 * `fp16` and `q4f16` need half-precision arithmetic that the WebAssembly build
 * does not have. A repository that only publishes one of them (Qwen3 4B does)
 * cannot run here at all, and trying costs a large download followed by a
 * failure, so fp16 is never tried and never offered as a fallback.
 */
const SIZE_ORDER: Dtype[] = ["q4", "q8", "fp32"];

/**
 * The formats to try: the one the main thread picked first, then the rest from
 * smallest to largest. A format the repository does not publish is skipped
 * rather than treated as a failure.
 */
function dtypeChain(requested: Dtype[]): Dtype[] {
  const picked = [...new Set(requested)].filter((d) => SIZE_ORDER.includes(d));
  const rest = SIZE_ORDER.filter((d) => !picked.includes(d));
  return picked.length ? [...picked, ...rest] : ["q4", "q8", "fp32"];
}

/** The formats to consider, in the order the main thread asked for them. */
function orderedDtypes(requested: Dtype[]): Dtype[] {
  return dtypeChain(requested);
}

/** Is this format already in the cache the engine reads from? */
async function isOnPhone(repo: string, dtype: Dtype, modelFile?: string): Promise<boolean> {
  try {
    const status = await ModelRegistry.is_cached_files(repo, {
      dtype,
      device: "wasm",
      ...(modelFile ? { model_file_name: modelFile } : {}),
    });
    return status.allCached;
  } catch {
    return false;
  }
}

function isOutOfMemory(text: string): boolean {
  return /out of memory|allocation failed|Array buffer allocation|RangeError|memory access/i.test(text);
}

/** The repository does not publish this file at all (a 404, or "Could not locate"). */
function isMissingFile(text: string): boolean {
  return /could not locate file|\b404\b|status 404|no such file/i.test(text);
}

/**
 * The engine itself could not start: the ONNX runtime file was missing from the
 * app, or could not be imported. That has nothing to do with the connection and
 * nothing to do with how far a download got, so it must not be dressed up as
 * "the download did not finish" — the phone showed exactly that once, above a
 * Download button that had nothing left to download.
 */
function isRuntimeFailure(text: string): boolean {
  return /no available backend found|failed to fetch dynamically imported module|webassembly backend initializing failed|webassembly is not initialized|wasm is not initialized|cannot determine the script source url|failed to load ort/i.test(
    text,
  );
}

/**
 * The transfer started and did not finish: offline, a dropped connection, a
 * timeout, a truncated body. This must NOT be treated as "this format is not
 * published", because moving to the next format would start another
 * multi-hundred-MB download — which is exactly how one flaky connection turned
 * into "downloads, completes, downloads again".
 */
function isInterrupted(text: string): boolean {
  return /failed to fetch|networkerror|network error|aborted|timeout|timed out|err_|invalid response|unexpected token|connection/i.test(
    text,
  );
}

/**
 * Downloads that can be resumed.
 *
 * A big model is a 1–3 GB file. Mobile data drops, the phone sleeps, the person
 * closes the app. Before, a transfer that stopped at 60% was simply lost: the
 * next attempt started again at byte 0, and the cache held nothing until the
 * very last byte arrived.
 *
 * Now a file is fetched in slices of `CHUNK_BYTES`, and every slice that
 * arrives whole is stored in the Web Cache under its own key. The cache lives
 * on the phone's own storage, so it survives closing the app, restarting the
 * phone and days passing — only "Delete every downloaded model" clears it.
 *
 * Asking again continues from the first slice that is not there: the slices
 * already stored are not fetched twice. Once the last slice arrives the pieces
 * are joined into the single entry the engine reads (`transformers-cache`, key
 * = the file's URL) and the pieces are dropped to give the space back.
 */
const CHUNK_BYTES = 16 * 1024 * 1024;

/** Where one slice of a file lives in the cache. */
function chunkKey(url: string, index: number): string {
  return `${url}#${index}`;
}

/** The size a file is known to be, kept beside its slices. */
function metaKey(url: string): string {
  return `${url}#meta`;
}

async function saveMeta(cache: Cache, url: string, total: number): Promise<void> {
  await cache.put(
    metaKey(url),
    new Response(JSON.stringify({ total }), { headers: { "content-type": "application/json" } }),
  );
}

/** The list of files a model's download needs, kept in the cache so progress
 *  can be read later without asking the network anything. */
function manifestKey(repo: string, dtype: Dtype): string {
  return `underdesk:files:${repo}:${dtype}`;
}

async function saveManifest(cache: Cache, repo: string, dtype: Dtype, urls: string[]): Promise<void> {
  await cache.put(
    manifestKey(repo, dtype),
    new Response(JSON.stringify({ urls }), { headers: { "content-type": "application/json" } }),
  );
}

async function loadManifest(cache: Cache, repo: string, dtype: Dtype): Promise<string[]> {
  try {
    const hit = await cache.match(manifestKey(repo, dtype));
    if (!hit) return [];
    const data = (await hit.json()) as { urls?: string[] };
    return Array.isArray(data.urls) ? data.urls : [];
  } catch {
    return [];
  }
}

async function loadMeta(cache: Cache, url: string): Promise<number> {
  try {
    const hit = await cache.match(metaKey(url));
    if (!hit) return 0;
    const data = (await hit.json()) as { total?: number };
    return typeof data.total === "number" ? data.total : 0;
  } catch {
    return 0;
  }
}

/**
 * Fetches one slice, retrying a few times: a phone's network blinks.
 *
 * A server or proxy that ignores the Range header answers 200 with the whole
 * file. Only the first slice can use that (nothing is being skipped); for a
 * later slice it is refused, because restarting the body at byte 0 would mean
 * downloading everything again — the very thing this file exists to avoid.
 */
async function fetchSlice(
  url: string,
  start: number,
  end: number,
  signal?: AbortSignal,
  /**
   * Bytes of this slice that have arrived. Without it the bar would sit still
   * until a whole 16 MB slice finished — on a slow link, that is a long time.
   */
  onBytes?: (seen: number) => void,
): Promise<Uint8Array> {
  let last = "";
  // An idle timeout, not a deadline for the whole slice: a 16 MB piece on a
  // slow mobile link can legitimately take minutes, and a deadline made such
  // a piece fail every time. It only gives up when no bytes arrive for a while.
  const timeoutMs = 60_000;
  const wanted = end - start + 1;
  for (let attempt = 1; attempt <= 6; attempt += 1) {
    if (signal?.aborted) throw new Error("stopped");
    const stop = new AbortController();
    const onAbort = () => stop.abort();
    signal?.addEventListener("abort", onAbort, { once: true });
    let timer = setTimeout(() => stop.abort(), timeoutMs);
    const bump = () => {
      clearTimeout(timer);
      timer = setTimeout(() => stop.abort(), timeoutMs);
    };
    try {
      const response = await fetch(url, {
        headers: { Range: `bytes=${start}-${end}` },
        signal: stop.signal,
      });
      if (response.status === 404) throw new Error(`Could not locate file: "${url}".`);
      if (response.status !== 206) {
        if (response.status === 200 && start === 0) {
          // The server sent everything and ignored Range. Use the part asked
          // for; the rest of the body is cancelled.
          const bytes = new Uint8Array(await response.arrayBuffer());
          void response.body?.cancel().catch(() => {});
          if (bytes.byteLength >= wanted) {
            onBytes?.(wanted);
            return bytes.subarray(0, wanted);
          }
          throw new Error(`Short read for ${url}: ${bytes.byteLength} bytes.`);
        }
        throw new Error(
          start > 0
            ? `This connection cannot resume a download (the server answered ${response.status} instead of a byte range). Try a different network or turn the VPN off.`
            : `Failed to fetch ${url} (status ${response.status}).`,
        );
      }
      // Read the body in pieces so the bar moves while a slice arrives. The
      // slice is only 16 MB, so holding it while it fills is nothing like the
      // 2 GB a whole-file read would need.
      const out = new Uint8Array(wanted);
      let got = 0;
      const reader = response.body?.getReader();
      if (!reader) {
        const whole = new Uint8Array(await response.arrayBuffer());
        if (whole.byteLength !== wanted) {
          throw new Error(`Short read for ${url}: ${whole.byteLength} of ${wanted} bytes.`);
        }
        onBytes?.(wanted);
        return whole;
      }
      let lastSeen = 0;
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        bump();
        if (!value) continue;
        const room = wanted - got;
        if (room <= 0) break;
        const take = Math.min(room, value.byteLength);
        out.set(value.subarray(0, take), got);
        got += take;
        if (got - lastSeen >= 262144 || got === wanted) {
          lastSeen = got;
          onBytes?.(got);
        }
      }
      void reader.cancel().catch(() => {});
      if (got !== wanted) {
        throw new Error(`Short read for ${url}: ${got} of ${wanted} bytes.`);
      }
      onBytes?.(wanted);
      return out;
    } catch (error) {
      if (signal?.aborted) throw new Error("stopped");
      last = error instanceof Error ? error.message : String(error);
      // No point retrying a refusal that will not change.
      if (/could not locate file|cannot resume a download/i.test(last)) throw error;
      if (attempt === 6) throw error;
      await new Promise((resolve) => setTimeout(resolve, Math.min(6000, 600 * attempt)));
    } finally {
      clearTimeout(timer);
      signal?.removeEventListener("abort", onAbort);
    }
  }
  throw new Error(`Failed to fetch ${url}: ${last}`);
}

type Remote = { total: number; ranges: boolean };

/**
 * The size of a remote file, and whether it can be fetched in pieces.
 *
 * A VPN, a captive portal and some mobile carriers answer a HEAD request with
 * a redirect, an error, or no length at all. Rather than fail the download on
 * a question about the file, every answer is tolerated: a plain GET asking for
 * one byte is the fallback, and its `Content-Range` ("bytes 0-0/123456") gives
 * the total. Only a real 404 means the file does not exist.
 */
async function inspect(url: string, signal?: AbortSignal): Promise<Remote> {
  const refuse = (status: number) => new Error(`Failed to fetch ${url} (status ${status}).`);
  // A size question must not hang for minutes on a dying connection: after 30
  // seconds the answer is treated as a timeout and the one-byte probe is tried.
  const timed = (ms: number) => {
    const c = new AbortController();
    const onAbort = () => c.abort();
    signal?.addEventListener("abort", onAbort, { once: true });
    const timer = setTimeout(() => c.abort(), ms);
    return { signal: c.signal, done: () => { clearTimeout(timer); signal?.removeEventListener("abort", onAbort); } };
  };
  try {
    const t = timed(30_000);
    let head: Response;
    try {
      head = await fetch(url, { method: "HEAD", signal: t.signal });
    } finally {
      t.done();
    }
    if (head.status === 404) throw new Error(`Could not locate file: "${url}".`);
    if (head.ok) {
      const length = Number(head.headers.get("content-length") ?? 0);
      const ranges = (head.headers.get("accept-ranges") ?? "").toLowerCase().includes("bytes");
      if (length > 0) return { total: length, ranges };
    }
    // Any other answer: fall through to the one-byte GET, which is the more
    // widely supported question anyway.
  } catch (error) {
    if (error instanceof Error && /could not locate file/i.test(error.message)) throw error;
    if (signal?.aborted) throw new Error("stopped");
    // A HEAD that fails is not a reason to give up: try the GET below.
  }

  const t2 = timed(30_000);
  let probe: Response;
  try {
    probe = await fetch(url, {
      headers: { Range: "bytes=0-0" },
      signal: t2.signal,
    });
  } finally {
    t2.done();
  }
  if (probe.status === 404) throw new Error(`Could not locate file: "${url}".`);
  if (probe.status === 206) {
    const span = probe.headers.get("content-range") ?? "";
    const total = Number(span.split("/").pop() ?? 0);
    // Some servers send `bytes 0-0/*`, which says nothing about the length.
    if (total > 0) return { total, ranges: true };
  }
  if (probe.ok) {
    // The server ignored Range and is sending the whole file (or a page from a
    // captive portal. The caller streams it once; that path checks the type).
    const length = Number(probe.headers.get("content-length") ?? 0);
    return { total: length, ranges: false };
  }
  throw refuse(probe.status);
}

/**
 * Fetches one file, resuming wherever a previous attempt stopped.
 *
 * Returns with the whole file stored in the cache under its own URL, which is
 * where the engine looks for it.
 */
async function fetchResumable(
  url: string,
  onProgress: (fraction: number) => void,
  signal?: AbortSignal,
): Promise<void> {
  const cache = await caches.open(env.cacheKey);
  // Already whole from an earlier run (or an older version of the app).
  if (await cache.match(url)) {
    onProgress(1);
    return;
  }

  const { total, ranges } = await inspect(url, signal);
  if (!total || !ranges) {
    // No length, or no piecewise fetch: one plain streamed download. It still
    // cannot leave a half file in the cache, because the entry is only stored
    // when the stream ends normally.
    onProgress(0);
    const response = await fetch(url, signal ? { signal } : undefined);
    if (!response.ok || !response.body) {
      throw new Error(`Failed to fetch ${url} (status ${response.status}).`);
    }
    // A captive portal or a VPN's error page answers 200 with HTML. Caching
    // that as if it were the model is how a "downloaded" model turns out to be
    // a 2 KB web page and cannot load. A model file is binary or JSON.
    const type = (response.headers.get("content-type") ?? "").toLowerCase();
    if (/text\/html|text\/plain/.test(type)) {
      void response.body.cancel().catch(() => {});
      throw new Error(
        `Failed to fetch ${url}: the network answered with a web page instead of the file (${type}). A VPN, a captive portal or a proxy is in the way — open the browser and sign in to the network, or turn the VPN off, then download again.`,
      );
    }
    const reader = response.body.getReader();
    const length = Number(response.headers.get("content-length") ?? 0);
    let seen = 0;
    let last = 0;
    const stream = new ReadableStream<Uint8Array>({
      async pull(controller) {
        try {
          const { done, value } = await reader.read();
          if (done) {
            controller.close();
            return;
          }
          seen += value.byteLength;
          if (length > 0) {
            const fraction = Math.min(1, seen / length);
            if (fraction - last > 0.01 || fraction === 1) {
              last = fraction;
              onProgress(fraction);
            }
          }
          controller.enqueue(value);
        } catch (error) {
          controller.error(error);
        }
      },
      cancel(reason) {
        void reader.cancel(reason);
      },
    });
    await cache.put(url, new Response(stream, { headers: { "content-type": "application/octet-stream" } }));
    if (!(await cache.match(url))) throw new Error(`Failed to store ${url} on this phone.`);
    onProgress(1);
    return;
  }

  const count = Math.max(1, Math.ceil(total / CHUNK_BYTES));
  await saveMeta(cache, url, total);
  let stored = 0;

  for (let index = 0; index < count; index += 1) {
    const start = index * CHUNK_BYTES;
    const end = Math.min(total - 1, start + CHUNK_BYTES - 1);
    const expected = end - start + 1;
    const key = chunkKey(url, index);

    const already = await cache.match(key);
    if (already) {
      const size = (await already.blob()).size;
      if (size === expected) {
        stored += size;
        onProgress(stored / total);
        continue;
      }
      // A piece of the wrong size is not trusted: fetch it again.
      await cache.delete(key);
    }

    const bytes = await fetchSlice(url, start, end, signal, (seen) => {
      onProgress(Math.min(1, (stored + seen) / total));
    });
    await cache.put(
      key,
      new Response(bytes as unknown as BodyInit, {
        headers: { "content-type": "application/octet-stream", "x-underdesk-bytes": `${start}-${end}` },
      }),
    );
    stored += bytes.byteLength;
    onProgress(Math.min(1, stored / total));
  }

  // Join the pieces into the single entry the engine reads. A Blob of Blobs is
  // not copied into memory: the browser keeps it on disk.
  //
  // Every piece is checked against the size it must have before it is joined.
  // A piece that reads back short (the cache can return less than was stored)
  // is fetched again, instead of the whole file being rejected at the end with
  // the same short result every time.
  const parts: Blob[] = [];
  for (let index = 0; index < count; index += 1) {
    const start = index * CHUNK_BYTES;
    const end = Math.min(total - 1, start + CHUNK_BYTES - 1);
    const expected = end - start + 1;
    const key = chunkKey(url, index);
    let piece: Blob | null = null;
    const hit = await cache.match(key);
    if (hit) {
      const blob = await hit.blob();
      if (blob.size === expected) piece = blob;
    }
    if (!piece) {
      await cache.delete(key);
      const bytes = await fetchSlice(url, start, end, signal);
      await cache.put(
        key,
        new Response(bytes as unknown as BodyInit, {
          headers: { "content-type": "application/octet-stream", "x-underdesk-bytes": `${start}-${end}` },
        }),
      );
      const again = await cache.match(key);
      piece = again ? await again.blob() : null;
      if (!piece || piece.size !== expected) {
        // The cache is not keeping this piece whole. Clear every piece so the
        // next attempt starts clean, and say so plainly.
        for (let i = 0; i < count; i += 1) await cache.delete(chunkKey(url, i));
        throw new Error(
          `The phone's storage kept only part of ${url} (piece ${index + 1} of ${count}). ` +
            "Free some space and download again — the download restarts from the beginning.",
        );
      }
    }
    parts.push(piece);
  }
  const whole = new Blob(parts, { type: "application/octet-stream" });
  if (whole.size !== total) {
    for (let i = 0; i < count; i += 1) await cache.delete(chunkKey(url, i));
    throw new Error(`The file ${url} arrived with ${whole.size} of ${total} bytes. Download it again.`);
  }
  await cache.put(url, new Response(whole, { headers: { "content-type": "application/octet-stream" } }));
  if (!(await cache.match(url))) throw new Error(`Failed to store ${url} on this phone.`);
  // Give the space back: the slices are no longer needed once the file itself
  // is in the cache.
  for (let index = 0; index < count; index += 1) await cache.delete(chunkKey(url, index));
  onProgress(1);
}

/**
 * Fetches every file the chosen format needs, one at a time, reporting one
 * combined percentage so the bar does not restart for each file.
 *
 * The weights come first (they are the slow part); the small config and
 * tokenizer files follow. Every slice that arrives is kept on the phone, so a
 * download that stops — today or days from now — continues from where it
 * stopped instead of starting again.
 */
async function downloadFiles(
  repo: string,
  dtype: Dtype,
  id: number,
  modelFile?: string,
  signal?: AbortSignal,
): Promise<void> {
  // Ask the browser to keep these files. Without it, Android may evict the
  // cache under storage pressure, which shows up as pieces that vanish
  // between downloads ("the storage kept only part of ...").
  try {
    await navigator.storage?.persist?.();
  } catch {
    // Not supported here; the download still works, it just may be evicted.
  }
  const files = await ModelRegistry.get_files(repo, {
    dtype,
    device: "wasm",
    ...(modelFile ? { model_file_name: modelFile } : {}),
  });
  const base = env.remoteHost + env.remotePathTemplate.replace("{model}", repo).replace("{revision}", "main");

  // Weights first: `model(_q4).onnx` and any `_data` shards after it.
  const ordered = [...files].sort((a, b) => score(b) - score(a));
  try {
    const cache = await caches.open(env.cacheKey);
    await saveManifest(
      cache,
      repo,
      dtype,
      ordered.map((f) => base + f),
    );
  } catch {
    // A cache that cannot be written is reported by the download itself.
  }
  // Preflight: refuse before fetching anything when the browser clearly has
  // less room than the files need. A download that runs out of space halfway
  // leaves pieces that cannot be joined, so it is better to say so up front.
  // Sizes that the server does not report are skipped, and so is a browser
  // that cannot estimate its quota.
  await assertRoom(
    ordered.map((f) => base + f),
    await caches.open(env.cacheKey).catch(() => null),
  );

  function score(name: string): number {
    if (/\.onnx(_data.*)?$/.test(name)) return 1;
    if (/config\.json$/.test(name)) return 0.5;
    return 0;
  }

  let done = 0;
  for (const file of ordered) {
    const url = base + file;
    await fetchResumable(
      url,
      (fraction) => {
        const overall = (done + fraction) / ordered.length;
        post({ type: "progress", id, progress: overall, file, dtype });
      },
      signal,
    );
    done += 1;
  }
}

async function load(
  id: number,
  repo: string,
  requested: Dtype[],
  wantedThreads: number,
  contextTokens: number,
  vision = false,
  modelFile?: string,
) {
  threads = Math.max(1, Math.min(4, wantedThreads || 1));
  env.backends.onnx.wasm!.numThreads = threads;

  if (current?.repo === repo) {
    post({ type: "loaded", id, repo, dtype: current.dtype, contextTokens: current.contextTokens, heapMb: heapMb(), reused: true });
    return;
  }
  current = null;

  // Download first, file by file, into the cache the engine reads from. Then
  // the actual load below reads what is already on the phone and needs no
  // network at all. This is what makes a retry cheap: every file that arrived
  // stays cached, so only what is missing is fetched again.
  let downloadError: string | null = null;
  const missingDownload: string[] = [];
  let fetched: Dtype | null = null;
  for (const dtype of dtypeChain(requested)) {
    try {
      await downloadFiles(repo, dtype, id, modelFile, aborts.get(id)?.signal);
      // This format is on the phone now. Keep it and load it below; only move
      // on to the next format when the repository does not publish this one.
      fetched = dtype;
      // The transfer is done; what follows is the runtime building its session
      // from the file, which on a slow phone takes a while with nothing to
      // show. Saying so keeps the last percentage from looking like a hang.
      post({ type: "stage", id, stage: "loading", dtype });
      break;
    } catch (error) {
      const text = error instanceof Error ? error.message : String(error);
      // A 404 for one of the *weights* means this repository does not publish
      // that format — try the next one. A 404 for a small config/tokenizer
      // file is a broken repository, not a format problem, so it is reported.
      const weightsMissing = /model[^/]*\.onnx(_data[^/]*)?\b/i.test(text);
      if (isMissingFile(text) && weightsMissing) continue;
      // An interrupted transfer is not a missing format: report it instead of
      // quietly starting another multi-hundred-megabyte download.
      if (isMissingFile(text)) missingDownload.push(text);
      else downloadError = text;
      break;
    }
  }
  if (downloadError) {
    throw new Error(
      /failed to fetch|network|aborted|timeout|timed out|err_|connection/i.test(downloadError)
        ? `The download did not finish (${downloadError}). Check the connection and try again — the files already on the phone are kept.`
        : `The download failed (${downloadError}).`,
    );
  }
  if (missingDownload.length) {
    throw new Error(
      `This repository has no weight file this phone's engine can load (${missingDownload[0]}). Try another model from the list.`,
    );
  }

  // What to try loading: the format that was just downloaded, then the smaller
  // ones if they are already in the cache (a phone that cannot hold the bigger
  // one keeps working with a smaller one it already has). Nothing here starts
  // a fresh download.
  const loadChain: Dtype[] = [];
  if (fetched) loadChain.push(fetched);
  for (const dtype of orderedDtypes(requested)) {
    if (loadChain.includes(dtype)) continue;
    if (SIZE_ORDER.indexOf(dtype) > SIZE_ORDER.indexOf(fetched ?? "q4")) continue;
    if (await isOnPhone(repo, dtype, modelFile)) loadChain.push(dtype);
  }
  if (!loadChain.length) loadChain.push(...dtypeChain(requested));

  let lastError = "";
  let missingFiles: string[] = [];
  // Once a format runs out of memory, nothing larger is worth trying: it would
  // only fail the same way and take longer to find out.
  let failedAtSize = Number.POSITIVE_INFINITY;
  // Only the format that was just downloaded is tried here, plus the smaller
  // ones already on the phone. Falling through to a format that is *not*
  // cached would be another multi-hundred-megabyte download started without
  // the person asking — the behaviour that looked like an endless loop.
  for (const dtype of loadChain) {
    if (SIZE_ORDER.indexOf(dtype) >= failedAtSize) continue;
    try {
      const started = Date.now();
      const session_options = {
        intraOpNumThreads: threads,
        interOpNumThreads: 1,
        graphOptimizationLevel: "all" as const,
        // The arena reuses blocks instead of asking the system for memory
        // again and again, which is what tips a small phone over.
        enableCpuMemArena: true,
        enableMemPattern: false,
      };
      const progress_callback = (p: { status: string; progress?: number; file?: string }) => {
        if (p.status === "progress" && typeof p.progress === "number") {
          post({ type: "progress", id, progress: p.progress / 100, file: p.file, dtype });
        }
      };

      if (vision) {
        // Vision repos publish separate parts (vision encoder, embed tokens,
        // decoder). `dtype` is passed per-file by transformers.js, so the same
        // `q4` / `q8` request applies to each part.
        const processor = await AutoProcessor.from_pretrained(repo, { progress_callback });
        const model = await AutoModelForImageTextToText.from_pretrained(repo, {
          dtype,
          device: "wasm",
          session_options,
          progress_callback,
        });
        // The processor owns the tokenizer and the chat template.
        const visionState: Vision = { processor, model, tokenizer: processor.tokenizer as Vision["tokenizer"] };
        current = { repo, dtype, generator: null, vision: visionState, isVision: true, contextTokens, loadedAt: started };
        post({ type: "loaded", id, repo, dtype, contextTokens, heapMb: heapMb(), loadMs: Date.now() - started, reused: false });
        return;
      }

      const generator = await pipeline("text-generation", repo, {
        dtype,
        device: "wasm",
        session_options,
        progress_callback,
        // A repository that names its graph something other than `model`
        // (Dolphin 3.0) is a 404 unless the name is passed through.
        ...(modelFile ? { model_file_name: modelFile } : {}),
      });
      current = { repo, dtype, generator, vision: null, isVision: false, contextTokens, loadedAt: started };
      post({
        type: "loaded",
        id,
        repo,
        dtype,
        contextTokens,
        heapMb: heapMb(),
        loadMs: Date.now() - started,
        reused: false,
      });
      return;
    } catch (error) {
      const text = error instanceof Error ? error.message : String(error);
      lastError = text;
      // The runtime files failed to load. Say so plainly: retrying the download
      // cannot fix this, and blaming the connection sends the person off to
      // check WiFi over something that is not a network problem at all.
      if (isRuntimeFailure(text)) {
        throw new Error(
          "The app could not start its engine — a file it needs to run the model is missing or damaged " +
            `(${text}). Reinstalling the app fixes this; the model already on the phone is kept.`,
        );
      }
      if (isOutOfMemory(text)) failedAtSize = SIZE_ORDER.indexOf(dtype);
      if (isMissingFile(text)) missingFiles.push(`${dtype}: ${text}`);
      // A transfer that started and did not finish is the connection's fault, not
      // a missing format: stop here instead of starting another download for the
      // next weight format.
      if (isInterrupted(text)) {
        throw new Error(
          `The download did not finish (${text}). Check the connection and try the download again — nothing was lost, the files already on the phone are kept.`,
        );
      }
      // A genuinely missing weight file just means this repository does not
      // publish that format; try the next one. Anything else is a real failure.
      // Written for the person already: do not run it through `friendly`,
      // which would turn "failed to fetch" into "not downloaded yet" while
      // they are watching this very download.
      if (!isMissingFile(text) && !isOutOfMemory(text)) throw error;
    }
  }
  // Nothing loaded. Say which of the two reasons it actually was: the phone is
  // out of memory, or the files are not there (a download that did not finish,
  // or a repository that does not publish a format this engine can load).
  // Before, both ended as "not available for a phone processor", which is what
  // the uncensored models showed when their download had simply failed.
  if (lastError && isOutOfMemory(lastError)) {
    throw new Error(
      "This phone doesn't have enough free memory for that model. Pick a smaller one, or 4-bit weights in Settings.",
    );
  }
  if (missingFiles.length) {
    const detail = missingFiles[missingFiles.length - 1].replace(/^q\d+: /, "");
    throw new Error(
      `This repository has no weight file this phone's engine can load (${detail}). Try another model from the list.`,
    );
  }
  throw new Error("That model isn't available for a phone processor. Try another one from the list.");
}

/**
 * Renders the conversation and drops the oldest turns until it fits the window.
 * A prompt longer than the window is the other classic way a phone runs out of
 * memory, so this runs before every reply.
 */
function renderPrompt(tokenizer: Generator["tokenizer"], messages: Message[], contextTokens: number) {
  const system = messages.filter((m) => m.role === "system");
  const turns = messages.filter((m) => m.role !== "system");
  const reserve = Math.min(contextTokens, 512);
  let candidate = [...turns];
  for (;;) {
    const list = [...system, ...candidate];
    let prompt: string;
    let fellBack = false;
    try {
      prompt = tokenizer.apply_chat_template(list, { tokenize: false, add_generation_prompt: true });
    } catch {
      // No template in tokenizer_config.json (or a template the renderer cannot
      // run). ChatML is what every Qwen-family model here expects.
      fellBack = true;
      prompt = tokenizer.apply_chat_template(list, {
        tokenize: false,
        add_generation_prompt: true,
        chat_template: CHATML,
      });
    }
    // The fallback template may not end the way the tokenizer expects, so finish
    // the assistant turn by hand in that case only. A real template (Gemma,
    // Llama …) already ends with its own generation prompt and must not be
    // touched.
    if (fellBack && !prompt.endsWith("<|im_start|>assistant\n")) {
      prompt = prompt.trimEnd() + "\n<|im_start|>assistant\n";
    }
    const tokens = tokenizer.encode(prompt).length;
    if (tokens + reserve <= contextTokens || candidate.length <= 1) {
      return { prompt, tokens, dropped: turns.length - candidate.length };
    }
    // Drop the oldest pair, never the newest question.
    candidate = candidate.slice(candidate[0].role === "user" ? 2 : 1);
  }
}

/**
 * The ChatML template, used when a repository does not ship one.
 *
 * A few repositories (the Heretic uncensored build) keep their template in a
 * separate `chat_template.jinja` file that the text pipeline never reads, so
 * `apply_chat_template` throws "tokenizer.chat_template is not set". Every model
 * in this app is either Qwen or a Qwen derivative, which all use ChatML, so
 * this is the right fallback rather than a refusal to answer.
 */
const CHATML = `{%- for message in messages %}
{{- '<|im_start|>' + message.role + '\n' + message.content + '<|im_end|>' + '\n' }}
{%- endfor %}
{%- if add_generation_prompt %}
{{- '<|im_start|>assistant\n' }}
{%- endif %}`;

/** The greedy/sampling options every path shares. */
function sampling(maxNewTokens: number, temperature: number, topP: number, topK: number, repetitionPenalty: number) {
  return {
    max_new_tokens: maxNewTokens,
    do_sample: temperature > 0,
    temperature: Math.max(temperature, 0.01),
    top_p: topP,
    top_k: topK,
    repetition_penalty: repetitionPenalty,
    use_cache: true,
  };
}

/** A streamer that posts tokens back to the main thread and honours Stop. */
function makeStreamer(tokenizer: Generator["tokenizer"], id: number, onFirst: () => void, onToken: () => void) {
  return new TextStreamer(tokenizer, {
    skip_prompt: true,
    skip_special_tokens: true,
    callback_function: (text: string) => {
      if (stopRequested.has(id)) throw new Error("stopped");
      onFirst();
      onToken();
      post({ type: "token", id, text });
    },
  });
}

function postStats(id: number, started: number, firstTokenAt: number, count: number, promptTokens: number) {
  const seconds = (Date.now() - started) / 1000;
  post({
    type: "stats",
    id,
    tokens: count,
    seconds,
    promptTokens,
    firstTokenMs: firstTokenAt ? firstTokenAt - started : null,
    tokPerSecond: seconds > 0.2 ? count / seconds : null,
    heapMb: heapMb(),
  });
}

/**
 * Renders the question as the model's chat template wants it.
 *
 * Every vision chat model has its own way of writing "there is a picture here",
 * and it lives in the tokenizer's chat template. So the message is rendered as a
 * content list with an image part — the shape the templates are written for —
 * and only when that fails the marker is appended by hand.
 */
function renderImagePrompt(vision: Vision, question: string): string {
  const chat = [{ role: "user", content: [{ type: "text", text: question }, { type: "image" }] }];
  try {
    const rendered = vision.tokenizer.apply_chat_template(chat as never, {
      add_generation_prompt: true,
      tokenize: false,
    });
    if (typeof rendered === "string" && rendered.length > 0) return rendered;
  } catch {
    // The template does not understand content parts; fall through.
  }
  return `${question}\n\n<image>`;
}

/**
 * A vision question: one image and the text to go with it.
 *
 * transformers.js has no `image-text-to-text` pipeline, so the pieces are wired
 * here: the processor scales the image and expands the `<image>` token in the
 * prompt; the model's `generate` merges the vision features with the token
 * embeddings; the tokenizer streams the answer. Same streaming contract as the
 * text path, so the screen does not need to know the difference.
 */
async function generateVision(
  id: number,
  vision: Vision,
  prompt: string,
  bytes: Uint8Array,
  maxNewTokens: number,
  temperature: number,
  topP: number,
  topK: number,
  repetitionPenalty: number,
  contextTokens: number,
) {
  // The picture arrives as already-decoded pixel data (PNG from the main
  // thread's canvas). Reading it needs no image decoding inside the worker,
  // which matters because the worker only has `createImageBitmap` and
  // `OffscreenCanvas` to lean on, and those are not available everywhere.
  const image = await RawImage.fromBlob(new Blob([bytes as BlobPart], { type: "image/png" }));

  // The prompt is rendered with the model's own chat template. That is the part
  // that matters: SmolVLM's template writes the picture as `<image>`, Qwen2.5-VL
  // writes it as `<|vision_start|><|image_pad|><|vision_end|>`. Guessing the
  // marker by hand worked for one model family and silently produced an answer
  // with no picture for the other.
  const combined = renderImagePrompt(vision, prompt);
  let inputs: Record<string, unknown>;
  try {
    inputs = (await vision.processor(combined, [image])) as Record<string, unknown>;
  } catch (error) {
    throw new Error(
      `This model could not take an image: ${error instanceof Error ? error.message : String(error)}`,
    );
  }

  const started = Date.now();
  let firstTokenAt = 0;
  let count = 0;
  const streamer = makeStreamer(
    vision.tokenizer,
    id,
    () => {
      if (!firstTokenAt) firstTokenAt = Date.now();
    },
    () => count++,
  );

  const promptTokens = (inputs.input_ids as { dims?: number[] } | undefined)?.dims?.at(-1) ?? 0;
  const window = Math.max(256, Math.min(contextTokens || current!.contextTokens, current!.contextTokens));

  await vision.model.generate({
    ...(inputs as Record<string, unknown>),
    ...sampling(Math.max(1, Math.min(maxNewTokens, Math.max(16, window - promptTokens - 8))), temperature, topP, topK, repetitionPenalty),
    max_length: window,
    streamer,
  });

  postStats(id, started, firstTokenAt, count, promptTokens);
}

async function generate(
  id: number,
  messages: Message[],
  maxNewTokens: number,
  temperature: number,
  topP: number,
  topK: number,
  repetitionPenalty: number,
  contextTokens: number,
  direct: boolean,
  prepared?: { prompt: string; tokens: number },
) {
  if (!current) throw new Error("No model is loaded.");
  if (current.isVision)
    throw new Error(
      "This is an image model, so it answers about a picture. Add one with the image button, or pick a text model for a text question.",
    );
  if (!current.generator) throw new Error("No model is loaded.");
  const { generator } = current;
  const tokenizer = generator.tokenizer;
  const window = Math.max(256, Math.min(contextTokens || current.contextTokens, current.contextTokens));

  // `prepared` is the prompt the main thread built and streamed as it wrote it.
  // Without it (the normal case) the messages are rendered here.
  const { prompt, tokens, dropped } = prepared
    ? { prompt: prepared.prompt, tokens: prepared.tokens, dropped: 0 }
    : renderPrompt(tokenizer, messages, window);
  if (dropped > 0) post({ type: "notice", id, text: `Left out ${dropped} older message${dropped === 1 ? "" : "s"} to fit the memory window.` });

  const started = Date.now();
  let firstTokenAt = 0;
  let count = 0;
  const streamer = makeStreamer(
    tokenizer,
    id,
    () => {
      if (!firstTokenAt) firstTokenAt = Date.now();
    },
    () => count++,
  );

  await generator(prompt, {
    ...sampling(Math.max(1, Math.min(maxNewTokens, Math.max(16, window - tokens - 8))), temperature, topP, topK, repetitionPenalty),
    max_length: window,
    return_full_text: false,
    streamer,
  });

  postStats(id, started, firstTokenAt, count, tokens);
}

/**
 * How much of this model's download is already on the phone, 0..1.
 *
 * Read from the cache alone — no network — using the file list the download
 * wrote there when it started. Every whole file counts by its size, and a file
 * still arriving counts its stored slices against the size it is known to be.
 * That is the number the card shows, so a paused download is visibly worth
 * continuing rather than invisible.
 */
async function storedShare(repo: string, dtype: Dtype, _modelFile?: string): Promise<number> {
  try {
    const cache = await caches.open(env.cacheKey);
    const urls = await loadManifest(cache, repo, dtype);
    if (!urls.length) return 0;
    let total = 0;
    let have = 0;
    for (const url of urls) {
      const whole = await cache.match(url);
      if (whole) {
        const size = (await whole.blob()).size;
        total += size;
        have += size;
        continue;
      }
      const known = await loadMeta(cache, url);
      let slice = 0;
      for (let index = 0; ; index += 1) {
        const hit = await cache.match(chunkKey(url, index));
        if (!hit) break;
        slice += (await hit.blob()).size;
      }
      if (known > 0) {
        total += known;
        have += Math.min(slice, known);
      } else if (slice > 0) {
        // No recorded size yet: count what is there so the bar is not empty.
        total += slice;
        have += slice;
      }
    }
    if (!total) return 0;
    return Math.min(1, have / total);
  } catch {
    return 0;
  }
}

self.onmessage = async (event: MessageEvent<In>) => {
  const msg = event.data;
  if (msg.type === "configure") {
    // Sent once, before anything is loaded: the runtime reads these when it
    // starts, so changing them later would do nothing.
    if (msg.wasmPaths) {
      // The main thread sends a directory. Turn it into the explicit pair so
      // the factory the runtime imports is one the app actually ships, instead
      // of the hardcoded `.asyncify` name it would otherwise ask for.
      const dir = typeof msg.wasmPaths === "string" ? msg.wasmPaths.replace(/\/?$/, "/") : "";
      env.backends.onnx.wasm!.wasmPaths =
        typeof msg.wasmPaths === "string"
          ? {
              mjs: `${dir}ort-wasm-simd-threaded.mjs`,
              wasm: `${dir}ort-wasm-simd-threaded.wasm`,
            }
          : msg.wasmPaths;
    }
    threads = Math.max(1, Math.min(4, msg.threads || 1));
    env.backends.onnx.wasm!.numThreads = threads;
    post({ type: "configured", wasmPaths: msg.wasmPaths, threads });
    return;
  }
  if (msg.type === "stop") {
    stopRequested.add(msg.id);
    // Cut the transfer that is on the wire. Files that already finished are in
    // the cache untouched; the cut one is never stored.
    aborts.get(msg.id)?.abort(new Error("stopped"));
    return;
  }
  if (msg.type === "info") {
    post({
      type: "info",
      id: msg.id,
      loaded: current
        ? {
            repo: current.repo,
            dtype: current.dtype,
            contextTokens: current.contextTokens,
            isVision: current.isVision,
            forMs: Date.now() - current.loadedAt,
          }
        : null,
      threads,
      heapMb: heapMb(),
      wasm: typeof WebAssembly !== "undefined",
    });
    return;
  }
  if (busy) {
    post({ type: "error", id: msg.id, error: "The model is busy with another reply." });
    return;
  }
  busy = true;
  aborts.set(msg.id, new AbortController());
  try {
    if (msg.type === "checkFiles") {
      // Answered from the phone's own cache, with no network at all: that is
      // what decides whether a model really is here, and how much of a paused
      // download is already stored. The old version asked Hugging Face for the
      // repository's file list, which made opening the Models screen send a
      // request per model and made an offline phone claim nothing was present.
      let cached = false;
      let partial = 0;
      let sawManifest = false;
      try {
        const cache = await caches.open(env.cacheKey);
        for (const dtype of msg.dtypes) {
          const urls = await loadManifest(cache, msg.repo, dtype);
          if (urls.length) {
            sawManifest = true;
            // The manifest written by the download is the authoritative list.
            let whole = true;
            for (const url of urls) {
              if (!(await cache.match(url))) {
                whole = false;
                break;
              }
            }
            if (whole) {
              cached = true;
              partial = 1;
              break;
            }
          }
          partial = Math.max(partial, await storedShare(msg.repo, dtype, msg.modelFile));
        }
      } catch {
        // An unreadable cache means "nothing is known to be here".
      }
      // A model downloaded by an older version has no manifest (that list was
      // added in 1.5). Ask the library, which reads the cached config and the
      // weight files — that is the only way to recognise those downloads, and
      // it is skipped when the screen is asking about many models at once, so
      // opening the Models list does not send a request per model.
      if (!sawManifest && !cached && !msg.offline) {
        for (const dtype of msg.dtypes) {
          try {
            const status = await ModelRegistry.is_cached_files(msg.repo, {
              dtype,
              device: "wasm",
              ...(msg.modelFile ? { model_file_name: msg.modelFile } : {}),
            });
            if (status.allCached) {
              cached = true;
              partial = 1;
              break;
            }
          } catch {
            // Nothing readable means nothing is cached.
          }
        }
      }
      post({ type: "files", id: msg.id, cached, partial });
      return;
    }

    if (msg.type === "load") {
      await load(msg.id, msg.repo, msg.dtypes, msg.threads, msg.contextTokens, msg.vision, msg.modelFile);
    } else if (msg.type === "unload") {
      current = null;
      post({ type: "unloaded", id: msg.id });
    } else if (msg.type === "generateVision") {
      if (!current?.vision) throw new Error("No image model is loaded.");
      await generateVision(
        msg.id,
        current.vision,
        msg.prompt,
        msg.image,
        msg.maxNewTokens,
        msg.temperature,
        msg.topP,
        msg.topK,
        msg.repetitionPenalty,
        msg.contextTokens,
      );
      post({ type: "done", id: msg.id });
    } else if (msg.type === "generate") {
      await generate(
        msg.id,
        msg.messages,
        msg.maxNewTokens,
        msg.temperature,
        msg.topP,
        msg.topK,
        msg.repetitionPenalty,
        msg.contextTokens,
        msg.direct,
        msg.prepared,
      );
      post({ type: "done", id: msg.id });
    }
  } catch (error) {
    const text = error instanceof Error ? error.message : String(error);
    if (text === "stopped") post({ type: "done", id: msg.id, stopped: true });
    // A failed download or load has already said what went wrong, in words
    // about the download the person tapped. Only generation errors need the
    // rewriting, because those come out of the runtime raw ("Failed to fetch …
    // Session run failed" and so on).
    else post({ type: "error", id: msg.id, error: msg.type === "load" ? text : friendly(text) });
  } finally {
    stopRequested.delete(msg.id);
    aborts.delete(msg.id);
    busy = false;
  }
};

/**
 * Our own messages, already written for the person reading them.
 *
 * `load()` builds these from what actually went wrong (which file, how the
 * transfer failed). Passing them through the rewriting below is what put
 * "The model isn't on this phone yet" under a Download button on the Models
 * screen: the message said "The download did not finish …", it contains the
 * word "fetch", and the old catch-all replaced it with a sentence that makes
 * no sense when the person is looking at the download they just tapped.
 */
function isOurOwnMessage(text: string): boolean {
  return /^(The download did not finish|The download failed|This repository has no weight file|This phone doesn't have enough free memory|The model couldn't run|The app could not start its engine|A part of .* is missing|The file .* arrived with|The phone's storage kept only part of|Failed to fetch|Could not locate file|Short read|Failed to store|This connection cannot resume)/i.test(
    text,
  );
}

function friendly(text: string) {
  if (isOurOwnMessage(text)) return text;
  // A file the repository does not publish at all is a different problem from
  // a model that is simply not downloaded: saying "download it" for a 404 sent
  // people back to the Models screen to download the same missing file again.
  if (/could not locate file/i.test(text)) {
    return "This repository has no weight file this phone's engine can load. Try another model from the list.";
  }
  if (/ranges of slots|protobuf|invalid protobuf|Failed to parse|Session run failed|Non-zero status/i.test(text)) {
    return `This model's file is damaged or incomplete (${text}). Remove it from the Models screen and download it again.`;
  }
  if (/fetch|network|Failed to load/i.test(text)) {
    return "The model isn't on this phone yet. Download it from the Models screen while you have a connection.";
  }
  if (/memory|alloc/i.test(text)) {
    return "This phone doesn't have enough free memory for this model. Try a smaller one, or 4-bit weights in Settings.";
  }
  if (/wasm|compile|instantiate/i.test(text)) {
    return "This phone's WebView can't run the model runtime. Try updating Android System WebView from the Play Store.";
  }
  return `The model couldn't run: ${text}`;
}

/** Sums the sizes the server reports and compares them with the free space. */
async function assertRoom(urls: string[], cache: Cache | null): Promise<void> {
  let total = 0;
  for (const url of urls) {
    // A file that is already cached needs no new space. This matters when a
    // download is resumed on a nearly full phone.
    if (cache && (await cache.match(url).catch(() => undefined))) continue;
    try {
      const head = await fetch(url, { method: "HEAD" });
      const length = Number(head.headers.get("content-length"));
      if (Number.isFinite(length) && length > 0) total += length;
    } catch {
      // Unknown size for this file; the check stays approximate.
    }
  }
  if (total === 0) return;
  let free: number | null = null;
  try {
    const est = await navigator.storage?.estimate?.();
    if (est?.quota != null) free = est.quota - (est.usage ?? 0);
  } catch {
    free = null;
  }
  if (free === null) return;
  // Keep a margin for the manifest and the join step.
  const needed = Math.ceil(total * 1.1);
  if (free < needed) {
    const needMb = Math.ceil(needed / 1048576);
    const freeMb = Math.max(0, Math.floor(free / 1048576));
    throw new Error(
      `Not enough free storage for this model. It needs about ${needMb} MB and the phone has about ${freeMb} MB free. ` +
        `Free some space, then try again.`,
    );
  }
}
