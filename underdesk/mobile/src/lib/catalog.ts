/**
 * The models the app offers.
 *
 * Every entry is a Hugging Face repository that publishes ONNX files the
 * WebAssembly runtime can load on a phone's processor. Three things are true of
 * every entry here and were checked against the repository before it was added:
 *
 *  1. The repository exists and is public.
 *  2. It ships a weight format this engine can read. `q4` and `q8` are ONNX
 *     quantisation and run on any phone; only the `q4f16` / `fp16` repositories
 *     were left out, because they need half-precision arithmetic the WebAssembly
 *     build does not have. A repository that only publishes one of those would
 *     download and then fail, which is worse than not offering it.
 *  3. The parameter count and the key/value cache size are close to the model's
 *     real configuration, because those two numbers decide whether the app
 *     tells the truth about fitting in this phone's memory.
 *
 * A model is not just a size. `capabilities` says what it is good at (see
 * `capabilities.ts`), and the recommender scores models against the job the
 * person picked.
 */
import {
  contextFor,
  fitFor,
  peakNeededMb,
  type Dtype,
  type Fit,
  type Profile,
} from "./device";
import type { CapabilityId } from "./capabilities";

export type Kind = "chat" | "code" | "reasoning" | "multilingual" | "tiny" | "vision" | "uncensored";

export type ModelTier = "tiny" | "small" | "mid" | "large";

export type ModelInfo = {
  id: string;
  name: string;
  /** Hugging Face repository, e.g. `onnx-community/Qwen2.5-0.5B-Instruct`. */
  repo: string;
  kind: Kind;
  note: string;
  /** Parameters in billions. Used to estimate size and memory. */
  params: number;
  /** Megabytes of key/value cache per 1,000 tokens of context. */
  kvMbPer1k: number;
  /** Longest conversation the model itself supports. */
  maxContext: number;
  /** Weight formats this repository publishes, best first. */
  dtypes: Dtype[];
  /**
   * Real download size per format, when the estimate would be wrong.
   *
   * The estimate is `params` at the format's bytes per weight, which is right
   * for a single weight file. A vision repository is three files (vision
   * encoder, embeddings, decoder) and the encoder's parameters are in a
   * different precision, so the estimate misses by hundreds of megabytes. Where
   * that happens the sizes are written down from the repository itself.
   */
  weightsMb?: Partial<Record<Dtype, number>>;
  /** Languages the model writes well, for the card badge. */
  langs?: string[];
  /** What it is actually good at. Written by hand; see `capabilities.ts`. */
  capabilities: CapabilityId[];
  /**
   * The model file's base name inside `onnx/`, when it is not `model`.
   *
   * transformers.js asks for `onnx/model<suffix>.onnx`. A repository that
   * publishes its graph under another name (Dolphin 3.0 ships only
   * `decoder_model_merged_q4.onnx`) is a 404 unless it is named here.
   */
  modelFile?: string;
  /** Added by the person using the app rather than shipped with it. */
  custom?: boolean;
};

export const KIND_LABEL: Record<Kind, string> = {
  chat: "Chat",
  code: "Code",
  reasoning: "Reasoning",
  multilingual: "Many languages",
  tiny: "Smallest",
  vision: "Images",
  uncensored: "Uncensored",
};

const BITS: Record<Dtype, number> = { q4: 4, q8: 8, fp16: 16, fp32: 32 };

/** Approximate download size in MB for one weight format. */
export function sizeMb(model: ModelInfo, dtype: Dtype): number {
  const known = model.weightsMb?.[dtype];
  if (typeof known === "number") return known;
  const weights = model.params * 1000 * (BITS[dtype] / 8);
  return Math.max(40, Math.round(weights + 12));
}

/**
 * Memory the phone must be able to give this model, at a given context length.
 *
 * This is the peak during loading (about twice the weights), not the size once
 * loaded, because a model the phone cannot hold while it loads is killed by
 * Android before it ever answers. That is the number every fit decision uses.
 */
export function neededMb(model: ModelInfo, dtype: Dtype, contextTokens: number): number {
  return peakNeededMb(sizeMb(model, dtype), contextTokens, model.kvMbPer1k);
}

