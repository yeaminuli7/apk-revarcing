"use client";

import { useRouter } from "next/navigation";
import { useRef, useState, type FormEvent } from "react";
import type { Benchmark, EngineSettings } from "@/db/schema";
import { useEngine } from "@/components/engine-context";
import { NoModelsYet } from "@/components/models-view";
import { ConfirmButton, ErrorNote, PageHead } from "@/components/ui";
import { api, messageOf, readLines, request } from "@/lib/client";
import { bytes } from "@/lib/format";

type Result = Benchmark["results"][number];
type TuneEvent =
  | { type: "step"; planned: number[]; result?: Result }
  | { type: "done"; result: Benchmark | null }
  | { type: "error"; error: string };

export function EngineSection({
  settings,
  models,
  benchmark,
}: {
  settings: EngineSettings;
  models: { id: string; name: string }[];
  benchmark: Benchmark | null;
}) {
  const router = useRouter();
  const { status } = useEngine();
  const [form, setForm] = useState(settings);
  const [error, setError] = useState("");

  async function save(patch: Partial<EngineSettings>) {
    const before = form;
    setForm({ ...form, ...patch });
    setError("");
    try {
      await api("PATCH", "/api/engine/settings", patch);
    } catch (e) {
      setForm(before);
      setError(messageOf(e));
    }
  }

  return (
    <>
      <SpeedTest
        models={models}
        latest={benchmark}
        onBest={(threads) => {
          setForm((f) => ({ ...f, threads }));
          router.refresh();
        }}
      />
      <section className="grid gap-5">
        <div>
          <h2 className="text-xl font-bold">Engine</h2>
          <p className="mt-1 text-soft">
            {status.cpu.name}, {status.cpu.threads} threads, {bytes(status.memory.total)} of memory. Changes are saved
            at once, shared by all accounts, and used from the next reply.
          </p>
        </div>
        <ErrorNote>{error}</ErrorNote>
        <div className="grid gap-6 sm:grid-cols-2">
          <label className="grid content-start gap-1.5 font-medium">
            Processor threads
            <select
              className="field font-normal"
              value={form.threads}
              onChange={(e) => save({ threads: Number(e.target.value) })}
            >
              <option value={0}>Choose for me</option>
              {Array.from({ length: status.cpu.threads }, (_, i) => i + 1).map((n) => (
                <option key={n} value={n}>
                  {n}
                </option>
              ))}
            </select>
            <span className="text-sm font-normal text-soft">
              The speed test sets this. Use fewer to keep the computer free for other work.
            </span>
          </label>
          <label className="grid content-start gap-1.5 font-medium">
            Conversation length
            <select
              className="field font-normal"
              value={form.contextSize}
              onChange={(e) => save({ contextSize: Number(e.target.value) })}
            >
              {[...new Set([2048, 4096, 8192, 16384, 32768, form.contextSize])]
                .sort((a, b) => a - b)
                .map((n) => (
                  <option key={n} value={n}>
                    {n.toLocaleString("en")} tokens, about {(Math.round((n * 0.75) / 100) * 100).toLocaleString("en")} words
                  </option>
                ))}
            </select>
            <span className="text-sm font-normal text-soft">
              How much of a chat the model sees word for word. More takes more memory. Older parts are searched instead.
            </span>
          </label>
          <label className="grid content-start gap-1.5 font-medium">
            Free the memory after
            <select
              className="field font-normal"
              value={form.keepAliveMinutes}
              onChange={(e) => save({ keepAliveMinutes: Number(e.target.value) })}
            >
              {[...new Set([2, 10, 30, 60, form.keepAliveMinutes])]
                .filter((n) => n > 0)
                .sort((a, b) => a - b)
                .map((n) => (
                  <option key={n} value={n}>
                    {n} minutes unused
                  </option>
                ))}
              <option value={0}>Never, keep it loaded</option>
            </select>
          </label>
          <label className="flex content-start gap-3 sm:pt-7">
            <input
              type="checkbox"
              className="check"
              checked={form.useGpu}
              onChange={(e) => save({ useGpu: e.target.checked })}
            />
            <span>
              <span className="font-medium">Use the graphics card</span>
              <span className="block text-sm text-soft">
                Faster with a real graphics card. Built-in graphics are often slower than the processor.
              </span>
            </span>
          </label>
        </div>
      </section>
    </>
  );
}

