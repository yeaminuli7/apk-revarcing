// The command line. Every command works on the phone's own files and the
// on-device model, so nothing here needs the internet.
import { files, fileSizeText, normalize, parentOf, baseName } from "./files";
import { MODELS, customModel, findModel, isRepoId, recommended, sizeMb } from "./catalog";
import { PICKABLE_ROLES, findRole } from "./capabilities";
import { needsFp16, phoneFit, rank, suggest } from "./recommend";
import { applySettings, deviceProfile, generate, isLoaded, loadedModel, unload } from "./engine";
import { applyAppearance } from "./theme";
import { TIER_LABEL, heapUsedMb, type Dtype } from "./device";
import {
  loadCustomModels,
  loadModelId,
  loadNotes,
  loadSettings,
  saveCustomModels,
  saveModelId,
  saveNotes,
  saveSettings,
} from "./store";

export type Env = {
  cwd: string;
  setCwd(path: string): void;
  print(text: string, continued?: boolean): void;
  /** Lines that replace the last printed line, used for progress. */
  update(text: string): void;
  signal: AbortSignal;
};

/** Splits a line into words, honouring "double" and 'single' quotes. */
export function tokenize(line: string): string[] {
  const out: string[] = [];
  // A quote only starts a quoted word at the beginning of a word. Without that
  // rule an unbalanced quote — `don't` in a sentence, or a reply that opens a
  // quote and never closes it — keeps the `"` attached to whatever word the
  // regex lands on next. Measured on a real transcript: `write notes/x.txt
  // "hello world` used to produce the argument `"hello`.
  const re = /(?:^|(?<=\s))"([^"]*)"|(?:^|(?<=\s))'([^']*)'|(\S+)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(line))) {
    if (m[1] !== undefined) out.push(m[1]);
    else if (m[2] !== undefined) out.push(m[2]);
    else out.push(m[3].replace(/^["']+/, ""));
  }
  return out;
}

/**
 * Works out what a `write` line means.
 *
 * The agent guide tells the model to add a line with `write >> notes/todo.txt
 * buy milk`, while `write notes/todo.txt >> buy milk` is the other spelling
 * people reach for. Both mean "add to the end"; `write file text` replaces the
 * file. Kept as a pure function because the precedence is easy to get wrong and
 * easy to test.
 */
export function writeArgs(args: string[]): { file: string; text: string; append: boolean } | null {
  if (args[0] === ">>") {
    if (args.length < 3) return null;
    return { file: args[1], text: args.slice(2).join(" "), append: true };
  }
  if (args.length < 2) return null;
  if (args[1] === ">>") {
    return { file: args[0], text: args.slice(2).join(" "), append: true };
  }
  return { file: args[0], text: args.slice(1).join(" "), append: false };
}

const HELP = `Files
  pwd                      show the current folder
  ls [path]                list a folder            (ls -l for sizes)
  cd [path]                change folder            (cd .. goes up, cd alone goes home)
  cat <file>               show a text file
  mkdir <folder>           make a folder
  touch <file>             make an empty file
  write <file> <text>      save text into a file    (use >> to add to the end)
  rm [-r] <path>           delete (-r for folders)
  mv <from> <to>           move or rename
  cp <from> <to>           copy a file
  du [path]                how much space is used
  find <name>              search this folder and below

Assistant
  models                   list the models, what fits and what they are good at
  roles                    the best model for each job on this phone
  role <id|auto>           choose the job: code, review, fix, reverse, ...
  use <model>              choose the model for chat and ask
  ask <question>           answer on this phone
  remember <fact>          keep a fact for every chat
  notes                    show remembered facts
  forget <number>          remove a remembered fact
  stop                     stop a reply that is being written

This phone
  device                   memory, cores and the settings it implies
  settings                 show the engine settings
  set <key> <value>        change a setting (set help for the keys)
  theme <light|dark|auto>  change the colours
  addmodel <org/repo>      add a Hugging Face model by hand
  unload                   free the model's memory

Other
  echo <text>              print text
  clear                    clear the screen
  help                     show this list
`;

const SETTABLE: Record<string, (settings: Awaited<ReturnType<typeof loadSettings>>, value: string) => Awaited<ReturnType<typeof loadSettings>>> = {
  dtype: (s, v) => {
    if (!["auto", "q4", "q8", "fp32"].includes(v)) throw new Error("Use auto, q4, q8 or fp32.");
    return { ...s, engine: { ...s.engine, dtype: v as Dtype | "auto" } };
  },
  threads: (s, v) => {
    const n = Number(v);
    if (!Number.isInteger(n) || n < 0 || n > 8) throw new Error("Use 0 (auto) or 1 to 8.");
    return { ...s, engine: { ...s.engine, threads: n } };
  },
  context: (s, v) => {
    const n = Number(v);
    if (!Number.isInteger(n) || n < 256 || n > 32768) throw new Error("Use a number between 256 and 32768.");
    return { ...s, engine: { ...s.engine, contextTokens: n } };
  },
  tokens: (s, v) => {
    const n = Number(v);
    if (!Number.isInteger(n) || n < 16 || n > 4096) throw new Error("Use a number between 16 and 4096.");
    return { ...s, engine: { ...s.engine, maxNewTokens: n } };
  },
  temperature: (s, v) => {
    const n = Number(v);
    if (Number.isNaN(n) || n < 0 || n > 2) throw new Error("Use a number between 0 and 2.");
    return { ...s, engine: { ...s.engine, temperature: n } };
  },
  topp: (s, v) => {
    const n = Number(v);
    if (Number.isNaN(n) || n < 0.05 || n > 1) throw new Error("Use a number between 0.05 and 1.");
    return { ...s, engine: { ...s.engine, topP: n } };
  },
  repeat: (s, v) => {
    const n = Number(v);
    if (Number.isNaN(n) || n < 1 || n > 2) throw new Error("Use a number between 1 and 2.");
    return { ...s, engine: { ...s.engine, repetitionPenalty: n } };
  },
  unload: (s, v) => {
    const n = Number(v);
    if (!Number.isInteger(n) || n < 0 || n > 120) throw new Error("Use minutes, 0 to 120.");
    return { ...s, engine: { ...s.engine, autoUnloadMin: n } };
  },
  guard: (s, v) => {
    if (!["on", "off"].includes(v)) throw new Error("Use on or off.");
    return { ...s, engine: { ...s.engine, guardMemory: v === "on" } };
  },
  direct: (s, v) => {
    if (!["on", "off"].includes(v)) throw new Error("Use on or off.");
    return { ...s, engine: { ...s.engine, directAnswers: v === "on" } };
  },
  memory: (s, v) => {
    if (v === "auto") return { ...s, engine: { ...s.engine, manualMemoryGb: null } };
    const n = Number(v);
    if (Number.isNaN(n) || n < 1 || n > 64) throw new Error("Use auto or a number of gigabytes.");
    return { ...s, engine: { ...s.engine, manualMemoryGb: n } };
  },
  theme: (s, v) => {
    if (!["light", "dark", "auto", "system"].includes(v)) throw new Error("Use light, dark or auto.");
    return { ...s, theme: v === "auto" ? "system" : (v as "light" | "dark") };
  },
};

export async function run(argv: string[], env: Env): Promise<void> {
  const [cmd, ...args] = argv;
  if (!cmd) return;
  const path = (p: string | undefined) => normalize(env.cwd, p ?? ".");
  const need = (n: number, usage: string) => {
    if (args.length < n) throw new Error(`Usage: ${usage}`);
  };

  switch (cmd) {
    case "help":
      return env.print(HELP);
    case "pwd":
      return env.print(env.cwd);
    case "echo":
      return env.print(args.join(" "));
    case "clear":
      return env.print("\u0000clear");

    case "ls": {
      const long = args.includes("-l");
      const target = path(args.find((a) => !a.startsWith("-")));
      const entry = await files.exists(target);
      if (!entry) throw new Error(`ls: ${target}: no such folder`);
      if (!entry.isDir) return env.print(baseName(target));
      const list = await files.list(target);
      if (!list.length) return env.print("(empty)");
      for (const e of list) {
        const label = e.isDir ? `${e.name}/` : e.name;
        env.print(long ? `${e.isDir ? "d" : "-"} ${(await fileSizeText(e.size)).padStart(8)}  ${label}` : label);
      }
      return;
    }

    case "cd": {
      const target = args.length ? path(args[0]) : "/";
      const entry = await files.exists(target);
      if (!entry || !entry.isDir) throw new Error(`cd: ${target}: no such folder`);
      env.setCwd(target);
      return;
    }

    case "cat": {
      need(1, "cat <file>");
      const target = path(args[0]);
      const entry = await files.exists(target);
      if (!entry) throw new Error(`cat: ${target}: no such file`);
      if (entry.isDir) throw new Error(`cat: ${target} is a folder`);
      const text = await files.readText(target);
      return env.print(text.length > 20000 ? `${text.slice(0, 20000)}\n… (${text.length - 20000} more characters)` : text);
    }

    case "mkdir": {
      need(1, "mkdir <folder>");
      const target = path(args[0]);
      if (await files.exists(target)) throw new Error(`mkdir: ${target} already exists`);
      await files.mkdir(target);
      return;
    }

    case "touch": {
      need(1, "touch <file>");
      const target = path(args[0]);
      if (!(await files.exists(target))) await files.writeText(target, "");
      return;
    }

    case "write": {
      const w = writeArgs(args);
      if (!w) throw new Error("Usage: write <file> <text>   or   write >> <file> <text>");
      const target = path(w.file);
      const entry = await files.exists(target);
      if (entry?.isDir) throw new Error(`write: ${target} is a folder`);
      let old = "";
      if (w.append && entry) old = await files.readText(target);
      await files.writeText(target, old ? `${old}${old.endsWith("\n") ? "" : "\n"}${w.text}` : w.text);
      return env.print(`${w.append ? "Added to" : "Saved"} ${target}`);
    }

    case "rm": {
      const recursive = args.includes("-r") || args.includes("-rf");
      const targets = args.filter((a) => !a.startsWith("-"));
      need(1, "rm [-r] <path>");
      for (const t of targets) {
        const target = path(t);
        if (target === "/") throw new Error("rm: refusing to remove the whole app folder");
        await files.remove(target, recursive);
        env.print(`Removed ${target}`);
      }
      return;
    }

    case "mv":
    case "cp": {
      need(2, `${cmd} <from> <to>`);
      const from = path(args[0]);
      let to = path(args[1]);
      const source = await files.exists(from);
      if (!source) throw new Error(`${cmd}: ${from}: no such file or folder`);
      const dest = await files.exists(to);
      if (dest?.isDir) to = `${to}/${baseName(from)}`;
      if (await files.exists(to)) throw new Error(`${cmd}: ${to} already exists. Remove it first.`);
      if (cmd === "mv") await files.rename(from, to);
      else await files.copy(from, to);
      return env.print(`${cmd === "mv" ? "Moved" : "Copied"} to ${to}`);
    }

    case "du": {
      const target = path(args[0]);
      if (!(await files.exists(target))) throw new Error(`du: ${target}: no such file or folder`);
      return env.print(`${await fileSizeText(await files.size(target))}\t${target}`);
    }

    case "find": {
      need(1, "find <name>");
      const hits = await files.search(env.cwd, args.join(" "));
      if (!hits.length) return env.print("Nothing found.");
      for (const h of hits) env.print(h.path + (h.isDir ? "/" : ""));
      return;
    }

    case "models": {
      const profile = deviceProfile();
      const current = await loadModelId();
      const custom = await loadCustomModels();
      const all = [...MODELS, ...custom.map(customModel)];
      // `models code` shows the ranking for that job instead of the whole list.
      if (args.length) {
        const want = args[0];
        const role = findRole(want);
        if (role.id !== want || want === "auto") throw new Error(`No role called "${want}". Try: roles`);
        const list = rank(role, profile, all);
        for (const s of list.slice(0, 8)) {
          const state = s.verdict === "too-large" ? "does not fit" : s.verdict === "weak" ? "weak match" : s.verdict;
          env.print(`${(s.model.id === current ? "*" : " ") + s.model.name.padEnd(26)} ${state.padEnd(12)} ${s.why}`);
        }
        return env.print(`\nBest for ${role.name.toLowerCase()} on this phone: ${list[0]?.model.name ?? "nothing"}`);
      }
      for (const m of all) {
        const fit = phoneFit(m, profile);
        const mark = m.id === current ? "*" : " ";
        const dtype = fit.dtype === "fp32" ? "full" : fit.dtype === "q8" ? "8-bit" : "4-bit";
        const caps = m.capabilities.length ? `  [${m.capabilities.join(" ")}]` : "";
        // A repository that only ships half-precision files cannot run in this
        // build at all, which is worth saying plainly rather than "too-large".
        const state = needsFp16(m) ? "needs fp16 — cannot run on a phone" : fit.fit;
        env.print(
          `${mark} ${m.name.padEnd(26)} ${needsFp16(m) ? "    -" : String(sizeMb(m, fit.dtype)).padStart(5)} MB  ${dtype.padEnd(5)}  ${String(fit.contextTokens).padStart(5)} tokens  ${state}${caps}`,
        );
      }
      const usable = all.filter((m) => phoneFit(m, profile).fit === "easy").length;
      return env.print(
        `\n* is the one in use. ${profile.memoryGb} GB phone: ${usable} of ${all.length} fit comfortably. Try: models <role> or roles`,
      );
    }

    case "roles": {
      const profile = deviceProfile();
      for (const r of PICKABLE_ROLES) {
        if (r.needs.length === 0) continue;
        const pick = suggest(r, profile);
        const line = pick
          ? `${pick.verdict === "weak" ? "(weak) " : ""}${pick.model.name}`
          : "nothing fits this phone";
        env.print(`${r.id.padEnd(9)} ${r.name.padEnd(22)} ${line}`);
      }
      return env.print("\nType: role <id> to switch, or ask the app to choose with: role auto");
    }

    case "role": {
      need(1, "role <id|auto>  (try: roles)");
      const want = args[0];
      const role = findRole(want);
      if (want !== "auto" && role.id !== want) throw new Error(`No role called "${want}". Try: roles`);
      const settings = await loadSettings();
      const next = { ...settings, role: role.id };
      await saveSettings(next);
      return env.print(`Role: ${role.name}${role.blurb ? ` — ${role.blurb}` : ""}`);
    }

    case "use": {
      need(1, "use <model>");
      const custom = await loadCustomModels();
      const all = [...MODELS, ...custom.map(customModel)];
      const model = all.find((m) => m.id === args[0] || m.name.toLowerCase() === args[0].toLowerCase() || m.repo === args[0]);
      if (!model) throw new Error(`No model called "${args[0]}". Try: models`);
      await saveModelId(model.id);
      return env.print(`Using ${model.name}.`);
    }

    case "ask": {
      need(1, "ask <question>");
      const model = findModel(await loadModelId());
      if (!model) throw new Error("No model is chosen yet. Download one on the Models screen, then use it.");
      const notes = await loadNotes();
      const settings = await loadSettings();
      let shown = false;
      if (!isLoaded(model)) env.update("Loading the model…");
      const question = args.join(" ");
      const direct = model.kind === "reasoning" && settings.engine.directAnswers;
      const result = await generate({
        model,
        signal: env.signal,
        direct,
        messages: [
          {
            role: "system",
            content: notes.length
              ? `You are a helpful assistant. Keep answers short. Facts about the user:\n${notes.map((n) => `- ${n}`).join("\n")}`
              : "You are a helpful assistant. Keep answers short.",
          },
          { role: "user", content: direct ? `${question} /no_think` : question },
        ],
        onToken: (t) => {
          if (!shown) {
            env.update("");
            shown = true;
          }
          env.print(t, true);
        },
        onStats: (stats) => {
          if (stats.tokPerSecond) env.print(`\n[${stats.tokPerSecond.toFixed(1)} tok/s · ${stats.promptTokens} in · ${stats.tokens} out]`);
        },
      });
      if (result.stopped) env.print(" [stopped]");
      return;
    }

    case "remember": {
      need(1, "remember <fact>");
      const fact = args.join(" ").trim();
      const notes = await loadNotes();
      if (!notes.includes(fact)) await saveNotes([...notes, fact]);
      return env.print(`Remembered: ${fact}`);
    }

    case "notes": {
      const notes = await loadNotes();
      if (!notes.length) return env.print("Nothing remembered yet. Try: remember I drink oat milk");
      notes.forEach((n, i) => env.print(`${i + 1}. ${n}`));
      return;
    }

    case "forget": {
      need(1, "forget <number>");
      const notes = await loadNotes();
      const index = Number(args[0]) - 1;
      if (!notes[index]) throw new Error(`There's no note ${args[0]}. Try: notes`);
      const [gone] = notes.splice(index, 1);
      await saveNotes(notes);
      return env.print(`Forgot: ${gone}`);
    }

    case "stop":
      return env.print("Use the Stop button on the Chat screen or press Ctrl+C here.");

    case "device": {
      const p = deviceProfile();
      return env.print(
        [
          `memory      ${p.memoryGb} GB  (${p.memorySource})`,
          `cores       ${p.cores}`,
          `class       ${TIER_LABEL[p.tier]}`,
          `wasm        simd ${p.simd ? "yes" : "no"} · threads ${p.wasmThreads ? "yes" : "no"} · isolated ${p.crossOriginIsolated ? "yes" : "no"}`,
          `context     ${p.budget.contextTokens} tokens`,
          `weights     ${p.budget.dtype}`,
          `reserve     ${p.budget.reserveMb} MB left for Android`,
          `heap        ${heapUsedMb() ?? "?"} MB in use`,
          `suggested   ${recommended(p)?.name ?? "nothing fits — try 4-bit weights"}`,
        ].join("\n"),
      );
    }

    case "settings": {
      const s = await loadSettings();
      const p = deviceProfile();
      return env.print(
        [
          `dtype       ${s.engine.dtype}`,
          `threads     ${s.engine.threads === 0 ? `auto (${p.budget.threads})` : s.engine.threads}`,
          `context     ${s.engine.contextTokens === 0 ? `auto (${p.budget.contextTokens})` : s.engine.contextTokens}`,
          `max tokens  ${s.engine.maxNewTokens}`,
          `temperature ${s.engine.temperature}`,
          `top-p       ${s.engine.topP}`,
          `repeat      ${s.engine.repetitionPenalty}`,
          `unload      ${s.engine.autoUnloadMin === 0 ? "never" : `${s.engine.autoUnloadMin} min`}`,
          `guard       ${s.engine.guardMemory ? "on" : "off"}`,
          `direct      ${s.engine.directAnswers ? "on" : "off"}`,
          `memory      ${s.engine.manualMemoryGb ? `${s.engine.manualMemoryGb} GB` : "auto"}`,
          `theme       ${s.theme}`,
        ].join("\n") + "\n\nset <key> <value> changes one. Keys: " + Object.keys(SETTABLE).join(", "),
      );
    }

    case "set": {
      need(2, "set <key> <value>");
      const [key, value] = args;
      const change = SETTABLE[key];
      if (!change) throw new Error(`No setting called "${key}". Try: set help`);
      const settings = await loadSettings();
      const next = await change(settings, value);
      await saveSettings(next);
      applySettings(next.engine);
      applyAppearance(next);
      return env.print(`${key} = ${value}`);
    }

    case "theme": {
      need(1, "theme <light|dark|auto>");
      const value = args[0];
      if (!["light", "dark", "auto", "system"].includes(value)) throw new Error("Use light, dark or auto.");
      const settings = await loadSettings();
      const next = { ...settings, theme: (value === "auto" ? "system" : value) as typeof settings.theme };
      await saveSettings(next);
      applyAppearance(next);
      return env.print(`Theme: ${next.theme}`);
    }

    case "addmodel": {
      need(1, "addmodel <org/repo>");
      const repo = args[0];
      if (!isRepoId(repo)) throw new Error("Write it as org/name, for example onnx-community/Qwen2.5-0.5B-Instruct");
      const existing = await loadCustomModels();
      if (existing.includes(repo) || MODELS.some((m) => m.repo === repo)) throw new Error("That model is already in the list.");
      await saveCustomModels([...existing, repo]);
      return env.print(`Added ${repo}. Download it on the Models screen.`);
    }

    case "unload": {
      if (!loadedModel()) return env.print("No model is loaded.");
      await unload();
      // The weights are still in the browser cache; only the copy held in
      // memory goes away. Worth saying, so nobody thinks it has to be
      // downloaded again.
      return env.print("The model left memory. Its files are still saved; the next reply loads them again.");
    }

    default:
      throw new Error(`${cmd}: command not found. Type help to see what's available.`);
  }
}

export { parentOf };
