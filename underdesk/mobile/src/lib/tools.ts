import { run, tokenize, type Env } from "./shell";
import type { Role } from "./capabilities";

// Every command the user can type in the Terminal is available to the agent.
// Commands that talk to the model itself (ask, unload, stop) are excluded —
// the agent is already running inside the model, so those would deadlock.
const EXCLUDED = new Set(["ask", "unload", "stop", "clear", "use", "addmodel"]);

export interface CommandCall {
  command: string;
  args: string[];
}

/**
 * Cleans up the small ways a small model mangles a command line before the
 * parser looks at it: a backtick or a quote wrapped round the line, a ```RUN:```
 * fence, trailing spaces, a period at the end. All of these were seen in real
 * replies from a 360M model.
 */
export function cleanLine(line: string): string {
  return line
    .replace(/^[\s>*•\-\u2022]+/, "")
    .replace(/^```+\s*/i, "")
    .replace(/```+$/, "")
    .replace(/^[`"']+|[`"']+$/g, "")
    .trim()
    .replace(/[.。]+$/, "")
    .trim();
}

/** Parse a RUN: line. The whole line after "RUN:" is the command. */
export function parseCall(line: string): CommandCall | null {
  const clean = cleanLine(line);
  // Models write RUN:, Run:, and occasionally "Run - " or "ACTION:".
  const m = /^\s*(?:RUN|CMD|EXEC|ACTION)\s*[:\-–]\s*(.+)$/i.exec(clean);
  if (!m) return null;
  let raw = m[1].trim();
  // Markdown left over round the command: **RUN:** x, `RUN: x`, or a shell
  // prompt pasted in front ("$ ls", "> ls"). The RUN: itself was already found
  // above, so only what is left after it needs cleaning.
  raw = raw
    .replace(/^[*`_]+/, "")
    .replace(/^[$>]\s+/, "")
    .replace(/^`+/, "")
    .replace(/`+$/, "")
    .trim();
  if (!raw) return null;
  const tokens = tokenize(raw);
  if (!tokens.length) return null;
  // Check the command isn't excluded
  if (EXCLUDED.has(tokens[0].toLowerCase())) return null;
  return { command: tokens[0], args: tokens.slice(1) };
}

/** Extract all RUN lines from a reply. */
export function parseCalls(text: string): CommandCall[] {
  const calls: CommandCall[] = [];
  for (const line of text.split("\n")) {
    const c = parseCall(line);
    if (c) calls.push(c);
  }
  return calls;
}

/**
 * Pulls a fenced block out of a reply, if there is one. Models that have just
 * been asked to write a whole file often answer with the file inside a ```
 * block instead of a RUN: line; the agent can turn that into a write.
 */
export function fencedBlock(text: string): string | null {
  const m = /```[a-zA-Z0-9+#.-]*\n([\s\S]*?)```/.exec(text);
  if (!m) return null;
  const body = m[1].replace(/\s+$/, "");
  return body.length > 20 ? body : null;
}

/** True when the reply says the task is finished. */
export function parseDone(text: string): boolean {
  return /\b(?:DONE|FINISHED|COMPLETE)\s*:\s*/i.test(text);
}

export function doneMessage(text: string): string | null {
  const m = /(?:DONE|FINISHED|COMPLETE)\s*:\s*(.+)$/im.exec(text);
  return m ? m[1].trim() : null;
}

export type CommandResult = { output: string; cwd: string };

/**
 * Run a command the same way the Terminal does. Output is captured, not printed.
 * The folder the command leaves behind is returned so the next step starts there.
 */
export async function executeCommand(
  call: CommandCall,
  cwd: string,
  signal?: AbortSignal,
): Promise<CommandResult> {
  const out: string[] = [];
  let next = cwd;
  const env: Env = {
    cwd,
    signal: signal ?? new AbortController().signal,
    print: (text) => { out.push(text); },
    update: () => {},
    setCwd: (p) => { next = p; },
  };
  await run([call.command, ...call.args], env);
  const text = out.join("");
  return {
    output: text.length > 4000 ? text.slice(0, 4000) + "\n… (truncated)" : text,
    cwd: next,
  };
}

/** Commands shown to the model as its available actions. */
export function commandList(): string {
  return [
    "pwd                        show current folder",
    "ls [path]                  list a folder (ls -l for sizes)",
    "cd [path]                  change folder (cd .. to go up)",
    "cat <path>                 print a file",
    "mkdir <path>               create a folder",
    "touch <path>               create an empty file",
    "write <path> <text>        write a line into a file (write >> <path> <text> to add a line)",
    "rm [-r] <path>             delete a file or folder",
    "mv <from> <to>             rename or move",
    "cp <from> <to>             copy a file",
    "du [path]                  size of a file or folder",
    "find <text>                search this folder and below for a name",
    "echo <text>                print text",
    "help                       show all commands",
    "",
    "models                     list the models and what fits",
    "device                     memory, cores and the settings it implies",
    "settings                   show the engine settings",
    "set <key> <value>          change a setting (set help for the keys)",
    "theme <light|dark|auto>    change the colours",
    "remember <fact>            keep a fact for every chat",
    "notes                      show remembered facts",
    "forget <number>            remove a remembered fact",
  ].join("\n");
}

/** The instruction block that goes into the agent's prompt. */
export function toolGuide(role?: Role): string {
  const extra = role && role.id !== "auto" && role.agent ? `\nWHAT THIS JOB NEEDS\n${role.agent}\n` : "";
  return `You are an agent. You control this device by running shell commands.

RULES
- One command per step. Write it on one line as RUN: <command>
- The last RUN: line in your reply is the one that runs.
- Read a file with cat before you change it.
- Write one line at a time with write. To create a file with several lines, use write once per line.
- To add a line to a file that already has text, use: write >> <path> <text>
- When the task is done, reply with DONE: <one short sentence> and nothing else.
- If a command fails, read the error, fix your command, try again.
- Do not explain. Do not use markdown. Just the RUN: line.
- ask, use, addmodel, unload and stop are not available to you. Everything else is.
${extra}
COMMANDS
${commandList()}

EXAMPLES

Task: make a folder called notes
RUN: mkdir notes

Task: in notes, make a file todo.txt with the line buy milk
RUN: write notes/todo.txt buy milk

Task: add the line call the bank to notes/todo.txt
RUN: write >> notes/todo.txt call the bank

Task: list what is in notes
RUN: ls notes

Task: read the file notes/todo.txt
RUN: cat notes/todo.txt

Task: delete the file notes/todo.txt
RUN: rm notes/todo.txt

Task: show how big the folder notes is
RUN: du notes

Task: find every file with report in the name
RUN: find report

Task: make two files a.txt and b.txt in the folder work
RUN: mkdir work
(next step)
RUN: write work/a.txt hello
(next step)
RUN: write work/b.txt world

Now do the task. Reply with one RUN: line.`;
}
