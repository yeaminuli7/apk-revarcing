import { useEffect, useMemo, useRef, useState } from "react";
import { baseName, files, native, parentOf, readAsBase64, type Entry } from "../lib/files";
import { fileSizeText } from "../lib/files";
import { relative } from "../lib/format";
import { Button, CopyButton, Empty, IconButton, Sheet } from "../components/ui";
import { Subtitles } from "../components/Subtitles";
import {
  IconArrowUp,
  IconDots,
  IconEdit,
  IconFiles,
  IconPlus,
  IconSearch,
  IconTrash,
  IconX,
} from "../components/icons";

const TEXT_KINDS = ["txt", "md", "json", "ts", "tsx", "js", "jsx", "css", "html", "py", "sh", "csv", "log", "yaml", "yml", "toml"];

function kindOf(name: string): { glyph: string; label: string; text: boolean } {
  const ext = name.split(".").pop()?.toLowerCase() ?? "";
  if (TEXT_KINDS.includes(ext)) return { glyph: "≡", label: ext.toUpperCase(), text: true };
  if (["png", "jpg", "jpeg", "gif", "webp", "svg"].includes(ext)) return { glyph: "◨", label: "Image", text: false };
  if (["mp3", "wav", "ogg", "m4a"].includes(ext)) return { glyph: "♪", label: "Audio", text: false };
  if (["mp4", "webm", "mov"].includes(ext)) return { glyph: "▶", label: "Video", text: false };
  if (["zip", "tar", "gz"].includes(ext)) return { glyph: "▣", label: "Archive", text: false };
  if (ext === "pdf") return { glyph: "▤", label: "PDF", text: false };
  return { glyph: "□", label: ext ? ext.toUpperCase() : "File", text: false };
}

