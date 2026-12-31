import { availableParallelism, cpus, freemem, totalmem } from "node:os";
import { desc, eq } from "drizzle-orm";
import type {
  ChatHistoryItem,
  ChatWrapper,
  Llama,
  LlamaContext,
  LlamaContextSequence,
  LlamaEmbeddingContext,
  LlamaModel,
} from "node-llama-cpp";
import { db } from "@/db";
import {
  benchmarks,
  engineSettings,
  type EngineSettings,
  type Message,
  type MessageStats,
  type Model,
} from "@/db/schema";
import { ApiError } from "./http";
import { memoryModel, modelPath } from "./library";
import { withBackground } from "./recall";
import type { EngineStatus } from "./types";

/**
 * Runs models with llama.cpp inside this server. One model is in memory at a
 * time and one task runs at a time, because on an ordinary processor two
 * replies at once are each less than half as fast.
 */

type Loaded = {
  model: Model;
  weights: LlamaModel;
  context: LlamaContext;
  sequence: LlamaContextSequence;
  wrapper: ChatWrapper;
  threads: number;
  contextSize: number;
};

type Embedder = {
  modelId: string;
  weights: LlamaModel;
  context: LlamaEmbeddingContext;
};

type State = {
  /** The small model that finds related messages. Runs beside the main one. */
  embedder: Promise<Embedder> | null;
  llama: { instance: Llama; gpu: boolean } | null;
  loaded: Loaded | null;
  loading: EngineStatus["loading"];
  activity: EngineStatus["activity"];
  tail: Promise<void>;
  waiting: number;
  idleTimer: ReturnType<typeof setTimeout> | null;
  unloadsAt: number | null;
};

const globalForEngine = globalThis as typeof globalThis & {
  __underdeskEngine?: State;
};
const state: State = (globalForEngine.__underdeskEngine ??= {
  embedder: null,
  llama: null,
  loaded: null,
  loading: null,
  activity: null,
  tail: Promise.resolve(),
  waiting: 0,
  idleTimer: null,
  unloadsAt: null,
});

const gb = (bytes: number) => `${(bytes / 1e9).toFixed(1)} GB`;

export async function getSettings(): Promise<EngineSettings> {
  const [row] = await db
    .insert(engineSettings)
    .values({ id: 1 })
    .onConflictDoUpdate({ target: engineSettings.id, set: { id: 1 } })
    .returning();
  return row;
}

export async function saveSettings(patch: Partial<EngineSettings>) {
  await getSettings();
  const [row] = await db
    .update(engineSettings)
    .set(patch)
    .where(eq(engineSettings.id, 1))
    .returning();
  if (!state.activity) scheduleUnload(row.keepAliveMinutes);
  return row;
}

export function engineStatus(): EngineStatus {
  const { loaded } = state;
  return {
    memory: { total: totalmem(), free: freemem() },
    cpu: { name: cpus()[0]?.model.trim() ?? "Processor", threads: availableParallelism() },
    loaded: loaded && {
      id: loaded.model.id,
      name: loaded.model.name,
      sizeBytes: loaded.model.sizeBytes,
      contextSize: loaded.contextSize,
      threads: loaded.threads,
      unloadsAt: state.unloadsAt,
    },
    loading: state.loading,
    activity: state.activity,
    waiting: state.waiting,
  };
}

/** Runs one task at a time, in the order asked. */
async function exclusive<T>(
  activity: NonNullable<EngineStatus["activity"]>,
  task: () => Promise<T>,
): Promise<T> {
  const previous = state.tail;
  let release!: () => void;
  state.tail = new Promise((resolve) => (release = resolve));
  state.waiting++;
  await previous;
  state.waiting--;
  state.activity = activity;
  if (state.idleTimer) clearTimeout(state.idleTimer);
  state.unloadsAt = null;
  try {
    return await task();
  } finally {
    state.activity = null;
    release();
    getSettings().then(
      (s) => {
        if (!state.activity) scheduleUnload(s.keepAliveMinutes);
      },
      () => {},
    );
  }
}

