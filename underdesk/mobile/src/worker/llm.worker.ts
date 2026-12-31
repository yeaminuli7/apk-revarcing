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
env.backends.onnx.wasm!.wasmPaths = new URL("ort/", self.location.origin + "/").href;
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

type In =
  | { type: "configure"; wasmPaths: string; threads: number }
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
  | { type: "stop"; id: number }
  | { type: "unload"; id: number }
  | { type: "info"; id: number };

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

function isOutOfMemory(text: string): boolean {
  return /out of memory|allocation failed|Array buffer allocation|RangeError|memory access/i.test(text);
}

function isMissingFile(text: string): boolean {
  return /could not locate file|failed to fetch|404|not found|Unexpected token|invalid response/i.test(text);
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

  let lastError = "";
  let missingFiles: string[] = [];
  // Once a format runs out of memory, nothing larger is worth trying: it would
  // only fail the same way and take longer to find out.
  let failedAtSize = Number.POSITIVE_INFINITY;
  for (const dtype of dtypeChain(requested)) {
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
      if (isOutOfMemory(text)) failedAtSize = SIZE_ORDER.indexOf(dtype);
      if (isMissingFile(text)) missingFiles.push(`${dtype}: ${text}`);
      // A missing weight file just means this repository does not publish that
      // format; try the next one. Anything else is a real failure.
      if (!isMissingFile(text) && !isOutOfMemory(text)) throw new Error(friendly(text));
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
    const unreachable = /failed to fetch|network|aborted|timeout/i.test(detail);
    throw new Error(
      unreachable
        ? `The download did not finish: the files for this model could not be fetched (${detail}). Check the connection and try the download again.`
        : `This repository has no weight file this phone's engine can load (${detail}). Try another model from the list.`,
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

self.onmessage = async (event: MessageEvent<In>) => {
  const msg = event.data;
  if (msg.type === "configure") {
    // Sent once, before anything is loaded: the runtime reads these when it
    // starts, so changing them later would do nothing.
    if (msg.wasmPaths) env.backends.onnx.wasm!.wasmPaths = msg.wasmPaths;
    threads = Math.max(1, Math.min(4, msg.threads || 1));
    env.backends.onnx.wasm!.numThreads = threads;
    post({ type: "configured", wasmPaths: msg.wasmPaths, threads });
    return;
  }
  if (msg.type === "stop") {
    stopRequested.add(msg.id);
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
  try {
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
    else post({ type: "error", id: msg.id, error: friendly(text) });
  } finally {
    stopRequested.delete(msg.id);
    busy = false;
  }
};

function friendly(text: string) {
  if (/fetch|network|Failed to load|Could not locate/i.test(text)) {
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
