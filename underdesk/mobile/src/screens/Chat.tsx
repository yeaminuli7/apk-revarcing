import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { MODELS, findModel, resolveModel, type ModelInfo } from "../lib/catalog";
import { deviceProfile, generate, generateVision, modelOnPhone, subscribe, type EngineStatus } from "../lib/engine";
import {
  PICKABLE_ROLES,
  findRole,
  guessRole,
  roleForMessage,
  type Role,
  type RoleId,
} from "../lib/capabilities";
import { suggest as suggestModel } from "../lib/recommend";
import { runAgent, type AgentStep } from "../lib/agent";
import { Markdown, splitThinking } from "../lib/markdown";
import { clock, duration, speed } from "../lib/format";
import {
  buzz,
  loadChat,
  loadModelId,
  loadNotes,
  loadCustomModels,
  loadSettings,
  saveChat,
  saveModelId,
  saveSettings,
  type ChatMessage,
  type Settings,
} from "../lib/store";
import { Button, Confirm, CopyButton, IconButton, Progress, Sheet, Spinner } from "../components/ui";
import {
  IconBrain,
  IconChevronDown,
  IconChevronRight,
  IconImage,
  IconPlus,
  IconRefresh,
  IconSend,
  IconSparkle,
  IconStop,
  IconTerminal,
  IconWarning,
  IconX,
} from "../components/icons";

/** Recent turns sent to the model. Older ones are left out to keep replies quick. */
const TURNS = 10;

const SUGGESTIONS = [
  "Summarise the notes in my Files folder",
  "Write a short to-do list for today",
  "Explain this in simple words: ",
  "Fix the spelling in: ",
];

