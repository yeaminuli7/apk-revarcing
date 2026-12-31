"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { useEngine, usePoll } from "@/components/engine-context";
import { ConfirmButton, ErrorNote, PageHead, ProgressBar, ScaleBar } from "@/components/ui";
import type { CatalogModel, ModelKind } from "@/lib/catalog";
import { api, messageOf } from "@/lib/client";
import { fitFor, type Fit } from "@/lib/fit";
import { bytes, compact, duration } from "@/lib/format";
import type { HubFile, HubRepo } from "@/lib/hub";
import type { LibraryModel } from "@/lib/library";

type Listing = { models: LibraryModel[]; catalog: CatalogModel[]; folder: string };
const running = (m: LibraryModel) => m.status === "downloading" || m.status === "verifying";

export function ModelsView({ initial, totalMemory }: { initial: Listing; totalMemory: number }) {
  const [listing, setListing] = useState(initial);
  const [error, setError] = useState("");
  const { models, catalog, folder } = listing;

  async function refresh() {
    setListing(await api<Listing>("GET", "/api/models"));
  }
  usePoll(() => refresh().catch(() => {}), models.some(running) ? 1000 : null);

  /** Returns true when the download began. */
  async function add(body: { catalogId: string } | { repo: string; path: string }) {
    setError("");
    try {
      await api("POST", "/api/models", body);
      await refresh();
      document.getElementById("yours")?.scrollIntoView({ behavior: "smooth" });
      return true;
    } catch (e) {
      setError(messageOf(e));
      return false;
    }
  }

  const has = (repo: string, path: string) =>
    models.some((m) => m.repo === repo && m.remotePath === path);

  return (
    <div className="mx-auto grid max-w-5xl gap-12 px-5 py-8 sm:px-8 sm:py-10">
      <section id="yours" className="grid gap-6">
        <PageHead title="Models">
          Everyone with an account on this computer shares these. Bars show how much of its{" "}
          {bytes(totalMemory)} of memory a model takes while it runs.
        </PageHead>
        <ErrorNote>{error}</ErrorNote>
        {models.length === 0 ? (
          <p className="rounded-md bg-lamp-pale px-4 py-3">
            Nothing downloaded yet. The suggested model below suits this computer.
          </p>
        ) : (
          <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
            {models.map((m) => (
              <InstalledModel key={m.id} model={m} total={totalMemory} refresh={refresh} />
            ))}
          </ul>
        )}
      </section>

      <Catalog catalog={catalog} total={totalMemory} has={has} add={add} />
      <HubSearch total={totalMemory} has={has} add={add} />

      <p className="text-[0.9375rem] text-soft">
        Files are kept in <code className="font-mono text-[0.875rem] break-all">{folder}</code>. A .gguf
        file you copy there appears in the list by itself.
      </p>
    </div>
  );
}

const rowClass =
  "grid items-center gap-x-6 gap-y-3 bg-white px-4 py-4 sm:grid-cols-[minmax(0,1fr)_13rem_10.5rem] sm:px-5";

