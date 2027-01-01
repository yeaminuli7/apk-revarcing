import { sql } from "drizzle-orm";
import {
  bigint,
  boolean,
  customType,
  index,
  integer,
  jsonb,
  pgTable,
  real,
  serial,
  text,
  timestamp,
  uniqueIndex,
  uuid,
} from "drizzle-orm/pg-core";

const createdAt = () =>
  timestamp("created_at", { withTimezone: true }).notNull().defaultNow();
const updatedAt = () =>
  timestamp("updated_at", { withTimezone: true }).notNull().defaultNow();

export const users = pgTable("users", {
  id: uuid("id").primaryKey().defaultRandom(),
  email: text("email").notNull().unique(),
  name: text("name").notNull(),
  passwordHash: text("password_hash").notNull(),
  createdAt: createdAt(),
});

/** Browser sessions and command line tokens. Only a hash of the secret is kept. */
export const sessions = pgTable(
  "sessions",
  {
    id: uuid("id").primaryKey().defaultRandom(),
    userId: uuid("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    tokenHash: text("token_hash").notNull().unique(),
    kind: text("kind").$type<"web" | "cli">().notNull(),
    label: text("label").notNull(),
    createdAt: createdAt(),
    lastUsedAt: timestamp("last_used_at", { withTimezone: true })
      .notNull()
      .defaultNow(),
    expiresAt: timestamp("expires_at", { withTimezone: true }).notNull(),
  },
  (t) => [index("sessions_user_idx").on(t.userId)],
);

export type ModelStatus =
  | "downloading"
  | "verifying"
  | "paused"
  | "failed"
  | "ready";

/** Model files live on disk and are shared by every account on the machine. */
export const models = pgTable(
  "models",
  {
    id: uuid("id").primaryKey().defaultRandom(),
    name: text("name").notNull(),
    repo: text("repo"),
    remotePath: text("remote_path"),
    filename: text("filename").notNull(),
    kind: text("kind").notNull().default("chat"),
    sizeBytes: bigint("size_bytes", { mode: "number" }).notNull().default(0),
    downloadedBytes: bigint("downloaded_bytes", { mode: "number" })
      .notNull()
      .default(0),
    sha256: text("sha256"),
    status: text("status").$type<ModelStatus>().notNull(),
    error: text("error"),
    createdAt: createdAt(),
  },
  (t) => [uniqueIndex("models_filename_idx").on(t.filename)],
);

export const assistants = pgTable(
  "assistants",
  {
    id: uuid("id").primaryKey().defaultRandom(),
    userId: uuid("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    name: text("name").notNull(),
    instructions: text("instructions").notNull().default(""),
    modelId: uuid("model_id").references(() => models.id, {
      onDelete: "set null",
    }),
    temperature: real("temperature").notNull().default(0.6),
    maxTokens: integer("max_tokens").notNull().default(768),
    thinking: boolean("thinking").notNull().default(false),
    useMemory: boolean("use_memory").notNull().default(true),
    createdAt: createdAt(),
    updatedAt: updatedAt(),
  },
  (t) => [index("assistants_user_idx").on(t.userId)],
);

export const chats = pgTable(
  "chats",
  {
    id: uuid("id").primaryKey().defaultRandom(),
    userId: uuid("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    title: text("title").notNull(),
    assistantId: uuid("assistant_id").references(() => assistants.id, {
      onDelete: "set null",
    }),
    modelId: uuid("model_id").references(() => models.id, {
      onDelete: "set null",
    }),
    /**
     * First message still sent word for word. It moves forward in large steps so
     * the start of the prompt, and the work already done on it, stays reusable.
     */
    windowStart: integer("window_start").notNull().default(0),
    createdAt: createdAt(),
    updatedAt: updatedAt(),
  },
  (t) => [index("chats_user_idx").on(t.userId, t.updatedAt)],
);

export type RecalledItem = {
  source: "memory" | "chat";
  role?: "user" | "assistant";
  text: string;
  chatId?: string;
  chatTitle?: string;
};

export type MessageStats = {
  tokens: number;
  tokensPerSecond: number;
  firstTokenMs: number;
  promptTokens: number;
  reusedTokens: number;
};

export const messages = pgTable(
  "messages",
  {
    id: serial("id").primaryKey(),
    chatId: uuid("chat_id")
      .notNull()
      .references(() => chats.id, { onDelete: "cascade" }),
    role: text("role").$type<"user" | "assistant">().notNull(),
    content: text("content").notNull(),
    thought: text("thought"),
    recalled: jsonb("recalled").$type<RecalledItem[]>(),
    stats: jsonb("stats").$type<MessageStats>(),
    modelName: text("model_name"),
    stopped: boolean("stopped").notNull().default(false),
    createdAt: createdAt(),
  },
  (t) => [index("messages_chat_idx").on(t.chatId, t.id)],
);

export const memories = pgTable(
  "memories",
  {
    id: uuid("id").primaryKey().defaultRandom(),
    userId: uuid("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    content: text("content").notNull(),
    /** Always included, rather than only when it matches the question. */
    pinned: boolean("pinned").notNull().default(false),
    createdAt: createdAt(),
    updatedAt: updatedAt(),
  },
  (t) => [index("memories_user_idx").on(t.userId)],
);

const bytea = customType<{ data: Buffer }>({ dataType: () => "bytea" });

/** Pieces of messages and memories that can be found again. See lib/recall.ts. */
export const passages = pgTable(
  "passages",
  {
    id: serial("id").primaryKey(),
    userId: uuid("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    messageId: integer("message_id").references(() => messages.id, {
      onDelete: "cascade",
    }),
    memoryId: uuid("memory_id").references(() => memories.id, {
      onDelete: "cascade",
    }),
    role: text("role").$type<"user" | "assistant">(),
    text: text("text").notNull(),
    /** One signed byte per dimension. Empty until the memory model has read it. */
    vector: bytea("vector"),
  },
  (t) => [
    index("passages_user_idx").on(t.userId),
    index("passages_message_idx").on(t.messageId),
    index("passages_memory_idx").on(t.memoryId),
    index("passages_search_idx").using("gin", sql`to_tsvector('english', ${t.text})`),
  ],
);

export const benchmarks = pgTable("benchmarks", {
  id: uuid("id").primaryKey().defaultRandom(),
  modelName: text("model_name").notNull(),
  results: jsonb("results")
    .$type<{ threads: number; readTps: number; writeTps: number }[]>()
    .notNull(),
  bestThreads: integer("best_threads").notNull(),
  createdAt: createdAt(),
});

/** One row of settings for the machine's engine. */
export const engineSettings = pgTable("engine_settings", {
  id: integer("id").primaryKey().default(1),
  /** 0 means "use every thread the processor offers". */
  threads: integer("threads").notNull().default(0),
  contextSize: integer("context_size").notNull().default(4096),
  keepAliveMinutes: integer("keep_alive_minutes").notNull().default(10),
  useGpu: boolean("use_gpu").notNull().default(false),
});

export type User = typeof users.$inferSelect;
export type Model = typeof models.$inferSelect;
export type Assistant = typeof assistants.$inferSelect;
export type Chat = typeof chats.$inferSelect;
export type Message = typeof messages.$inferSelect;
export type Memory = typeof memories.$inferSelect;
export type Benchmark = typeof benchmarks.$inferSelect;
export type EngineSettings = typeof engineSettings.$inferSelect;