export type ModelFit = {
  dtype: Dtype;
  contextTokens: number;
  neededMb: number;
  sizeMb: number;
  fit: Fit;
  share: number;
};

/** How a model looks on this particular phone, at its best workable setting. */
export function modelFit(model: ModelInfo, profile: Profile): ModelFit {
  const usable = Math.max(512, profile.memoryGb * 1024 - profile.budget.reserveMb);
  let best: ModelFit | null = null;
  for (const dtype of model.dtypes) {
    const contextTokens = contextFor(sizeMb(model, dtype), model.kvMbPer1k, profile);
    const needed = neededMb(model, dtype, contextTokens);
    const share = needed / usable;
    const fit = fitFor(needed, profile.memoryGb, profile.budget.reserveMb);
    const candidate: ModelFit = { dtype, contextTokens, neededMb: needed, sizeMb: sizeMb(model, dtype), fit, share };
    // Prefer the format with the best quality that still fits comfortably.
    if (fit === "easy") return candidate;
    if (!best || candidate.share < best.share) best = candidate;
  }
  return best ?? {
    dtype: model.dtypes[0],
    contextTokens: profile.budget.contextTokens,
    neededMb: 0,
    sizeMb: sizeMb(model, model.dtypes[0]),
    fit: "too-large",
    share: 1,
  };
}

/** Models this phone can hold, easiest first. */
export function recommended(profile: Profile): ModelInfo | null {
  const ranked = MODELS.map((m) => ({ m, f: modelFit(m, profile) }))
    .filter((x) => x.f.fit !== "too-large");
  if (!ranked.length) return null;
  // The ceiling follows the class of phone: a 2 GB phone should be offered
  // something that answers quickly, not the largest thing that technically
  // loads. Vision models are left to the Images role: they are the wrong
  // default for everything else.
  const ceiling =
    profile.tier === "tiny" ? 0.4 : profile.tier === "small" ? 0.7 : profile.tier === "mid" ? 1.7 : 3.1;
  const fits = ranked.filter((x) => x.m.kind !== "vision").sort((a, b) => a.m.params - b.m.params);
  const comfortable = fits.filter((x) => x.f.fit === "easy" && x.m.params <= ceiling);
  const pool = comfortable.length ? comfortable : fits.length ? fits : ranked;
  if (!pool.length) return null;
  return pool[pool.length - 1].m;
}

/**
 * The models shipped with the app.
 *
 * Order is by size, smallest first, which is what the Models screen shows by
 * default and what the recommender walks up.
 */
