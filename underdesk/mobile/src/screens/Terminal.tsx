import { useEffect, useRef, useState } from "react";
import { run, tokenize } from "../lib/shell";
import { loadTerminal, saveTerminal } from "../lib/store";
import { IconButton } from "../components/ui";
import { IconPlus, IconRefresh, IconStop, IconTrash } from "../components/icons";

type Line = string;

const QUICK = ["help", "models", "ls -l", "du", "notes", "device"];

export function Terminal() {
  const [cwd, setCwd] = useState("/");
  const [lines, setLines] = useState<Line[]>([]);
  const [input, setInput] = useState("");
  const [busy, setBusy] = useState(false);
  const [history, setHistory] = useState<string[]>([]);
  const [cursor, setCursor] = useState(-1);
  const ready = useRef(false);
  const abort = useRef<AbortController | null>(null);
  const screen = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLInputElement>(null);

  useEffect(() => {
    loadTerminal().then((saved) => {
      setCwd(saved.cwd);
      setLines(saved.lines.length ? saved.lines : ["Underdesk terminal. Type help to get started."]);
      ready.current = true;
    });
  }, []);

  useEffect(() => {
    if (!ready.current) return;
    void saveTerminal({ cwd, lines });
  }, [cwd, lines]);

  useEffect(() => {
    const el = screen.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [lines, busy]);

  function print(text: string, continued = false) {
    if (text === "\u0000clear") return setLines([]);
    setLines((prev) => {
      if (continued && prev.length) {
        const copy = prev.slice();
        copy[copy.length - 1] += text;
        return copy;
      }
      return [...prev, ...text.split("\n")];
    });
  }

  async function execute(line: string) {
    if (!line.trim() || busy) return;
    setLines((prev) => [...prev, `${cwd} $ ${line}`]);
    setBusy(true);
    const controller = new AbortController();
    abort.current = controller;
    try {
      await run(tokenize(line), {
        cwd,
        setCwd,
        print,
        update: (text) => setLines((prev) => [...prev.slice(0, -1), text]),
        signal: controller.signal,
      });
    } catch (error) {
      print(error instanceof Error ? error.message : String(error));
    } finally {
      abort.current = null;
      setBusy(false);
    }
  }

  async function submit() {
    const line = input.trim();
    if (!line) return;
    setInput("");
    setCursor(-1);
    setHistory((h) => [line, ...h.filter((x) => x !== line)].slice(0, 100));
    await execute(line);
  }

  return (
    <section className="flex h-full min-h-0 flex-col bg-[#0b151b] font-mono text-[#dbe6ea]" aria-label="Terminal">
      <div className="flex items-center gap-1 border-b border-[#1d2e38] px-2 py-1.5 text-[0.6875rem] text-[#7f96a1]">
        <span className="flex items-center gap-1.5 px-1">
          <span className="inline-block size-2 rounded-full bg-[#ff5f57]" />
          <span className="inline-block size-2 rounded-full bg-[#febc2e]" />
          <span className="inline-block size-2 rounded-full bg-[#28c840]" />
        </span>
        <span className="ml-1 truncate">underdesk — offline shell</span>
        <span className="ml-auto flex">
          <IconButton label="Clear screen" className="text-[#7f96a1]" onClick={() => setLines([])}>
            <IconTrash size={16} />
          </IconButton>
          <IconButton label="Focus input" className="text-[#7f96a1]" onClick={() => field.current?.focus()}>
            <IconPlus size={16} />
          </IconButton>
        </span>
      </div>

      <div
        ref={screen}
        className="min-h-0 flex-1 overflow-y-auto px-3 py-3 text-[0.8125rem] leading-relaxed"
        onClick={() => field.current?.focus()}
      >
        {lines.map((line, i) => (
          <div
            key={i}
            className="break-words whitespace-pre-wrap"
            style={{
              color: line.startsWith(`${cwd} $`) || / \$ /.test(line.slice(0, 40)) ? "#ffc233" : undefined,
            }}
          >
            {line}
          </div>
        ))}
        {busy && (
          <div className="flex items-center gap-1.5 text-[#ffc233]">
            <IconRefresh size={12} className="animate-spin" />
            working…
          </div>
        )}
      </div>

      <div className="flex gap-1.5 overflow-x-auto border-t border-[#1d2e38] px-2 py-1.5">
        {QUICK.map((q) => (
          <button
            key={q}
            type="button"
            onClick={() => void execute(q)}
            disabled={busy}
            className="shrink-0 rounded-full border border-[#26394a] px-2.5 py-1 text-[0.6875rem] text-[#9db2bc] transition-colors hover:border-[#ffc233] hover:text-[#ffc233] disabled:opacity-40"
          >
            {q}
          </button>
        ))}
      </div>

      <form
        className="flex items-center gap-2 border-t border-[#1d2e38] px-3 py-2"
        onSubmit={(e) => {
          e.preventDefault();
          void submit();
        }}
      >
        <span className="shrink-0 text-[#ffc233]">{cwd} $</span>
        <input
          ref={field}
          aria-label="Command"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "ArrowUp" && history.length) {
              e.preventDefault();
              const next = Math.min(cursor + 1, history.length - 1);
              setCursor(next);
              setInput(history[next]);
            } else if (e.key === "ArrowDown") {
              e.preventDefault();
              const next = Math.max(cursor - 1, -1);
              setCursor(next);
              setInput(next >= 0 ? history[next] : "");
            } else if (e.key === "c" && e.ctrlKey && busy) {
              abort.current?.abort();
            }
          }}
          autoCapitalize="off"
          autoCorrect="off"
          spellCheck={false}
          enterKeyHint="send"
          className="min-w-0 flex-1 bg-transparent py-2 text-[16px] outline-none placeholder:text-[#5d7480]"
          placeholder={busy ? "Press Ctrl+C to stop" : "type help"}
        />
        {busy ? (
          <button
            type="button"
            className="flex items-center gap-1 rounded-md bg-[#26394a] px-2.5 py-1.5 text-[0.75rem]"
            onClick={() => abort.current?.abort()}
          >
            <IconStop size={13} />
            Stop
          </button>
        ) : (
          <button type="submit" className="rounded-md bg-[#ffc233] px-3 py-1.5 text-[0.75rem] font-semibold text-[#20180a]" disabled={!input.trim()}>
            Run
          </button>
        )}
      </form>
    </section>
  );
}