/** Gives the memory back once the model has been idle for a while. */
function scheduleUnload(minutes: number) {
  if (state.idleTimer) clearTimeout(state.idleTimer);
  state.idleTimer = null;
  state.unloadsAt = null;
  if ((!state.loaded && !state.embedder) || minutes <= 0) return;
  const delay = minutes * 60_000;
  state.unloadsAt = Date.now() + delay;
  state.idleTimer = setTimeout(() => {
    if (state.activity || state.waiting) return;
    void exclusive("load", async () => {
      await release();
      await releaseEmbedder();
    });
  }, delay);
  state.idleTimer.unref();
}

async function release() {
  const { loaded } = state;
  state.loaded = null;
  if (!loaded) return;
  await loaded.context.dispose();
  await loaded.weights.dispose();
}

async function releaseEmbedder() {
  const pending = state.embedder;
  state.embedder = null;
  const embedder = await pending?.catch(() => null);
  if (!embedder) return;
  await embedder.context.dispose();
  await embedder.weights.dispose();
}

async function openEmbedder(model: Model): Promise<Embedder> {
  const { useGpu } = await getSettings();
  const llama = await getLlamaInstance(useGpu);
  const weights = await llama.loadModel({ modelPath: modelPath(model) });
  const context = await weights.createEmbeddingContext({ contextSize: 512 });
  return { modelId: model.id, weights, context };
}

/** The meaning of a text as numbers, or null if the memory model isn't here. */
export async function embed(text: string): Promise<readonly number[] | null> {
  try {
    if (!state.embedder) {
      const model = await memoryModel();
      if (!model) return null;
      state.embedder ??= openEmbedder(model);
    }
    const { weights, context } = await state.embedder;
    const tokens = weights.tokenize(text).slice(0, 500);
    if (tokens.length === 0) return null;
    return (await context.getEmbeddingFor(tokens)).vector;
  } catch (error) {
    // Word search takes over, so a problem here never blocks a chat.
    console.error("Memory search is unavailable", error);
    state.embedder = null;
    return null;
  }
}

function threadCount(llama: Llama, setting: number) {
  const available = availableParallelism();
  if (setting > 0) return Math.min(setting, available);
  // Physical cores do the maths best. On small processors every thread counts.
  return Math.max(llama.cpuMathCores, Math.min(4, available));
}

async function getLlamaInstance(useGpu: boolean) {
  if (state.llama && state.llama.gpu !== useGpu) {
    await release();
    await releaseEmbedder();
    await state.llama.instance.dispose();
    state.llama = null;
  }
  if (!state.llama) {
    const { getLlama } = await import("node-llama-cpp");
    state.llama = {
      gpu: useGpu,
      instance: await getLlama({
        gpu: useGpu ? "auto" : false,
        build: "never",
        logLevel: "error" as never,
        maxThreads: availableParallelism(),
      }),
    };
  }
  return state.llama.instance;
}

async function openWeights(model: Model, llama: Llama) {
  if (model.status !== "ready") {
    throw new ApiError(409, `${model.name} hasn't finished downloading.`);
  }
  // The weights are mapped from disk, but they must fit or every word would
  // wait on the drive. Allow some room for the conversation as well.
  const needed = model.sizeBytes + 150e6;
  if (!state.llama?.gpu && needed > freemem()) {
    throw new ApiError(
      409,
      `${model.name} needs about ${gb(needed)} of memory and only ${gb(freemem())} is free. Close other programs or choose a smaller model.`,
    );
  }
  state.loading = { id: model.id, name: model.name, progress: 0 };
  try {
    return await llama.loadModel({
      modelPath: modelPath(model),
      onLoadProgress(progress) {
        if (state.loading) state.loading.progress = progress;
      },
    });
  } catch (error) {
    console.error(error);
    const { InsufficientMemoryError } = await import("node-llama-cpp");
    throw new ApiError(
      409,
      error instanceof InsufficientMemoryError
        ? `There isn't enough free memory for ${model.name}. Close other programs or choose a smaller model.`
        : `${model.name} couldn't be opened. The file may be damaged, or its type may be too new for this engine. Try another model.`,
    );
  } finally {
    state.loading = null;
  }
}

