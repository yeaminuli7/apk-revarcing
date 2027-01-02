// Main-thread side of the model worker. One reply at a time; anything else
// waits its turn instead of failing.
import { hold } from "./keepalive";
import { findModel, type ModelInfo } from "./catalog";
import { phoneDtypes, phoneFit } from "./recommend";
import { detect, heapShare, type Dtype, type Profile } from "./device";
import type { EngineSettings } from "./store";

export type Progress = { progress: number; file?: string };
export type Stats = {
  tokens: number;
  seconds: number;
  promptTokens: number;
  firstTokenMs: number | null;
  tokPerSecond: number | null;
  heapMb: number | null;
};

export type EngineStatus = {
  state: "idle" | "loading" | "ready" | "generating" | "error";
  repo: string | null;
  dtype: Dtype | null;
  contextTokens: number;
  progress: number;
  error: string;
  heapMb: number | null;
  stats: Stats | null;
  notice: string;
};

type Result = {
  stopped: boolean;
  stats: Stats | null;
  /**
   * The weight format the worker actually loaded. It can differ from the one
   * that was asked for: a repository that publishes only one format, or a phone
   * that could not hold the bigger one, ends up on another. The Models screen
   * used to record the *requested* format, so a finished download could still
   * count as "not downloaded" when the worker had loaded a different one.
   */
  dtype?: Dtype | null;
  /** Only set by the `checkFiles` question. */
  cached?: boolean;
  /** Only set by `checkFiles`: how much of a half-finished download is on disk. */
  partial?: number;
};

type Pending = {
  onToken?: (text: string) => void;
  onProgress?: (p: Progress) => void;
  onStats?: (s: Stats) => void;
  onNotice?: (text: string) => void;
  resolve: (result: Result) => void;
  reject: (error: Error) => void;
};

type Job = { id: number; send: (id: number) => void; settle: Pending };
/** Resolves when the worker has answered a job, so the queue can move on. */
const doneResolvers = new Map<number, () => void>();

let worker: Worker | null = null;
let nextId = 1;
const pending = new Map<number, Pending>();
const queue: Job[] = [];
let running = false;
let loadedRepo: string | null = null;
let loadedDtype: Dtype | null = null;
let loadedContext = 0;
let idleTimer: ReturnType<typeof setTimeout> | null = null;

/**
 * Loads that Android killed.
 *
 * When the runtime builds a session and the system closes the WebView, there is
 * no exception: the app just restarts. So the repository is written down when
 * the runtime stage starts and cleared when the job ends. Finding it still
 * written at startup means the last load killed the app; that model is refused
 * from then on, so reopening the app does not crash the same way again.
 */
const LOADING_KEY = "underdesk.loadingRepo";
const KILLED_KEY = "underdesk.killedLoads";
let loadingRepo: string | null = null;

function readKilled(): string[] {
  try {
    return JSON.parse(localStorage.getItem(KILLED_KEY) ?? "[]") as string[];
  } catch {
    return [];
  }
}

function writeKilled(list: string[]) {
  try {
    localStorage.setItem(KILLED_KEY, JSON.stringify(list));
  } catch {
    // Storage full or blocked: the check simply does not remember.
  }
}

function clearLoadingMark() {
  // Finishing a job (a load, a download, an unload) means the app was not cut
  // off in the middle of it, so any strike recorded for this model is void.
  if (loadingRepo) {
    const strikes = readStrikes();
    if (strikes[loadingRepo]) {
      delete strikes[loadingRepo];
      writeStrikes(strikes);
    }
  }
  loadingRepo = null;
  try {
    localStorage.removeItem(LOADING_KEY);
  } catch {
    // Nothing to clear.
  }
}

/**
 * How many times in a row a model was cut off while loading. One cut-off is
 * not proof that the model is too big: Android also kills a backgrounded app
 * for no reason of its own. Only a repeat is refused, so a single bad moment
 * does not lock a model out for good.
 */
const KILL_STRIKES = 2;
const STRIKES_KEY = "underdesk.loadStrikes";

function readStrikes(): Record<string, number> {
  try {
    return JSON.parse(localStorage.getItem(STRIKES_KEY) ?? "{}") as Record<string, number>;
  } catch {
    return {};
  }
}

