import { useEffect, useRef, useState } from "react";
import { files } from "../lib/files";
import { toPlainText, toSrt } from "../lib/subtitles";
import { languageName, speechLanguages, transcribeFile, type AsrProgress } from "../lib/tinyasr";
import { Button, Progress, Sheet } from "./ui";

const PHASE_TEXT: Record<AsrProgress["phase"], string> = {
  download: "Downloading the speech model (first time only)",
  decode: "Reading the audio",
  load: "Loading the speech model",
  recognize: "Writing the subtitles",
};

/** Turns a picked audio or video file into subtitles, and saves them in the app's Files. */
export function Subtitles({ onClose, onSaved }: { onClose(): void; onSaved(path: string): void }) {
  const [languages, setLanguages] = useState<string[]>([]);
  const [lang, setLang] = useState("en");
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState<AsrProgress | null>(null);
  const [error, setError] = useState("");
  const [result, setResult] = useState<{ srt: string; text: string; name: string } | null>(null);
  const [saved, setSaved] = useState("");
  const input = useRef<HTMLInputElement>(null);

  useEffect(() => {
    speechLanguages()
      .then((list) => {
        setLanguages(list);
        if (!list.includes("en") && list[0]) setLang(list[0]);
      })
      .catch((e) => setError(e instanceof Error ? e.message : "The language list could not be loaded."));
  }, []);

  async function run() {
    if (!file || busy) return;
    setBusy(true);
    setError("");
    setSaved("");
    setResult(null);
    try {
      const words = await transcribeFile(file, lang, setProgress);
      if (words.length === 0) {
        setError("No speech was found in this file. Check the language, or try a clearer recording.");
      } else {
        setResult({ srt: toSrt(words), text: toPlainText(words), name: file.name.replace(/\.[^.]+$/, "") });
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Transcription failed.");
    } finally {
      setBusy(false);
      setProgress(null);
    }
  }

  async function save(kind: "srt" | "txt") {
    if (!result) return;
    const path = `/subtitles/${result.name}.${kind}`;
    try {
      await files.mkdir("/subtitles").catch(() => {});
      await files.writeText(path, kind === "srt" ? result.srt : result.text);
      setSaved(path);
      onSaved(path);
    } catch (e) {
      setError(e instanceof Error ? e.message : "The file could not be saved.");
    }
  }

  return (
    <Sheet title="Subtitles" subtitle="Speech to text, on this phone" onClose={onClose}>
      <div className="grid gap-3">
        <p className="text-[0.8125rem] text-soft">
          Pick a video or audio file from your phone. The speech is turned into text on the phone, and nothing is sent away.
          Long recordings need more memory; keep them under about an hour.
        </p>

        <label className="grid gap-1 text-[0.8125rem] text-soft">
          Language of the speech
          <select
            className="min-h-11 rounded-lg border border-line bg-card px-3 text-[0.9375rem] text-ink"
            value={lang}
            disabled={busy || languages.length === 0}
            onChange={(e) => setLang(e.target.value)}
          >
            {languages.map((code) => (
              <option key={code} value={code}>
                {languageName(code)} ({code})
              </option>
            ))}
          </select>
        </label>

        <input
          ref={input}
          type="file"
          accept="audio/*,video/*"
          className="hidden"
          onChange={(e) => {
            setFile(e.target.files?.[0] ?? null);
            setResult(null);
            setError("");
            e.target.value = "";
          }}
        />
        <Button variant="line" disabled={busy} onClick={() => input.current?.click()}>
          {file ? `File: ${file.name}` : "Choose a video or audio file"}
        </Button>

        <Button variant="main" disabled={!file || busy || languages.length === 0} onClick={() => void run()}>
          {busy ? "Working…" : "Make subtitles"}
        </Button>

        {busy && progress && (
          <div className="grid gap-1">
            <Progress value={progress.progress > 0 ? progress.progress : null} label={PHASE_TEXT[progress.phase]} />
            <p className="text-[0.75rem] text-soft">
              {PHASE_TEXT[progress.phase]}
              {progress.progress > 0 ? ` · ${Math.round(progress.progress * 100)}%` : ""}
            </p>
          </div>
        )}

        {error && <p className="text-[0.8125rem] text-danger">{error}</p>}

        {result && (
          <div className="grid gap-2">
            <textarea
              readOnly
              className="min-h-40 rounded-lg border border-line bg-card p-3 text-[0.875rem] text-ink"
              value={result.text}
            />
            <div className="flex flex-wrap gap-2">
              <Button small variant="main" onClick={() => void save("srt")}>
                Save .srt
              </Button>
              <Button small variant="line" onClick={() => void save("txt")}>
                Save .txt
              </Button>
            </div>
            {saved && <p className="text-[0.8125rem] text-soft">Saved to {saved} in Files.</p>}
          </div>
        )}
      </div>
    </Sheet>
  );
}