async function ensureLoaded(model: Model): Promise<Loaded> {
  const settings = await getSettings();
  const llama = await getLlamaInstance(settings.useGpu);
  const threads = threadCount(llama, settings.threads);

  const current = state.loaded;
  if (current?.model.id === model.id) {
    const wanted = Math.min(
      settings.contextSize,
      current.weights.trainContextSize ?? settings.contextSize,
    );
    if (current.threads === threads && current.contextSize === wanted) {
      return current;
    }
  }

  await release();
  const weights = await openWeights(model, llama);
  try {
    const contextSize = Math.min(
      settings.contextSize,
      weights.trainContextSize ?? settings.contextSize,
    );
    const context = await openContext(weights, contextSize, threads, model.name);
    const { resolveChatWrapper } = await import("node-llama-cpp");
    state.loaded = {
      model,
      weights,
      context,
      sequence: context.getSequence(),
      wrapper: resolveChatWrapper(weights),
      threads,
      contextSize,
    };
    return state.loaded;
  } catch (error) {
    await weights.dispose();
    throw error;
  }
}

async function openContext(
  weights: LlamaModel,
  contextSize: number,
  threads: number,
  name: string,
) {
  try {
    return await weights.createContext({
      contextSize,
      batchSize: Math.min(512, contextSize),
      threads: { ideal: threads, min: 1 },
      // Lets models with a sliding window reuse earlier work too.
      swaFullCache: true,
    });
  } catch (error) {
    console.error(error);
    throw new ApiError(
      409,
      `There isn't enough free memory to run ${name} with a ${contextSize.toLocaleString("en")}-token conversation. Lower the conversation length in Settings or choose a smaller model.`,
    );
  }
}

export async function loadModel(model: Model) {
  await exclusive("load", () => ensureLoaded(model));
}

/** Called when someone starts typing, so the model is ready when they send. */
export async function warmUp(model: Model) {
  // Also wakes the memory model, which takes a moment the first time.
  void embed("hello");
  if (state.activity || state.waiting) return;
  if (state.loaded?.model.id === model.id) return;
  await loadModel(model);
}

export async function unload(modelId?: string) {
  if (modelId && (await state.embedder?.catch(() => null))?.modelId === modelId) {
    await releaseEmbedder();
  }
  if (modelId && state.loaded?.model.id !== modelId && state.loading?.id !== modelId) {
    return;
  }
  if (state.activity) {
    throw new ApiError(409, "The model is busy. Stop the current reply first.");
  }
  await exclusive("load", release);
}

export type GenerateInput = {
  model: Model;
  system: string;
  /** Earlier messages still in the window, oldest first. */
  history: Pick<Message, "id" | "role" | "content" | "recalled">[];
  prompt: Pick<Message, "id" | "content" | "recalled">;
  temperature: number;
  maxTokens: number;
  thinking: boolean;
  signal: AbortSignal;
  onPhase: (phase: "loading" | "reading") => void;
  onChunk: (kind: "text" | "thought", text: string) => void;
};

export type GenerateResult = {
  stopped: boolean;
  /** First message sent in full, to be remembered for the next turn. */
  windowStart: number;
  stats: MessageStats | null;
};

