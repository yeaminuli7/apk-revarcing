"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import type { Assistant, Chat, Message, RecalledItem } from "@/db/schema";
import { useEngine } from "@/components/engine-context";
import { FirstModel, type FirstModelProps } from "@/components/first-model";
import { Markdown } from "@/components/markdown";
import { ConfirmButton, CopyButton, ErrorNote } from "@/components/ui";
import { api, messageOf, readLines, request } from "@/lib/client";
import type { ReplyEvent, ReplyPhase } from "@/lib/types";

type ReadyModel = { id: string; name: string };
type Live = { phase: ReplyPhase; text: string; thought: string; modelName: string };

const PHASES: Record<ReplyPhase, (model: string) => string> = {
  waiting: () => "Waiting for another task to finish",
  loading: (model) => `Loading ${model} into memory`,
  reading: (model) => `${model} is reading the conversation`,
  writing: (model) => `${model} is writing`,
};

export function ChatView({
  chat,
  initialMessages,
  replying,
  assistants,
  models,
  firstModel,
  startWith,
}: {
  chat: Chat | null;
  initialMessages: Message[];
  replying: boolean;
  assistants: Assistant[];
  models: ReadyModel[];
  firstModel: FirstModelProps | null;
  startWith?: string;
}) {
  const router = useRouter();
  const engine = useEngine();
  const [messages, setMessages] = useState(initialMessages);
  const [live, setLive] = useState<Live | null>(
    replying ? { phase: "waiting", text: "", thought: "", modelName: "" } : null,
  );
  const [error, setError] = useState("");
  const [saved, setSaved] = useState("");
  const [sending, setSending] = useState(false);
  const [draft, setDraft] = useState("");
  const [assistantId, setAssistantId] = useState(
    chat ? (chat.assistantId ?? "") : (startWith ?? assistants[0]?.id ?? ""),
  );
  const [modelId, setModelId] = useState(chat?.modelId ?? "");

  const assistant = assistants.find((a) => a.id === assistantId);
  const activeModel =
    models.find((m) => m.id === (modelId || assistant?.modelId)) ?? models[0];

  // Text can arrive 80 times a second. Drawing once per frame keeps a modest
  // computer free to spend its time on the model.
  const pending = useRef<Live | null>(null);
  const frame = useRef(0);
  const draw = useCallback(() => {
    if (frame.current) return;
    frame.current = requestAnimationFrame(() => {
      frame.current = 0;
      setLive(pending.current && { ...pending.current });
    });
  }, []);

  const follow = useCallback(
    async (res: Response) => {
      let finished = false;
      await readLines<ReplyEvent>(res, (event) => {
        const now = pending.current;
        if (event.type === "snapshot") {
          const { phase, text, thought, modelName, userMessage } = event;
          pending.current = { phase, text, thought, modelName };
          setMessages((list) =>
            list.some((m) => m.id === userMessage.id) ? list : [...list, userMessage],
          );
          draw();
        } else if (event.type === "phase" && now) {
          now.phase = event.phase;
          draw();
        } else if ((event.type === "text" || event.type === "thought") && now) {
          now[event.type] += event.text;
          draw();
        } else if (event.type === "saved") {
          setSaved(event.text);
        } else if (event.type === "done" || event.type === "error") {
          finished = true;
          pending.current = null;
          cancelAnimationFrame(frame.current);
          frame.current = 0;
          setLive(null);
          if (event.type === "error") setError(event.error);
          else if (event.message) {
            const { message } = event;
            setMessages((list) => [...list, message]);
          }
        }
      });
      if (!finished) throw new Error("The connection to the app dropped. Reload to see the finished reply.");
      router.refresh();
      void engine.refresh();
    },
    // engine.refresh is stable; the status object is not.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [draw, router],
  );

  // Pick a reply back up if one was already being written when this opened.
  const chatId = chat?.id;
  useEffect(() => {
    if (!chatId || !replying) return;
    const abort = new AbortController();
    (async () => {
      try {
        const res = await request("GET", `/api/chats/${chatId}/stream`, undefined, abort.signal);
        if (res.status === 204) {
          const latest = await api<{ messages: Message[] }>("GET", `/api/chats/${chatId}`);
          setMessages(latest.messages);
          setLive(null);
        } else {
          await follow(res);
        }
      } catch (e) {
        if (abort.signal.aborted) return;
        setLive(null);
        setError(messageOf(e));
      }
    })();
    return () => abort.abort();
    // Only on opening: later replies are followed by the code that sends them.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [chatId]);

  useEffect(() => () => cancelAnimationFrame(frame.current), []);

  async function send(content?: string) {
    setError("");
    setSaved("");
    setSending(true);
    try {
      if (!chat) {
        const made = await api<Chat>("POST", "/api/chats", {
          title: content,
          assistantId: assistantId || null,
          modelId: modelId || null,
        });
        // The reply runs on the server; the chat's own page takes over from here.
        const res = await request("POST", `/api/chats/${made.id}/messages`, { content });
        void res.body?.cancel();
        router.push(`/chat/${made.id}`);
        router.refresh();
        return;
      }
      const res = await request("POST", `/api/chats/${chat.id}/messages`, { content });
      setDraft("");
      if (content === undefined) {
        // Answering again replaces whatever followed the last question.
        setMessages((list) => list.slice(0, list.findLastIndex((m) => m.role === "user") + 1));
      }
      setSending(false);
      await follow(res);
    } catch (e) {
      pending.current = null;
      setLive(null);
      setError(messageOf(e));
    }
    setSending(false);
  }

  async function change(patch: { assistantId?: string | null; modelId?: string | null }) {
    if (!chat) return;
    setError("");
    try {
      await api("PATCH", `/api/chats/${chat.id}`, patch);
    } catch (e) {
      setError(messageOf(e));
    }
  }

  // Stay at the bottom while text arrives, unless the reader has scrolled up.
  const scroller = useRef<HTMLDivElement>(null);
  const stuck = useRef(true);
  useLayoutEffect(() => {
    const el = scroller.current;
    if (el && stuck.current) el.scrollTop = el.scrollHeight;
  }, [messages, live, error]);

  const lastId = messages.at(-1)?.id;
  const unanswered = !live && !sending && messages.at(-1)?.role === "user";

  return (
    <div className="flex h-full flex-col">
      {chat && (
        <ChatHeader
          chat={chat}
          onDelete={async () => {
            await api("DELETE", `/api/chats/${chat.id}`);
            router.replace("/chat");
            router.refresh();
          }}
        />
      )}
      <div
        ref={scroller}
        onScroll={(e) => {
          const el = e.currentTarget;
          stuck.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
        }}
        className="min-h-0 flex-1 overflow-y-auto"
      >
        {chat ? (
          <div className="mx-auto grid max-w-3xl gap-7 px-5 py-8 sm:px-8">
            {messages.map((m) => (
              <MessageView
                key={m.id}
                message={m}
                onAgain={m.id === lastId && m.role === "assistant" && !live ? () => send() : undefined}
              />
            ))}
            {saved && (
              <p role="status" className="rounded-md bg-lamp-pale px-3 py-2 text-[0.9375rem]">
                Saved to{" "}
                <Link href="/memory" className="linkish">
                  Memory
                </Link>
                : {saved}
              </p>
            )}
            {live && <LiveReply live={live} />}
            <ErrorNote>{error}</ErrorNote>
            {unanswered && (
              <p>
                <button type="button" className="btn btn-line" onClick={() => send()}>
                  Answer this
                </button>
              </p>
            )}
          </div>
        ) : (
          <NewChat
            assistants={assistants}
            assistantId={assistantId}
            onPick={setAssistantId}
            firstModel={models.length === 0 ? firstModel : null}
            error={error}
          />
        )}
      </div>
      {models.length === 0 && chat ? (
        <p className="border-t border-line px-5 py-4 text-soft sm:px-8">
          There&rsquo;s no model on this machine.{" "}
          <Link href="/models" className="linkish text-ink">
            Download one
          </Link>{" "}
          to continue this chat.
        </p>
      ) : models.length > 0 ? (
        <Composer
          draft={draft}
          setDraft={setDraft}
          busy={Boolean(live)}
          sending={sending}
          onSend={() => {
            stuck.current = true;
            void send(draft.trim());
          }}
          onStop={() => chat && api("POST", `/api/chats/${chat.id}/stop`).catch((e) => setError(messageOf(e)))}
          onStart={() => {
            // Load the model while the message is being typed.
            if (activeModel && engine.status.loaded?.id !== activeModel.id) {
              void api("POST", "/api/engine/load", { modelId: activeModel.id, ifIdle: true })
                .then(engine.refresh)
                .catch(() => {});
              setTimeout(engine.refresh, 300);
            }
          }}
        >
          {chat && (
            <label className="min-w-0">
              <span className="sr-only">Assistant</span>
              <select
                className="field min-h-9 max-w-44 border-transparent bg-transparent py-1 text-[0.9375rem] hover:border-line"
                value={assistantId}
                onChange={(e) => {
                  setAssistantId(e.target.value);
                  void change({ assistantId: e.target.value || null });
                }}
              >
                <option value="">No assistant</option>
                {assistants.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}
                  </option>
                ))}
              </select>
            </label>
          )}
          <label className="min-w-0">
            <span className="sr-only">Model</span>
            <select
              className="field min-h-9 max-w-48 border-transparent bg-transparent py-1 text-[0.9375rem] hover:border-line"
              value={activeModel?.id ?? ""}
              onChange={(e) => {
                setModelId(e.target.value);
                void change({ modelId: e.target.value });
              }}
            >
              {models.map((m) => (
                <option key={m.id} value={m.id}>
                  {m.name}
                </option>
              ))}
            </select>
          </label>
        </Composer>
      ) : null}
    </div>
  );
}

