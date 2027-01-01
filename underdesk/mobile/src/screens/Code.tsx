import { useEffect, useRef, useState } from "react";
import { modelFit, resolveModel, type ModelInfo } from "../lib/catalog";
import { deviceProfile } from "../lib/engine";
import { runAgent, type AgentStep } from "../lib/agent";
import { loadCustomModels, loadModelId, saveModelId } from "../lib/store";
import { Button, IconButton, Sheet } from "../components/ui";
import {
  IconBrain,
  IconChevronDown,
  IconPlay,
  IconRefresh,
  IconStop,
  IconTerminal,
  IconWarning,
} from "../components/icons";

const SUGGESTIONS = [
  "Write a Python script that counts the words in notes/notes.txt and save it as wordcount.py",
  "Make a folder called project and put a hello.js file in it",
  "Create a README.md that explains this app's folders",
];

/** A finished task, shown above the input like a chat turn. */
type Run = { id: string; task: string; steps: AgentStep[]; message: string; error?: boolean };

export function Code({ onNeedModel }: { onNeedModel(): void }) {
  const [model, setModel] = useState<ModelInfo | null>(null);
  const [task, setTask] = useState("");
  const [running, setRunning] = useState(false);
  const [steps, setSteps] = useState<AgentStep[]>([]);
  const [history, setHistory] = useState<Run[]>([]);
  const [message, setMessage] = useState("");
  const [picker, setPicker] = useState(false);
  const abort = useRef<AbortController | null>(null);
  const list = useRef<HTMLDivElement>(null);

  useEffect(() => {
    void (async () => setModel(resolveModel(await loadModelId(), await loadCustomModels())))();
  }, []);

  useEffect(() => {
    const el = list.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [steps, history]);

  async function choose(id: string) {
    const next = resolveModel(id, await loadCustomModels());
    setModel(next);
    setPicker(false);
    if (next) await saveModelId(next.id);
  }

  async function start(text: string) {
    const value = text.trim();
    if (!value || running) return;
    if (!model) {
      setMessage("Choose a model first. A code model such as Qwen2.5-Coder works best here.");
      return onNeedModel();
    }
    const have: string[] = JSON.parse(localStorage.getItem("downloaded-models") ?? "[]");
    if (!have.some((k) => k.startsWith(`${model.id}:`))) {
      setMessage(`${model.name} isn't on this phone yet. Download it on the Models screen first.`);
      return onNeedModel();
    }

    setMessage("");
    setTask("");
    setRunning(true);
    const id = crypto.randomUUID();
    const local: AgentStep[] = [];
    setSteps([]);
    const controller = new AbortController();
    abort.current = controller;

    await runAgent({
      model,
      task: value,
      // A phone CPU writes slowly, so the loop stays short. Each step is one
      // tool call plus one reply.
      maxSteps: 6,
      // The Code tab is for code, whatever role the Chat side is set to.
      role: "code",
      signal: controller.signal,
      onEvent: (event) => {
        if (event.type === "step") {
          local.push(event.step);
          setSteps([...local]);
        } else if (event.type === "token") {
          const step = local.find((s) => s.id === event.id);
          if (step) {
            step.thought += event.text;
            setSteps([...local]);
          }
        } else if (event.type === "result") {
          const step = local.find((s) => s.id === event.id);
          if (step) {
            step.result = event.output;
            step.ok = event.ok;
            setSteps([...local]);
          }
        } else if (event.type === "finished") {
          setHistory((h) => [{ id, task: value, steps: [...local], message: event.message }, ...h]);
          setSteps([]);
        } else if (event.type === "error") {
          setHistory((h) => [{ id, task: value, steps: [...local], message: event.message, error: true }, ...h]);
          setSteps([]);
        }
      },
    });

    abort.current = null;
    setRunning(false);
  }

  function stop() {
    abort.current?.abort();
  }

  const fit = model ? modelFit(model, deviceProfile()) : null;

  return (
    <div className="flex h-full min-h-0 flex-col">
      <header className="flex items-center gap-2 border-b border-line bg-card/80 px-3 py-2 backdrop-blur">
        <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-lamp-pale text-ink">
          <IconTerminal size={17} />
        </span>
        <div className="min-w-0 flex-1">
          <p className="truncate text-[0.9375rem] font-semibold">Code agent</p>
          <p className="truncate text-[0.75rem] text-soft">Writes files and runs commands in the app folder</p>
        </div>
        <button
          type="button"
          onClick={() => setPicker(true)}
          className="flex min-w-0 items-center gap-1.5 rounded-xl px-2 py-1.5 text-left text-[0.8125rem] hover:bg-sheet"
        >
          <span className="truncate">{model ? model.name : "No model"}</span>
          <IconChevronDown size={15} className="shrink-0 text-faint" />
        </button>
      </header>

      <div ref={list} className="min-h-0 flex-1 overflow-y-auto px-3 py-4">
        {history.length === 0 && steps.length === 0 ? (
          <div className="grid gap-4 pt-4">
            <div className="grid gap-1.5">
              <h2 className="text-2xl font-bold">Give the agent a job</h2>
              <p className="text-[0.9375rem] text-soft">
                It writes files and runs commands, then tells you what it did. Everything stays inside the app's own folder.
              </p>
            </div>
            {model && fit && (
              <p className="flex items-start gap-1.5 text-[0.8125rem] text-soft">
                <IconWarning size={14} className="mt-0.5 shrink-0 text-lamp" />
                {fit.fit === "too-large"
                  ? `${model.name} is a tight fit on this phone. Try a smaller model or 4-bit weights.`
                  : `${model.name} can run here. Small models follow the one-action format best.`}
              </p>
            )}
            <div className="grid gap-2">
              {SUGGESTIONS.map((s) => (
                <button
                  key={s}
                  type="button"
                  onClick={() => void start(s)}
                  className="panel flex items-center justify-between gap-2 px-3.5 py-3 text-left text-[0.875rem] transition-colors hover:border-ink"
                >
                  <span className="min-w-0">{s}</span>
                  <IconPlay size={15} className="shrink-0 text-faint" />
                </button>
              ))}
            </div>
          </div>
        ) : (
          <div className="mx-auto grid max-w-2xl gap-4">
            {history.map((run) => (
              <article key={run.id} className="grid gap-2">
                <p className="text-[0.9375rem] font-semibold">{run.task}</p>
                {run.steps.map((s) => (
                  <StepCard key={s.id} step={s} />
                ))}
                <p
                  className={`rounded-xl px-3 py-2 text-[0.875rem] ${
                    run.error ? "bg-danger-pale text-danger" : "bg-lamp-pale"
                  }`}
                >
                  {run.message}
                </p>
              </article>
            ))}
            {running && (
              <div className="grid gap-2">
                <p className="text-[0.9375rem] font-semibold">Working…</p>
                {steps.map((s) => (
                  <StepCard key={s.id} step={s} live />
                ))}
                <button
                  type="button"
                  onClick={stop}
                  className="btn btn-line w-fit gap-1.5 text-[0.8125rem]"
                >
                  <IconStop size={14} />
                  Stop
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
          void start(task);
        }}
      >
        {message && (
          <p className="mx-auto mb-2 max-w-2xl rounded-xl bg-danger-pale px-3 py-2 text-[0.8125rem] text-danger">{message}</p>
        )}
        <div className="mx-auto flex max-w-2xl items-end gap-2">
          <textarea
            aria-label="Task for the agent"
            rows={1}
            value={task}
            onChange={(e) => setTask(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                void start(task);
              }
            }}
            placeholder="What should it build?"
            className="field min-h-11 max-h-32 flex-1 resize-none py-2.5 text-[16px]"
          />
          <IconButton label="Run the agent" disabled={running || !task.trim()} onClick={() => void start(task)}>
            {running ? <IconStop size={19} /> : <IconPlay size={19} />}
          </IconButton>
        </div>
      </form>

      {picker && (
      <Sheet title="Choose a model" onClose={() => setPicker(false)}>
        <div className="grid gap-2">
          <p className="text-[0.8125rem] text-soft">
            Qwen2.5-Coder models follow instructions best. Anything already downloaded can be used.
          </p>
          <div className="grid gap-1.5">
            {(JSON.parse(localStorage.getItem("downloaded-models") ?? "[]") as string[]).length === 0 && (
              <p className="text-[0.8125rem] text-soft">Nothing downloaded yet. Open the Models screen to download one.</p>
            )}
            <ModelList onPick={(id) => void choose(id)} />
          </div>
        </div>
      </Sheet>
      )}
    </div>
  );
}

function StepCard({ step, live }: { step: AgentStep; live?: boolean }) {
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

function ModelList({ onPick }: { onPick: (id: string) => void }) {
  const [ids, setIds] = useState<string[]>([]);
  useEffect(() => {
    void (async () => {
      // Download keys are `${model.id}:${dtype}`. A model added by hand has an id
      // that itself starts with "custom:", so the dtype is stripped from the end
      // rather than splitting on the first colon.
      const have: string[] = JSON.parse(localStorage.getItem("downloaded-models") ?? "[]");
      const repos = await loadCustomModels();
      const ids = have.map((k) => k.replace(/:(q4|q8|fp16|fp32)$/, "")).filter((id) => resolveModel(id, repos));
      setIds([...new Set(ids)]);
    })();
  }, []);
  return (
    <div className="grid gap-1.5">
      {ids.map((id) => {
        const m = resolveModel(id);
        if (!m) return null;
        return (
          <button key={id} type="button" onClick={() => onPick(id)} className="panel flex items-center gap-2 px-3 py-2 text-left">
            <IconBrain size={15} className="text-faint" />
            <span className="min-w-0 flex-1 truncate text-[0.875rem]">{m.name}</span>
          </button>
        );
      })}
    </div>
  );
}
