/**
 * What this phone can actually do.
 *
 * The WebView that hosts the app is not cross-origin isolated, so WebAssembly
 * threads are usually unavailable and the heap is small. Guessing wrong here is
 * what makes a model crash on a cheap phone, so every number the engine uses
 * comes from this file, and every number can be overridden in Settings.
 */

export type Tier = "tiny" | "small" | "mid" | "high";

export type Dtype = "q4" | "q8" | "fp16" | "fp32";

export type Budget = {
  /** Tokens the model may keep in its window, prompt included. */
  contextTokens: number;
  /** Tokens a single reply may write. */
  maxNewTokens: number;
  /** Smallest weight format the phone should start with. */
  dtype: Dtype;
  /** Worker threads for the WebAssembly runtime. */
  threads: number;
  /** Memory to leave alone for Android and the WebView. */
  reserveMb: number;
  /** Minutes of quiet before the model leaves memory. */
  autoUnloadMin: number;
};

export type Profile = {
  memoryGb: number;
  memorySource: "navigator" | "heap" | "manual" | "assumed";
  cores: number;
  wasmThreads: boolean;
  simd: boolean;
  crossOriginIsolated: boolean;
  tier: Tier;
  budget: Budget;
  /** True when the numbers were worked out from the device, not guessed. */
  detected: boolean;
};

const TIERS: Record<Tier, Budget> = {
  // 1-2 GB phones: one small model, short replies, 4-bit weights.
  tiny: { contextTokens: 1024, maxNewTokens: 128, dtype: "q4", threads: 1, reserveMb: 700, autoUnloadMin: 3 },
  small: { contextTokens: 2048, maxNewTokens: 256, dtype: "q4", threads: 1, reserveMb: 850, autoUnloadMin: 5 },
  mid: { contextTokens: 4096, maxNewTokens: 384, dtype: "q8", threads: 1, reserveMb: 1100, autoUnloadMin: 8 },
  high: { contextTokens: 8192, maxNewTokens: 512, dtype: "q8", threads: 1, reserveMb: 1400, autoUnloadMin: 10 },
};

export const TIER_LABEL: Record<Tier, string> = {
  tiny: "Very low",
  small: "Low",
  mid: "Mid",
  high: "High",
};

export function tierFor(memoryGb: number, cores: number): Tier {
  let tier: Tier = memoryGb <= 2 ? "tiny" : memoryGb < 4 ? "small" : memoryGb < 8 ? "mid" : "high";
  // A phone with plenty of memory but only two cores still writes slowly, so
  // the class drops one step rather than being decided by cores alone.
  if (cores <= 2) tier = tier === "high" ? "mid" : tier === "mid" ? "small" : "tiny";
  return tier;
}

/** Chrome and Android WebView report the real amount of memory. */
function reportedMemory(): number | null {
  const nav = navigator as Navigator & { deviceMemory?: number };
  if (typeof nav.deviceMemory === "number" && nav.deviceMemory > 0) return nav.deviceMemory;
  return null;
}

/**
 * Without `deviceMemory`, the size of the JavaScript heap tells us whether the
 * WebView is 32-bit (about 1.4 GB) or 64-bit (4 GB or more), which is a good
 * stand-in for the class of phone.
 */
function memoryFromHeap(): number | null {
  const mem = (performance as Performance & { memory?: { jsHeapSizeLimit?: number } }).memory;
  const limit = mem?.jsHeapSizeLimit;
  if (!limit) return null;
  if (limit >= 3e9) return 8;
  if (limit >= 2e9) return 6;
  if (limit >= 1e9) return 4;
  return 2;
}

/** Does this engine understand WebAssembly SIMD? One tiny module answers it. */
function hasSimd(): boolean {
  try {
    if (typeof WebAssembly === "undefined" || typeof WebAssembly.validate !== "function") return false;
    // (func (result v128) v128.const i32x4 0 0 0 0)
    const bytes = new Uint8Array([
      0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00, // magic + version
      0x01, 0x05, 0x01, 0x60, 0x00, 0x01, 0x7b, // type: () -> v128
      0x03, 0x02, 0x01, 0x00, // func: 1, type 0
      0x0a, 0x16, 0x01, 0x14, 0x00, // code: 1 body, 20 bytes, 0 locals
      0xfd, 0x0c, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, // v128.const
      0x0b, // end
    ]);
    return WebAssembly.validate(bytes);
  } catch {
    return false;
  }
}

/** WebAssembly threads need a cross-origin isolated page, which WebView is not. */
function hasThreads(): boolean {
  try {
    return typeof SharedArrayBuffer !== "undefined" && window.crossOriginIsolated === true;
  } catch {
    return false;
  }
}

export type DetectOptions = {
  /** A memory figure the user picked by hand, in GB. */
  manualMemoryGb?: number | null;
};