function ChatHeader({ chat, onDelete }: { chat: Chat; onDelete: () => Promise<void> }) {
  const router = useRouter();
  const [title, setTitle] = useState(chat.title);
  const [editing, setEditing] = useState(false);
  const [error, setError] = useState("");

  return (
    <header className="flex min-h-14 flex-wrap items-center gap-x-4 gap-y-1 border-b border-line px-5 py-2 sm:px-8">
      {editing ? (
        <form
          className="flex min-w-0 flex-1 flex-wrap items-center gap-2"
          onSubmit={async (event) => {
            event.preventDefault();
            const next = String(new FormData(event.currentTarget).get("title")).trim();
            try {
              await api("PATCH", `/api/chats/${chat.id}`, { title: next });
              setTitle(next);
              setEditing(false);
              setError("");
              router.refresh();
            } catch (e) {
              setError(messageOf(e));
            }
          }}
        >
          <input
            name="title"
            aria-label="Chat title"
            defaultValue={title}
            autoFocus
            className="field min-h-10 max-w-md flex-1"
            onKeyDown={(e) => e.key === "Escape" && setEditing(false)}
          />
          <button className="btn btn-main">Save</button>
          <button type="button" className="btn btn-line" onClick={() => setEditing(false)}>
            Cancel
          </button>
          {error && <ErrorNote>{error}</ErrorNote>}
        </form>
      ) : (
        <>
          <h1 className="min-w-0 flex-1 truncate font-semibold">{title}</h1>
          <button type="button" className="act" onClick={() => setEditing(true)}>
            Rename
          </button>
          <ConfirmButton
            label="Delete"
            title="Delete this chat?"
            body="Every message in it is removed from this computer, and it can no longer be recalled in other chats."
            action="Delete chat"
            onConfirm={onDelete}
          />
        </>
      )}
    </header>
  );
}