export const MODELS: ModelInfo[] = [
  // ------------------------------------------------------------- very small
  {
    id: "smollm2-135m",
    name: "SmolLM2 135M",
    repo: "HuggingFaceTB/SmolLM2-135M-Instruct",
    kind: "tiny",
    note: "The smallest. Short answers, quick on any phone, even 2 GB ones.",
    params: 0.135,
    kvMbPer1k: 47,
    maxContext: 8192,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["writing"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 183, q8: 137 },
  },
  {
    id: "smollm2-360m",
    name: "SmolLM2 360M",
    repo: "HuggingFaceTB/SmolLM2-360M-Instruct",
    kind: "tiny",
    note: "A step up, still quick. Good for rewording and short notes.",
    params: 0.36,
    kvMbPer1k: 84,
    maxContext: 8192,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["writing"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 388, q8: 365 },
  },
  {
    id: "qwen2.5-0.5b",
    name: "Qwen2.5 0.5B",
    repo: "onnx-community/Qwen2.5-0.5B-Instruct",
    kind: "multilingual",
    note: "Handles Bengali, Hindi, Arabic and many other scripts for its size.",
    params: 0.5,
    kvMbPer1k: 25,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["writing", "bangla"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 769, q8: 495 },
  },
  {
    id: "qwen2.5-abliterated-0.5b",
    name: "Qwen2.5 0.5B (abliterated)",
    repo: "onnx-community/Qwen2.5-0.5B-Instruct-abliterated-v3-ONNX",
    kind: "uncensored",
    note: "The 0.5B model with the refusal direction removed. Smallest uncensored option; short answers only.",
    params: 0.5,
    kvMbPer1k: 25,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["writing", "uncensored"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 769, q8: 495 },
  },
  {
    id: "qwen2.5-abliterated-1.5b",
    name: "Qwen2.5 1.5B (abliterated)",
    repo: "onnx-community/Qwen2.5-1.5B-abliterated-ONNX",
    kind: "uncensored",
    note: "The 1.5B model with the refusal direction removed. A real step up from the 0.5B: longer answers, better Bengali and Hindi, still fits a 6 GB phone at 4-bit.",
    params: 1.54,
    kvMbPer1k: 57,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["writing", "bangla", "uncensored", "course"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 855, q8: 632, fp32: 2522 },
  },
  {
    id: "gemma3-uncensored-270m",
    name: "Gemma 3 270M (uncensored coder)",
    repo: "onnx-community/Gemma3-Prompt.Coder.it.Uncensored-270m-ONNX",
    kind: "uncensored",
    note: "A tiny uncensored model tuned for code prompts. Fast to download and quick to answer; shallow on anything long.",
    params: 0.27,
    kvMbPer1k: 64,
    maxContext: 8192,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["code", "writing", "uncensored"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 840, q8: 438, fp32: 1744 },
  },
  {
    id: "qwen3-heretic-0.6b",
    name: "Qwen3 0.6B Heretic",
    repo: "onnx-community/Qwen3-0.6B-heretic-abliterated-uncensored-ONNX",
    kind: "uncensored",
    note: "A 0.6B reasoner with the refusal direction removed (Heretic). Brief, direct, offline-friendly.",
    params: 0.6,
    kvMbPer1k: 235,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["reasoning", "uncensored", "tools"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 997, q8: 754 },
  },
  {
    id: "qwen2.5-coder-0.5b",
    name: "Qwen2.5 Coder 0.5B",
    repo: "onnx-community/Qwen2.5-Coder-0.5B-Instruct",
    kind: "code",
    note: "Snippets, one-liners and small fixes in most languages.",
    params: 0.5,
    kvMbPer1k: 25,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["code"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 862, q8: 639 },
  },

  // ------------------------------------------------------------------ small
  {
    id: "qwen3-0.6b",
    name: "Qwen3 0.6B",
    repo: "onnx-community/Qwen3-0.6B-ONNX",
    kind: "reasoning",
    note: "Works a problem through first. Uses more memory per token of context.",
    params: 0.6,
    kvMbPer1k: 235,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["reasoning", "writing", "bangla"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 919, q8: 618 },
  },
  {
    id: "tinyllama-1.1b",
    name: "TinyLlama 1.1B",
    repo: "onnx-community/TinyLlama-1.1B-Chat-v1.0-ONNX",
    kind: "chat",
    note: "A small all-rounder. At 4-bit it fits on a 3 GB phone.",
    params: 1.1,
    kvMbPer1k: 88,
    maxContext: 2048,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["writing"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 910, q8: 1101, fp32: 4400 },
  },
  {
    id: "llama3.2-1b",
    name: "Llama 3.2 1B",
    repo: "onnx-community/Llama-3.2-1B-Instruct",
    kind: "chat",
    note: "Steady at summaries, rewriting and short explanations.",
    params: 1.24,
    kvMbPer1k: 50,
    maxContext: 8192,
    dtypes: ["q8", "q4", "fp32"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 1693, q8: 1237, fp32: 4977 },
    capabilities: ["writing", "tools"],
  },
  {
    id: "gemma3-1b",
    name: "Gemma 3 1B",
    repo: "onnx-community/gemma-3-1b-it-ONNX",
    kind: "chat",
    note: "Google's smallest. Polite, careful answers; needs 4 GB or more.",
    params: 1.0,
    kvMbPer1k: 40,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 859, q8: 1001 },
    capabilities: ["writing", "course"],
  },
  {
    id: "qwen2.5-1.5b",
    name: "Qwen2.5 1.5B",
    repo: "onnx-community/Qwen2.5-1.5B-Instruct",
    kind: "multilingual",
    note: "The best balance of quality and speed for a 4 GB phone at 4-bit.",
    params: 1.54,
    kvMbPer1k: 57,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["writing", "bangla", "course"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 1788, q8: 1579 },
  },
  {
    id: "qwen2.5-coder-1.5b",
    name: "Qwen2.5 Coder 1.5B",
    repo: "onnx-community/Qwen2.5-Coder-1.5B-Instruct",
    kind: "code",
    note: "Writes and explains whole functions. Needs about 1.5 GB free.",
    params: 1.54,
    kvMbPer1k: 57,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["code", "tools", "reverse"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 1916, q8: 1795 },
  },
  {
    id: "dolphin3-1.5b",
    name: "Dolphin 3.0 1.5B",
    repo: "d1g1mortal/Dolphin3.0-Qwen2.5-1.5B-ONNX",
    /** This repository publishes only `onnx/decoder_model_merged_q4.onnx`. */
    modelFile: "decoder_model_merged",
    kind: "uncensored",
    note: "Dolphin's steerable tuning on Qwen2.5 1.5B. Answers what you ask without lecturing.",
    params: 1.54,
    kvMbPer1k: 57,
    maxContext: 32768,
    dtypes: ["q4"],
    langs: ["en"],
    capabilities: ["writing", "uncensored", "tools"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 1780 },
  },
  {
    id: "smollm2-1.7b",
    name: "SmolLM2 1.7B",
    repo: "HuggingFaceTB/SmolLM2-1.7B-Instruct",
    kind: "chat",
    note: "SmolLM2's largest. Long answers, still fine on a 4 GB phone at 4-bit.",
    params: 1.7,
    kvMbPer1k: 120,
    maxContext: 8192,
    dtypes: ["q8", "q4", "fp32"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 1412, q8: 1714 },
    capabilities: ["writing"],
  },
  {
    id: "qwen3-1.7b",
    name: "Qwen3 1.7B",
    repo: "onnx-community/Qwen3-1.7B-ONNX",
    kind: "reasoning",
    note: "Thinks first, then answers. Give it a 4 GB phone or more.",
    params: 1.7,
    kvMbPer1k: 235,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    langs: ["bn", "hi"],
    capabilities: ["reasoning", "writing", "bangla", "tools"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 2148, q8: 1743 },
  },

  {
    id: "qwen3-cyber-1.7b",
    name: "Qwen3 1.7B CyberAgent (uncensored)",
    repo: "sallani/MrCompliance-CyberAgent-Qwen3-1.7B-Uncensored-ONNX",
    kind: "uncensored",
    note: "Qwen3 1.7B tuned for defensive security work — threat modelling, review, hardening — with the refusal direction removed. The 4-bit file is 6 pieces, about 2.3 GB.",
    params: 1.7,
    kvMbPer1k: 235,
    maxContext: 40960,
    dtypes: ["q4"],
    langs: ["en", "fr"],
    capabilities: ["reasoning", "code", "review", "uncensored", "writing", "tools"],
    /** Measured from the repository's onnx/ folder: model_q4.onnx + _data .. _data_5. */
    weightsMb: { q4: 2322 },
  },

  // ------------------------------------------------------------------- mid
  {
    id: "qwen2.5-coder-3b",
    name: "Qwen2.5 Coder 3B",
    repo: "onnx-community/Qwen2.5-Coder-3B-Instruct",
    kind: "code",
    note: "The first coding model that is actually useful for whole files. 6 GB phone or better.",
    params: 3.09,
    kvMbPer1k: 113,
    maxContext: 32768,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: ["code", "patch", "tools", "review", "reverse"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 3191, q8: 3415 },
  },
  {
    id: "qwen3-4b-abliterated",
    name: "Qwen3 4B (abliterated)",
    repo: "tomvaillant/qwen3-4b-abliterated-v2-journalist-ONNX",
    kind: "uncensored",
    note: "Qwen3 4B with the refusal direction removed, at full 4-bit quality (about 4.1 GB). Needs a phone with about 8 GB of RAM to run comfortably.",
    params: 4.02,
    kvMbPer1k: 300,
    maxContext: 40960,
    dtypes: ["q4"],
    langs: ["en", "zh"],
    capabilities: ["reasoning", "code", "writing", "uncensored", "tools", "review", "reverse"],
    /** Measured from the repository's onnx/ folder. */
    weightsMb: { q4: 4092 },
  },
  {
    id: "qwen2.5-vl-3b",
    name: "Qwen2.5-VL 3B",
    repo: "onnx-community/Qwen2.5-VL-3B-Instruct-ONNX",
    kind: "vision",
    note: "Sees screenshots and diagrams and answers questions about them. The real download is about 3.1 GB, so a 12 GB phone holds it comfortably and 6–8 GB is a tight squeeze.",
    params: 3.75,
    kvMbPer1k: 130,
    maxContext: 16384,
    dtypes: ["q4", "q8"],
    capabilities: ["vision", "writing"],
    /**
     * Measured from the repository's `config.json` external-data map, which is
     * more accurate than the parameter estimate: the vision encoder is 906 MB
     * at q4 on its own, the decoder 1,978 MB and the embeddings 199 MB.
     */
    weightsMb: { q4: 3083, q8: 5106 },
  },
  {
    id: "smolvlm-500m",
    name: "SmolVLM 500M",
    repo: "HuggingFaceTB/SmolVLM-500M-Instruct",
    kind: "vision",
    note: "The smallest image model that works. Describes screenshots and reads big text; weak on small text. Published as separate files, so the 4-bit download is about 486 MB.",
    params: 0.5,
    kvMbPer1k: 40,
    maxContext: 4096,
    dtypes: ["q4", "q8"],
    capabilities: ["vision"],
    /** Measured from the repository: decoder 229 MB + embeddings 189 MB + vision encoder 67 MB. */
    weightsMb: { q4: 486, q8: 511 },
  },
];