function writeStrikes(map: Record<string, number>) {
  try {
    localStorage.setItem(STRIKES_KEY, JSON.stringify(map));
  } catch {
    // Storage full or blocked: the count is simply not kept.
  }
}

function noteKilledAtStartup() {
  try {
    const repo = localStorage.getItem(LOADING_KEY);
    if (!repo) return;
    const strikes = readStrikes();
    const count = (strikes[repo] ?? 0) + 1;
    strikes[repo] = count;
    writeStrikes(strikes);
    if (count >= KILL_STRIKES) {
      const list = readKilled();
      if (!list.includes(repo)) writeKilled([...list, repo]);
    }
    localStorage.removeItem(LOADING_KEY);
  } catch {
    // No storage, no memory of crashes.
  }
}
// Blocks written by the old rule (one cut-off was enough) are cleared once, so
// a phone that was locked out by a single bad moment can try again.
try {
  if (localStorage.getItem("underdesk.killRule") !== "strikes-2") {
    localStorage.removeItem(KILLED_KEY);
    localStorage.setItem("underdesk.killRule", "strikes-2");
  }
} catch {
  // No storage: nothing to migrate.
}
noteKilledAtStartup();

/** Lets a person try a model again after a smaller setting or a new phone. */
export function forgetKilledLoad(repo: string) {
  writeKilled(readKilled().filter((r) => r !== repo));
  const strikes = readStrikes();
  delete strikes[repo];
  writeStrikes(strikes);
}
let profile: Profile = detect();
let settings: EngineSettings = {
  dtype: "auto",
  threads: 0,
  contextTokens: 0,
  maxNewTokens: 256,
  temperature: 0.6,
  topP: 0.9,
  repetitionPenalty: 1.1,
  autoUnloadMin: 5,
  guardMemory: true,
  manualMemoryGb: null,
  directAnswers: true,
};

let status: EngineStatus = {
  state: "idle",
  repo: null,
  dtype: null,
  contextTokens: 0,
  progress: 0,
  error: "",
  heapMb: null,
  stats: null,
  notice: "",
};
const listeners = new Set<(s: EngineStatus) => void>();

function publish(next: Partial<EngineStatus>) {
  status = { ...status, ...next };
  for (const listener of listeners) listener(status);
}

export function subscribe(listener: (s: EngineStatus) => void) {
  listeners.add(listener);
  listener(status);
  return () => {
    listeners.delete(listener);
  };
}

export function currentStatus() {
  return status;
}

/** Re-reads the phone. Call this after the person changes the memory figure. */
export function refreshProfile(next?: EngineSettings): Profile {
  if (next) settings = next;
  profile = detect({ manualMemoryGb: settings.manualMemoryGb });
  return profile;
}

export function deviceProfile(): Profile {
  return profile;
}

export function applySettings(next: EngineSettings) {
  settings = next;
  profile = detect({ manualMemoryGb: next.manualMemoryGb });
  cancelIdle();
  if (next.autoUnloadMin > 0 && loadedRepo) scheduleIdle();
}

/** The settings a reply will actually use, after the device has had its say. */
export function resolved(model: ModelInfo) {
  const fit = phoneFit(model, profile);
  // A format the phone cannot execute (fp16 in a WebAssembly build) is never
  // chosen, however well it would fit: it would fail at load time instead of
  // answering. `phoneDtypes` is the set that can actually run here.
  const runnable = phoneDtypes(model);
  const wanted = settings.dtype !== "auto" && runnable.includes(settings.dtype) ? settings.dtype : fit.dtype;
  const dtype: Dtype = runnable.includes(wanted)
    ? wanted
    : runnable.includes(profile.budget.dtype)
      ? profile.budget.dtype
      : (runnable[0] ?? "q4");
  const contextTokens =
    settings.contextTokens > 0 ? Math.min(settings.contextTokens, model.maxContext) : fit.contextTokens;
  return {
    dtype,
    contextTokens,
    threads: settings.threads > 0 ? settings.threads : profile.budget.threads,
    maxNewTokens: Math.min(settings.maxNewTokens, Math.max(32, Math.floor(contextTokens / 4))),
    temperature: settings.temperature,
    topP: settings.topP,
    topK: 40,
    repetitionPenalty: settings.repetitionPenalty,
    // The chosen format first, then the rest of the formats this phone can run
    // as fallbacks. fp16 is left out entirely: it cannot run here, and trying
    // it is a slow failure rather than a fallback.
    dtypes: [dtype, ...runnable.filter((d) => d !== dtype)] as Dtype[],
  };
}