export function detect(options: DetectOptions = {}): Profile {
  const cores = Math.max(1, navigator.hardwareConcurrency || 4);
  const simd = hasSimd();
  const threadsAvailable = hasThreads();
  const isolated = typeof window !== "undefined" && window.crossOriginIsolated === true;

  let memoryGb: number;
  let source: Profile["memorySource"];
  if (options.manualMemoryGb && options.manualMemoryGb > 0) {
    memoryGb = options.manualMemoryGb;
    source = "manual";
  } else {
    const reported = reportedMemory();
    if (reported) {
      memoryGb = reported;
      source = "navigator";
    } else {
      const fromHeap = memoryFromHeap();
      memoryGb = fromHeap ?? 4;
      source = fromHeap ? "heap" : "assumed";
    }
  }

  const tier = tierFor(memoryGb, cores);
  const budget = { ...TIERS[tier] };
  // Threads only help when the page is isolated; otherwise stay at one.
  budget.threads = threadsAvailable ? Math.min(Math.max(1, cores - 1), 4) : 1;
  // A WebView without SIMD runs the quantised kernels several times slower, so
  // the default moves to the *smallest* format, not to a bigger one. The old
  // line set `q8` here, which is backwards: it made the slowest phones load the
  // larger file.
  if (!simd) budget.dtype = "q4";

  return {
    memoryGb,
    memorySource: source,
    cores,
    wasmThreads: threadsAvailable,
    simd,
    crossOriginIsolated: isolated,
    tier,
    budget,
    detected: source !== "assumed",
  };
}

/** Memory a model of `weightsMb` needs at `contextTokens`, in MB. */
export function memoryNeededMb(weightsMb: number, contextTokens: number, kvMbPer1k: number): number {
  const kv = (kvMbPer1k * contextTokens) / 1024;
  // 150 MB covers the runtime, the tokenizer and the page itself.
  return Math.round(weightsMb + kv + 150);
}

/**
 * The peak memory while a model is being loaded, in MB.
 *
 * `memoryNeededMb` is the steady state. Loading is what kills a phone: the
 * weight bytes are held as a buffer, the runtime then builds its own session
 * from them, and both exist at the same time until the buffer is released. So
 * the peak is about twice the weights plus the rest. Every "this will not fit"
 * decision uses this figure, because a model that fits once loaded can still be
 * killed by Android before it ever answers.
 */
export function peakNeededMb(weightsMb: number, contextTokens: number, kvMbPer1k: number): number {
  const kv = (kvMbPer1k * contextTokens) / 1024;
  return Math.round(weightsMb * 2 + kv + 150);
}

export type Fit = "easy" | "tight" | "too-large";

export function fitFor(neededMb: number, memoryGb: number, reserveMb: number): Fit {
  const usable = Math.max(512, memoryGb * 1024 - reserveMb);
  const share = neededMb / usable;
  if (share <= 0.55) return "easy";
  if (share <= 0.8) return "tight";
  return "too-large";
}

export const FIT_LABEL: Record<Fit, string> = {
  easy: "Fits comfortably",
  tight: "Tight fit",
  "too-large": "Too large for this phone",
};

/**
 * The largest context this phone can give a model of `weightsMb`.
 *
 * Counted against the same basis as `peakNeededMb` — the loading peak is about
 * twice the weights — because a context chosen against the steady-state size
 * could push the load peak over the line and get the app killed. Leaving
 * `2 * weightsMb` out of the budget keeps the two numbers consistent.
 */
export function contextFor(weightsMb: number, kvMbPer1k: number, profile: Profile): number {
  const usable = Math.max(
    512,
    profile.memoryGb * 1024 - profile.budget.reserveMb - weightsMb * 2 - 150,
  );
  const byMemory = kvMbPer1k > 0 ? Math.floor((usable / kvMbPer1k) * 1024) : profile.budget.contextTokens;
  return Math.max(512, Math.min(profile.budget.contextTokens, byMemory));
}

/** Megabytes of JavaScript heap in use, when the browser reports it. */
export function heapUsedMb(): number | null {
  const mem = (performance as Performance & { memory?: { usedJSHeapSize?: number; jsHeapSizeLimit?: number } }).memory;
  if (!mem?.usedJSHeapSize) return null;
  return Math.round(mem.usedJSHeapSize / 1048576);
}

export function heapLimitMb(): number | null {
  const mem = (performance as Performance & { memory?: { jsHeapSizeLimit?: number } }).memory;
  if (!mem?.jsHeapSizeLimit) return null;
  return Math.round(mem.jsHeapSizeLimit / 1048576);
}

export function heapShare(): number | null {
  const mem = (performance as Performance & { memory?: { usedJSHeapSize?: number; jsHeapSizeLimit?: number } }).memory;
  if (!mem?.usedJSHeapSize || !mem.jsHeapSizeLimit) return null;
  return mem.usedJSHeapSize / mem.jsHeapSizeLimit;
}