export function Chat({ onNeedModel }: { onNeedModel(): void }) {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [model, setModel] = useState<ModelInfo | null>(null);
  const [settings, setSettings] = useState<Settings | null>(null);
  const [draft, setDraft] = useState("");
  const [streaming, setStreaming] = useState<{ id: string; text: string; started: number; tokens: number; firstAt: number | null } | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [ready, setReady] = useState(false);
  const [picker, setPicker] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [agentMode, setAgentMode] = useState(true);
  const [role, setRole] = useState<RoleId>("assistant");
  const [roleOpen, setRoleOpen] = useState(false);
  const [attachment, setAttachment] = useState<Attachment | null>(null);
  const [agentSteps, setAgentSteps] = useState<AgentStep[]>([]);
  const [agentRunning, setAgentRunning] = useState(false);
  const [engine, setEngine] = useState<EngineStatus | null>(null);
  const abort = useRef<AbortController | null>(null);
  const list = useRef<HTMLDivElement>(null);
  const stick = useRef(true);
  const area = useRef<HTMLTextAreaElement>(null);
  const fileInput = useRef<HTMLInputElement>(null);

  useEffect(() => subscribe(setEngine), []);

  useEffect(() => {
    (async () => {
      const [saved, id, prefs, repos] = await Promise.all([
        loadChat(),
        loadModelId(),
        loadSettings(),
        loadCustomModels(),
      ]);
      setMessages(saved);
      setModel(resolveModel(id, repos));
      setSettings(prefs);
      setRole(prefs.role);
      // Agent mode is on unless the person turned it off: the app is built so
      // every model can act, and the switch is remembered either way.
      setAgentMode(localStorage.getItem("agent-mode") !== "0");
      setReady(true);
    })();
  }, []);

  useEffect(() => {
    if (ready) void saveChat(messages);
  }, [messages, ready]);

  useLayoutEffect(() => {
    const el = list.current;
    if (el && stick.current) el.scrollTop = el.scrollHeight;
  }, [messages, streaming]);

  useEffect(() => {
    if (engine?.notice) setNotice(engine.notice);
  }, [engine?.notice]);

  // A load that failed used to leave "Loading the model… 0%" on screen forever:
  // nothing read the engine's error state. Say what happened instead.
  useEffect(() => {
    if (engine?.state === "error" && engine.error) setError(engine.error);
  }, [engine?.state, engine?.error]);

  // Loading the model does not block sending: a message waits for the load.
  const busy = Boolean(streaming) || agentRunning;

  /**
   * The role this message will run as. "auto" reads the question, so the person
   * does not have to pick anything: the same box is a coding question, a review
   * or a course, and the app decides from the words.
   */
  const activeRole: Role = useMemo(() => {
    if (role !== "auto") return findRole(role);
    const lastUser = messages.filter((m) => m.role === "user").slice(-1)[0]?.content ?? "";
    return findRole(guessRole(draft || lastUser).role);
  }, [role, draft, messages]);

  /** What the model for this role should be on this phone. */
  const bestForRole = useMemo(
    () => (activeRole.id === "assistant" ? null : suggestModel(activeRole, deviceProfile())),
    [activeRole],
  );

  /** The role a message will actually use, with a picture deciding it on its own. */
  const roleForSend = (text: string) => roleForMessage(role, text, Boolean(attachment));

  async function chooseRole(next: RoleId) {
    setRole(next);
    setRoleOpen(false);
    if (!settings) return;
    const updated = { ...settings, role: next };
    setSettings(updated);
    await saveSettings(updated);
  }

  async function send(input: string) {
    const content = input.trim() || (attachment ? "What is in this picture?" : "");
    if (!content || busy) return;
    setError("");
    setNotice("");
    const current = resolveModel(await loadModelId(), await loadCustomModels());
    setModel(current);
    if (!current) {
      setError("Choose a model first. Download one on the Models screen.");
      return onNeedModel();
    }
    // Downloading a model in the middle of a conversation would be a surprise,
    // so the app says so instead of starting a large transfer. The list is a
    // cache of what finished downloading rather than a source of truth — it can
    // be stale (an older version recorded the requested format instead of the
    // one that loaded, or the WebView's storage was cleared) — so the
    // "not downloaded" path now only stops the send when the files really are
    // not on the phone.
    const have: string[] = JSON.parse(localStorage.getItem("downloaded-models") ?? "[]");
    if (!have.some((key) => key.startsWith(`${current.id}:`))) {
      const here = await modelOnPhone(current).catch(() => false);
      if (!here) {
        setError(`${current.name} isn't on this phone yet. Download it on the Models screen first.`);
        return onNeedModel();
      }
    }
    const prefs = settings ?? (await loadSettings());
    setSettings(prefs);

    // A picture needs a vision model: no text model can see one.
    const image = attachment;
    if (image && current.kind !== "vision") {
      setError(
        `${current.name} can't see pictures. Pick a vision model such as SmolVLM 500M or Qwen2.5-VL 3B, or remove the picture.`,
      );
      return;
    }
    if (image) {
      await sendAboutImage(content, image, current, prefs);
      return;
    }

    if (agentMode) {
      await runAgentTask(content, current, prefs);
      return;
    }

    // An image model only answers about a picture. Without one the request
    // would fail inside the worker with a message that reads like a bug, so it
    // is said here instead, with the way out.
    if (current.kind === "vision") {
      setError(`${current.name} answers about a picture. Add one with the image button, or pick a text model on the Models screen.`);
      return;
    }

    const userMsg: ChatMessage = { id: crypto.randomUUID(), role: "user", content, at: Date.now() };
    const replyId = crypto.randomUUID();
    const history = [...messages, userMsg];
    setMessages(history);
    setDraft("");
    stick.current = true;
    if (area.current) area.current.style.height = "";

    const notes = await loadNotes();
    // "auto" is decided from the message being sent, not from what was typed
    // before it: the same box is a code question one turn and a summary the next.
    const chosenRole = roleForSend(content);
    const system = [
      chosenRole.system || "You are a helpful assistant running on the user's phone, offline. Be concise and say when you aren't sure.",
      notes.length ? `Things the user asked you to remember:\n${notes.map((n) => `- ${n}`).join("\n")}` : "",
    ]
      .filter(Boolean)
      .join("\n\n");

    const recent = history.slice(-TURNS * 2).map((m) => ({ role: m.role, content: m.content }));
    // Reasoning models answer straight away when the question ends with this
    // switch, which saves a lot of time on a phone processor.
    const direct = current.kind === "reasoning" && prefs.engine.directAnswers;
    if (direct && recent.length && recent[recent.length - 1].role === "user") {
      recent[recent.length - 1] = { ...recent[recent.length - 1], content: `${recent[recent.length - 1].content} /no_think` };
    }
    const controller = new AbortController();
    abort.current = controller;
    const started = performance.now();
    let text = "";
    let tokens = 0;
    setStreaming({ id: replyId, text: "", started, tokens: 0, firstAt: null });

    try {
      const result = await generate({
        model: current,
        messages: [{ role: "system", content: system }, ...recent],
        signal: controller.signal,
        direct,
        onToken: (t) => {
          text += t;
          tokens++;
          setStreaming((prev) => (prev ? { ...prev, text, tokens, firstAt: prev.firstAt ?? performance.now() } : prev));
        },
      });
      const seconds = (performance.now() - started) / 1000;
      const firstAt = streaming?.firstAt ?? null;
      const reply: ChatMessage = {
        id: replyId,
        role: "assistant",
        content: text.trim() || (result.stopped ? "Stopped before it wrote anything." : "(no answer)"),
        at: Date.now(),
        stopped: result.stopped,
        model: current.name,
        speed: tokens > 1 && seconds > 0 ? tokens / seconds : undefined,
        firstTokenMs: firstAt ? Math.round(firstAt - started) : undefined,
      };
      setMessages((m) => [...m, reply]);
      buzz(prefs.haptics, 10);
    } catch (e) {
      setError(e instanceof Error ? e.message : "The reply failed.");
    } finally {
      abort.current = null;
      setStreaming(null);
    }
  }

  /** Sends one picture plus the question about it to a vision model. */
  async function sendAboutImage(content: string, image: Attachment, current: ModelInfo, prefs: Settings) {
    setError("");
    setNotice("");
    const userMsg: ChatMessage = {
      id: crypto.randomUUID(),
      role: "user",
      content,
      at: Date.now(),
      image: image.dataUrl,
    };
    const replyId = crypto.randomUUID();
    setMessages((m) => [...m, userMsg]);
    setDraft("");
    setAttachment(null);
    stick.current = true;
    if (area.current) area.current.style.height = "";

    const controller = new AbortController();
    abort.current = controller;
    const started = performance.now();
    let text = "";
    let tokens = 0;
    setStreaming({ id: replyId, text: "", started, tokens: 0, firstAt: null });
    try {
      const result = await generateVision({
        model: current,
        prompt: content,
        image: image.png,
        signal: controller.signal,
        onToken: (t) => {
          text += t;
          tokens++;
          setStreaming((prev) => (prev ? { ...prev, text, tokens, firstAt: prev.firstAt ?? performance.now() } : prev));
        },
      });
      const seconds = (performance.now() - started) / 1000;
      const reply: ChatMessage = {
        id: replyId,
        role: "assistant",
        content: text.trim() || (result.stopped ? "Stopped before it wrote anything." : "(no answer)"),
        at: Date.now(),
        stopped: result.stopped,
        model: current.name,
        speed: tokens > 1 && seconds > 0 ? tokens / seconds : undefined,
      };
      setMessages((m) => [...m, reply]);
      buzz(prefs.haptics, 10);
    } catch (e) {
      setError(e instanceof Error ? e.message : "The picture question failed.");
    } finally {
      abort.current = null;
      setStreaming(null);
    }
  }

  /** Runs one agent task and shows its steps above the input. */
  async function runAgentTask(task: string, current: ModelInfo, prefs: Settings) {
    setMessages((m) => [...m, { id: crypto.randomUUID(), role: "user", content: task, at: Date.now() }]);
    setDraft("");
    setAgentSteps([]);
    setAgentRunning(true);
    stick.current = true;
    if (area.current) area.current.style.height = "";
    const controller = new AbortController();
    abort.current = controller;
    const local: AgentStep[] = [];
    const finish = (message: string) => {
      setMessages((m) => [
        ...m,
        { id: crypto.randomUUID(), role: "assistant", content: message, at: Date.now(), model: current.name, agent: true },
      ]);
      setAgentSteps([]);
      buzz(prefs.haptics, 10);
    };
    try {
      await runAgent({
        model: current,
        task,
        maxSteps: 6,
        role,
        signal: controller.signal,
        onEvent: (event) => {
          if (event.type === "step") {
            local.push(event.step);
            setAgentSteps([...local]);
          } else if (event.type === "token") {
            const step = local.find((s) => s.id === event.id);
            if (step) {
              step.thought += event.text;
              setAgentSteps([...local]);
            }
          } else if (event.type === "result") {
            const step = local.find((s) => s.id === event.id);
            if (step) {
              step.result = event.output;
              step.ok = event.ok;
              setAgentSteps([...local]);
            }
          } else if (event.type === "finished") {
            finish(event.message);
          } else if (event.type === "error") {
            finish(event.message);
          }
        },
      });
    } catch (e) {
      finish(e instanceof Error ? e.message : "The agent failed.");
    } finally {
      abort.current = null;
      setAgentRunning(false);
    }
  }

  const empty = messages.length === 0 && !streaming && !agentRunning;

  return (
    <div className="flex h-full min-h-0 flex-col">
      <header className="flex items-center gap-2 border-b border-line bg-card/80 px-3 py-2 backdrop-blur">
        <button
          type="button"
          onClick={() => setPicker(true)}
          className="flex min-w-0 flex-1 items-center gap-2 rounded-xl px-2 py-1.5 text-left transition-colors hover:bg-sheet"
        >
          <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-lamp-pale text-ink">
            <IconBrain size={17} />
          </span>
          <span className="min-w-0">
            <span className="block truncate text-[0.9375rem] font-semibold">{model ? model.name : "No model chosen"}</span>
            <span className="flex items-center gap-1.5 text-[0.75rem] text-soft">
              {model ? (
                <>
                  <span className={`inline-block size-1.5 rounded-full ${agentMode ? "bg-lamp" : "bg-ok"}`} />
                  {agentMode ? "Agent mode · runs commands" : "On this phone · offline"}
                </>
              ) : (
                "Download a model to start"
              )}
            </span>
          </span>
          <IconChevronDown size={16} className="shrink-0 text-faint" />
        </button>
        <button
          type="button"
          onClick={() => {
            const next = !agentMode;
            setAgentMode(next);
            localStorage.setItem("agent-mode", next ? "1" : "0");
          }}
          aria-pressed={agentMode}
          title={agentMode ? "Agent mode on: the model runs commands" : "Agent mode off: plain chat"}
          className={`grid size-9 shrink-0 place-items-center rounded-xl transition-colors ${
            agentMode ? "bg-ink text-card" : "text-faint hover:bg-sheet"
          }`}
        >
          <IconTerminal size={18} />
        </button>
        <IconButton label="New chat" onClick={() => setConfirmClear(true)} disabled={!messages.length}>
          <IconPlus size={19} />
        </IconButton>
      </header>

      {/* -------------------------------------------------------------- role bar
          The job changes the instruction the model is given and, where the phone
          has a better model for that job, says so before the question is sent. */}
      <div className="flex items-center gap-1.5 border-b border-line bg-card px-3 py-1.5">
        <button
          type="button"
          onClick={() => setRoleOpen(true)}
          className="chip shrink-0 gap-1"
          data-on="true"
          aria-label={`Role: ${activeRole.name}`}
        >
          <IconSparkle size={12} />
          {attachment ? findRole("vision").name : activeRole.name}
          {!attachment && role === "auto" && <span className="text-faint">· auto</span>}
        </button>
        {bestForRole && model && bestForRole.model.id !== model.id && bestForRole.verdict !== "weak" && (
          <button
            type="button"
            onClick={async () => {
              // Only switch to it if it is actually on the phone; otherwise the
              // header would change to a model that cannot answer and the
              // person would see an error only after pressing send.
              const keys: string[] = JSON.parse(localStorage.getItem("downloaded-models") ?? "[]");
              let here = keys.some((k) => k.startsWith(`${bestForRole.model.id}:`));
              // The list can be stale (an older version, cleared storage), so a
              // missing entry is checked against the cache before refusing.
              if (!here) here = await modelOnPhone(bestForRole.model).catch(() => false);
              if (!here) {
                setNotice(`${bestForRole.model.name} is the better pick for this job, but it is not on this phone yet. Download it on the Models screen.`);
                onNeedModel();
                return;
              }
              await saveModelId(bestForRole.model.id);
              setModel(bestForRole.model);
            }}
            className="min-w-0 flex-1 truncate text-left text-[0.75rem] text-soft underline decoration-dotted underline-offset-2"
            title={bestForRole.why}
          >
            {bestForRole.model.name} is the better pick for this job
          </button>
        )}
        {bestForRole && model && bestForRole.verdict === "weak" && (
          <span className="min-w-0 flex-1 truncate text-[0.75rem] text-soft" title={bestForRole.why}>
            {model.name} is a weak match for {activeRole.name.toLowerCase()} here
          </span>
        )}
      </div>

      <div
        ref={list}
        className="min-h-0 flex-1 overflow-y-auto px-3 py-4"
        onScroll={(e) => {
          const el = e.currentTarget;
          stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
        }}
      >
        {empty ? (
          <div className="grid gap-4 pt-6">
            <h2 className="text-2xl font-bold">What can I help with?</h2>
            <div className="grid gap-2">
              {SUGGESTIONS.map((s) => (
                <button
                  key={s}
                  type="button"
                  onClick={() => {
                    setDraft(s);
                    area.current?.focus();
                  }}
                  className="panel flex items-center justify-between gap-2 px-3.5 py-3 text-left text-[0.9375rem] transition-colors hover:border-ink"
                >
                  <span className="min-w-0 truncate">{s}</span>
                  <IconChevronRight size={16} className="shrink-0 text-faint" />
                </button>
              ))}
            </div>
          </div>
        ) : (
          <div className="mx-auto grid max-w-2xl gap-3">
            {messages.map((m) => (
              <Bubble key={m.id} message={m} />
            ))}
            {streaming && <StreamingBubble state={streaming} preparing={engine?.state === "loading"} />}
            {agentRunning && (
              <div className="grid gap-2">
                {agentSteps.map((s) => (
                  <AgentStepCard key={s.id} step={s} live />
                ))}
                <button
                  type="button"
                  onClick={() => abort.current?.abort()}
                  className="btn btn-line w-fit gap-1.5 text-[0.8125rem]"
                >
                  <IconStop size={14} />
                  Stop
                </button>
              </div>
            )}
          </div>
        )}
        {(notice || error) && (
          <div className="mx-auto mt-3 grid max-w-2xl gap-2">
            {notice && (
              <p className="flex items-start gap-2 rounded-xl bg-lamp-pale px-3 py-2 text-[0.8125rem]">
                <IconWarning size={15} className="mt-0.5 shrink-0" />
                <span>{notice}</span>
              </p>
            )}
            {error && (
              <div className="flex items-start gap-2 rounded-xl bg-danger-pale px-3 py-2.5 text-[0.875rem] text-danger">
                <IconWarning size={16} className="mt-0.5 shrink-0" />
                <span className="min-w-0 flex-1 break-words">{error}</span>
                <button
                  type="button"
                  className="shrink-0 rounded-lg px-2 py-1 font-semibold underline underline-offset-2"
                  onClick={() => void send(draft)}
                  disabled={!draft.trim()}
                >
                  Retry
                </button>
              </div>
            )}
          </div>
        )}
      </div>

      <form
        className="border-t border-line bg-card px-3 py-2.5 pb-[max(0.625rem,env(safe-area-inset-bottom))]"
        onSubmit={(e) => {
          e.preventDefault();
          void send(draft);
        }}
      >
        {engine?.state === "loading" && (
          <div className="mx-auto mb-2 max-w-2xl">
            <Progress value={engine.progress > 0 ? engine.progress : null} label="Loading the model" />
            <p className="mt-1 text-[0.75rem] text-soft">
              {engine.progress > 0 ? `Loading the model… ${Math.round(engine.progress * 100)}%` : "Loading the model…"}
            </p>
          </div>
        )}
        {attachment && (
          <div className="mx-auto mb-2 flex max-w-2xl items-center gap-2 rounded-xl border border-line bg-sheet p-2">
            <img src={attachment.dataUrl} alt="" className="size-12 shrink-0 rounded-lg object-cover" />
            <span className="min-w-0 flex-1 truncate text-[0.8125rem] text-soft">
              {attachment.name}
              {model && model.kind !== "vision" && (
                <span className="block text-danger">{model.name} can't see pictures — pick a vision model.</span>
              )}
            </span>
            <button type="button" className="icon-btn shrink-0" aria-label="Remove the picture" onClick={() => setAttachment(null)}>
              <IconX size={15} />
            </button>
          </div>
        )}
        <div className="mx-auto flex max-w-2xl items-end gap-2">
          <input
            ref={fileInput}
            type="file"
            accept="image/*"
            className="hidden"
            onChange={async (e) => {
              const file = e.target.files?.[0];
              e.target.value = "";
              if (!file) return;
              try {
                // A picture switches the model to the best vision model for
                // this phone first, because the picture is then resized for the
                // model that will actually look at it.
                let current = model;
                let missing = "";
                if (!current || current.kind !== "vision") {
                  const pick = suggestModel(findRole("vision"), deviceProfile());
                  if (pick && pick.verdict !== "weak") {
                    await saveModelId(pick.model.id);
                    setModel(pick.model);
                    current = pick.model;
                  } else {
                    missing = "No vision model fits this phone. SmolVLM 500M needs about 700 MB of memory.";
                  }
                }
                const prepared = await prepareImage(file, imageSideFor(current));
                setAttachment(prepared);
                setError(missing);
              } catch (err) {
                setError(err instanceof Error ? err.message : "That picture could not be read.");
              }
            }}
          />
          <Button
            variant="line"
            type="button"
            className="min-h-12 px-3"
            aria-label="Attach a picture"
            disabled={busy}
            onClick={() => fileInput.current?.click()}
          >
            <IconImage size={18} />
          </Button>
          <textarea
            ref={area}
            aria-label="Message"
            rows={1}
            value={draft}
            onChange={(e) => {
              setDraft(e.target.value);
              const el = e.currentTarget;
              el.style.height = "auto";
              el.style.height = `${Math.min(el.scrollHeight, 160)}px`;
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault();
                void send(draft);
              }
            }}
            placeholder={
              attachment
                ? "Ask about this picture"
                : agentMode
                  ? "Ask the agent to do something"
                  : model
                    ? "Write a message"
                    : "Download a model first"
            }
            className="field max-h-40 min-h-12 flex-1 resize-none py-3 text-[16px]"
          />
          {streaming ? (
            <Button variant="line" className="min-h-12 px-4" onClick={() => abort.current?.abort()}>
              <IconStop size={16} />
              Stop
            </Button>
          ) : (
            <Button
              variant="accent"
              type="submit"
              className="min-h-12 px-5"
              disabled={!draft.trim() || !ready || busy}
            >
              {busy ? <Spinner size={16} /> : <IconSend size={17} />}
              Send
            </Button>
          )}
        </div>
        <p className="mx-auto mt-1.5 flex max-w-2xl items-center justify-between text-[0.6875rem] text-faint">
          <span>{draft.length ? `${draft.length} characters` : "Enter sends · Shift+Enter adds a line"}</span>
          {model && <span className="font-mono">{model.id}</span>}
        </p>
      </form>

      {roleOpen && (
        <Sheet
          title="What is this for?"
          subtitle="Each job changes how the model answers, and which model suits it best."
          onClose={() => setRoleOpen(false)}
        >
          <div className="grid gap-2">
            {[findRole("auto"), ...PICKABLE_ROLES].map((r) => {
              const best = r.id === "auto" ? null : suggestModel(r, deviceProfile());
              return (
                <button
                  key={r.id}
                  type="button"
                  onClick={() => void chooseRole(r.id)}
                  className="panel grid gap-1 px-3 py-2.5 text-left"
                  style={{ borderColor: role === r.id ? "var(--ink)" : undefined }}
                >
                  <span className="flex items-center gap-2">
                    <span className="text-[0.9375rem] font-semibold">{r.name}</span>
                    {role === r.id && <span className="badge badge-ok">In use</span>}
                  </span>
                  <span className="text-[0.8125rem] text-soft">{r.about}</span>
                  {best && (
                    <span className="text-[0.75rem] text-faint">
                      Best here: {best.model.name}
                      {best.verdict === "weak" ? " (weak match on this phone)" : ""}
                    </span>
                  )}
                </button>
              );
            })}
          </div>
        </Sheet>
      )}

      {picker && (
        <Sheet
          title="Model"
          subtitle="Tap one to use it. Everything runs on this phone."
          onClose={() => setPicker(false)}
        >
          <ModelList
            chosen={model?.id ?? null}
            onChoose={async (id) => {
              await saveModelId(id);
              setModel(resolveModel(id, await loadCustomModels()));
              setPicker(false);
            }}
            onManage={() => {
              setPicker(false);
              onNeedModel();
            }}
          />
        </Sheet>
      )}

      <Confirm
        open={confirmClear}
        title="Start a new chat?"
        body="This conversation is removed from the phone. Remembered facts stay."
        action="New chat"
        onCancel={() => setConfirmClear(false)}
        onConfirm={() => {
          setMessages([]);
          setConfirmClear(false);
        }}
      />
    </div>
  );
}