export function Files() {
  const [path, setPath] = useState("/");
  const [list, setList] = useState<Entry[]>([]);
  const [error, setError] = useState("");
  const [viewing, setViewing] = useState<{ path: string; text: string } | null>(null);
  const [subtitling, setSubtitling] = useState(false);
  const [editing, setEditing] = useState<{ path: string; text: string } | null>(null);
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<Entry[] | null>(null);
  const [searching, setSearching] = useState(false);
  const upload = useRef<HTMLInputElement>(null);

  async function refresh(target = path) {
    setError("");
    try {
      setList(await files.list(target));
    } catch (e) {
      setError(e instanceof Error ? e.message : "The folder couldn't be opened.");
    }
  }

  useEffect(() => {
    void refresh(path);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path]);

  async function act(task: () => Promise<unknown>) {
    setError("");
    try {
      await task();
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : "That didn't work. Try again.");
    }
  }

  function askName(label: string, initial = "") {
    const name = window.prompt(label, initial)?.trim();
    return name ? name.replace(/\//g, "-") : null;
  }

  const join = (name: string) => (path === "/" ? `/${name}` : `${path}/${name}`);
  const crumbs = useMemo(() => {
    const parts = path.split("/").filter(Boolean);
    return [{ name: "home", path: "/" }, ...parts.map((name, i) => ({ name, path: `/${parts.slice(0, i + 1).join("/")}` }))];
  }, [path]);

  async function openEntry(entry: Entry) {
    if (entry.isDir) {
      setResults(null);
      setQuery("");
      setSearching(false);
      setPath(entry.path);
      return;
    }
    try {
      setViewing({ path: entry.path, text: await files.readText(entry.path) });
    } catch {
      setError("This file can't be shown as text. It may be an image, audio or another binary file.");
    }
  }

  return (
    <div className="flex h-full min-h-0 flex-col">
      <header className="flex items-center gap-1.5 border-b border-line bg-card px-2 py-2">
        <IconButton label="Up one folder" disabled={path === "/"} onClick={() => setPath(parentOf(path))}>
          <IconArrowUp size={18} />
        </IconButton>
        <nav aria-label="Folder" className="flex min-w-0 flex-1 items-center gap-0.5 overflow-x-auto text-[0.8125rem]">
          {crumbs.map((c, i) => (
            <span key={c.path} className="flex shrink-0 items-center gap-0.5">
              {i > 0 && <span className="text-faint">/</span>}
              <button
                type="button"
                onClick={() => {
                  setResults(null);
                  setSearching(false);
                  setPath(c.path);
                }}
                className={`rounded px-1.5 py-1 font-mono ${i === crumbs.length - 1 ? "font-semibold text-ink" : "text-soft"}`}
              >
                {c.name}
              </button>
            </span>
          ))}
        </nav>
        <IconButton label={searching ? "Close search" : "Search"} onClick={() => {
          setSearching((v) => !v);
          if (searching) {
            setResults(null);
            setQuery("");
          }
        }}>
          {searching ? <IconX size={18} /> : <IconSearch size={18} />}
        </IconButton>
      </header>

      <div className="flex items-center gap-2 px-3 py-2">
        <Button small variant="main" onClick={() => {
          const name = askName("New folder name");
          if (name) void act(() => files.mkdir(join(name)));
        }}>
          <IconPlus size={14} />
          Folder
        </Button>
        <Button small variant="line" onClick={() => {
          const name = askName("New file name (for example notes.txt)");
          if (name) void act(() => files.writeText(join(name), ""));
        }}>
          <IconPlus size={14} />
          File
        </Button>
        <Button small variant="line" className="ml-auto" onClick={() => setSubtitling(true)}>
          Subtitles
        </Button>
        <Button small variant="line" onClick={() => upload.current?.click()}>
          Add from phone
        </Button>
        <input
          ref={upload}
          type="file"
          className="hidden"
          onChange={(e) => {
            const picked = Array.from(e.target.files ?? []);
            e.target.value = "";
            void act(async () => {
              for (const f of picked) await files.writeBase64(join(f.name), await readAsBase64(f));
            });
          }}
          multiple
        />
      </div>

      {searching && (
        <form
          className="flex gap-2 px-3 pb-2"
          onSubmit={async (e) => {
            e.preventDefault();
            if (!query.trim()) return setResults(null);
            setResults(await files.search(path, query.trim()));
          }}
        >
          <input
            type="search"
            aria-label="Search files"
            autoFocus
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              if (!e.target.value) setResults(null);
            }}
            placeholder="Search in this folder and below"
            className="field min-w-0 flex-1 text-[0.9375rem]"
          />
          <Button small variant="main" type="submit">
            Find
          </Button>
        </form>
      )}

      {error && (
        <p role="alert" className="mx-3 mb-2 flex items-start gap-2 rounded-xl bg-danger-pale px-3 py-2 text-[0.8125rem] text-danger">
          {error}
          <button type="button" className="ml-auto shrink-0" onClick={() => setError("")} aria-label="Dismiss">
            <IconX size={14} />
          </button>
        </p>
      )}

      <ul className="min-h-0 flex-1 overflow-y-auto border-t border-line">
        {(results ?? list).length === 0 && (
          <li>
            <Empty
              icon={<IconFiles size={30} />}
              title={results ? "Nothing matches" : "This folder is empty"}
              body={
                results
                  ? "Try a shorter name, or search from a higher folder."
                  : "Make a folder, make a file, or add one from your phone's storage."
              }
            />
          </li>
        )}
        {(results ?? list).map((entry) => {
          const kind = entry.isDir ? { glyph: "▸", label: "Folder", text: false } : kindOf(entry.name);
          return (
            <li key={entry.path} className="flex items-center gap-1 border-b border-line px-2 py-1">
              <button type="button" className="flex min-w-0 flex-1 items-center gap-3 rounded-lg px-2 py-2.5 text-left transition-colors hover:bg-sheet" onClick={() => void openEntry(entry)}>
                <span
                  aria-hidden="true"
                  className="grid size-9 shrink-0 place-items-center rounded-lg font-mono text-[0.875rem]"
                  style={{ background: "var(--desk)", color: entry.isDir ? "var(--lamp)" : "var(--soft)" }}
                >
                  {kind.glyph}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-[0.9375rem] font-medium">{results ? entry.path : entry.name}</span>
                  <span className="block truncate text-[0.75rem] text-faint">
                    {entry.isDir ? "Folder" : `${kind.label} · ${fileSizeText(entry.size)}`} · {relative(entry.mtime)}
                  </span>
                </span>
              </button>
              <RowActions
                entry={entry}
                onOpen={() => void openEntry(entry)}
                onEdit={async () => {
                  try {
                    setEditing({ path: entry.path, text: await files.readText(entry.path) });
                  } catch {
                    setError("This file can't be edited as text.");
                  }
                }}
                onRename={() => {
                  const name = askName("New name", entry.name);
                  if (name && name !== entry.name) void act(() => files.rename(entry.path, join(name)));
                }}
                onCopy={() => {
                  const name = askName("Copy name", `copy of ${entry.name}`);
                  if (name) void act(() => files.copy(entry.path, join(name)));
                }}
                onDelete={() => {
                  const ok = window.confirm(`Delete ${entry.name}${entry.isDir ? " and everything in it" : ""}? This can't be undone.`);
                  if (ok) void act(() => files.remove(entry.path, entry.isDir));
                }}
              />
            </li>
          );
        })}
      </ul>

      <p className="border-t border-line px-3 py-2 text-[0.75rem] text-faint">
        {native
          ? "Stored in Underdesk's own folder on this phone."
          : "Browser preview. On the phone these are real files in Underdesk's folder."}
      </p>

      {subtitling && (
        <Subtitles
          onClose={() => setSubtitling(false)}
          onSaved={(saved) => void refresh(parentOf(saved))}
        />
      )}
      {viewing && (
        <Sheet
          title={baseName(viewing.path)}
          subtitle={`${viewing.text.length} characters`}
          onClose={() => setViewing(null)}
          footer={
            <>
              <CopyButton text={viewing.text} />
              <Button
                variant="main"
                onClick={() => {
                  setEditing(viewing);
                  setViewing(null);
                }}
              >
                <IconEdit size={15} />
                Edit
              </Button>
            </>
          }
        >
          <pre className="max-h-[60dvh] overflow-auto whitespace-pre-wrap break-words rounded-xl border border-line bg-sheet p-3 font-mono text-[0.8125rem]">
            {viewing.text || "(empty file)"}
          </pre>
        </Sheet>
      )}

      {editing && (
        <Sheet
          title={`Edit ${baseName(editing.path)}`}
          onClose={() => setEditing(null)}
          footer={
            <>
              <Button variant="line" onClick={() => setEditing(null)}>
                Cancel
              </Button>
              <Button
                variant="main"
                onClick={() =>
                  void act(async () => {
                    await files.writeText(editing.path, editing.text);
                    setEditing(null);
                  })
                }
              >
                Save
              </Button>
            </>
          }
        >
          <textarea
            aria-label="File text"
            value={editing.text}
            onChange={(e) => setEditing({ ...editing, text: e.target.value })}
            className="field min-h-[50dvh] font-mono text-[0.875rem]"
          />
        </Sheet>
      )}
    </div>
  );
}

