import { useEffect, useMemo, useState } from "react";
import { AsrPacks } from "../components/AsrPacks";
import {
  KIND_LABEL,
  MODELS,
  customModel,
  isRepoId,
  recommended,
  sizeMb,
  type Kind,
  type ModelInfo,
} from "../lib/catalog";
import {
  CAPABILITY_HINT,
  CAPABILITY_LABEL,
  PICKABLE_ROLES,
  type CapabilityId,
} from "../lib/capabilities";
import { needsFp16, phoneDtypes, phoneFit, rolesFor, suggest, usableMb } from "../lib/recommend";
import { TIER_LABEL, detect, heapUsedMb, type Dtype, type Fit, type Profile } from "../lib/device";
import { applySettings, cancelDownload, load, modelState, unloadAll } from "../lib/engine";
import {
  loadCustomModels,
  loadModelId,
  loadNotes,
  loadSettings,
  saveCustomModels,
  saveModelId,
  saveNotes,
  saveSettings,
  type Settings,
} from "../lib/store";
import { megabytes } from "../lib/format";
import { Button, Confirm, FitBar, Progress, Segmented, Sheet, Spinner } from "../components/ui";
import {
  IconBolt,
  IconChevronDown,
  IconChip,
  IconDownload,
  IconPlus,
  IconSparkle,
  IconTrash,
  IconWarning,
  IconX,
} from "../components/icons";

type Phase = "idle" | "downloading" | "ready" | "error";
type Status = { phase: Phase; progress: number; error?: string; file?: string; loading?: boolean };

const DOWNLOADED = "downloaded-models";
const DTYPE_OPTIONS: { value: Dtype; label: string }[] = [
  { value: "q4", label: "4-bit" },
  { value: "q8", label: "8-bit" },
  { value: "fp16", label: "Half" },
  { value: "fp32", label: "Full" },
];

type Filter = { value: string; label: string };

/** Filters are built from what the catalog actually contains. */
function filtersFor(models: ModelInfo[]): Filter[] {
  const kinds = [...new Set(models.map((m) => m.kind))];
  const out: Filter[] = [{ value: "all", label: "All" }, { value: "fits", label: "Fits my phone" }];
  for (const kind of kinds) out.push({ value: kind, label: KIND_LABEL[kind] });
  out.push({ value: "uncensored", label: "Uncensored" });
  out.push({ value: "code", label: "Code" });
  return out.filter((f, i, all) => all.findIndex((x) => x.value === f.value) === i);
}