/** A picture the person chose: kept as base64 and a data URL for the bubble. */
type Attachment = {
  /** The picture as PNG bytes, for the model. */
  png: Uint8Array;
  width: number;
  height: number;
  /** JPEG for the chat bubble and the saved history. */
  dataUrl: string;
  name: string;
};

/**
 * How large a picture should be for a model.
 *
 * The limit is driven by the model, not by the phone's camera: SmolVLM splits
 * the picture into 512 px tiles and adds a global 384 px thumbnail, so sending
 * more than 1024 px just makes the encoder do more work for detail the model
 * cannot use. Qwen2.5-VL rescales to fit inside `maxPixels = 1280 × 28 × 28`
 * itself, so 1024 px is also under its ceiling. Whole multiplications of 512
 * keep SmolVLM's tiles filled.
 */
function imageSideFor(model: ModelInfo | null): number {
  return model?.kind === "vision" ? 1024 : 512;
}

/**
 * Downscales and normalises a chosen picture.
 *
 * A phone camera photo is 3–8 MB and 4000 px wide. Shrinking it to a size the
 * model can use means the encoder does not chew through millions of pixels on a
 * phone processor, and the PNG bytes go to the model directly so the worker
 * never has to decode an image. The JPEG is only what the chat shows.
 */
async function prepareImage(file: File, maxSide: number): Promise<Attachment> {
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, maxSide / Math.max(bitmap.width, bitmap.height));
  const width = Math.max(1, Math.round(bitmap.width * scale));
  const height = Math.max(1, Math.round(bitmap.height * scale));
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("This phone could not read the picture.");
  // Three-channel models: fill with white so a transparent PNG does not turn
  // into black pixels when it is drawn down.
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(0, 0, width, height);
  ctx.drawImage(bitmap, 0, 0, width, height);
  bitmap.close?.();
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/png"));
  if (!blob) throw new Error("This phone could not read the picture.");
  return {
    png: new Uint8Array(await blob.arrayBuffer()),
    width,
    height,
    dataUrl: canvas.toDataURL("image/jpeg", 0.85),
    name: file.name || "picture",
  };
}