/** Where the ONNX runtime files are served from, resolved against the page. */
function wasmRoot(): string {
  try {
    return new URL("ort/", document.baseURI).href;
  } catch {
    return "ort/";
  }
}

function start(): Worker {
  if (worker) return worker;
  worker = new Worker(new URL("../worker/llm.worker.ts", import.meta.url), { type: "module" });
  // Told before anything is loaded: the runtime reads these once, at start-up.
  worker.postMessage({
    type: "configure",
    wasmPaths: wasmRoot(),
    threads: settings.threads > 0 ? settings.threads : profile.budget.threads,
  });
  worker.onmessage = (event: MessageEvent) => {
    const msg = event.data as {
      type: string;
      id: number;
      text?: string;
      progress?: number;
      file?: string;
      repo?: string;
      dtype?: Dtype;
      contextTokens?: number;
      stopped?: boolean;
      error?: string;
      heapMb?: number | null;
      tokens?: number;
      seconds?: number;
      promptTokens?: number;
      firstTokenMs?: number | null;
      tokPerSecond?: number | null;
      cached?: boolean;
      partial?: number;
      stage?: "loading";
    };
    const job = pending.get(msg.id);
    if (!job) return;
    if (msg.type === "token") {
      job.onToken?.(msg.text ?? "");
    } else if (msg.type === "progress") {
      job.onProgress?.({ progress: msg.progress ?? 0, file: msg.file });
      publish({ progress: msg.progress ?? 0 });
    } else if (msg.type === "notice") {
      job.onNotice?.(msg.text ?? "");
      publish({ notice: msg.text ?? "" });
    } else if (msg.type === "stats") {
      const stats: Stats = {
        tokens: msg.tokens ?? 0,
        seconds: msg.seconds ?? 0,
        promptTokens: msg.promptTokens ?? 0,
        firstTokenMs: msg.firstTokenMs ?? null,
        tokPerSecond: msg.tokPerSecond ?? null,
        heapMb: msg.heapMb ?? null,
      };
      job.onStats?.(stats);
      publish({ stats, heapMb: stats.heapMb });
    } else if (msg.type === "loaded") {
      loadedRepo = msg.repo ?? null;
      loadedDtype = msg.dtype ?? null;
      loadedContext = msg.contextTokens ?? 0;
      job.resolve({ stopped: false, stats: null, dtype: loadedDtype });
      finish(msg.id);
      publish({
        state: "ready",
        repo: loadedRepo,
        dtype: loadedDtype,
        contextTokens: loadedContext,
        progress: 1,
        error: "",
        heapMb: msg.heapMb ?? null,
      });
      scheduleIdle();
    } else if (msg.type === "stage") {
      // The bytes are on the phone; the runtime is now building the session.
      // From here on a crash is the runtime's doing, so write the repo down.
      if (msg.stage === "loading" && loadingRepo) {
        try {
          localStorage.setItem(LOADING_KEY, loadingRepo);
        } catch {
          // Without storage the crash simply is not remembered.
        }
      }
      job.onProgress?.({ progress: 1, file: "__loading__" });
      publish({ progress: 1, notice: msg.stage === "loading" ? "loading" : "" });
    } else if (msg.type === "files") {
      job.resolve({ stopped: false, stats: null, cached: msg.cached === true, partial: msg.partial ?? 0 });
      finish(msg.id);
    } else if (msg.type === "unloaded") {
      loadedRepo = null;
      loadedDtype = null;
      loadedContext = 0;
      job.resolve({ stopped: false, stats: null });
      finish(msg.id);
      publish({ state: "idle", repo: null, dtype: null, contextTokens: 0, progress: 0, stats: null });
    } else if (msg.type === "done") {
      job.resolve({ stopped: Boolean(msg.stopped), stats: status.stats });
      finish(msg.id);
      publish({ state: "ready" });
      scheduleIdle();
    } else if (msg.type === "error") {
      const error = new Error(msg.error ?? "The model failed.");
      job.reject(error);
      finish(msg.id);
      publish({ state: "error", error: error.message, progress: 0 });
    }
  };
  // A worker that dies must be dropped. Keeping the dead one meant every later
  // download was posted to it and never answered, so the screen sat on
  // "Downloading" for good until the app was restarted.
  const dropWorker = () => {
    try {
      worker?.terminate();
    } catch {
      // Already gone.
    }
    worker = null;
  };
  worker.onerror = (event) => {
    const error = new Error(event.message || "The model worker stopped.");
    dropWorker();
    for (const [id, job] of pending) {
      job.reject(error);
      finish(id);
    }
    queue.length = 0;
    publish({ state: "error", error: error.message });
  };
  worker.onmessageerror = () => {
    const error = new Error("The model worker sent a message that could not be read.");
    dropWorker();
    for (const [id, job] of pending) {
      job.reject(error);
      finish(id);
    }
    queue.length = 0;
    publish({ state: "error", error: error.message });
  };
  return worker;
}