function RowActions({
  entry,
  onOpen,
  onEdit,
  onRename,
  onCopy,
  onDelete,
}: {
  entry: Entry;
  onOpen(): void;
  onEdit(): void;
  onRename(): void;
  onCopy(): void;
  onDelete(): void;
}) {
  const [open, setOpen] = useState(false);
  const items: { label: string; run(): void; danger?: boolean }[] = [
    { label: entry.isDir ? "Open" : "View", run: onOpen },
    ...(!entry.isDir ? [{ label: "Edit text", run: onEdit }] : []),
    { label: "Rename", run: onRename },
    ...(!entry.isDir ? [{ label: "Copy", run: onCopy }] : []),
    { label: "Delete", run: onDelete, danger: true },
  ];
  return (
    <div className="relative">
      <IconButton label={`Actions for ${entry.name}`} aria-expanded={open} onClick={() => setOpen((v) => !v)}>
        <IconDots size={18} />
      </IconButton>
      {open && (
        <>
          <div className="fixed inset-0 z-10" onClick={() => setOpen(false)} aria-hidden="true" />
          <div role="menu" className="card absolute right-0 z-20 mt-1 w-44 overflow-hidden py-1">
            {items.map((item) => (
              <button
                key={item.label}
                role="menuitem"
                className={`flex w-full items-center gap-2 px-3 py-2.5 text-left text-[0.875rem] hover:bg-sheet ${item.danger ? "text-danger" : ""}`}
                onClick={() => {
                  setOpen(false);
                  item.run();
                }}
              >
                {item.danger && <IconTrash size={14} />}
                {item.label}
              </button>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