export function generate(input: GenerateInput): Promise<GenerateResult> {
  return exclusive("reply", async () => {
    const nothing = { stopped: true, windowStart: input.history[0]?.id ?? input.prompt.id, stats: null };
    if (input.signal.aborted) return nothing;
    input.onPhase("loading");
    const { sequence, weights, wrapper, contextSize } = await ensureLoaded(input.model);
    if (input.signal.aborted) return nothing;
    input.onPhase("reading");

    const count = (text: string) => weights.tokenize(text).length + 8;
    const maxTokens = Math.min(input.maxTokens, Math.floor(contextSize / 2));
    const room = contextSize - maxTokens - count(input.system) - 64;
    const promptText = withBackground(input.prompt.content, input.prompt.recalled);
    const promptSize = count(promptText);
    if (promptSize > room) {
      throw new ApiError(
        413,
        `That message is ${promptSize.toLocaleString("en")} tokens long and there's room for ${Math.max(room, 0).toLocaleString("en")}. Shorten it, or raise the conversation length in Settings.`,
      );
    }

    const turns = input.history.map((m) => {
      const text = m.role === "user" ? withBackground(m.content, m.recalled) : m.content;
      return { id: m.id, role: m.role, text, size: count(text) };
    });
    let used = promptSize + turns.reduce((sum, t) => sum + t.size, 0);
    if (used > room) {
      // Dropping one message per turn would change the start of the prompt each
      // time and force the model to read everything again. Dropping half at once
      // keeps the start steady for many turns.
      while (turns.length && (used > room / 2 || turns[0].role !== "user")) {
        used -= turns.shift()!.size;
      }
    }
    const windowStart = turns[0]?.id ?? input.prompt.id;

    const history: ChatHistoryItem[] = turns.map((t) =>
      t.role === "user"
        ? { type: "user", text: t.text }
        : { type: "model", response: [t.text] },
    );
    if (input.system) history.unshift({ type: "system", text: input.system });

    const { LlamaChatSession } = await import("node-llama-cpp");
    const session = new LlamaChatSession({
      contextSequence: sequence,
      chatWrapper: wrapper,
      autoDisposeSequence: false,
      systemPrompt: undefined,
    });
    session.setChatHistory(history);

    const splitter = new ThoughtSplitter(input.onChunk);
    const meter = sequence.tokenMeter.getState();
    const started = performance.now();
    let first = 0;
    let last = 0;
    let stopped = false;
    try {
      const result = await session.promptWithMeta(promptText, {
        signal: input.signal,
        stopOnAbortSignal: true,
        temperature: input.temperature,
        topP: 0.9,
        minP: 0.05,
        maxTokens,
        budgets: { thoughtTokens: input.thinking ? undefined : 0 },
        onResponseChunk(chunk) {
          last = performance.now();
          first ||= last;
          if (!chunk.text) return;
          if (chunk.type === "segment") {
            if (chunk.segmentType === "thought") input.onChunk("thought", chunk.text);
          } else {
            splitter.push(chunk.text);
          }
        },
      });
      stopped = result.stopReason === "abort";
    } catch (error) {
      if (!input.signal.aborted) throw error;
      stopped = true;
    } finally {
      splitter.end();
      session.dispose({ disposeSequence: false });
    }

    const spent = sequence.tokenMeter.diff(meter);
    const total = sequence.contextTokens.length - spent.usedOutputTokens;
    return {
      stopped,
      windowStart,
      stats: first
        ? {
            tokens: spent.usedOutputTokens,
            tokensPerSecond:
              last > first ? ((spent.usedOutputTokens - 1) / (last - first)) * 1000 : 0,
            firstTokenMs: Math.round(first - started),
            promptTokens: Math.max(total, 0),
            reusedTokens: Math.max(total - spent.usedInputTokens, 0),
          }
        : null,
    };
  });
}

/**
 * Some models write their reasoning into the answer as <think>…</think>. This
 * separates it as the text arrives, including when a tag is cut across chunks.
 */
class ThoughtSplitter {
  private mode: "start" | "thought" | "after" | "text" = "start";
  private buffer = "";

  constructor(private emit: (kind: "text" | "thought", text: string) => void) {}

