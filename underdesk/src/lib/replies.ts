import { and, asc, desc, eq, gt, gte, lt } from "drizzle-orm";
import { db } from "@/db";
import {
  assistants,
  chats,
  messages,
  type Assistant,
  type Chat,
  type Message,
  type Model,
} from "@/db/schema";
import { generate, type GenerateResult } from "./engine";
import { ApiError } from "./http";
import { readyModels } from "./library";
import {
  indexPending,
  pinnedMemories,
  recallFor,
  rememberMessage,
  saveIfAsked,
} from "./recall";
import type { ReplyEvent, ReplyPhase } from "./types";

/**
 * A reply belongs to the server, not to the page that asked for it. Leaving the
 * page or closing the terminal doesn't lose the answer: it is finished, saved,
 * and any page that opens the chat meanwhile picks the stream back up.
 */
type Job = {
  abort: AbortController;
  phase: ReplyPhase;
  text: string;
  thought: string;
  modelName: string;
  userMessage: Message;
  listeners: Set<(event: ReplyEvent) => void>;
};

const globalForReplies = globalThis as typeof globalThis & {
  __underdeskReplies?: Map<string, Job>;
};
const jobs = (globalForReplies.__underdeskReplies ??= new Map());

export const isReplying = (chatId: string) => jobs.has(chatId);

export function stopReply(chatId: string) {
  jobs.get(chatId)?.abort.abort();
}

/** The chat's own model, then the assistant's, then any that is installed. */
export async function resolveModel(
  chat: Pick<Chat, "modelId">,
  assistant: Assistant | null,
): Promise<Model> {
  const ready = await readyModels();
  if (ready.length === 0) {
    throw new ApiError(409, "There's no model on this machine yet. Download one from the Models page.");
  }
  const wanted = chat.modelId ?? assistant?.modelId;
  return ready.find((m) => m.id === wanted) ?? ready[0];
}

export async function startReply(input: {
  chat: Chat;
  /** Leave out to answer the last message again. */
  content?: string;
}) {
  const { chat } = input;
  if (jobs.has(chat.id)) {
    throw new ApiError(409, "This chat is still answering. Wait for it or press Stop.");
  }

  const assistant = chat.assistantId
    ? ((
        await db.select().from(assistants).where(eq(assistants.id, chat.assistantId))
      )[0] ?? null)
    : null;
  const model = await resolveModel(chat, assistant);
  const useMemory = assistant?.useMemory ?? true;

  let userMessage: Message;
  if (input.content !== undefined) {
    const recalled = useMemory
      ? await recallFor({
          userId: chat.userId,
          text: input.content,
          chatId: chat.id,
          windowStart: chat.windowStart,
        })
      : [];
    [userMessage] = await db
      .insert(messages)
      .values({
        chatId: chat.id,
        role: "user",
        content: input.content,
        recalled: recalled.length ? recalled : null,
      })
      .returning();
  } else {
    const [last] = await db
      .select()
      .from(messages)
      .where(and(eq(messages.chatId, chat.id), eq(messages.role, "user")))
      .orderBy(desc(messages.id))
      .limit(1);
    if (!last) throw new ApiError(409, "There's nothing to answer yet.");
    await db
      .delete(messages)
      .where(and(eq(messages.chatId, chat.id), gt(messages.id, last.id)));
    userMessage = last;
  }
  // Two requests can arrive together; only the first may answer.
  if (jobs.has(chat.id)) {
    if (input.content !== undefined) {
      await db.delete(messages).where(eq(messages.id, userMessage.id));
    }
    throw new ApiError(409, "This chat is still answering. Wait for it or press Stop.");
  }

  const job: Job = {
    abort: new AbortController(),
    phase: "waiting",
    text: "",
    thought: "",
    modelName: model.name,
    userMessage,
    listeners: new Set(),
  };
  jobs.set(chat.id, job);
  void run(job, chat, assistant, model, useMemory, input.content);
}