function InstalledModel({
  model,
  total,
  refresh,
}: {
  model: LibraryModel;
  total: number;
  refresh: () => Promise<void>;
}) {
  const engine = useEngine();
  const [error, setError] = useState("");
  const [renaming, setRenaming] = useState(false);
  const [busy, setBusy] = useState(false);
  const loaded = engine.status.loaded?.id === model.id;
  const loading = engine.status.loading?.id === model.id;

  async function run(task: () => Promise<unknown>) {
    setError("");
    setBusy(true);
    setTimeout(engine.refresh, 300);
    try {
      await task();
    } catch (e) {
      setError(messageOf(e));
    }
    await Promise.all([refresh().catch(() => {}), engine.refresh()]);
    setBusy(false);
  }
  const patch = (body: object) => run(() => api("PATCH", `/api/models/${model.id}`, body));

  return (
    <li className={rowClass}>
      <div className="min-w-0">
        {renaming ? (
          <form
            className="flex flex-wrap gap-2"
            onSubmit={(event) => {
              event.preventDefault();
              const name = String(new FormData(event.currentTarget).get("name"));
              setRenaming(false);
              void patch({ name });
            }}
          >
            <input name="name" aria-label="Model name" defaultValue={model.name} autoFocus className="field min-h-10 min-w-0 flex-1" />
            <button className="btn btn-main">Save</button>
            <button type="button" className="btn btn-line" onClick={() => setRenaming(false)}>
              Cancel
            </button>
          </form>
        ) : (
          <h2 className="font-semibold break-words">{model.name}</h2>
        )}
        <div className="flex flex-wrap items-center gap-x-4 text-[0.875rem] text-soft">
          <span>{bytes(model.sizeBytes)} on disk</span>
          {!running(model) && !renaming && (
            <button type="button" className="act" onClick={() => setRenaming(true)}>
              Rename
            </button>
          )}
          <ConfirmButton
            label={model.status === "ready" ? "Delete" : "Cancel and delete"}
            title={`Delete ${model.name}?`}
            body={`This frees ${bytes(model.status === "ready" ? model.sizeBytes : model.downloadedBytes)} of disk. ${model.kind === "memory" ? "Past messages are then searched by word instead of meaning." : "Chats that used it stay, and will use another model."} You can download it again later.`}
            action="Delete model"
            onConfirm={async () => {
              await api("DELETE", `/api/models/${model.id}`);
              await refresh();
              await engine.refresh();
            }}
          />
        </div>
        {(error || model.error) && (
          <div className="mt-2">
            <ErrorNote>{error || model.error}</ErrorNote>
          </div>
        )}
      </div>
      {model.status === "ready" ? (
        <ScaleBar sizeBytes={model.sizeBytes} total={total} fit={fitFor(model.sizeBytes, total)} />
      ) : (
        <div>
          <ProgressBar
            value={model.status === "verifying" ? null : model.downloadedBytes / (model.sizeBytes || 1)}
            label={`Downloading ${model.name}`}
          />
          <p className="mt-1 text-[0.8125rem] text-soft">
            {model.status === "verifying"
              ? "Checking the file"
              : model.status === "downloading"
                ? `${bytes(model.downloadedBytes)}${model.speed ? `, ${duration((model.sizeBytes - model.downloadedBytes) / model.speed)}` : ""}`
                : `Paused at ${bytes(model.downloadedBytes)}`}
          </p>
        </div>
      )}
      <div className="flex gap-2 sm:justify-end">
        {model.status === "ready" && model.kind === "memory" ? (
          <span className="text-[0.9375rem] text-soft">Used automatically</span>
        ) : model.status === "ready" ? (
          loaded ? (
            <button
              type="button"
              className="btn btn-line"
              disabled={busy}
              onClick={() => run(() => api("POST", "/api/engine/unload"))}
            >
              Unload
            </button>
          ) : (
            <button
              type="button"
              className="btn btn-line"
              disabled={busy || loading}
              onClick={() => run(() => api("POST", "/api/engine/load", { modelId: model.id }))}
            >
              {loading || busy ? "Loading" : "Load"}
            </button>
          )
        ) : model.status === "downloading" ? (
          <button type="button" className="btn btn-line" disabled={busy} onClick={() => patch({ action: "pause" })}>
            Pause
          </button>
        ) : model.status === "verifying" ? null : model.repo ? (
          <button type="button" className="btn btn-main" disabled={busy} onClick={() => patch({ action: "resume" })}>
            {model.downloadedBytes ? "Continue" : "Download"}
          </button>
        ) : null}
      </div>
    </li>
  );
}

const KINDS: [ModelKind | "all", string][] = [
  ["all", "All"],
  ["chat", "Chat"],
  ["code", "Code"],
  ["reasoning", "Reasoning"],
];

type Add = (body: { catalogId: string } | { repo: string; path: string }) => Promise<boolean>;
type Has = (repo: string, path: string) => boolean;

