// Small persistent state: chats, notes, settings and the chosen model. It lives
// in the phone's own storage, so nothing here leaves the device.
import { createStore, del, get, set } from "idb-keyval";
import type { Dtype } from "./device";
import type { RoleId } from "./capabilities";

const db = createStore("underdesk", "state");

export type ChatMessage = {
  id: string;
  role: "user" | "assistant";
  content: string;
  at: number;
  stopped?: boolean;
  /** Tokens per second, measured while the reply streamed. */
  speed?: number;
  /** Milliseconds the model spent thinking before the first word. */
  firstTokenMs?: number;
  /** The model that wrote this reply. */
  model?: string;
  /** True when an agent run produced this reply. */
  agent?: boolean;
  /** A picture the person attached. Kept small: one downscaled JPEG as a data URL. */
  image?: string;
};

export type EngineSettings = {
  /** "auto" follows the device profile. */
  dtype: Dtype | "auto";
  /** 0 means "let the device decide". */
  threads: number;
  /** 0 means "let the device decide". */
  contextTokens: number;
  maxNewTokens: number;
  temperature: number;
  topP: number;
  repetitionPenalty: number;
  /** Minutes of quiet before the model leaves memory. 0 keeps it loaded. */
  autoUnloadMin: number;
  /** Unload the model when the JavaScript heap gets close to its limit. */
  guardMemory: boolean;
  /** A memory figure picked by hand, in GB. null uses what the phone reports. */
  manualMemoryGb: number | null;
  /** Answer reasoning models straight away instead of letting them think first. */
  directAnswers: boolean;
};

export type Settings = {
  engine: EngineSettings;
  theme: "system" | "light" | "dark";
  textSize: "s" | "m" | "l";
  haptics: boolean;
  /** The job the app is being used for right now; decides prompts and model choice. */
  role: RoleId;
};

export const DEFAULT_SETTINGS: Settings = {
  engine: {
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
  },
  theme: "system",
  textSize: "m",
  haptics: true,
  role: "assistant",
};

export const loadChat = () => get<ChatMessage[]>("chat", db).then((v) => v ?? []);
export const saveChat = (messages: ChatMessage[]) => set("chat", messages, db);
export const clearChat = () => del("chat", db);

export const loadNotes = () => get<string[]>("notes", db).then((v) => v ?? []);
export const saveNotes = (notes: string[]) => set("notes", notes, db);

export const loadModelId = () => get<string>("model", db).then((v) => v ?? null);
export const saveModelId = (id: string) => set("model", id, db);

export const loadTerminal = () =>
  get<{ cwd: string; lines: string[] }>("terminal", db).then((v) => v ?? { cwd: "/", lines: [] });
export const saveTerminal = (state: { cwd: string; lines: string[] }) =>
  set("terminal", { ...state, lines: state.lines.slice(-400) }, db);

export const loadCustomModels = () => get<string[]>("custom-models", db).then((v) => v ?? []);
export const saveCustomModels = (repos: string[]) => set("custom-models", repos, db);

export const loadSettings = () =>
  get<Settings>("settings", db).then((v) => mergeSettings(v));
export const saveSettings = (s: Settings) => set("settings", s, db);

/** Fills in anything an older version of the app did not save. */
export function mergeSettings(saved: Partial<Settings> | undefined): Settings {
  const engine = { ...DEFAULT_SETTINGS.engine, ...(saved?.engine ?? {}) };
  return {
    ...DEFAULT_SETTINGS,
    ...saved,
    engine,
    theme: saved?.theme ?? DEFAULT_SETTINGS.theme,
    textSize: saved?.textSize ?? DEFAULT_SETTINGS.textSize,
    haptics: saved?.haptics ?? DEFAULT_SETTINGS.haptics,
    role: saved?.role ?? DEFAULT_SETTINGS.role,
  };
}

/** A short buzz when something finishes, if the phone allows it. */
export function buzz(enabled: boolean, pattern: number | number[] = 12) {
  if (!enabled) return;
  try {
    navigator.vibrate?.(pattern);
  } catch {
    /* some phones refuse; that is fine */
  }
}
