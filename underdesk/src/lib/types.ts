import type { Message } from "@/db/schema";

/** Shapes shared by the server and the browser. */

export type EngineStatus = {
  memory: { total: number; free: number };
  cpu: { name: string; threads: number };
  loaded: {
    id: string;
    name: string;
    sizeBytes: number;
    contextSize: number;
    threads: number;
    unloadsAt: number | null;
  } | null;
  loading: { id: string; name: string; progress: number } | null;
  activity: "reply" | "tune" | "load" | null;
  waiting: number;
};

export type ReplyPhase = "waiting" | "loading" | "reading" | "writing";

/** One line each in a streamed reply. */
export type ReplyEvent =
  | {
      type: "snapshot";
      phase: ReplyPhase;
      text: string;
      thought: string;
      modelName: string;
      userMessage: Message;
    }
  | { type: "phase"; phase: ReplyPhase }
  | { type: "saved"; text: string }
  | { type: "thought"; text: string }
  | { type: "text"; text: string }
  | { type: "done"; message: Message | null }
  | { type: "error"; error: string };