export function Models() {
  const [chosen, setChosen] = useState<string | null>(null);
  const [status, setStatus] = useState<Record<string, Status>>({});
  const [have, setHave] = useState<Set<string>>(new Set());
  /**
   * How much of a half-finished download is on the phone, per model key.
   * Asked from the worker (which reads the cache) when the screen opens, so a
   * download that was interrupted last week shows its progress here instead of
   * looking like it never happened.
   */
  const [partial, setPartial] = useState<Record<string, number>>({});
  const [notes, setNotes] = useState<string[]>([]);
  const [draft, setDraft] = useState("");
  const [message, setMessage] = useState("");
  const [filter, setFilter] = useState("all");
  const [custom, setCustom] = useState<string[]>([]);
  const [repoDraft, setRepoDraft] = useState("");
  const [repoError, setRepoError] = useState("");
  const [settings, setSettings] = useState<Settings | null>(null);
  const [confirmDelete, setConfirmDelete] = useState<ModelInfo | null>(null);
  const [confirmLarge, setConfirmLarge] = useState<ModelInfo | null>(null);
  const [addOpen, setAddOpen] = useState(false);

  useEffect(() => {
    (async () => {
      const [id, saved, prefs, repos] = await Promise.all([loadModelId(), loadNotes(), loadSettings(), loadCustomModels()]);
      setChosen(id);
      setNotes(saved);
      setSettings(prefs);
      setCustom(repos);
      setHave(new Set(JSON.parse(localStorage.getItem(DOWNLOADED) ?? "[]")));
    })();
  }, []);

  const profile: Profile = useMemo(
    () => detect({ manualMemoryGb: settings?.engine.manualMemoryGb ?? null }),
    [settings],
  );

  useEffect(() => {
    if (settings) applySettings(settings.engine);
  }, [settings]);

  useEffect(() => {
    let alive = true;
    const list = [...MODELS, ...custom.map((repo) => customModel(repo))];
    void (async () => {
      const next: Record<string, number> = {};
      for (const m of list) {
        try {
          // Offline: a list of every model must not send a request per model.
          const state = await modelState(m, { offline: true });
          if (state.partial > 0 && !state.cached) next[`${m.id}:${dtypeFor(m)}`] = state.partial;
        } catch {
          // A model whose state cannot be read is simply shown as not downloaded.
        }
      }
      if (alive) setPartial(next);
    })();
    return () => {
      alive = false;
    };
    // `settings` decides `dtypeFor`, so the keys follow it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [custom, settings]);
  const models = useMemo<ModelInfo[]>(
    () => [...MODELS, ...custom.map((repo) => customModel(repo))],
    [custom],
  );

  const filters = useMemo(() => filtersFor(models), [models]);

  const shown = useMemo(() => {
    const list = models.filter((m) => {
      if (filter === "all") return true;
      if (filter === "fits") return phoneFit(m, profile).fit !== "too-large";
      if (filter === "uncensored") return m.kind === "uncensored" || m.capabilities.includes("uncensored");
      return m.kind === (filter as Kind) || m.capabilities.includes(filter as CapabilityId);
    });
    // "Fits my phone" is the one filter where order should mean something:
    // what the phone can run best, ready to try first.
    return filter === "fits" ? [...list].sort((a, b) => a.params - b.params) : list;
  }, [models, profile, filter]);

  const best = recommended(profile);

  /** Which model the recommender would pick for each job on this phone. */
  const bestByRole = useMemo(
    () =>
      PICKABLE_ROLES.filter((r) => r.id !== "assistant").map((r) => ({
        role: r,
        pick: suggest(r, profile),
      })),
    [profile],
  );

  /** The format this model would run in here — the same choice `download` makes. */
  function isHere(model: ModelInfo) {
    return have.has(`${model.id}:${dtypeFor(model)}`);
  }

  /**
   * What tapping "Use" on a suggestion does.
   *
   * A model that is not on the phone yet cannot be used: the old button only
   * remembered the choice, so tapping it looked like nothing happened and the
   * screen still showed "no model". Now it either switches to a downloaded
   * model or starts the download, and says which one it is doing.
   */
  function useSuggested(model: ModelInfo) {
    if (isHere(model)) {
      void choose(model.id);
      setMessage(`${model.name} is now the model in use.`);
      return;
    }
    // A model for one job (code, vision…) must not silently replace the one in
    // use for chat, so this only downloads; the button turns into "Use" after.
    void download(model);
  }

  function markHave(key: string) {
    setHave((prev) => {
      const next = new Set(prev).add(key);
      localStorage.setItem(DOWNLOADED, JSON.stringify([...next]));
      return next;
    });
  }

  function dtypeFor(model: ModelInfo): Dtype {
    const chosen = settings?.engine.dtype;
    // A format this repository does not publish would fail to download, and a
    // format the phone cannot run (fp16) would fail to load, so only the
    // formats in `phoneDtypes` count as real choices here.
    const runnable = phoneDtypes(model);
    if (chosen && chosen !== "auto" && runnable.includes(chosen)) return chosen;
    const fit = phoneFit(model, profile);
    return runnable.includes(fit.dtype) ? fit.dtype : (runnable[0] ?? "q4");
  }

  /**
   * A model that does not fit still downloads — the files are worth keeping —
   * but the person is told, before a big transfer, that this phone will not be
   * able to run it. Downloading used to be silently refused for these, which is
   * why an uncensored model "would not download".
   */
  function requestDownload(model: ModelInfo) {
    const fit = phoneFit(model, profile);
    if (fit.fit === "too-large") {
      setConfirmLarge(model);
      return;
    }
    void download(model);
  }

  async function download(model: ModelInfo) {
    const dtype = dtypeFor(model);
    let key = `${model.id}:${dtype}`;
    setMessage("");
    setStatus((s) => ({ ...s, [key]: { phase: "downloading", progress: 0 } }));
    try {
      const result = await load(
        model,
        (p) =>
          setStatus((s) => ({
            ...s,
            // `__loading__` is the worker saying the transfer finished and the
            // runtime is building the session from the file on disk now.
            [key]:
              p.file === "__loading__"
                ? { phase: "downloading", progress: 1, file: undefined, loading: true }
                : { ...s[key], phase: "downloading", progress: p.progress, file: p.file, loading: false },
          })),
        // Downloading only: a model the phone cannot hold can still be kept for
        // later. It is refused when it is loaded to run, not here.
        { downloadOnly: true },
      );
      // The worker can end up on a different format than the one asked for (a
      // repository that publishes only one). Record the one it actually loaded:
      // recording the requested one left a finished download counted as "not
      // on this phone yet", because the check looks for that exact format.
      // The person cancelled it: what arrived is kept in the cache, but the
      // model is not finished, so it must not be listed as ready.
      if (result.stopped) {
        setStatus((s) => ({ ...s, [key]: { phase: "idle", progress: 0 } }));
        // Measure what is on disk now, so the card can say "46% — continue".
        const state = await modelState(model).catch(() => ({ cached: false, partial: 0 }));
        if (state.partial > 0) setPartial((p) => ({ ...p, [key]: state.partial }));
        setMessage(
          `Download of ${model.name} stopped. ${Math.round(state.partial * 100)}% is on the phone and will not be downloaded again.`,
        );
        return;
      }
      if (result.dtype && result.dtype !== dtype) key = `${model.id}:${result.dtype}`;
      markHave(key);
      setPartial((p) => {
        const next = { ...p };
        delete next[key];
        return next;
      });
      setStatus((s) => ({ ...s, [key]: { phase: "ready", progress: 1 } }));
      if (!chosen) {
        await saveModelId(model.id);
        setChosen(model.id);
      }
      setMessage(`${model.name} is ready. It works with no connection now.`);
    } catch (e) {
      setStatus((s) => ({
        ...s,
        [key]: { phase: "error", progress: 0, error: e instanceof Error ? e.message : "The download failed." },
      }));
      // Whatever arrived before the failure is still on the phone: measure it
      // so the card can offer to continue instead of looking like nothing
      // happened.
      const state = await modelState(model, { offline: true }).catch(() => ({ cached: false, partial: 0 }));
      if (state.partial > 0) setPartial((p) => ({ ...p, [key]: state.partial }));
    }
  }

  async function choose(id: string) {
    await saveModelId(id);
    setChosen(id);
  }

  async function removeAll() {
    await unloadAll();
    const names = await caches.keys();
    for (const n of names) if (n.includes("transformers")) await caches.delete(n);
    localStorage.removeItem(DOWNLOADED);
    setHave(new Set());
    setStatus({});
    setMessage("Every downloaded model was removed from this phone.");
  }

  async function removeModel(model: ModelInfo) {
    setHave((prev) => {
      const next = new Set([...prev].filter((k) => !k.startsWith(`${model.id}:`)));
      localStorage.setItem(DOWNLOADED, JSON.stringify([...next]));
      return next;
    });
    if (model.custom) {
      const next = custom.filter((r) => r !== model.repo);
      await saveCustomModels(next);
      setCustom(next);
    }
    setStatus((s) => {
      const next = { ...s };
      for (const k of Object.keys(next)) if (k.startsWith(`${model.id}:`)) delete next[k];
      return next;
    });
    setConfirmDelete(null);
    setMessage(`${model.name} was removed from the list. Its files stay in the browser cache until you clear all models.`);
  }

  async function addCustom(e: React.FormEvent) {
    e.preventDefault();
    const repo = repoDraft.trim();
    if (!isRepoId(repo)) {
      setRepoError("Write it as org/name, for example onnx-community/Qwen2.5-0.5B-Instruct");
      return;
    }
    if (custom.includes(repo) || MODELS.some((m) => m.repo === repo)) {
      setRepoError("That model is already in the list.");
      return;
    }
    const next = [...custom, repo];
    await saveCustomModels(next);
    setCustom(next);
    setRepoDraft("");
    setRepoError("");
    setAddOpen(false);
    setMessage(`${repo} was added. Download it to try it.`);
  }

  async function addNote(e: React.FormEvent) {
    e.preventDefault();
    const fact = draft.trim();
    if (!fact) return;
    const next = [...notes.filter((n) => n !== fact), fact];
    await saveNotes(next);
    setNotes(next);
    setDraft("");
  }

  return (
    <div className="mx-auto grid max-w-2xl gap-6 px-4 py-5">
      {/* ------------------------------------------------------- device card */}
      <section className="card overflow-hidden">
        <div className="flex items-center gap-3 border-b border-line px-4 py-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-xl bg-lamp-pale">
            <IconChip size={18} />
          </span>
          <div className="min-w-0 flex-1">
            <h2 className="text-[0.9375rem] font-semibold">This phone</h2>
            <p className="truncate text-[0.8125rem] text-soft">
              {profile.memoryGb} GB memory · {profile.cores} cores · {profile.wasmThreads ? "WASM threads" : "one thread"}
            </p>
          </div>
          <span className="badge badge-lamp">{TIER_LABEL[profile.tier]}</span>
        </div>
        <div className="grid grid-cols-3 divide-x divide-line text-center">
          <Stat label="Context" value={`${profile.budget.contextTokens}`} />
          <Stat label="Weights" value={profile.budget.dtype.toUpperCase()} />
          <Stat label="Heap" value={heapUsedMb() ? `${heapUsedMb()} MB` : "—"} />
        </div>
        {best && (
          <div className="flex items-center gap-2 border-t border-line px-4 py-2.5 text-[0.8125rem]">
            <IconSparkle size={15} className="shrink-0 text-lamp" />
            <span className="min-w-0 flex-1">
              <span className="block truncate">
                Suggested for this phone: <strong className="font-semibold">{best.name}</strong>
              </span>
              <span className="block truncate text-[0.75rem] text-faint">
                {status[`${best.id}:${dtypeFor(best)}`]?.phase === "downloading"
                  ? `Downloading… ${Math.round((status[`${best.id}:${dtypeFor(best)}`]?.progress ?? 0) * 100)}%`
                  : isHere(best)
                    ? chosen === best.id
                      ? "Ready and in use"
                      : "Already on this phone"
                    : `Not on this phone yet · ${megabytes(sizeMb(best, dtypeFor(best)))} to download`}
              </span>
            </span>
            <button
              type="button"
              className={`btn btn-sm shrink-0 ${isHere(best) ? "btn-line" : "btn-main"}`}
              disabled={status[`${best.id}:${dtypeFor(best)}`]?.phase === "downloading"}
              onClick={() => useSuggested(best)}
            >
              {status[`${best.id}:${dtypeFor(best)}`]?.phase === "downloading"
                ? "Downloading…"
                : isHere(best)
                  ? chosen === best.id
                    ? "In use"
                    : "Use"
                  : "Download"}
            </button>
          </div>
        )}
        {bestByRole.length > 0 && (
          <div className="grid gap-1.5 border-t border-line px-4 py-2.5">
            <p className="text-[0.75rem] font-bold tracking-wide text-faint uppercase">Best for each job here</p>
            {bestByRole.map(({ role, pick }) => (
              <div key={role.id} className="flex items-center gap-2 text-[0.8125rem]">
                <span className="w-[6.5rem] shrink-0 truncate text-soft">{role.name}</span>
                {pick ? (
                  <>
                    <span className="min-w-0 flex-1">
                      <span className="flex items-center gap-1.5">
                        <strong className={pick.verdict === "weak" ? "truncate font-semibold text-danger" : "truncate font-semibold"}>
                          {pick.model.name}
                        </strong>
                        {isHere(pick.model) ? (
                          chosen === pick.model.id ? (
                            <span className="badge badge-ok shrink-0">In use</span>
                          ) : (
                            <span className="badge badge-ok shrink-0">On phone</span>
                          )
                        ) : (
                          <span className="badge shrink-0">Needs download</span>
                        )}
                      </span>
                      <span className="block truncate text-[0.75rem] text-faint">
                        {status[`${pick.model.id}:${dtypeFor(pick.model)}`]?.phase === "downloading"
                          ? `Downloading… ${Math.round((status[`${pick.model.id}:${dtypeFor(pick.model)}`]?.progress ?? 0) * 100)}%`
                          : isHere(pick.model)
                            ? `${pick.verdict === "weak" ? "Weak match here · " : ""}${pick.why}`
                            : `Not on this phone yet · ${megabytes(sizeMb(pick.model, dtypeFor(pick.model)))}`}
                      </span>
                    </span>
                    <button
                      type="button"
                      className={`btn btn-sm shrink-0 ${isHere(pick.model) ? "btn-line" : "btn-main"}`}
                      disabled={status[`${pick.model.id}:${dtypeFor(pick.model)}`]?.phase === "downloading"}
                      onClick={() => useSuggested(pick.model)}
                    >
                      {status[`${pick.model.id}:${dtypeFor(pick.model)}`]?.phase === "downloading"
                        ? "Downloading…"
                        : isHere(pick.model)
                          ? chosen === pick.model.id
                            ? "In use"
                            : "Use"
                          : "Download"}
                    </button>
                  </>
                ) : (
                  <span className="min-w-0 flex-1 text-faint">nothing in the list fits this phone</span>
                )}
              </div>
            ))}
          </div>
        )}
      </section>

      {message && (
        <p role="status" className="rounded-xl bg-ok-pale px-3 py-2.5 text-[0.875rem] text-ok">
          {message}
        </p>
      )}

      {/* ----------------------------------------------------------- filters */}
      <section className="grid gap-3">
        <div className="flex items-end justify-between gap-3">
          <div>
            <h1 className="text-2xl font-bold">Models</h1>
            <p className="mt-0.5 text-[0.875rem] text-soft">
              Downloaded once, then offline forever. Smaller weights use less memory.
            </p>
          </div>
          <Button small variant="line" onClick={() => setAddOpen(true)}>
            <IconPlus size={15} />
            Add
          </Button>
        </div>

        <div className="-mx-1 flex gap-1.5 overflow-x-auto px-1 pb-1">
          {filters.map((f) => (
            <button key={f.value} type="button" className="chip shrink-0" data-on={filter === f.value} onClick={() => setFilter(f.value)}>
              {f.label}
            </button>
          ))}
        </div>

        <ul className="grid gap-3">
          {shown.map((m) => (
            <ModelCard
              key={m.id}
              model={m}
              fit={phoneFit(m, profile)}
              dtype={dtypeFor(m)}
              onDtype={async (dtype) => {
                if (!settings) return;
                const next = { ...settings, engine: { ...settings.engine, dtype } };
                setSettings(next);
                await saveSettings(next);
              }}
              usableMb={usableMb(profile)}
              roles={rolesFor(m, profile, PICKABLE_ROLES).line}
              status={status[`${m.id}:${dtypeFor(m)}`]}
              partial={partial[`${m.id}:${dtypeFor(m)}`] ?? 0}
              downloaded={have.has(`${m.id}:${dtypeFor(m)}`)}
              chosen={chosen === m.id}
              onDownload={() => requestDownload(m)}
              onChoose={() => void choose(m.id)}
              onDelete={() => setConfirmDelete(m)}
              onCancel={() => {
                cancelDownload();
                setStatus((s) => ({ ...s, [`${m.id}:${dtypeFor(m)}`]: { phase: "idle", progress: 0 } }));
              }}
            />
          ))}
        </ul>

        <Button variant="danger" small block onClick={removeAll}>
          <IconTrash size={15} />
          Delete every downloaded model
        </Button>
      </section>

      {/* -------------------------------------------------------------- ASR */}
      <AsrPacks />

      {/* ------------------------------------------------------------ notes */}
      <section className="grid gap-3" aria-labelledby="notes-title">
        <h2 id="notes-title" className="text-xl font-bold">
          Remembered facts
        </h2>
        <p className="text-[0.875rem] text-soft">
          Given to the model in every chat. You can also add them from the terminal with <code className="font-mono">remember</code>.
        </p>
        <form className="flex gap-2" onSubmit={addNote}>
          <input
            aria-label="A fact to remember"
            className="field min-w-0 flex-1"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="I'm vegetarian"
          />
          <Button variant="main" type="submit">
            Add
          </Button>
        </form>
        {notes.length === 0 ? (
          <p className="text-[0.875rem] text-soft">Nothing yet.</p>
        ) : (
          <ul className="grid gap-2">
            {notes.map((n) => (
              <li key={n} className="panel flex items-center justify-between gap-3 px-3 py-2.5">
                <span className="min-w-0 break-words text-[0.9375rem]">{n}</span>
                <button
                  type="button"
                  className="shrink-0 text-[0.8125rem] font-semibold text-danger underline underline-offset-2"
                  onClick={async () => {
                    const next = notes.filter((x) => x !== n);
                    await saveNotes(next);
                    setNotes(next);
                  }}
                >
                  Forget
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      {addOpen && (
        <Sheet title="Add a model" subtitle="Any Hugging Face repository that publishes ONNX files." onClose={() => setAddOpen(false)}>
          <form className="grid gap-3" onSubmit={addCustom}>
            <input
              className="field font-mono text-[0.875rem]"
              value={repoDraft}
              onChange={(e) => {
                setRepoDraft(e.target.value);
                setRepoError("");
              }}
              placeholder="onnx-community/Qwen2.5-0.5B-Instruct"
              autoCapitalize="off"
              autoCorrect="off"
              spellCheck={false}
            />
            {repoError && <p className="text-[0.8125rem] text-danger">{repoError}</p>}
            <p className="flex items-start gap-2 text-[0.8125rem] text-soft">
              <IconWarning size={15} className="mt-0.5 shrink-0" />
              Unknown sizes are estimated. If the download fails, that repository has no files for a phone processor.
            </p>
            <div className="flex justify-end gap-2">
              <Button variant="line" onClick={() => setAddOpen(false)}>
                Cancel
              </Button>
              <Button variant="main" type="submit">
                Add model
              </Button>
            </div>
          </form>
        </Sheet>
      )}

      <Confirm
        open={Boolean(confirmLarge)}
        title={confirmLarge ? `${confirmLarge.name} will not fit on this phone` : ""}
        body={
          confirmLarge
            ? `It needs about ${Math.round(phoneFit(confirmLarge, profile).neededMb)} MB while loading and this phone can give a model about ${Math.round(
                usableMb(profile),
              )} MB. It can still be downloaded and kept, but it will be refused when you try to use it. A smaller model or 4-bit weights will actually answer.`
            : ""
        }
        action="Download anyway"
        onCancel={() => setConfirmLarge(null)}
        onConfirm={() => {
          const model = confirmLarge;
          setConfirmLarge(null);
          if (model) void download(model);
        }}
      />

      <Confirm
        open={Boolean(confirmDelete)}
        title={confirmDelete ? `Remove ${confirmDelete.name}?` : ""}
        body="It leaves this list. Downloaded files are only cleared when you delete every model."
        action="Remove"
        onCancel={() => setConfirmDelete(null)}
        onConfirm={() => confirmDelete && void removeModel(confirmDelete)}
      />
    </div>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="px-2 py-2.5">
      <p className="font-mono text-[0.9375rem] font-semibold tabular-nums">{value}</p>
      <p className="text-[0.6875rem] tracking-wide text-faint uppercase">{label}</p>
    </div>
  );
}

function ModelCard(props: {
  model: ModelInfo;
  fit: { dtype: Dtype; contextTokens: number; neededMb: number; sizeMb: number; fit: Fit; share: number };
  dtype: Dtype;
  onDtype(dtype: Dtype): void;
  status?: Status;
  /** How much of a half-finished download is already on the phone, 0..1. */
  partial: number;
  downloaded: boolean;
  chosen: boolean;
  onDownload(): void;
  onChoose(): void;
  onDelete(): void;
  onCancel(): void;
  usableMb: number;
  /** One-line answer to "what will this do for me here". */
  roles: string;
}) {
  const { model, fit, dtype, status, partial, downloaded, chosen } = props;
  const [open, setOpen] = useState(false);
  const size = sizeMb(model, dtype);
  const needed = fit.neededMb;
  // A repository whose only files need half precision cannot run here at all.
  const fp16Only = needsFp16(model);
  const fitText = fp16Only
    ? "This repository only publishes half-precision (fp16) files. A phone's WebAssembly engine cannot run those, so this entry is here for reference only."
    : fit.fit === "easy"
      ? `Needs about ${megabytes(needed)} of the ${megabytes(props.usableMb)} this phone can give — fits comfortably`
      : fit.fit === "tight"
        ? `Needs about ${megabytes(needed)} of ${megabytes(props.usableMb)} — a tight fit, expect slowness`
        : `Needs about ${megabytes(needed)} — more than the ${megabytes(props.usableMb)} this phone can give`;

  return (
    <li className="card overflow-hidden">
      <div className="grid gap-2.5 p-4">
        <div className="flex items-start gap-2">
          <div className="min-w-0 flex-1">
            <h3 className="flex flex-wrap items-center gap-1.5 text-[1rem] font-semibold">
              {model.name}
              {chosen && <span className="badge badge-ok">In use</span>}
              {model.custom && <span className="badge">Added</span>}
            </h3>
            <p className="mt-0.5 text-[0.875rem] text-soft">{model.note}</p>
          </div>
          <button type="button" className="icon-btn shrink-0" aria-label={`Options for ${model.name}`} onClick={() => setOpen((v) => !v)}>
            <IconChevronDown size={16} className={open ? "rotate-180 transition-transform" : "transition-transform"} />
          </button>
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          <span className="badge">{KIND_LABEL[model.kind]}</span>
          <span className="badge">{megabytes(size)} at {DTYPE_OPTIONS.find((d) => d.value === dtype)?.label}</span>
          <span className="badge">{fit.contextTokens} token window</span>
          {model.langs?.map((l) => (
            <span key={l} className="badge badge-lamp">{l.toUpperCase()}</span>
          ))}
        </div>

        {model.capabilities.length > 0 && (
          <div className="flex flex-wrap items-center gap-1">
            {model.capabilities.map((c) => (
              <span key={c} className="badge badge-cap" title={CAPABILITY_HINT[c]}>
                {CAPABILITY_LABEL[c]}
              </span>
            ))}
          </div>
        )}

        <p className="text-[0.8125rem] text-soft">{props.roles}</p>

        <FitBar share={fit.share} fit={fit.fit} text={fitText} />

        {open && (
          <div className="grid gap-2 rounded-xl border border-line bg-sheet p-3">
            <p className="text-[0.75rem] font-bold tracking-wide text-faint uppercase">Weight format</p>
            <Segmented
              label={`Weight format for ${model.name}`}
              value={dtype}
              options={DTYPE_OPTIONS.filter((d) => phoneDtypes(model).includes(d.value))}
              onChange={props.onDtype}
            />
            <p className="text-[0.75rem] text-soft">
              4-bit is half the size and a little less accurate. Full is the most accurate and the largest.
            </p>
            <p className="break-all font-mono text-[0.6875rem] text-faint">{model.repo}</p>
          </div>
        )}

        {status?.phase === "downloading" && (
          <div>
            <Progress value={status.progress > 0 ? status.progress : null} label={`Downloading ${model.name}`} />
            <p className="mt-1 flex items-center gap-1.5 text-[0.75rem] text-soft">
              <Spinner size={12} />
              <span className="min-w-0 truncate">
                {status.loading
                  ? "Download complete — loading the model into memory…"
                  : status.progress > 0
                    ? `Downloading… ${Math.round(status.progress * 100)}%`
                    : "Starting the download…"}
                {!status.loading && status.file ? ` · ${status.file.split("/").pop()}` : ""}
              </span>
            </p>
          </div>
        )}
        {!downloaded && status?.phase !== "downloading" && partial > 0 && (
          <p className="flex items-start gap-1.5 rounded-xl border border-line bg-sheet px-2.5 py-2 text-[0.75rem] text-soft">
            <IconDownload size={13} className="mt-0.5 shrink-0" />
            <span className="min-w-0">
              {Math.round(partial * 100)}% of {megabytes(size)} is already on this phone. Continuing picks up from
              there — those bytes are not downloaded again, even after a restart or days later.
            </span>
          </p>
        )}
        {status?.phase === "error" && (
          <p role="alert" className="flex items-start gap-1.5 rounded-xl bg-danger-pale px-2.5 py-2 text-[0.8125rem] text-danger">
            <IconWarning size={14} className="mt-0.5 shrink-0" />
            <span className="min-w-0 break-words">{status.error}</span>
          </p>
        )}

        <div className="flex flex-wrap gap-2 pt-0.5">
          {!downloaded ? (
            status?.phase === "downloading" ? (
              // A long download used to have no way out: the only options were
              // to wait or to close the app. Stopping keeps what has arrived.
              <Button variant="line" onClick={props.onCancel}>
                Stop downloading
              </Button>
            ) : partial > 0 ? (
              // Part of it is already on the phone from an earlier attempt.
              // Saying so turns "download again" from a fear into a fact: the
              // bytes that arrived are not fetched twice.
              <Button variant="main" onClick={props.onDownload}>
                <IconDownload size={16} />
                {`Continue (${Math.round(partial * 100)}% done)`}
              </Button>
            ) : (
              <Button variant="main" onClick={props.onDownload}>
                <IconDownload size={16} />
                {`Download (${megabytes(size)})`}
              </Button>
            )
          ) : chosen ? (
            <span className="inline-flex min-h-11 items-center gap-1.5 text-[0.875rem] font-semibold text-ok">
              <IconBolt size={15} />
              Ready and in use
            </span>
          ) : (
            <Button variant="line" onClick={props.onChoose}>
              Use this model
            </Button>
          )}
          {fit.fit === "too-large" && (
            <span className="inline-flex items-center gap-1.5 text-[0.8125rem] text-danger">
              <IconWarning size={14} />
              {downloaded
                ? "Too large to run on this phone — it will be refused when used"
                : "Too large to run on this phone (it can still be downloaded)"}
            </span>
          )}
          {(downloaded || model.custom) && (
            <button type="button" className="btn btn-ghost btn-sm text-danger" onClick={props.onDelete}>
              <IconX size={14} />
              Remove
            </button>
          )}
        </div>
      </div>
    </li>
  );
}