/** Removes a job from the map and lets the queue move on. */
function finish(id: number) {
  pending.delete(id);
  clearLoadingMark();
  doneResolvers.get(id)?.();
  doneResolvers.delete(id);
}

function scheduleIdle() {
  if (idleTimer) clearTimeout(idleTimer);
  if (settings.autoUnloadMin <= 0 || !loadedRepo) return;
  idleTimer = setTimeout(() => void unload(), settings.autoUnloadMin * 60_000);
}

function cancelIdle() {
  if (idleTimer) clearTimeout(idleTimer);
  idleTimer = null;
}

function enqueue(id: number, send: (id: number) => void, settle: Pending) {
  return new Promise<void>((resolve) => {
    doneResolvers.set(id, resolve);
    queue.push({ id, send, settle });
    void drain();
  });
}

async function drain() {
  if (running) return;
  running = true;
  // While work is queued the app stays alive in the background (see keepalive.ts).
  const release = hold();
  while (queue.length) {
    const job = queue.shift()!;
    const w = start();
    pending.set(job.id, job.settle);
    job.send(job.id);
    // Wait for the worker to answer before starting the next job.
    await new Promise<void>((resolve) => {
      doneResolvers.set(job.id, resolve);
    });
    doneResolvers.delete(job.id);
    void w;
  }
  running = false;
  release();
}

export function isLoaded(model: ModelInfo) {
  return loadedRepo === model.repo;
}

export function loadedModel() {
  return loadedRepo;
}

/**
 * Whether this phone can hold `model` at all, and what to say if it cannot.
 *
 * An Android WebView that runs out of memory is killed by the system outright:
 * no exception, no message, just the app gone. That is why a model that does
 * not fit has to be refused here, before a single byte is loaded, instead of
 * being tried and hope for the best.
 */
/**
 * Share of the phone's physical memory a model's loading peak may take.
 *
 * Loading is what hangs the whole phone: the system starts swapping and other
 * apps are killed before the WebView itself is. Keeping the peak under this
 * share leaves Android room to breathe. Checked against physical RAM, not the
 * usable figure, because the pressure comes from the whole device.
 */
const LOAD_PEAK_SHARE = 0.75;

export function memoryVerdict(model: ModelInfo): { ok: boolean; message: string } {
  if (readKilled().includes(model.repo)) {
    return {
      ok: false,
      message:
        `${model.name} closed the app the last time it loaded on this phone, so it is not started again. ` +
        `Pick a smaller model, or 4-bit weights, or lower the context window in Settings.`,
    };
  }
  const fit = phoneFit(model, profile);
  const physicalCap = profile.memoryGb * 1024 * LOAD_PEAK_SHARE;
  if (fit.fit !== "too-large" && fit.neededMb <= physicalCap) return { ok: true, message: "" };
  if (fit.fit !== "too-large") {
    return {
      ok: false,
      message:
        `${model.name} would need about ${Math.round(fit.neededMb)} MB while loading, more than ` +
        `${Math.round(physicalCap)} MB this phone can safely give it, so loading it could freeze the whole phone. ` +
        `Pick a smaller model, or 4-bit weights, or a shorter context in Settings.`,
    };
  }
  const needed = Math.round(fit.neededMb);
  const usable = Math.max(512, profile.memoryGb * 1024 - profile.budget.reserveMb);
  return {
    ok: false,
    message:
      `${model.name} needs about ${needed} MB and this phone can give a model about ${Math.round(usable)} MB. ` +
      `It would be killed by Android while loading, so it was not started. ` +
      `Pick a smaller model, or 4-bit weights, or lower the context window in Settings.`,
  };
}