  push(text: string) {
    this.buffer += text;
    if (this.mode === "start") {
      const seen = this.buffer.trimStart();
      if ("<think>".startsWith(seen) || "</think>".startsWith(seen)) return;
      if (seen.startsWith("<think>")) {
        this.mode = "thought";
        this.buffer = seen.slice(7);
      } else if (seen.startsWith("</think>")) {
        // Left behind when a model is told to skip its reasoning.
        this.mode = "after";
        this.buffer = seen.slice(8);
      } else {
        this.mode = "after";
      }
    }
    if (this.mode === "thought") {
      const close = this.buffer.indexOf("</think>");
      if (close === -1) {
        this.flush("thought", this.buffer.length - 7);
        return;
      }
      this.flush("thought", close);
      this.buffer = this.buffer.slice(8);
      this.mode = "after";
    }
    if (this.mode === "after") {
      this.buffer = this.buffer.trimStart();
      if (!this.buffer) return;
      this.mode = "text";
    }
    this.flush("text", this.buffer.length);
  }

  end() {
    this.flush(this.mode === "thought" ? "thought" : "text", this.buffer.length);
  }

  private flush(kind: "text" | "thought", length: number) {
    if (length <= 0) return;
    this.emit(kind, this.buffer.slice(0, length));
    this.buffer = this.buffer.slice(length);
  }
}

export type TuneResult = { threads: number; readTps: number; writeTps: number };

/** Times the model at several thread counts and keeps the fastest. */
export function tune(
  model: Model,
  signal: AbortSignal,
  onStep: (step: { planned: number[]; result?: TuneResult }) => void,
) {
  return exclusive("tune", async () => {
    const settings = await getSettings();
    const llama = await getLlamaInstance(settings.useGpu);
    await release();
    const weights = await openWeights(model, llama);
    try {
      const top = availableParallelism();
      const planned = [
        ...new Set([1, 2, 3, 4, 6, 8, 12, 16, llama.cpuMathCores, top]),
      ]
        .filter((n) => n <= top && (top <= 4 || n > 1) && (top <= 8 || n !== 3))
        .sort((a, b) => a - b);
      onStep({ planned });

      const passage = weights
        .tokenize(
          "A small workshop kept careful notes about every machine it repaired, who brought it in, and what was wrong with it. ".repeat(20),
        )
        .slice(0, 256);
      const results: TuneResult[] = [];
      for (const [i, threads] of [planned.at(-1)!, ...planned].entries()) {
        if (signal.aborted) return null;
        const context = await openContext(weights, 1024, threads, model.name);
        try {
          const sequence = context.getSequence();
          let mark = performance.now();
          await sequence.evaluateWithoutGeneratingNewTokens(passage);
          const readTps = passage.length / ((performance.now() - mark) / 1000);
          let made = 0;
          mark = performance.now();
          for await (const token of sequence.evaluate([passage[0]], {
            yieldEogToken: true,
          })) {
            void token;
            if (++made >= 32 || signal.aborted) break;
          }
          const writeTps = made / ((performance.now() - mark) / 1000);
          // The first pass only brings the file into memory.
          if (i === 0) continue;
          const result = { threads, readTps, writeTps };
          results.push(result);
          onStep({ planned, result });
        } finally {
          await context.dispose();
        }
      }
      if (signal.aborted) return null;

      // Fewer threads win a near tie: same speed, and the computer stays usable.
      const fastest = Math.max(...results.map((r) => r.writeTps));
      const best = results.find((r) => r.writeTps >= fastest * 0.97)!;
      await saveSettings({ threads: best.threads });
      const [saved] = await db
        .insert(benchmarks)
        .values({ modelName: model.name, results, bestThreads: best.threads })
        .returning();
      return saved;
    } finally {
      await weights.dispose();
    }
  });
}

export async function latestBenchmark() {
  const [row] = await db
    .select()
    .from(benchmarks)
    .orderBy(desc(benchmarks.createdAt))
    .limit(1);
  return row ?? null;
}