function Catalog({ catalog, total, has, add }: { catalog: CatalogModel[]; total: number; has: Has; add: Add }) {
  const [kind, setKind] = useState<ModelKind | "all">("all");
  const [adding, setAdding] = useState("");
  const shown = catalog
    .filter((m) => (kind === "all" || m.kind === kind) && !has(m.repo, m.path))
    .sort((a, b) => Number(b.recommended) - Number(a.recommended) || a.sizeBytes - b.sizeBytes);

  return (
    <section className="grid gap-5">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h2 className="text-xl font-bold">Download a model</h2>
          <p className="mt-1 text-soft">Larger ones answer better and slower. All but the two largest were tried out with this app.</p>
        </div>
        <div className="flex rounded-md border border-[#a9b8bf] bg-white p-0.5" role="group" aria-label="Kind of model">
          {KINDS.map(([value, label]) => (
            <button
              key={value}
              type="button"
              aria-pressed={kind === value}
              onClick={() => setKind(value)}
              className={`min-h-9 rounded-[4px] px-3 text-[0.9375rem] font-medium ${kind === value ? "bg-ink text-white" : "hover:bg-desk"}`}
            >
              {label}
            </button>
          ))}
        </div>
      </div>
      {shown.length === 0 ? (
        <p className="text-soft">You already have every model in this group.</p>
      ) : (
        <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
          {shown.map((m) => (
            <li key={m.id} className={rowClass}>
              <div className="min-w-0">
                <h3 className="font-semibold">
                  {m.name}
                  {m.recommended && (
                    <span className="ml-2 rounded-[4px] bg-lamp-pale px-1.5 py-0.5 text-[0.8125rem] font-medium">
                      Suggested for this computer
                    </span>
                  )}
                </h3>
                <p className="text-[0.9375rem] text-soft">{m.note}</p>
                <p className="text-[0.8125rem] text-soft">{m.licence} licence</p>
              </div>
              <ScaleBar sizeBytes={m.sizeBytes} total={total} fit={m.fit} />
              <div className="sm:text-right">
                <button
                  type="button"
                  className="btn btn-line"
                  disabled={adding === m.id}
                  aria-label={`Download ${m.name}, ${bytes(m.sizeBytes)}`}
                  onClick={async () => {
                    setAdding(m.id);
                    await add({ catalogId: m.id });
                    setAdding("");
                  }}
                >
                  Download {bytes(m.sizeBytes)}
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function HubSearch({ total, has, add }: { total: number; has: Has; add: Add }) {
  const [results, setResults] = useState<HubRepo[] | null>(null);
  const [searched, setSearched] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const query = String(new FormData(event.currentTarget).get("q")).trim();
    if (!query) return;
    setBusy(true);
    setError("");
    try {
      const data = await api<{ results: HubRepo[] }>("GET", `/api/hub/search?q=${encodeURIComponent(query)}`);
      setResults(data.results);
      setSearched(query);
    } catch (e) {
      setError(messageOf(e));
    }
    setBusy(false);
  }

  return (
    <section className="grid gap-5">
      <div>
        <h2 className="text-xl font-bold">Find another on Hugging Face</h2>
        <p className="mt-1 max-w-[62ch] text-soft">
          Search public GGUF models. These haven&rsquo;t been checked here, and very new designs may not open yet.
        </p>
      </div>
      <form onSubmit={search} className="flex max-w-xl gap-2" role="search">
        <input name="q" type="search" aria-label="Search Hugging Face" placeholder="mistral, gemma, phi" className="field min-w-0" />
        <button className="btn btn-main min-h-11" disabled={busy}>
          {busy ? "Searching" : "Search"}
        </button>
      </form>
      <ErrorNote>{error}</ErrorNote>
      {results && results.length === 0 && (
        <p className="text-soft">No text models match &ldquo;{searched}&rdquo;. Try a shorter name.</p>
      )}
      {results && results.length > 0 && (
        <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
          {results.map((r) => (
            <HubRow key={r.repo} result={r} total={total} has={has} add={add} />
          ))}
        </ul>
      )}
    </section>
  );
}

function HubRow({ result, total, has, add }: { result: HubRepo; total: number; has: Has; add: Add }) {
  const [files, setFiles] = useState<(HubFile & { fit: Fit })[] | null>(null);
  const [open, setOpen] = useState(false);
  const [error, setError] = useState("");
  const [adding, setAdding] = useState("");

  async function toggle() {
    setOpen(!open);
    if (open || files) return;
    setError("");
    try {
      const data = await api<{ files: (HubFile & { fit: Fit })[] }>(
        "GET",
        `/api/hub/files?repo=${encodeURIComponent(result.repo)}`,
      );
      setFiles(data.files);
    } catch (e) {
      setError(messageOf(e));
    }
  }

  return (
    <li className="bg-white px-4 py-3 sm:px-5">
      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2">
        <div className="min-w-0">
          <h3 className="font-semibold break-all">{result.repo}</h3>
          <p className="text-[0.875rem] text-soft">
            {result.parameters ? `${compact(result.parameters)} parameters, ` : ""}
            {compact(result.downloads)} downloads
            {result.gated && ", needs an accepted licence"}
          </p>
        </div>
        <button type="button" className="btn btn-line" aria-expanded={open} onClick={toggle}>
          {open ? "Hide files" : "Show files"}
        </button>
      </div>
      {open && (
        <div className="mt-3">
          <ErrorNote>{error}</ErrorNote>
          {!files && !error && <p className="text-soft">Reading the file list</p>}
          {files?.length === 0 && (
            <p className="text-soft">Nothing here can run on its own. The files are split or are add-ons.</p>
          )}
          <ul className="grid gap-3">
            {files?.map((f) => (
              <li
                key={f.path}
                className="grid items-center gap-x-6 gap-y-2 border-t border-line pt-3 sm:grid-cols-[minmax(0,1fr)_13rem_10.5rem]"
              >
                <span className="text-[0.9375rem] break-all">{f.quant ?? f.path}</span>
                <ScaleBar sizeBytes={f.sizeBytes} total={total} fit={f.fit} />
                <span className="sm:text-right">
                  {has(result.repo, f.path) ? (
                    <span className="text-[0.9375rem] text-soft">In your list</span>
                  ) : (
                    <button
                      type="button"
                      className="btn btn-line"
                      disabled={adding === f.path}
                      aria-label={`Download ${f.path}, ${bytes(f.sizeBytes)}`}
                      onClick={async () => {
                        setAdding(f.path);
                        await add({ repo: result.repo, path: f.path });
                        setAdding("");
                      }}
                    >
                      Download {bytes(f.sizeBytes)}
                    </button>
                  )}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </li>
  );
}

export function NoModelsYet({ children }: { children: string }) {
  return (
    <p className="text-soft">
      {children}{" "}
      <Link href="/models" className="linkish text-ink">
        Go to Models
      </Link>
    </p>
  );
}