function AgentStepCard({ step, live }: { step: AgentStep; live?: boolean }) {
  return (
    <div className="panel grid gap-2 px-3 py-2.5">
      {step.thought.trim() && <p className="whitespace-pre-wrap break-words text-[0.8125rem] text-soft">{step.thought}</p>}
      {step.call && (
        <code className="block overflow-x-auto rounded-lg bg-desk px-2 py-1.5 text-[0.75rem]">
          {step.call.command} {step.call.args.join(" ")}
        </code>
      )}
      {step.result !== undefined && (
        <pre
          className={`overflow-x-auto whitespace-pre-wrap break-words rounded-lg px-2 py-1.5 text-[0.75rem] ${
            step.ok ? "bg-desk" : "bg-danger-pale text-danger"
          }`}
        >
          {step.result}
        </pre>
      )}
      {live && !step.result && (
        <span className="flex items-center gap-1.5 text-[0.75rem] text-soft">
          <IconRefresh size={12} className="animate-spin" />
          working…
        </span>
      )}
    </div>
  );
}

function Bubble({ message }: { message: ChatMessage }) {
  const [showThinking, setShowThinking] = useState(false);
  const parts = message.role === "assistant" ? splitThinking(message.content) : { thinking: "", answer: message.content, thinkingNow: false };

  if (message.role === "user") {
    return (
      <div className="ml-auto flex max-w-[85%] flex-col items-end gap-1">
        {message.image && (
          <img
            src={message.image}
            alt=""
            className="max-h-48 max-w-[70%] rounded-xl border border-line object-contain"
          />
        )}
        <div className="bubble-user px-4 py-2.5 text-[0.9375rem] break-words whitespace-pre-wrap">{message.content}</div>
        <span className="px-1 text-[0.6875rem] text-faint">{clock(message.at)}</span>
      </div>
    );
  }

  return (
    <div className="group flex max-w-[94%] flex-col gap-1">
      <div className="bubble-bot px-4 py-3">
        {parts.thinking && (
          <div className="mb-2">
            <button
              type="button"
              onClick={() => setShowThinking((v) => !v)}
              className="flex items-center gap-1 text-[0.75rem] font-semibold text-soft"
            >
              <IconChevronRight size={13} className={showThinking ? "rotate-90 transition-transform" : "transition-transform"} />
              {parts.thinkingNow ? "Thinking…" : "Thought for a moment"}
            </button>
            {showThinking && (
              <p className="mt-1.5 border-l-2 border-line-strong pl-2.5 text-[0.8125rem] whitespace-pre-wrap text-soft">
                {parts.thinking}
              </p>
            )}
          </div>
        )}
        <Markdown text={parts.answer} className="text-[0.9375rem]" />
      </div>
      <div className="flex items-center gap-2 px-1 text-[0.6875rem] text-faint">
        <span>{clock(message.at)}</span>
        {message.agent && <span className="badge badge-ok">Agent</span>}
        {message.model && <span>· {message.model}</span>}
        {message.speed ? <span>· {speed(message.speed)}</span> : null}
        {message.firstTokenMs ? <span>· first word {duration(message.firstTokenMs)}</span> : null}
        {message.stopped && <span className="text-danger">· stopped</span>}
        <span className="ml-auto flex">
          <CopyButton text={message.content} small />
        </span>
      </div>
    </div>
  );
}