async function run(
  job: Job,
  chat: Chat,
  assistant: Assistant | null,
  model: Model,
  useMemory: boolean,
  content: string | undefined,
) {
  const send = (event: ReplyEvent) => job.listeners.forEach((l) => l(event));
  const setPhase = (phase: ReplyPhase) => {
    if (job.phase === phase) return;
    job.phase = phase;
    send({ type: "phase", phase });
  };
  let last: ReplyEvent;
  try {
    await db.update(chats).set({ updatedAt: new Date() }).where(eq(chats.id, chat.id));
    if (content && useMemory) {
      const saved = await saveIfAsked(chat.userId, content);
      if (saved) send({ type: "saved", text: saved.content });
      else {
        await rememberMessage({
          userId: chat.userId,
          messageId: job.userMessage.id,
          role: "user",
          content,
        });
      }
    }
    const history = await db
      .select()
      .from(messages)
      .where(
        and(
          eq(messages.chatId, chat.id),
          gte(messages.id, chat.windowStart),
          lt(messages.id, job.userMessage.id),
        ),
      )
      .orderBy(asc(messages.id));

    const known = useMemory ? await pinnedMemories(chat.userId) : [];
    const system = [
      assistant?.instructions.trim() ||
        "You are a helpful assistant. Answer directly and keep it short unless asked for detail.",
      known.length
        ? `What you know about the user:\n${known.map((k) => `- ${k}`).join("\n")}`
        : "",
      useMemory
        ? "Use what the user has told you about themselves. Never make up personal facts about them."
        : "",
    ]
      .filter(Boolean)
      .join("\n\n");

    // Stopping a reply that is still queued shouldn't have to wait its turn.
    const stoppedInQueue = new Promise<GenerateResult>((resolve) => {
      const check = () => {
        if (job.phase === "waiting") {
          resolve({ stopped: true, windowStart: chat.windowStart, stats: null });
        }
      };
      if (job.abort.signal.aborted) check();
      job.abort.signal.addEventListener("abort", check, { once: true });
    });
    const reply = generate({
      model,
      system,
      history,
      prompt: job.userMessage,
      temperature: assistant?.temperature ?? 0.6,
      maxTokens: assistant?.maxTokens ?? 768,
      thinking: assistant?.thinking ?? false,
      signal: job.abort.signal,
      onPhase: setPhase,
      onChunk(kind, text) {
        setPhase("writing");
        // Models often open with blank lines.
        const clean = job[kind] ? text : text.trimStart();
        if (!clean) return;
        job[kind] += clean;
        send({ type: kind, text: clean });
      },
    });

    const result = await Promise.race([reply, stoppedInQueue]);

    if (result.windowStart !== chat.windowStart) {
      await db
        .update(chats)
        .set({ windowStart: result.windowStart })
        .where(eq(chats.id, chat.id));
    }
    let message: Message | null = null;
    if (job.text.trim() || job.thought.trim()) {
      [message] = await db
        .insert(messages)
        .values({
          chatId: chat.id,
          role: "assistant",
          content: job.text.trim(),
          thought: job.thought.trim() || null,
          stats: result.stats,
          modelName: model.name,
          stopped: result.stopped,
        })
        .returning();
    }
    if (message && useMemory) {
      await rememberMessage({
        userId: chat.userId,
        messageId: message.id,
        role: "assistant",
        content: message.content,
      });
    }
    last = { type: "done", message };
  } catch (error) {
    if (!(error instanceof ApiError)) console.error(error);
    last = {
      type: "error",
      error:
        error instanceof ApiError
          ? error.message
          : "The model stopped unexpectedly. Try again, or switch to another model.",
    };
  }
  // Free the chat before telling anyone it's done, so a quick follow-up works.
  jobs.delete(chat.id);
  send(last);
  if (useMemory) void indexPending(chat.userId).catch(console.error);
}

const encoder = new TextEncoder();
const line = (event: unknown) => encoder.encode(`${JSON.stringify(event)}\n`);

export const streamHeaders = {
  "Content-Type": "application/x-ndjson; charset=utf-8",
  "Cache-Control": "no-cache, no-transform",
  "X-Accel-Buffering": "no",
};

/** Everything written so far, followed by the rest as it arrives. */
export function followReply(chatId: string): Response {
  const job = jobs.get(chatId);
  if (!job) return new Response(null, { status: 204 });
  let listener: (event: ReplyEvent) => void;
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      listener = (event) => {
        controller.enqueue(line(event));
        if (event.type === "done" || event.type === "error") {
          job.listeners.delete(listener);
          controller.close();
        }
      };
      controller.enqueue(
        line({
          type: "snapshot",
          phase: job.phase,
          text: job.text,
          thought: job.thought,
          modelName: job.modelName,
          userMessage: job.userMessage,
        } satisfies ReplyEvent),
      );
      job.listeners.add(listener);
    },
    cancel() {
      job.listeners.delete(listener);
    },
  });
  return new Response(stream, { headers: streamHeaders });
}

/** Streams progress from a task as one JSON object per line. */
export function streamTask(
  task: (send: (event: unknown) => void) => Promise<unknown>,
  onCancel: () => void,
): Response {
  const stream = new ReadableStream<Uint8Array>({
    async start(controller) {
      let open = true;
      const send = (event: unknown) => {
        if (!open) return;
        try {
          controller.enqueue(line(event));
        } catch {
          open = false;
        }
      };
      try {
        send({ type: "done", result: await task(send) });
      } catch (error) {
        if (!(error instanceof ApiError)) console.error(error);
        send({
          type: "error",
          error: error instanceof ApiError ? error.message : "The test stopped unexpectedly. Try again.",
        });
      }
      if (open) controller.close();
    },
    cancel: onCancel,
  });
  return new Response(stream, { headers: streamHeaders });
}
