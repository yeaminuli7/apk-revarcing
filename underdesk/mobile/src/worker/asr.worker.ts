// Speech recognition worker: TinyASR (Telegram, Apache 2.0) in WebAssembly.
//
// Everything heavy runs here, off the page: the model is unpacked, loaded and
// run on a whole recording. The page only sends bytes and reads back words
// with their times. One model is kept loaded at a time.

type Exports = {
  memory: WebAssembly.Memory;
  tinyasr_alloc(n: number): number;
  tinyasr_dealloc(p: number, n: number): void;
  tinyasr_version(): number;
  tinyasr_load(a: number, an: number, v: number, vn: number, err: number, errLen: number): number;
  tinyasr_free(m: number): void;
  tinyasr_file_new(m: number, lang: number, beam: number, err: number, errLen: number): number;
  tinyasr_file_push(f: number, pcm: number, n: number): void;
  tinyasr_file_finish(f: number): void;
  tinyasr_file_next(f: number): number;
  tinyasr_file_progress(f: number): number;
  tinyasr_file_free(f: number): void;
};

export type Word = { text: string; start: number; end: number };

type Request =
  | { type: "init"; id: number; wasmUrl: string }
  | { type: "load"; id: number; model: ArrayBuffer; vad: ArrayBuffer }
  | { type: "transcribe"; id: number; lang: string; pcm: Float32Array };

const out = self as unknown as { postMessage(message: unknown, transfer?: Transferable[]): void };

let ex: Exports | null = null;
let model = 0;
const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

/** Beam width 1 (greedy): about 20% faster than beam 4 in WebAssembly, with nearly the same text. */
const BEAM = 1;

function view(): Uint8Array {
  return new Uint8Array(ex!.memory.buffer);
}

function readCString(p: number): string {
  const bytes = view();
  let end = p;
  while (bytes[end] !== 0) end++;
  return textDecoder.decode(bytes.subarray(p, end));
}

function allocBytes(data: Uint8Array): number {
  const p = ex!.tinyasr_alloc(data.length);
  view().set(data, p);
  return p;
}

function allocError(size: number): number {
  const p = ex!.tinyasr_alloc(size);
  view().fill(0, p, p + size);
  return p;
}

async function gunzip(buf: ArrayBuffer): Promise<Uint8Array> {
  const stream = new Blob([buf]).stream().pipeThrough(new DecompressionStream("gzip"));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

async function init(wasmUrl: string) {
  if (ex) return ex.tinyasr_version();
  const response = await fetch(wasmUrl);
  if (!response.ok) throw new Error(`Speech library could not be loaded (status ${response.status}).`);
  const bytes = await response.arrayBuffer();
  const { instance } = await WebAssembly.instantiate(bytes, {
    env: { now: () => performance.now() / 1000 },
  });
  ex = instance.exports as unknown as Exports;
  return ex.tinyasr_version();
}

async function load(modelGz: ArrayBuffer, vadGz: ArrayBuffer) {
  const e = ex!;
  const asr = await gunzip(modelGz);
  const vad = await gunzip(vadGz);
  const a = allocBytes(asr);
  const v = allocBytes(vad);
  const err = allocError(256);
  const next = e.tinyasr_load(a, asr.length, v, vad.length, err, 256);
  const reason = readCString(err);
  e.tinyasr_dealloc(err, 256);
  e.tinyasr_dealloc(a, asr.length);
  e.tinyasr_dealloc(v, vad.length);
  if (!next) throw new Error(reason || "The speech model could not be loaded.");
  if (model) e.tinyasr_free(model);
  model = next;
}

function transcribe(id: number, lang: string, pcm: Float32Array) {
  const e = ex!;
  if (!model) throw new Error("No speech model is loaded.");
  const langBytes = textEncoder.encode(`${lang}\0`);
  const langPtr = allocBytes(langBytes);
  const err = allocError(512);
  const file = e.tinyasr_file_new(model, langPtr, BEAM, err, 512);
  const reason = readCString(err);
  e.tinyasr_dealloc(err, 512);
  e.tinyasr_dealloc(langPtr, langBytes.length);
  if (!file) throw new Error(reason || `The model cannot recognize "${lang}".`);

  const words: Word[] = [];
  const drain = () => {
    for (let r = e.tinyasr_file_next(file); r; r = e.tinyasr_file_next(file)) {
      for (const w of JSON.parse(readCString(r)) as Word[]) words.push(w);
    }
  };
  // Pieces of about 5 seconds, so the page can show progress and memory stays small.
  const CHUNK = 80000;
  for (let off = 0; off < pcm.length; off += CHUNK) {
    const chunk = pcm.subarray(off, Math.min(off + CHUNK, pcm.length));
    const p = e.tinyasr_alloc(chunk.length * 4);
    new Float32Array(e.memory.buffer, p, chunk.length).set(chunk);
    e.tinyasr_file_push(file, p, chunk.length);
    e.tinyasr_dealloc(p, chunk.length * 4);
    drain();
    out.postMessage({ type: "progress", id, done: e.tinyasr_file_progress(file) });
  }
  e.tinyasr_file_finish(file);
  drain();
  e.tinyasr_file_free(file);
  return words;
}

self.onmessage = async (event: MessageEvent<Request>) => {
  const req = event.data;
  try {
    if (req.type === "init") {
      const version = await init(req.wasmUrl);
      out.postMessage({ type: "ready", id: req.id, version });
    } else if (req.type === "load") {
      await load(req.model, req.vad);
      out.postMessage({ type: "loaded", id: req.id });
    } else if (req.type === "transcribe") {
      const words = transcribe(req.id, req.lang, req.pcm);
      out.postMessage({ type: "done", id: req.id, words });
    }
  } catch (error) {
    out.postMessage({ type: "error", id: req.id, text: error instanceof Error ? error.message : String(error) });
  }
};