function StreamingBubble({
  state,
  preparing = false,
}: {
  state: { text: string; tokens: number; started: number };
  preparing?: boolean;
}) {
  const parts = splitThinking(state.text);
  const elapsed = (performance.now() - state.started) / 1000;
  return (
    <div className="flex max-w-[94%] flex-col gap-1">
      <div className="bubble-bot px-4 py-3">
        {parts.thinkingNow && (
          <p className="mb-2 flex items-center gap-1.5 text-[0.75rem] font-semibold text-soft">
            <span className="inline-block size-1.5 animate-pulse rounded-full bg-lamp" />
            Thinking…
          </p>
        )}
        {parts.answer ? (
          <Markdown text={parts.answer} className="caret text-[0.9375rem]" />
        ) : (
          <span className="text-[0.9375rem] text-soft">
            {parts.thinkingNow ? "" : preparing ? "Preparing the model… your message will be answered when it is ready." : "Working on it…"}
          </span>
        )}
      </div>
      <p className="px-1 text-[0.6875rem] text-faint" role="status">
        {state.tokens > 1 ? `${speed(state.tokens / Math.max(elapsed, 0.2))} · ${state.tokens} tokens` : "starting…"}
      </p>
    </div>
  );
}

function ModelList({
  chosen,
  onChoose,
  onManage,
}: {
  chosen: string | null;
  onChoose(id: string): void;
  onManage(): void;
}) {
  // Only what is actually on this phone is selectable. Before, every model in
  // the catalog was listed, and tapping one that had not been downloaded looked
  // like it did nothing: the picker closed and the same model stayed in the
  // header. A model that is not here says so and points at the Models screen.
  const [have, setHave] = useState<string[]>([]);
  useEffect(() => {
    const keys: string[] = JSON.parse(localStorage.getItem("downloaded-models") ?? "[]");
    setHave(keys.map((k) => k.replace(/:(q4|q8|fp16|fp32)$/, "")));
  }, []);

  const downloaded = MODELS.filter((m) => have.includes(m.id));
  const others = MODELS.filter((m) => !have.includes(m.id));

  return (
    <div className="grid gap-2">
      {downloaded.length === 0 && (
        <p className="panel px-3 py-2.5 text-[0.8125rem] text-soft">
          No model is on this phone yet. Open the Models screen and download one — it needs a connection once.
        </p>
      )}
      {downloaded.map((m) => (
        <button
          key={m.id}
          type="button"
          onClick={() => onChoose(m.id)}
          className="panel flex items-center gap-3 px-3 py-3 text-left"
          style={{ borderColor: chosen === m.id ? "var(--ink)" : undefined }}
        >
          <span className="min-w-0 flex-1">
            <span className="block truncate text-[0.9375rem] font-semibold">{m.name}</span>
            <span className="block truncate text-[0.8125rem] text-soft">{m.note}</span>
          </span>
          {chosen === m.id && <span className="badge badge-ok">In use</span>}
        </button>
      ))}
      {others.length > 0 && (
        <>
          <p className="mt-1 text-[0.75rem] font-bold tracking-wide text-faint uppercase">Not on this phone</p>
          {others.slice(0, 6).map((m) => (
            <button
              key={m.id}
              type="button"
              onClick={onManage}
              className="panel flex items-center gap-3 px-3 py-2.5 text-left opacity-70"
              title={`${m.name} is not downloaded. Open the Models screen to download it.`}
            >
              <span className="min-w-0 flex-1">
                <span className="block truncate text-[0.875rem] font-medium">{m.name}</span>
                <span className="block truncate text-[0.75rem] text-faint">Download it on the Models screen</span>
              </span>
            </button>
          ))}
        </>
      )}
      <Button variant="line" block onClick={onManage} className="mt-1">
        <IconRefresh size={16} />
        Download or manage models
      </Button>
    </div>
  );
}