function NewChat({
  assistants,
  assistantId,
  onPick,
  firstModel,
  error,
}: {
  assistants: Assistant[];
  assistantId: string;
  onPick: (id: string) => void;
  firstModel: FirstModelProps | null;
  error: string;
}) {
  return (
    <div className="mx-auto grid min-h-full max-w-3xl content-center gap-8 px-5 py-10 sm:px-8">
      <div>
        <h1 className="text-[clamp(1.9rem,4vw,2.6rem)] leading-tight font-bold">
          {firstModel ? "First, a model for this computer" : "Who do you want to talk to?"}
        </h1>
        <p className="mt-2 text-soft">
          {firstModel
            ? "It downloads once and then works without the internet."
            : "Everything you write stays on this computer."}
        </p>
      </div>
      {firstModel ? (
        <FirstModel {...firstModel} />
      ) : (
        <fieldset>
          <legend className="sr-only">Assistant</legend>
          <div className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
            {assistants.map((a) => (
              <label
                key={a.id}
                className="flex cursor-pointer gap-3 bg-white px-4 py-3 hover:bg-[#f3f6f7] has-checked:bg-lamp-pale has-focus-visible:outline-2 has-focus-visible:-outline-offset-2"
              >
                <input
                  type="radio"
                  name="assistant"
                  className="check"
                  checked={a.id === assistantId}
                  onChange={() => onPick(a.id)}
                />
                <span className="min-w-0">
                  <span className="font-semibold">{a.name}</span>
                  <span className="line-clamp-1 text-[0.9375rem] text-soft">
                    {a.instructions || "No instructions"}
                  </span>
                </span>
              </label>
            ))}
          </div>
          <Link href="/assistants/new" className="act mt-2">
            Create an assistant
          </Link>
        </fieldset>
      )}
      <ErrorNote>{error}</ErrorNote>
    </div>
  );
}