export type LoadOptions = {
  /** True when the only goal is to fetch the files, not to run the model. */
  downloadOnly?: boolean;
};

/**
 * Are this model's files actually on the phone?
 *
 * The list the app keeps in localStorage says only that a download *finished*
 * once; it is not proof. This asks the worker to check the cache the engine
 * itself reads from, so a model whose files are all present is never reported
 * as missing, and a model whose files really are gone is not offered as ready.
 */
export async function modelOnPhone(model: ModelInfo): Promise<boolean> {
  return (await modelState(model)).cached;
}

/**
 * What is on the phone for this model: whether it is whole, and how much of a
 * half-finished download is there. The Models screen uses the second number to
 * say "62% downloaded — continue" instead of starting again from zero.
 */
export async function modelState(
  model: ModelInfo,
  options_: { offline?: boolean } = {},
): Promise<{ cached: boolean; partial: number }> {
  const options = resolved(model);
  const id = nextId++;
  const reply = await new Promise<Result>((resolve, reject) => {
    void enqueue(
      id,
      (jobId) =>
        start().postMessage({
          type: "checkFiles",
          id: jobId,
          repo: model.repo,
          dtypes: options.dtypes.slice(0, 3),
          modelFile: model.modelFile,
          offline: options_.offline === true,
        }),
      { resolve, reject },
    );
  });
  return { cached: reply.cached === true, partial: reply.partial ?? 0 };
}

/** Loads a model. Downloads it the first time, then reads it from the phone. */
let activeDownload: number | null = null;

/**
 * The load that is running now, if any. A message sent while the model is still
 * loading waits for this same load instead of starting a second one.
 */
let inFlightLoad: { repo: string; promise: Promise<Result> } | null = null;

export function load(model: ModelInfo, onProgress?: (p: Progress) => void, options_: LoadOptions = {}): Promise<Result> {
  if (!options_.downloadOnly && inFlightLoad?.repo === model.repo) return inFlightLoad.promise;
  const promise = loadNow(model, onProgress, options_);
  if (!options_.downloadOnly) {
    const entry = { repo: model.repo, promise };
    inFlightLoad = entry;
    const clear = () => {
      if (inFlightLoad === entry) inFlightLoad = null;
    };
    promise.then(clear, clear);
  }
  return promise;
}

function loadNow(model: ModelInfo, onProgress?: (p: Progress) => void, options_: LoadOptions = {}): Promise<Result> {
  // Downloading a model is allowed even when this phone cannot hold it: the
  // files are worth keeping for later. It is *running* one that must be
  // refused, because an Android WebView that runs out of memory is killed with
  // no message at all. So the check only applies when the model is about to be
  // loaded for use.
  if (!options_.downloadOnly) {
    const verdict = memoryVerdict(model);
    if (!verdict.ok) {
      publish({ state: "error", error: verdict.message, progress: 0, repo: model.repo });
      return Promise.reject(new Error(verdict.message));
    }
  }
  const options = resolved(model);
  loadingRepo = options_.downloadOnly ? null : model.repo;
  publish({ state: "loading", error: "", progress: 0, repo: model.repo });
  const id = nextId++;
  if (options_.downloadOnly) activeDownload = id;
  return new Promise<Result>((resolve, reject) => {
    void enqueue(
      id,
      (jobId) =>
        start().postMessage({
          type: "load",
          id: jobId,
          repo: model.repo,
          dtypes: options.dtypes,
          threads: options.threads,
          contextTokens: options.contextTokens,
          vision: model.kind === "vision",
          modelFile: model.modelFile,
        }),
      {
        onProgress,
        resolve: (result) => {
          if (activeDownload === id) activeDownload = null;
          resolve(result);
        },
        reject: (error) => {
          if (activeDownload === id) activeDownload = null;
          publish({ state: "error", error: error.message });
          reject(error);
        },
      },
    );
  });
}

/**
 * Stops an in-flight download. Only the transfer that is on the wire is
 * aborted — the files that already arrived stay in the cache, so asking for
 * the model again picks up from there instead of starting from zero.
 */
export function cancelDownload(): void {
  const id = activeDownload;
  if (id == null) return;
  activeDownload = null;
  void start().postMessage({ type: "stop", id });
}