function SpeedTest({
  models,
  latest,
  onBest,
}: {
  models: { id: string; name: string }[];
  latest: Benchmark | null;
  onBest: (threads: number) => void;
}) {
  const engine = useEngine();
  const [modelId, setModelId] = useState(models[0]?.id ?? "");
  const [planned, setPlanned] = useState<number[]>([]);
  const [results, setResults] = useState<Result[]>([]);
  const [finished, setFinished] = useState<Benchmark | null>(latest);
  const [running, setRunning] = useState(false);
  const [error, setError] = useState("");
  const abort = useRef<AbortController | null>(null);

  async function run() {
    abort.current = new AbortController();
    setRunning(true);
    setError("");
    setResults([]);
    setPlanned([]);
    setTimeout(engine.refresh, 300);
    try {
      const res = await request("POST", "/api/engine/tune", { modelId }, abort.current.signal);
      await readLines<TuneEvent>(res, (event) => {
        if (event.type === "step") {
          setPlanned(event.planned);
          const { result } = event;
          if (result) setResults((list) => [...list, result]);
        } else if (event.type === "done" && event.result) {
          setFinished(event.result);
          onBest(event.result.bestThreads);
        } else if (event.type === "error") setError(event.error);
      });
    } catch (e) {
      if (!abort.current.signal.aborted) setError(messageOf(e));
    }
    setRunning(false);
    void engine.refresh();
  }

  const shown = running ? results : (finished?.results ?? []);
  const rows = running && planned.length ? planned : shown.map((r) => r.threads);
  const top = Math.max(1, ...shown.map((r) => r.writeTps));

  return (
    <section className="grid gap-5">
      <div>
        <h2 className="text-xl font-bold">Speed test</h2>
        <p className="mt-1 max-w-[62ch] text-soft">
          Runs a model with different numbers of processor threads and keeps the fastest. More isn&rsquo;t always better,
          and every computer differs.
        </p>
      </div>
      {models.length === 0 ? (
        <NoModelsYet>You need a model to test with.</NoModelsYet>
      ) : (
        <div className="flex flex-wrap items-end gap-3">
          <label className="grid min-w-0 flex-[0_1_18rem] gap-1.5 font-medium">
            Model
            <select
              className="field font-normal"
              value={modelId}
              disabled={running}
              onChange={(e) => setModelId(e.target.value)}
            >
              {models.map((m) => (
                <option key={m.id} value={m.id}>
                  {m.name}
                </option>
              ))}
            </select>
          </label>
          {running ? (
            <button type="button" className="btn btn-line min-h-11" onClick={() => abort.current?.abort()}>
              Stop
            </button>
          ) : (
            <button type="button" className="btn btn-main min-h-11" onClick={run}>
              Run the test
            </button>
          )}
        </div>
      )}
      <ErrorNote>{error}</ErrorNote>
      {running && planned.length === 0 && (
        <p role="status" className="text-soft">
          Getting the model ready
        </p>
      )}
      {rows.length > 0 && (
        <div className="grid gap-3">
          <ul className="grid gap-2">
            {rows.map((threads) => {
              const result = shown.find((r) => r.threads === threads);
              const best = !running && threads === finished?.bestThreads;
              return (
                <li key={threads} className="grid grid-cols-[5.5rem_1fr_8.5rem] items-center gap-3 sm:gap-4">
                  <span className={best ? "font-semibold" : ""}>
                    {threads} {threads === 1 ? "thread" : "threads"}
                  </span>
                  <span className="h-5 overflow-hidden rounded-[3px] bg-desk" aria-hidden="true">
                    <span
                      className={`block h-full rounded-[3px] transition-[width] duration-500 ${best || running ? "bg-lamp" : "bg-steel"}`}
                      style={{ width: result ? `${(result.writeTps / top) * 100}%` : 0 }}
                    />
                  </span>
                  <span className={`text-[0.9375rem] ${best ? "font-semibold" : "text-soft"}`}>
                    {result ? `${result.writeTps.toFixed(1)} tokens/s` : running ? "waiting" : ""}
                  </span>
                </li>
              );
            })}
          </ul>
          {!running && finished && (
            <p className="text-[0.9375rem] text-soft">
              {finished.modelName} on {new Date(finished.createdAt).toLocaleDateString("en", { day: "numeric", month: "long" })}
              . {finished.bestThreads} {finished.bestThreads === 1 ? "thread was" : "threads were"} fastest and{" "}
              {finished.bestThreads === 1 ? "is" : "are"} now used.
            </p>
          )}
        </div>
      )}
    </section>
  );
}