function Composer({
  draft,
  setDraft,
  busy,
  sending,
  onSend,
  onStop,
  onStart,
  children,
}: {
  draft: string;
  setDraft: (value: string) => void;
  busy: boolean;
  sending: boolean;
  onSend: () => void;
  onStop: () => void;
  onStart: () => void;
  children: React.ReactNode;
}) {
  const ref = useRef<HTMLTextAreaElement>(null);
  const canSend = draft.trim().length > 0 && !busy && !sending;

  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = `${Math.min(el.scrollHeight, 220)}px`;
  }, [draft]);

  return (
    <form
      className="px-3 pb-3 sm:px-6 sm:pb-5"
      onSubmit={(event) => {
        event.preventDefault();
        if (canSend) onSend();
      }}
    >
      <div className="mx-auto max-w-3xl rounded-lg border border-[#93a5ae] bg-white focus-within:border-ink">
        <textarea
          ref={ref}
          rows={1}
          aria-label="Message"
          placeholder="Write a message"
          value={draft}
          autoFocus
          className="block w-full resize-none bg-transparent px-4 pt-3.5 pb-1 outline-none placeholder:text-[#64777f]"
          onChange={(event) => {
            if (!draft && event.target.value) onStart();
            setDraft(event.target.value);
          }}
          onKeyDown={(event) => {
            if (event.key !== "Enter" || event.shiftKey || event.nativeEvent.isComposing) return;
            event.preventDefault();
            if (canSend) onSend();
          }}
        />
        <div className="flex items-center gap-1 p-2">
          {children}
          <span className="flex-1" />
          {busy ? (
            <button type="button" className="btn btn-main" onClick={onStop}>
              Stop
            </button>
          ) : (
            <button className="btn bg-lamp hover:bg-[#ffc52e]" disabled={!canSend}>
              Send
            </button>
          )}
        </div>
      </div>
    </form>
  );
}

