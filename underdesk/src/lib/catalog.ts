import { totalmem } from "node:os";
import { fitFor, type Fit } from "./fit";

export type ModelKind = "chat" | "code" | "reasoning" | "memory";

type Entry = {
  id: string;
  name: string;
  kind: ModelKind;
  note: string;
  repo: string;
  path: string;
  sizeBytes: number;
  licence: string;
};

export type CatalogModel = Entry & { fit: Fit; recommended: boolean };

/** Finds earlier messages by meaning. Fetched along with the first model. */
export const MEMORY_MODEL: Entry = {
  id: "memory-search",
  name: "Memory search",
  kind: "memory",
  note: "Finds related messages in your past chats, in 12 languages. Works beside any other model.",
  repo: "bartowski/granite-embedding-107m-multilingual-GGUF",
  path: "granite-embedding-107m-multilingual-Q4_K_M.gguf",
  sizeBytes: 117e6,
  licence: "Apache 2.0",
};

/**
 * All files are 4-bit (Q4_K_M), the usual balance of size and quality on a
 * processor. Each one was opened and asked a question with this engine, except
 * the two over 4 GB, which share their design with a smaller model here.
 */
const CATALOG: Entry[] = [
  MEMORY_MODEL,
  {
    id: "lfm2.5-350m",
    name: "LFM2.5 350M",
    kind: "chat",
    note: "The quickest option. Fine for short rewrites and simple questions.",
    repo: "LiquidAI/LFM2.5-350M-GGUF",
    path: "LFM2.5-350M-Q4_K_M.gguf",
    sizeBytes: 229e6,
    licence: "LFM Open",
  },
  {
    id: "qwen3.5-0.8b",
    name: "Qwen3.5 0.8B",
    kind: "chat",
    note: "Small and handles many languages.",
    repo: "unsloth/Qwen3.5-0.8B-GGUF",
    path: "Qwen3.5-0.8B-Q4_K_M.gguf",
    sizeBytes: 533e6,
    licence: "Apache 2.0",
  },
  {
    id: "minicpm5-1b",
    name: "MiniCPM5 1B",
    kind: "chat",
    note: "A compact general model for older laptops.",
    repo: "openbmb/MiniCPM5-1B-GGUF",
    path: "MiniCPM5-1B-Q4_K_M.gguf",
    sizeBytes: 688e6,
    licence: "Apache 2.0",
  },
  {
    id: "lfm2.5-1.2b",
    name: "LFM2.5 1.2B",
    kind: "chat",
    note: "Fast for its size. A good everyday model without much memory.",
    repo: "LiquidAI/LFM2.5-1.2B-Instruct-GGUF",
    path: "LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
    sizeBytes: 731e6,
    licence: "LFM Open",
  },
  {
    id: "llama3.2-1b",
    name: "Llama 3.2 1B",
    kind: "chat",
    note: "Meta's small model. Good at summaries and rewriting.",
    repo: "bartowski/Llama-3.2-1B-Instruct-GGUF",
    path: "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
    sizeBytes: 808e6,
    licence: "Llama 3.2",
  },
  {
    id: "qwen3.5-2b",
    name: "Qwen3.5 2B",
    kind: "chat",
    note: "Noticeably better answers, still at a comfortable reading pace.",
    repo: "unsloth/Qwen3.5-2B-GGUF",
    path: "Qwen3.5-2B-Q4_K_M.gguf",
    sizeBytes: 1281e6,
    licence: "Apache 2.0",
  },
  {
    id: "llama3.2-3b",
    name: "Llama 3.2 3B",
    kind: "chat",
    note: "Steady at following instructions and longer writing.",
    repo: "bartowski/Llama-3.2-3B-Instruct-GGUF",
    path: "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
    sizeBytes: 2019e6,
    licence: "Llama 3.2",
  },
  {
    id: "qwen3.5-4b",
    name: "Qwen3.5 4B",
    kind: "chat",
    note: "Strong answers on a computer with 8 GB or more.",
    repo: "unsloth/Qwen3.5-4B-GGUF",
    path: "Qwen3.5-4B-Q4_K_M.gguf",
    sizeBytes: 2741e6,
    licence: "Apache 2.0",
  },
  {
    id: "qwen2.5-coder-0.5b",
    name: "Qwen2.5 Coder 0.5B",
    kind: "code",
    note: "Quick snippets and one-liners.",
    repo: "Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF",
    path: "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
    sizeBytes: 491e6,
    licence: "Apache 2.0",
  },
  {
    id: "qwen2.5-coder-1.5b",
    name: "Qwen2.5 Coder 1.5B",
    kind: "code",
    note: "Writes and explains short functions in most languages.",
    repo: "Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF",
    path: "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
    sizeBytes: 1117e6,
    licence: "Apache 2.0",
  },
  {
    id: "qwen2.5-coder-7b",
    name: "Qwen2.5 Coder 7B",
    kind: "code",
    note: "For 16 GB computers. Slower, and much stronger on real code.",
    repo: "Qwen/Qwen2.5-Coder-7B-Instruct-GGUF",
    path: "qwen2.5-coder-7b-instruct-q4_k_m.gguf",
    sizeBytes: 4683e6,
    licence: "Apache 2.0",
  },
  {
    id: "qwen3-0.6b",
    name: "Qwen3 0.6B",
    kind: "reasoning",
    note: "Can think a problem through first, if you turn that on.",
    repo: "unsloth/Qwen3-0.6B-GGUF",
    path: "Qwen3-0.6B-Q4_K_M.gguf",
    sizeBytes: 397e6,
    licence: "Apache 2.0",
  },
  {
    id: "lfm2.5-1.2b-thinking",
    name: "LFM2.5 1.2B Thinking",
    kind: "reasoning",
    note: "Always works through the problem before it answers.",
    repo: "LiquidAI/LFM2.5-1.2B-Thinking-GGUF",
    path: "LFM2.5-1.2B-Thinking-Q4_K_M.gguf",
    sizeBytes: 731e6,
    licence: "LFM Open",
  },
  {
    id: "deepseek-r1-1.5b",
    name: "DeepSeek R1 1.5B",
    kind: "reasoning",
    note: "Step-by-step maths and logic.",
    repo: "unsloth/DeepSeek-R1-Distill-Qwen-1.5B-GGUF",
    path: "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
    sizeBytes: 1117e6,
    licence: "Apache 2.0",
  },
  {
    id: "qwen3-8b",
    name: "Qwen3 8B",
    kind: "reasoning",
    note: "For 16 GB computers. Slow on a processor, strong on hard questions.",
    repo: "unsloth/Qwen3-8B-GGUF",
    path: "Qwen3-8B-Q4_K_M.gguf",
    sizeBytes: 5028e6,
    licence: "Apache 2.0",
  },
];

export function catalogFor(total = totalmem()): CatalogModel[] {
  const pick =
    total < 6e9 ? "lfm2.5-1.2b" : total < 12e9 ? "qwen3.5-2b" : "qwen3.5-4b";
  return CATALOG.map((m) => ({
    ...m,
    fit: fitFor(m.sizeBytes, total),
    recommended: m.id === pick,
  }));
}