export function AccountSection({ name, email }: { name: string; email: string }) {
  const router = useRouter();
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const password = useRef("");

  async function submit(event: FormEvent<HTMLFormElement>, done: string) {
    event.preventDefault();
    const form = event.currentTarget;
    setNotice("");
    setError("");
    try {
      await api("PATCH", "/api/me", Object.fromEntries(new FormData(form)));
      setNotice(done);
      if (form.elements.namedItem("newPassword")) form.reset();
      router.refresh();
    } catch (e) {
      setError(messageOf(e));
    }
  }

  return (
    <section className="grid gap-5">
      <div>
        <h2 className="text-xl font-bold">Your account</h2>
        <p className="mt-1 break-words text-soft">{email}</p>
      </div>
      <ErrorNote>{error}</ErrorNote>
      {notice && (
        <p role="status" className="rounded-md bg-lamp-pale px-3 py-2">
          {notice}
        </p>
      )}
      <form className="flex flex-wrap items-end gap-3" onSubmit={(e) => submit(e, "Name changed.")}>
        <label className="grid min-w-0 flex-[0_1_18rem] gap-1.5 font-medium">
          Name
          <input name="name" defaultValue={name} autoComplete="name" className="field font-normal" />
        </label>
        <button className="btn btn-line min-h-11">Save name</button>
      </form>
      <form
        className="flex flex-wrap items-end gap-3"
        onSubmit={(e) => submit(e, "Password changed. Other browsers and terminals were signed out.")}
      >
        <input type="text" name="username" autoComplete="username" defaultValue={email} hidden readOnly />
        <label className="grid min-w-0 flex-[1_1_12rem] gap-1.5 font-medium">
          Current password
          <input name="currentPassword" type="password" autoComplete="current-password" className="field font-normal" />
        </label>
        <label className="grid min-w-0 flex-[1_1_12rem] gap-1.5 font-medium">
          New password
          <input name="newPassword" type="password" autoComplete="new-password" className="field font-normal" />
        </label>
        <button className="btn btn-line min-h-11">Change password</button>
      </form>
      <div>
        <ConfirmButton
          label="Delete account"
          title="Delete your account?"
          body="Your chats, assistants and memories are removed for good. Downloaded models stay for other accounts."
          action="Delete everything"
          onConfirm={async () => {
            await api("DELETE", "/api/me", { password: password.current });
            router.replace("/sign-in");
            router.refresh();
          }}
        >
          <label className="grid gap-1.5 font-medium">
            Your password
            <input
              type="password"
              autoComplete="current-password"
              className="field font-normal"
              onChange={(e) => {
                password.current = e.target.value;
              }}
            />
          </label>
        </ConfirmButton>
      </div>
    </section>
  );
}
