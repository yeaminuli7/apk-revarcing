// TinyASR on the phone: picks the right speech pack for a language, downloads
// it once (cached), decodes the picked audio or video to 16 kHz mono, and runs
// the recognizer in a worker.
//
// Pack choice follows TinyASR's own integration rule: for each language code,
// use the entry with the highest version that is not newer than the library.

import type { TimedWord } from "./subtitles";
import { hold } from "./keepalive";
import type { Word } from "../worker/asr.worker";

/** tinyasr_version() of the bundled public/asr/tinyasr.wasm. */
const LIBRARY_VERSION = 10;
const CATALOG_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models.json";
const CACHE_NAME = "underdesk-asr";
const HELPERS = new Set(["tinylid", "tinypar", "silero-vad"]);
const SAMPLE_RATE = 16000;

type Entry = { languages: string[]; model: string; version: number };
export type AsrProgress = { phase: "download" | "decode" | "load" | "recognize"; progress: number };

let catalog: Promise<Map<string, Entry>> | null = null;

/** The newest pack for each language code that this library may use. */
function resolvePacks(entries: Entry[]): Map<string, Entry> {
  const best = new Map<string, Entry>();
  for (const entry of entries) {
    if (entry.version > LIBRARY_VERSION) continue;
    for (const code of entry.languages) {
      const current = best.get(code);
      if (!current || entry.version > current.version) best.set(code, entry);
    }
  }
  return best;
}

function loadCatalog(): Promise<Map<string, Entry>> {
  if (!catalog) {
    catalog = (async () => {
      const response = await fetch(CATALOG_URL);
      if (!response.ok) throw new Error(`The speech model list could not be fetched (status ${response.status}).`);
      return resolvePacks((await response.json()) as Entry[]);
    })().catch((error) => {
      catalog = null;
      throw error;
    });
  }
  return catalog;
}

/** Language codes the user can pick, in the list's order. */
export async function speechLanguages(): Promise<string[]> {
  const packs = await loadCatalog();
  return [...packs.keys()].filter((code) => !HELPERS.has(code));
}

export function languageName(code: string): string {
  try {
    return new Intl.DisplayNames([navigator.language || "en"], { type: "language" }).of(code) ?? code;
  } catch {
    return code;
  }
}

/** Downloads a file once and keeps it in the browser cache; reports progress while it arrives. */
async function fetchCached(url: string, onProgress: (fraction: number) => void): Promise<ArrayBuffer> {
  const cache = await caches.open(CACHE_NAME).catch(() => null);
  const hit = cache ? await cache.match(url) : undefined;
  if (hit) {
    onProgress(1);
    return hit.arrayBuffer();
  }
  const response = await fetch(url);
  if (!response.ok || !response.body) throw new Error(`Speech model download failed (status ${response.status}).`);
  const total = Number(response.headers.get("content-length") ?? 0);
  const reader = response.body.getReader();
  const parts: Uint8Array[] = [];
  let received = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    parts.push(value);
    received += value.length;
    if (total > 0) onProgress(Math.min(1, received / total));
  }
  const bytes = new Uint8Array(received);
  let offset = 0;
  for (const part of parts) {
    bytes.set(part, offset);
    offset += part.length;
  }
  // Only a complete download is stored. A half file would be unpacked and fail later.
  if (total > 0 && received !== total) throw new Error("The speech model download stopped early. Try again.");
  if (cache) await cache.put(url, new Response(bytes.slice().buffer)).catch(() => {});
  return bytes.buffer;
}

/** Decodes any audio or video file the phone can play to 16 kHz mono samples. */
export async function decodeTo16kMono(file: File): Promise<Float32Array> {
  const bytes = await file.arrayBuffer();
  const decodeContext = new AudioContext();
  let decoded: AudioBuffer;
  try {
    decoded = await decodeContext.decodeAudioData(bytes);
  } catch {
    throw new Error("This file has no sound the phone can read. Try an MP3, WAV, M4A or MP4 file.");
  } finally {
    await decodeContext.close().catch(() => {});
  }
  const length = Math.ceil(decoded.duration * SAMPLE_RATE);
  if (length <= 0) throw new Error("This file has no sound to transcribe.");
  // An offline context resamples, and mixes several channels down to mono.
  const offline = new OfflineAudioContext(1, length, SAMPLE_RATE);
  const source = offline.createBufferSource();
  source.buffer = decoded;
  source.connect(offline.destination);
  source.start();
  const rendered = await offline.startRendering();
  return new Float32Array(rendered.getChannelData(0));
}

type Pending = {
  resolve(value: unknown): void;
  reject(error: Error): void;
  onProgress?: (fraction: number) => void;
};