export const findModel = (id: string | null | undefined) => MODELS.find((m) => m.id === id) ?? null;

/**
 * Finds a model by anything that could be stored as "the chosen one": a shipped
 * id, a repository id, or the `custom:org/repo` key a model added by hand gets.
 * Without this, choosing a hand-added model on the Models screen left Chat
 * saying "No model chosen", because it only looked in the shipped list.
 */
export function resolveModel(id: string | null | undefined, customRepos: string[] = []): ModelInfo | null {
  if (!id) return null;
  const shipped = findModel(id) ?? MODELS.find((m) => m.repo === id);
  if (shipped) return shipped;
  if (id.startsWith("custom:")) return customModel(id.slice("custom:".length));
  if (customRepos.includes(id)) return customModel(id);
  if (isRepoId(id)) return customModel(id);
  return null;
}

/** Turns a repository name typed by hand into a model entry. */
export function customModel(repo: string): ModelInfo {
  const clean = repo.trim().replace(/^https?:\/\/huggingface\.co\//i, "").replace(/\/+$/, "");
  const short = clean.split("/").pop() ?? clean;
  const looksUncensored = /abliterat|uncensor|heretic|dolphin|venice|uncensored/i.test(clean);
  const looksCode = /coder|code|starcoder|devstral|codegemma/i.test(clean);
  return {
    id: `custom:${clean}`,
    name: short,
    repo: clean,
    kind: looksUncensored ? "uncensored" : looksCode ? "code" : "chat",
    note: "Added by hand. If the repository has no ONNX files for this phone, the app will say so.",
    // Unknown size: assume a 1 B model so the fit bar stays honest.
    params: 1,
    kvMbPer1k: 60,
    maxContext: 4096,
    dtypes: ["q8", "q4", "fp32"],
    capabilities: looksUncensored ? ["writing", "uncensored"] : looksCode ? ["code"] : ["writing"],
    custom: true,
  };
}

export const isRepoId = (value: string) => /^[A-Za-z0-9][\w.-]*\/[A-Za-z0-9][\w.-]*$/.test(value.trim());