export type GenerateOptions = {
  model: ModelInfo;
  messages: { role: "system" | "user" | "assistant"; content: string }[];
  onToken: (text: string) => void;
  onStats?: (stats: Stats) => void;
  onNotice?: (text: string) => void;
  signal?: AbortSignal;
  /** Skip the thinking step on models that have one. */
  direct?: boolean;
  /**
   * A prompt the caller already rendered and showed on screen while writing it.
   * The worker then skips its own trimming and uses exactly this text.
   */
  prepared?: { prompt: string; tokens: number };
};

/** Streams a reply. Resolves with `true` if it was stopped part way. */
export async function generate(options: GenerateOptions): Promise<Result> {
  if (!isLoaded(options.model)) await load(options.model);
  const r = resolved(options.model);
  const w = start();
  const id = nextId++;
  const stop = () => w.postMessage({ type: "stop", id });
  options.signal?.addEventListener("abort", stop, { once: true });
  cancelIdle();
  publish({ state: "generating", error: "", notice: "" });
  try {
    return await new Promise<Result>((resolve, reject) => {
      void enqueue(
        id,
        (jobId) =>
          w.postMessage({
            type: "generate",
            id: jobId,
            messages: options.messages,
            maxNewTokens: r.maxNewTokens,
            temperature: r.temperature,
            topP: r.topP,
            topK: r.topK,
            repetitionPenalty: r.repetitionPenalty,
            contextTokens: r.contextTokens,
            direct: Boolean(options.direct),
            prepared: options.prepared,
          }),
        { onToken: options.onToken, onStats: options.onStats, onNotice: options.onNotice, resolve, reject },
      );
    });
  } finally {
    options.signal?.removeEventListener("abort", stop);
    guardMemory();
  }
}

export type VisionOptions = {
  model: ModelInfo;
  /** The question about the image. */
  prompt: string;
  /** The picture as PNG bytes (the main thread's canvas has already made it). */
  image: Uint8Array;
  onToken: (text: string) => void;
  onStats?: (stats: Stats) => void;
  signal?: AbortSignal;
};

/**
 * Streams an answer about a picture. Same queue, same worker, same streaming
 * contract as `generate`, so the screen treats both the same way.
 */
export async function generateVision(options: VisionOptions): Promise<Result> {
  if (!isLoaded(options.model)) await load(options.model);
  const r = resolved(options.model);
  const w = start();
  const id = nextId++;
  const stop = () => w.postMessage({ type: "stop", id });
  options.signal?.addEventListener("abort", stop, { once: true });
  cancelIdle();
  publish({ state: "generating", error: "", notice: "" });
  try {
    return await new Promise<Result>((resolve, reject) => {
      void enqueue(
        id,
        (jobId) =>
          w.postMessage({
            type: "generateVision",
            id: jobId,
            prompt: options.prompt,
            image: options.image,
            maxNewTokens: r.maxNewTokens,
            temperature: r.temperature,
            topP: r.topP,
            topK: r.topK,
            repetitionPenalty: r.repetitionPenalty,
            contextTokens: r.contextTokens,
          }),
        { onToken: options.onToken, onStats: options.onStats, resolve, reject },
      );
    });
  } finally {
    options.signal?.removeEventListener("abort", stop);
    guardMemory();
  }
}

/** Frees the model when the heap is close to its limit. */
export function guardMemory() {
  if (!settings.guardMemory) return;
  const share = heapShare();
  if (share !== null && share > 0.88 && loadedRepo) void unload();
}

/** Forgets the loaded model and frees its memory. */
export async function unload() {
  cancelIdle();
  if (!worker || !loadedRepo) return;
  const id = nextId++;
  await new Promise<Result>((resolve) => {
    void enqueue(
      id,
      (jobId) => worker!.postMessage({ type: "unload", id: jobId }),
      { resolve: () => resolve({ stopped: false, stats: null }), reject: () => resolve({ stopped: false, stats: null }) },
    );
  });
}

/** Stops everything and throws the worker away. Used before deleting models. */
export function unloadAll() {
  cancelIdle();
  worker?.terminate();
  worker = null;
  loadedRepo = null;
  loadedDtype = null;
  loadedContext = 0;
  pending.clear();
  queue.length = 0;
  doneResolvers.clear();
  publish({ state: "idle", repo: null, dtype: null, contextTokens: 0, progress: 0, stats: null, error: "", notice: "" });
}

export const modelById = findModel;
