import { useEffect, useState } from "react";
import { deletePack, downloadPack, listSpeechPacks, packDownloaded, languageName, type SpeechPack } from "../lib/tinyasr";
import { Button, Progress } from "./ui";

type Row = SpeechPack & { downloaded: boolean; progress: number | null; error: string };

/** The speech ("ASR") section of the Models screen: kept apart from the chat models. */
export function AsrPacks() {
  const [rows, setRows] = useState<Row[] | null>(null);
  const [loadError, setLoadError] = useState("");

  async function reload() {
    try {
      const packs = await listSpeechPacks();
      const states = await Promise.all(packs.map((p) => packDownloaded(p.url)));
      setRows(packs.map((p, i) => ({ ...p, downloaded: states[i], progress: null, error: "" })));
      setLoadError("");
    } catch (e) {
      setLoadError(e instanceof Error ? e.message : "The speech list could not be loaded.");
    }
  }

  useEffect(() => {
    void reload();
  }, []);

  function update(url: string, patch: Partial<Row>) {
    setRows((list) => (list ? list.map((r) => (r.url === url ? { ...r, ...patch } : r)) : list));
  }

  async function download(row: Row) {
    update(row.url, { progress: 0, error: "" });
    try {
      await downloadPack(row.url, (f) => update(row.url, { progress: f }));
      update(row.url, { downloaded: true, progress: null });
    } catch (e) {
      update(row.url, { progress: null, error: e instanceof Error ? e.message : "Download failed." });
    }
  }

  async function remove(row: Row) {
    try {
      await deletePack(row.url);
      update(row.url, { downloaded: false });
    } catch (e) {
      update(row.url, { error: e instanceof Error ? e.message : "The file could not be deleted." });
    }
  }

  return (
    <section className="grid gap-3" aria-labelledby="asr-title">
      <div>
        <h2 id="asr-title" className="text-xl font-bold">
          ASR
        </h2>
        <p className="mt-0.5 text-[0.875rem] text-soft">
          Speech to text for subtitles. Each pack is about 30–38 MB and covers the languages listed. Kept apart from the chat models.
        </p>
      </div>

      {loadError && (
        <p className="panel px-3 py-2.5 text-[0.8125rem] text-danger">
          {loadError} <Button small variant="line" onClick={() => void reload()}>Try again</Button>
        </p>
      )}
      {!rows && !loadError && <p className="text-[0.875rem] text-soft">Loading the speech list…</p>}

      {rows?.map((row) => (
        <article key={row.url} className="card grid gap-2 px-4 py-3">
          <div className="flex items-center gap-3">
            <div className="min-w-0 flex-1">
              <h3 className="truncate text-[0.9375rem] font-semibold">
                {row.languages.slice(0, 4).map(languageName).join(", ")}
                {row.languages.length > 4 ? ` +${row.languages.length - 4}` : ""}
              </h3>
              <p className="truncate text-[0.75rem] text-soft">
                {row.languages.join(" · ")}
              </p>
            </div>
            {row.downloaded ? (
              <div className="flex items-center gap-2">
                <span className="badge badge-lamp">On this phone</span>
                <Button small variant="line" onClick={() => void remove(row)}>
                  Delete
                </Button>
              </div>
            ) : (
              <Button small variant="main" disabled={row.progress !== null} onClick={() => void download(row)}>
                {row.progress !== null ? "Downloading…" : "Download"}
              </Button>
            )}
          </div>
          {row.progress !== null && (
            <div className="grid gap-1">
              <Progress value={row.progress > 0 ? row.progress : null} label="Downloading the speech pack" />
              <p className="text-[0.75rem] text-soft">
                {row.progress > 0 ? `${Math.round(row.progress * 100)}%` : "Starting…"}
              </p>
            </div>
          )}
          {row.error && <p className="text-[0.8125rem] text-danger">{row.error}</p>}
        </article>
      ))}
    </section>
  );
}