let worker: Worker | null = null;
let nextId = 1;
const pending = new Map<number, Pending>();
let libraryReady: Promise<void> | null = null;
let loadedModel: string | null = null;

function getWorker(): Worker {
  if (worker) return worker;
  worker = new Worker(new URL("../worker/asr.worker.ts", import.meta.url), { type: "module" });
  worker.onmessage = (event: MessageEvent) => {
    const msg = event.data as { type: string; id: number; done?: number; text?: string; words?: Word[]; version?: number };
    const job = pending.get(msg.id);
    if (!job) return;
    if (msg.type === "progress") {
      job.onProgress?.(msg.done ?? 0);
      return;
    }
    pending.delete(msg.id);
    if (msg.type === "error") job.reject(new Error(msg.text ?? "Speech recognition failed."));
    else if (msg.type === "done") job.resolve(msg.words ?? []);
    else job.resolve(msg);
  };
  worker.onerror = () => {
    // The worker died. Forget it, so the next request starts a new one.
    for (const job of pending.values()) job.reject(new Error("The speech worker stopped. Try again."));
    pending.clear();
    worker?.terminate();
    worker = null;
    libraryReady = null;
    loadedModel = null;
  };
  return worker;
}

function call(message: Record<string, unknown>, transfer: Transferable[] = [], onProgress?: (f: number) => void): Promise<unknown> {
  const id = nextId++;
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject, onProgress });
    getWorker().postMessage({ ...message, id }, transfer);
  });
}

function wasmUrl(): string {
  return new URL("asr/tinyasr.wasm", document.baseURI).href;
}

/**
 * Turns a picked audio or video file into timed words in `lang`.
 * The speech pack for `lang` is downloaded the first time only.
 */
export async function transcribeFile(
  file: File,
  lang: string,
  onProgress: (p: AsrProgress) => void,
): Promise<TimedWord[]> {
  const release = hold();
  try {
    return await transcribeHeld(file, lang, onProgress);
  } finally {
    release();
  }
}

async function transcribeHeld(
  file: File,
  lang: string,
  onProgress: (p: AsrProgress) => void,
): Promise<TimedWord[]> {
  const packs = await loadCatalog();
  const pack = packs.get(lang);
  const vad = packs.get("silero-vad");
  if (!pack || !vad) throw new Error(`No speech model is available for "${lang}".`);

  onProgress({ phase: "download", progress: 0 });
  const vadBytes = await fetchCached(vad.model, () => {});
  const modelBytes = await fetchCached(pack.model, (f) => onProgress({ phase: "download", progress: f }));

  onProgress({ phase: "decode", progress: 0 });
  const pcm = await decodeTo16kMono(file);

  if (!libraryReady) {
    libraryReady = call({ type: "init", wasmUrl: wasmUrl() }).then(() => undefined).catch((error) => {
      libraryReady = null;
      throw error;
    });
  }
  await libraryReady;

  if (loadedModel !== pack.model) {
    onProgress({ phase: "load", progress: 0 });
    // The bytes go to the worker, so the copies here are released.
    await call({ type: "load", model: modelBytes, vad: vadBytes }, [modelBytes, vadBytes]);
    loadedModel = pack.model;
  }

  onProgress({ phase: "recognize", progress: 0 });
  const words = (await call(
    { type: "transcribe", lang, pcm },
    [pcm.buffer],
    (done) => onProgress({ phase: "recognize", progress: Math.min(1, done) }),
  )) as Word[];
  return words;
}

export type SpeechPack = { url: string; languages: string[] };

/** One row per downloadable speech file, with the languages it covers. */
export async function listSpeechPacks(): Promise<SpeechPack[]> {
  const packs = await loadCatalog();
  const byUrl = new Map<string, SpeechPack>();
  for (const [code, entry] of packs) {
    if (HELPERS.has(code)) continue;
    const row = byUrl.get(entry.model) ?? { url: entry.model, languages: [] };
    row.languages.push(code);
    byUrl.set(entry.model, row);
  }
  return [...byUrl.values()];
}

/** Whether this pack is already on the phone. */
export async function packDownloaded(url: string): Promise<boolean> {
  const cache = await caches.open(CACHE_NAME).catch(() => null);
  return Boolean(cache && (await cache.match(url)));
}

/** Downloads a pack into the cache. Calling it again with a pack present does nothing. */
export async function downloadPack(url: string, onProgress: (fraction: number) => void): Promise<void> {
  const release = hold();
  try {
    await fetchCached(url, onProgress);
  } finally {
    release();
  }
}

/** Removes a pack from the phone. */
export async function deletePack(url: string): Promise<void> {
  const cache = await caches.open(CACHE_NAME);
  await cache.delete(url);
  if (loadedModel === url) {
    // The loaded copy in the worker is kept until the next load replaces it.
    loadedModel = null;
  }
}
