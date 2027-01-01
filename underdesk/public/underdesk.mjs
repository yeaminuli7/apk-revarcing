#!/usr/bin/env node
// Underdesk from the terminal. One file, no dependencies, Node.js 20 or newer.
import { chmodSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { homedir, hostname } from "node:os";
import { join } from "node:path";
import { createInterface } from "node:readline";
import { parseArgs } from "node:util";

const CONFIG_DIR = join(homedir(), ".underdesk");
const CONFIG_FILE = join(CONFIG_DIR, "cli.json");

const HELP = `Underdesk runs AI models on your own computer.

Usage: underdesk <command> [options]

Account
  login [--url URL] [--email EMAIL]   Sign in and remember this terminal
  logout                              Forget this terminal

Models
  status                              Memory, processor and loaded model
  models                              Installed models and ones to download
  search <words>                      Search Hugging Face
  files <owner/name>                  Files in a Hugging Face model
  pull <id>                           Download a model from the list
  pull <owner/name> <file.gguf>       Download any single GGUF file
  load <model>                        Load a model into memory
  unload                              Free the memory
  rm <model>                          Delete a model from disk

Talking
  chat [--as NAME] [--model M] [--chat ID]
                                      Talk in the terminal
  ask <question> [--as NAME] [--model M] [--no-save]
                                      One answer, then exit. Piped text is added
  chats                               List chats
  chats show|rm <id>
  chats rename <id> <title>
  assistants                          List assistants

Memory
  memory                              List memories
  memory add <text> [--always]
  memory edit <id> <text>
  memory rm <id>

Speed
  tune [model]                        Find the fastest thread count
  config                              Show engine settings
  config set <name> <value>           threads, contextSize, keepAliveMinutes, useGpu

Add --json to status, models, chats, memory, assistants or config for scripts.
UNDERDESK_URL and UNDERDESK_TOKEN override the saved sign-in.
`;

class Stop extends Error {}
const fail = (message) => {
  throw new Stop(message);
};

const color = process.stdout.isTTY && !process.env.NO_COLOR;
const paint = (code) => (s) => (color ? `\x1b[${code}m${s}\x1b[0m` : String(s));
const bold = paint("1");
const dim = paint("2");
const amber = paint("33");
const out = (s = "") => process.stdout.write(`${s}\n`);
const note = (s) => process.stderr.write(`${s}\n`);

const size = (n) =>
  n >= 1e9 ? `${(n / 1e9).toFixed(1)} GB` : `${Math.round(n / 1e6)} MB`;
const short = (id) => id.slice(0, 8);
const slug = (s) => s.toLowerCase().replace(/[^a-z0-9.]+/g, "-");

function table(rows) {
  const widths = [];
  for (const row of rows)
    row.forEach((cell, i) => (widths[i] = Math.max(widths[i] ?? 0, String(cell).length)));
  for (const row of rows)
    out(row.map((cell, i) => (i === row.length - 1 ? cell : String(cell).padEnd(widths[i]))).join("  "));
}

function meter(share, width = 28) {
  const full = Math.max(0, Math.min(width, Math.round(share * width)));
  return amber("█".repeat(full)) + dim("░".repeat(width - full));
}

/** Rewrites one line on a terminal; stays silent when output is piped. */
const progress = (text) => {
  if (process.stderr.isTTY) process.stderr.write(`\r\x1b[2K${text}`);
};
const endProgress = () => {
  if (process.stderr.isTTY) process.stderr.write("\r\x1b[2K");
};

// --- Connection -----------------------------------------------------------

function saved() {
  try {
    return JSON.parse(readFileSync(CONFIG_FILE, "utf8"));
  } catch {
    return {};
  }
}
const baseUrl = () => process.env.UNDERDESK_URL ?? saved().url ?? "http://localhost:3000";

async function call(method, path, body, url = baseUrl()) {
  const token = process.env.UNDERDESK_TOKEN ?? saved().token;
  let res;
  try {
    res = await fetch(url + path, {
      method,
      headers: {
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    fail(`Can't reach Underdesk at ${url}. Is it running? Use "underdesk login --url" to change the address.`);
  }
  if (res.status === 401 && !path.startsWith("/api/auth")) {
    fail(`You're not signed in. Run "underdesk login" first.`);
  }
  if (!res.ok) {
    const data = await res.json().catch(() => null);
    fail(data?.error ?? `The app replied with error ${res.status}.`);
  }
  return res;
}
const api = async (...args) => (await call(...args)).json();

async function* events(res) {
  let rest = "";
  const decoder = new TextDecoder();
  for await (const chunk of res.body) {
    const lines = (rest + decoder.decode(chunk, { stream: true })).split("\n");
    rest = lines.pop();
    for (const line of lines) if (line) yield JSON.parse(line);
  }
}

/** Finds one thing by id, start of id, or name. */
function pick(list, key, what, nameOf = (x) => x.name) {
  if (!key) fail(`Say which ${what}. For example its name or the first letters of its id.`);
  const wanted = slug(key);
  const exact = list.filter((x) => x.id === key || slug(nameOf(x)) === wanted);
  const found = exact.length
    ? exact
    : list.filter((x) => x.id.startsWith(key.toLowerCase()) || slug(nameOf(x)).includes(wanted));
  if (found.length === 1) return found[0];
  if (found.length === 0) fail(`No ${what} matches "${key}".`);
  fail(`"${key}" matches several: ${found.map((x) => `${nameOf(x)} (${short(x.id)})`).join(", ")}.`);
}

// --- Asking for input -----------------------------------------------------

function prompt(question, { hidden = false } = {}) {
  return new Promise((resolve, reject) => {
    const rl = createInterface({ input: process.stdin, output: process.stderr, terminal: process.stdin.isTTY });
    if (hidden && process.stdin.isTTY) {
      rl._writeToOutput = (text) => {
        if (text.includes(question)) process.stderr.write(question);
      };
    }
    let answered = false;
    rl.question(question, (answer) => {
      answered = true;
      rl.close();
      if (hidden) process.stderr.write("\n");
      resolve(answer.trim());
    });
    rl.on("close", () => {
      if (!answered) reject(new Stop("Cancelled."));
    });
  });
}

async function confirm(question, yes) {
  if (yes) return;
  if (!process.stdin.isTTY) fail("Add --yes to confirm when this isn't run by hand.");
  if (!/^y(es)?$/i.test(await prompt(`${question} [y/N] `))) fail("Nothing was changed.");
}

async function readStdin() {
  if (process.stdin.isTTY) return "";
  let text = "";
  for await (const chunk of process.stdin) text += chunk;
  return text.trim();
}

// --- Talking --------------------------------------------------------------

const PHASES = {
  waiting: "Waiting for another task to finish",
  loading: "Loading the model",
  reading: "Reading",
};

/** Prints a reply as it arrives. Returns false if it was stopped by Ctrl+C. */
async function printReply(chatId, content) {
  const res = await call("POST", `/api/chats/${chatId}/messages`, { content });
  let stopped = false;
  const onInterrupt = () => {
    stopped = true;
    call("POST", `/api/chats/${chatId}/stop`).catch(() => {});
  };
  process.on("SIGINT", onInterrupt);
  let started = false;
  try {
    for await (const event of events(res)) {
      if (event.type === "snapshot") {
        const n = event.userMessage.recalled?.length;
        if (n) note(dim(`Recalled ${n} ${n === 1 ? "thing" : "things"} from earlier`));
        progress(dim(PHASES[event.phase] ?? ""));
        if (event.text) {
          endProgress();
          started = true;
          process.stdout.write(event.text);
        }
      } else if (event.type === "phase" && PHASES[event.phase]) {
        progress(dim(PHASES[event.phase]));
      } else if (event.type === "saved") {
        endProgress();
        note(dim(`Saved to memory: ${event.text}`));
      } else if (event.type === "thought" && !started) {
        progress(dim("Thinking it through"));
      } else if (event.type === "text") {
        if (!started) endProgress();
        started = true;
        process.stdout.write(event.text);
      } else if (event.type === "error") {
        endProgress();
        fail(event.error);
      } else if (event.type === "done") {
        endProgress();
        if (started) out();
        const stats = event.message?.stats;
        if (stats) {
          note(
            dim(
              `${event.message.modelName}, ${stats.tokensPerSecond.toFixed(0)} tokens a second${event.message.stopped ? ", stopped" : ""}`,
            ),
          );
        }
      }
    }
  } finally {
    process.off("SIGINT", onInterrupt);
  }
  return !stopped;
}

async function chatOptions(flags) {
  const assistantId = flags.as
    ? pick((await api("GET", "/api/assistants")).assistants, flags.as, "assistant").id
    : null;
  const modelId = flags.model
    ? pick((await api("GET", "/api/models")).models, flags.model, "model").id
    : null;
  return { assistantId, modelId };
}

async function talk(flags) {
  const options = await chatOptions(flags);
  let chat = null;
  if (flags.chat) {
    chat = pick((await api("GET", "/api/chats")).chats, flags.chat, "chat", (c) => c.title);
    if (flags.as || flags.model) {
      await api("PATCH", `/api/chats/${chat.id}`, {
        ...(flags.as ? { assistantId: options.assistantId } : {}),
        ...(flags.model ? { modelId: options.modelId } : {}),
      });
    }
    const { messages } = await api("GET", `/api/chats/${chat.id}`);
    for (const m of messages.slice(-4)) {
      out(m.role === "user" ? `${bold("You:")} ${m.content}` : m.content);
      out();
    }
  }
  note(dim("Type a message. /new starts over, /exit leaves, Ctrl+C stops a reply."));

  const rl = createInterface({ input: process.stdin, output: process.stdout, prompt: bold("You: ") });
  let replying = false;
  rl.on("SIGINT", () => (replying ? process.emit("SIGINT") : rl.close()));
  rl.prompt();
  for await (const line of rl) {
    const text = line.trim();
    if (text === "/exit" || text === "/quit") break;
    if (text === "/new") {
      chat = null;
      note(dim("New chat."));
    } else if (text.startsWith("/")) {
      note("Commands are /new and /exit.");
    } else if (text) {
      try {
        chat ??= await api("POST", "/api/chats", { title: text, ...options });
        replying = true;
        await printReply(chat.id, text);
      } catch (error) {
        if (!(error instanceof Stop)) throw error;
        note(error.message);
      }
      replying = false;
      out();
    }
    rl.prompt();
  }
  rl.close();
  if (chat) note(dim(`\nContinue later with: underdesk chat --chat ${short(chat.id)}`));
}

// --- Downloads ------------------------------------------------------------

async function follow(modelId) {
  let detached = false;
  const onInterrupt = () => (detached = true);
  process.once("SIGINT", onInterrupt);
  try {
    for (;;) {
      const model = (await api("GET", "/api/models")).models.find((m) => m.id === modelId);
      if (!model) fail("The download was removed.");
      if (model.status === "ready") {
        endProgress();
        return out(`${model.name} is ready. Try: underdesk chat --model ${slug(model.name)}`);
      }
      if (model.status === "failed") {
        endProgress();
        fail(model.error ?? "The download failed.");
      }
      if (model.status === "paused") {
        endProgress();
        return out("The download is paused. Pull it again to continue.");
      }
      if (detached) {
        endProgress();
        return out("The download carries on in the app. Pull it again to watch it.");
      }
      const share = model.downloadedBytes / model.sizeBytes;
      progress(
        model.status === "verifying"
          ? "Checking the file"
          : `${meter(share)} ${size(model.downloadedBytes)} of ${size(model.sizeBytes)}${model.speed ? `, ${size(model.speed)}/s` : ""}`,
      );
      await new Promise((r) => setTimeout(r, 700));
    }
  } finally {
    process.off("SIGINT", onInterrupt);
  }
}

// --- Commands -------------------------------------------------------------

const json = (value) => out(JSON.stringify(value, null, 2));

const commands = {
  async login(_, flags) {
    const url = (flags.url ?? baseUrl()).replace(/\/+$/, "");
    if (!/^https?:\/\//.test(url)) fail("The address should start with http:// or https://");
    const email = flags.email ?? (await prompt("Email: "));
    const password = process.env.UNDERDESK_PASSWORD ?? (await prompt("Password: ", { hidden: true }));
    const { token, name } = await api(
      "POST",
      "/api/auth/token",
      { email, password, label: hostname().slice(0, 80) || "Terminal" },
      url,
    );
    mkdirSync(CONFIG_DIR, { recursive: true });
    writeFileSync(CONFIG_FILE, JSON.stringify({ url, token }), { mode: 0o600 });
    chmodSync(CONFIG_FILE, 0o600);
    out(`Signed in as ${name}.`);
  },

  async logout() {
    try {
      const { sessions } = await api("GET", "/api/sessions");
      const current = sessions.find((s) => s.current);
      if (current) await api("DELETE", `/api/sessions/${current.id}`);
    } catch (error) {
      if (!(error instanceof Stop)) throw error;
    }
    rmSync(CONFIG_FILE, { force: true });
    out("Signed out.");
  },

  async status(_, flags) {
    const s = await api("GET", "/api/engine");
    if (flags.json) return json(s);
    const model = s.loaded?.sizeBytes ?? 0;
    const used = s.memory.total - s.memory.free + model;
    out(`Memory     ${meter(used / s.memory.total)} ${size(Math.max(0, s.memory.free - model))} free of ${size(s.memory.total)}`);
    out(`Processor  ${s.cpu.name}, ${s.cpu.threads} threads`);
    if (s.loading) out(`Model      Loading ${s.loading.name}, ${Math.round(s.loading.progress * 100)}%`);
    else if (s.loaded) out(`Model      ${s.loaded.name}, ${s.loaded.threads} threads, ${s.loaded.contextSize} tokens of conversation`);
    else out("Model      None loaded");
    if (s.activity) out(`Busy       ${s.activity}${s.waiting ? `, ${s.waiting} waiting` : ""}`);
  },

  async models(_, flags) {
    const data = await api("GET", "/api/models");
    if (flags.json) return json(data);
    out(bold("On this machine"));
    if (data.models.length === 0) out("Nothing yet.");
    else
      table(
        data.models.map((m) => [
          short(m.id),
          m.name,
          size(m.sizeBytes),
          m.status === "ready" ? "" : `${m.status} ${Math.floor((m.downloadedBytes / (m.sizeBytes || 1)) * 100)}%`,
        ]),
      );
    out();
    out(bold("Ready to pull"));
    const have = new Set(data.models.map((m) => `${m.repo}/${m.remotePath}`));
    const fits = { easy: "fits", tight: "tight fit", "too-large": "too large" };
    table(
      data.catalog
        .filter((m) => !have.has(`${m.repo}/${m.path}`))
        .map((m) => [m.id, size(m.sizeBytes), fits[m.fit], m.recommended ? "suggested for this computer" : m.kind]),
    );
  },

  async search(args) {
    if (!args.length) fail("Say what to search for.");
    const { results } = await api("GET", `/api/hub/search?q=${encodeURIComponent(args.join(" "))}`);
    if (!results.length) return out("No text models match that.");
    table(results.map((r) => [r.repo, `${Intl.NumberFormat("en", { notation: "compact" }).format(r.downloads)} downloads`]));
    out(dim("\nSee what one offers with: underdesk files <owner/name>"));
  },

  async files([repo]) {
    if (!repo) fail("Say which model, as owner/name.");
    const { files } = await api("GET", `/api/hub/files?repo=${encodeURIComponent(repo)}`);
    if (!files.length) return out("Nothing there can run on its own.");
    const fits = { easy: "fits", tight: "tight fit", "too-large": "too large" };
    table(files.map((f) => [f.path, size(f.sizeBytes), fits[f.fit]]));
    out(dim(`\nDownload one with: underdesk pull ${repo} <file>`));
  },

  async pull([first, path]) {
    if (!first) fail(`Say what to download. "underdesk models" lists them.`);
    if (path) return follow((await api("POST", "/api/models", { repo: first, path })).id);
    if (first.includes("/")) fail(`Add the file to download. "underdesk files ${first}" lists them.`);
    const { models, catalog } = await api("GET", "/api/models");
    const entry = catalog.find((m) => m.id === first.toLowerCase());
    if (!entry) {
      const existing = pick(models, first, "model");
      if (existing.status !== "ready") await api("PATCH", `/api/models/${existing.id}`, { action: "resume" });
      return follow(existing.id);
    }
    return follow((await api("POST", "/api/models", { catalogId: entry.id })).id);
  },

  async load([key]) {
    const model = pick((await api("GET", "/api/models")).models, key, "model");
    progress(`Loading ${model.name}`);
    const s = await api("POST", "/api/engine/load", { modelId: model.id });
    endProgress();
    out(`${s.loaded.name} is loaded and using ${s.loaded.threads} threads.`);
  },

  async unload() {
    await api("POST", "/api/engine/unload");
    out("Memory freed.");
  },

  async rm([key], flags) {
    const model = pick((await api("GET", "/api/models")).models, key, "model");
    await confirm(`Delete ${model.name} (${size(model.sizeBytes)}) from disk?`, flags.yes);
    await api("DELETE", `/api/models/${model.id}`);
    out(`Deleted ${model.name}.`);
  },

  chat: (_, flags) => talk(flags),

  async ask(args, flags) {
    const question = [args.join(" ").trim(), await readStdin()].filter(Boolean).join("\n\n");
    if (!question) fail("Write a question after ask, or pipe some text in.");
    const chat = await api("POST", "/api/chats", { title: question.slice(0, 400), ...(await chatOptions(flags)) });
    try {
      await printReply(chat.id, question);
    } finally {
      if (flags["no-save"]) await api("DELETE", `/api/chats/${chat.id}`);
    }
  },

  async chats([action, key, ...rest], flags) {
    const { chats } = await api("GET", "/api/chats");
    if (!action) {
      if (flags.json) return json(chats);
      if (!chats.length) return out("No chats yet.");
      return table(chats.map((c) => [short(c.id), new Date(c.updatedAt).toLocaleDateString("en-CA"), c.title]));
    }
    if (!["show", "rename", "rm"].includes(action)) fail("Use chats show, chats rename or chats rm.");
    const chat = pick(chats, key, "chat", (c) => c.title);
    if (action === "show") {
      const { messages } = await api("GET", `/api/chats/${chat.id}`);
      if (flags.json) return json(messages);
      for (const m of messages) out(`${bold(m.role === "user" ? "You" : m.modelName)}\n${m.content}\n`);
    } else if (action === "rename") {
      await api("PATCH", `/api/chats/${chat.id}`, { title: rest.join(" ") });
      out("Renamed.");
    } else {
      await confirm(`Delete "${chat.title}"?`, flags.yes);
      await api("DELETE", `/api/chats/${chat.id}`);
      out("Deleted.");
    }
  },

  async assistants(_, flags) {
    const { assistants } = await api("GET", "/api/assistants");
    if (flags.json) return json(assistants);
    if (!assistants.length) return out("No assistants. Create one in the app.");
    table(assistants.map((a) => [short(a.id), a.name, a.instructions.replace(/\s+/g, " ").slice(0, 60)]));
  },

  async memory([action, ...rest], flags) {
    if (action === "add") {
      await api("POST", "/api/memories", { content: rest.join(" "), pinned: Boolean(flags.always) });
      return out("Saved.");
    }
    const { memories } = await api("GET", "/api/memories");
    if (!action) {
      if (flags.json) return json(memories);
      if (!memories.length) return out(`Nothing saved. Try: underdesk memory add "I prefer short answers" --always`);
      return table(memories.map((m) => [short(m.id), m.pinned ? "always" : "", m.content.replace(/\s+/g, " ")]));
    }
    if (!["edit", "rm"].includes(action)) fail("Use memory add, memory edit or memory rm.");
    const memory = pick(memories, rest[0], "memory", (m) => m.content);
    if (action === "edit") {
      const content = rest.slice(1).join(" ");
      if (!content) fail("Write the new text after the id.");
      await api("PATCH", `/api/memories/${memory.id}`, { content, ...(flags.always ? { pinned: true } : {}) });
      return out("Saved.");
    }
    await confirm(`Delete "${memory.content.slice(0, 60)}"?`, flags.yes);
    await api("DELETE", `/api/memories/${memory.id}`);
    out("Deleted.");
  },

  async tune([key]) {
    const ready = (await api("GET", "/api/models")).models.filter((m) => m.status === "ready");
    if (!ready.length) fail("Download a model first.");
    const model = key ? pick(ready, key, "model") : ready.sort((a, b) => a.sizeBytes - b.sizeBytes)[0];
    out(`Testing ${model.name}. This takes about a minute.`);
    const res = await call("POST", "/api/engine/tune", { modelId: model.id });
    for await (const event of events(res)) {
      if (event.type === "step" && event.result) {
        const r = event.result;
        out(`${String(r.threads).padStart(3)} threads  ${r.writeTps.toFixed(1)} tokens/s writing, ${r.readTps.toFixed(0)} reading`);
      } else if (event.type === "error") fail(event.error);
      else if (event.type === "done" && event.result) out(bold(`Using ${event.result.bestThreads} threads from now on.`));
    }
  },

  async config([action, name, value], flags) {
    const names = ["threads", "contextSize", "keepAliveMinutes", "useGpu"];
    let settings;
    if (action === "set") {
      if (!names.includes(name)) fail(`Settings are ${names.join(", ")}.`);
      if (value === undefined) fail(`Write a value for ${name}.`);
      const parsed = name === "useGpu" ? /^(true|on|yes|1)$/i.test(value) : Number(value);
      if (Number.isNaN(parsed)) fail(`${name} should be a number.`);
      settings = await api("PATCH", "/api/engine/settings", { [name]: parsed });
    } else if (action) fail(`Use "config" or "config set <name> <value>".`);
    else settings = await api("GET", "/api/engine/settings");
    if (flags.json) return json(settings);
    table(names.map((n) => [n, n === "threads" && settings[n] === 0 ? "automatic" : String(settings[n])]));
  },
};

const ALIASES = { ls: "models", list: "models", ps: "status", stop: "unload", run: "chat", memories: "memory" };

async function main() {
  let parsed;
  try {
    parsed = parseArgs({
      allowPositionals: true,
      options: {
        url: { type: "string" },
        email: { type: "string" },
        as: { type: "string" },
        model: { type: "string", short: "m" },
        chat: { type: "string" },
        always: { type: "boolean" },
        "no-save": { type: "boolean" },
        yes: { type: "boolean", short: "y" },
        json: { type: "boolean" },
        help: { type: "boolean", short: "h" },
      },
    });
  } catch (error) {
    fail(`${error.message.split(". ")[0]}. Run "underdesk help" to see the options.`);
  }
  const { values: flags, positionals } = parsed;
  const [typed = "help", ...args] = positionals;
  if (flags.help || typed === "help") return process.stdout.write(HELP);
  const name = ALIASES[typed] ?? typed;
  if (!Object.hasOwn(commands, name)) fail(`There's no "${typed}" command. Run "underdesk help" to see them all.`);
  await commands[name](args, flags);
}

process.stdout.on("error", (error) => {
  if (error.code === "EPIPE") process.exit(0);
  throw error;
});

main().then(
  () => process.exit(0),
  (error) => {
    endProgress();
    note(error instanceof Stop ? error.message : (error?.stack ?? String(error)));
    process.exit(1);
  },
);