function MessageView({ message, onAgain }: { message: Message; onAgain?: () => void }) {
  if (message.role === "user") {
    return (
      <article className="grid justify-items-end gap-1">
        <h2 className="sr-only">You</h2>
        <div className="max-w-[85%] rounded-lg bg-desk px-4 py-2.5 break-words whitespace-pre-wrap">
          {message.content}
        </div>
        {message.recalled && <Recalled items={message.recalled} />}
        {!/[?？]\s*$/.test(message.content) && <SaveToMemory text={message.content} />}
      </article>
    );
  }
  const { stats } = message;
  return (
    <article className="grid min-w-0 gap-2">
      <h2 className="sr-only">{message.modelName ?? "Assistant"}</h2>
      {message.thought && <Thought text={message.thought} />}
      {message.content ? (
        <Markdown text={message.content} />
      ) : (
        <p className="text-soft">
          {message.stopped
            ? "Stopped before it answered."
            : "It used the whole reply on reasoning. Raise the longest reply in the assistant’s settings."}
        </p>
      )}
      <footer className="flex flex-wrap items-center gap-x-4 text-[0.875rem] text-soft">
        <span>
          {message.modelName}
          {stats && stats.tokensPerSecond > 0 && `, ${stats.tokensPerSecond.toFixed(0)} tokens a second`}
          {message.stopped && ", stopped"}
        </span>
        {message.content && <CopyButton text={message.content} />}
        {message.content && <SaveToMemory text={message.content} />}
        {onAgain && (
          <button type="button" className="act" onClick={onAgain}>
            Answer again
          </button>
        )}
      </footer>
      {stats && (
        <details className="text-[0.875rem] text-soft">
          <summary className="w-fit">How it ran</summary>
          <p className="mt-1">
            First word after {(stats.firstTokenMs / 1000).toFixed(1)} s. Wrote {stats.tokens} tokens.
            {stats.promptTokens > 0 &&
              ` Of ${stats.promptTokens} tokens of conversation, ${stats.reusedTokens} were already read and reused.`}
          </p>
        </details>
      )}
    </article>
  );
}

function LiveReply({ live }: { live: Live }) {
  return (
    <article className="grid min-w-0 gap-2" aria-busy="true">
      {live.thought && <Thought text={live.thought} open={!live.text} />}
      {live.text && <Markdown text={live.text} />}
      <p role="status" className="flex items-center gap-2 text-[0.9375rem] text-soft">
        <span className="size-2.5 animate-pulse rounded-[2px] bg-lamp" aria-hidden="true" />
        {live.modelName ? PHASES[live.phase](live.modelName) : "Catching up"}
      </p>
    </article>
  );
}

function Thought({ text, open }: { text: string; open?: boolean }) {
  return (
    <details open={open} className="rounded-md bg-[#eef2f3] px-4 py-2 text-[0.9375rem] text-soft">
      <summary className="font-medium">Reasoning</summary>
      <p className="mt-2 max-h-72 overflow-y-auto break-words whitespace-pre-wrap">{text}</p>
    </details>
  );
}

function Recalled({ items }: { items: RecalledItem[] }) {
  return (
    <details className="max-w-[85%] text-[0.875rem] text-soft">
      <summary className="w-fit justify-self-end">
        Recalled {items.length} {items.length === 1 ? "thing" : "things"} from earlier
      </summary>
      <ul className="mt-1 grid gap-2 rounded-md bg-lamp-pale px-4 py-3 text-ink">
        {items.map((item, i) => (
          <li key={i} className="break-words">
            {item.role === "assistant" ? "An assistant wrote: " : ""}
            {item.text}
            <span className="block text-soft">
              From{" "}
              {item.chatId ? (
                <Link href={`/chat/${item.chatId}`} className="underline underline-offset-3 hover:text-ink">
                  an earlier chat
                </Link>
              ) : (
                <Link href="/memory" className="underline underline-offset-3 hover:text-ink">
                  your memories
                </Link>
              )}
            </span>
          </li>
        ))}
      </ul>
    </details>
  );
}

function SaveToMemory({ text }: { text: string }) {
  const [state, setState] = useState<"idle" | "saved" | "failed">("idle");
  if (text.length > 1000) return null;
  return (
    <button
      type="button"
      className="act"
      disabled={state === "saved"}
      onClick={async () => {
        try {
          await api("POST", "/api/memories", { content: text });
          setState("saved");
        } catch {
          setState("failed");
        }
      }}
    >
      {state === "saved" ? "Saved to memory" : state === "failed" ? "Couldn’t save, try again" : "Save to memory"}
    </button>
  );
}
