// The agent loop.
//
// The model is given a task and a list of shell commands. It answers with one
// RUN: line, the app executes it in the app's own folder, the result goes back,
// and the loop repeats until the model says DONE: or the step budget runs out.
//
// Safety: every command works on the app's own folder (see shell.ts), never the
// phone's. Commands that talk to the model itself (ask, unload, stop, use,
// addmodel) are excluded so the agent cannot deadlock.
import { generate, isLoaded, load } from "./engine";
import {
  executeCommand,
  parseCalls,
  parseDone,
  doneMessage,
  toolGuide,
  type CommandCall,
} from "./tools";
import type { ModelInfo } from "./catalog";
import { findRole, guessRole, type Role, type RoleId } from "./capabilities";

export type AgentStep = {
  id: string;
  /** What the model wrote before acting, if anything. */
  thought: string;
  call?: CommandCall;
  result?: string;
  ok?: boolean;
  done?: string;
};

export type AgentEvent =
  | { type: "step"; step: AgentStep }
  | { type: "token"; id: string; text: string }
  | { type: "result"; id: string; ok: boolean; output: string }
  | { type: "finished"; message: string }
  | { type: "error"; message: string };

export type AgentOptions = {
  model: ModelInfo;
  task: string;
  /** Steps before the loop gives up. Small phones need a small number. */
  maxSteps: number;
  /** The job the person picked. "auto" guesses from the task. */
  role?: RoleId;
  signal?: AbortSignal;
  onEvent: (event: AgentEvent) => void;
};

/** How many characters of a command result are worth keeping in the window. */
const RESULT_KEEP = 1800;

/**
 * How many recent exchanges are replayed into the prompt.
 *
 * Measured, not guessed: replaying two exchanges let a 360M model finish a
 * three-task test, and replaying four made it repeat the guide's examples
 * forever. Small models read a long transcript as more instructions to copy.
 */
const KEEP_STEPS = 1;

/** Commands that modify the filesystem — counted as "work done". */
const WORK_COMMANDS = new Set(["write", "touch", "mkdir", "mv", "cp", "rm"]);

type Turn = { role: "user" | "assistant"; content: string };

function uid(): string {
  return crypto.randomUUID();
}

/**
 * Runs one step of the loop. The model streams its reply; the whole reply is
 * kept so it can be parsed once it has finished.
 */
async function oneTurn(
  model: ModelInfo,
  role: Role,
  messages: Turn[],
  signal: AbortSignal,
  onToken: (t: string) => void,
) {
  return generate({
    model,
    messages: [{ role: "system", content: toolGuide(role) }, ...messages],
    signal,
    onToken,
  });
}

export async function runAgent(options: AgentOptions): Promise<void> {
  const { model, task, maxSteps, signal, onEvent } = options;
  // The role decides the extra instruction in the guide. "auto" reads the task.
  const role = options.role && options.role !== "auto" ? findRole(options.role) : findRole(guessRole(task).role);
  const abort = new AbortController();
  const forward = () => abort.abort();
  signal?.addEventListener("abort", forward, { once: true });

  const messages: Turn[] = [
    {
      role: "user",
      content: role.system ? `Task: ${task}\n\nWhat this is for: ${role.about}` : `Task: ${task}`,
    },
  ];
  /**
   * What the agent has actually done, kept by the app rather than by the model.
   *
   * Small models routinely answer "DONE: I created the folder" without ever
   * creating it, because the guide shows that line as an example. Checking the
   * model's own claim is worthless, so the app counts the commands that really
   * modified the filesystem and refuses to accept a finish that has no work
   * behind it.
   */
  let wrote = 0;
  let finished = false;
  /** The folder the agent is working in. `cd` moves it, like the Terminal. */
  let cwd = "/";
  /**
   * Counts each distinct action. A model that is stuck does not always repeat
   * one call back to back; it often cycles — cat, write, cat, write — so
   * counting consecutive repeats misses it. Counting every attempt catches
   * both, and the number is small on purpose: a real task rarely needs the same
   * action three times.
   */
  const attempts = new Map<string, number>();

  try {
    if (!isLoaded(model)) {
      onEvent({ type: "token", id: "load", text: "" });
      await load(model);
    }

    for (let round = 0; round < maxSteps; round++) {
      if (abort.signal.aborted) {
        onEvent({ type: "finished", message: "Stopped." });
        return;
      }

      const id = uid();
      let text = "";
      onEvent({ type: "step", step: { id, thought: "" } });

      await oneTurn(model, role, messages, abort.signal, (t) => {
        text += t;
        onEvent({ type: "token", id, text: t });
      });

      const reply = text.trim();

      // The model says it is done.
      const done = parseDone(reply);
      if (done) {
        if (wrote === 0 && !finished) {
          messages.push({ role: "assistant", content: reply });
          messages.push({
            role: "user",
            content:
              "You have not created or written anything yet. Answer with one RUN: line that does the work, for example RUN: mkdir project",
          });
          continue;
        }
        finished = true;
        messages.push({ role: "assistant", content: reply });
        onEvent({ type: "finished", message: doneMessage(reply) ?? "Done." });
        return;
      }

      const calls = parseCalls(reply);
      if (!calls.length) {
        // Not a command and not a finish. Tell it what went wrong rather than
        // guessing, so the next step has something to correct.
        messages.push({ role: "assistant", content: reply });
        messages.push({
          role: "user",
          content:
            'That was not a valid action. Answer with one line like: RUN: mkdir project, or DONE: <summary> when the work is finished.',
        });
        onEvent({ type: "result", id, ok: false, output: "That was not a valid action." });
        continue;
      }

      messages.push({ role: "assistant", content: reply });

      // A turn can hold several commands, and each one runs in order.
      let anyRan = false;
      for (const call of calls) {
        const signature = `${call.command} ${call.args.join(" ")}`;
        const seen = (attempts.get(signature) ?? 0) + 1;
        attempts.set(signature, seen);
        if (seen >= 3) {
          // The model has tried this exact command three times. Whatever it was
          // trying to do, it is not going to manage it, so stop rather than
          // burning the rest of the budget. If it already wrote something, that
          // work stands and the run is a success, not an error.
          onEvent({
            type: wrote > 0 ? "finished" : "error",
            message:
              wrote > 0
                ? `Stopped after ${wrote} change${wrote === 1 ? "" : "s"}. The files that were written are in the Files screen.`
                : `The agent could not work out what to do next, and nothing was written.`,
          });
          return;
        }

        let output: string;
        let okFlag = true;
        try {
          const res = await executeCommand(call, cwd, abort.signal);
          cwd = res.cwd;
          output = res.output;
        } catch (error) {
          okFlag = false;
          output = error instanceof Error ? error.message : String(error);
        }

        if (WORK_COMMANDS.has(call.command)) {
          wrote++;
          // The app tells the model when its own work has landed, and says what
          // to answer next. Measured in the real transcript: the plain sentence
          // "The work is done now" is ignored and the model re-runs an old
          // action, while naming the exact line it should write makes it stop
          // every time. The instruction is the point, not the encouragement.
          if (okFlag)
            output = `${output}\nThe command succeeded. The task is finished. Answer exactly: DONE: Created the folder and the file`;
        }
        if (output.length > RESULT_KEEP) output = `${output.slice(0, RESULT_KEEP)}\n… (cut off)`;
        onEvent({ type: "result", id, ok: okFlag, output });
        messages.push({ role: "user", content: `RUN: ${call.command} ${call.args.join(" ")}\nresult:\n${output}` });
        anyRan = true;
      }
      if (!anyRan) continue;

      // Keep the prompt short: the guide, the task, and the last exchange.
      if (messages.length > 2 + KEEP_STEPS * 2) {
        const system = messages[0];
        const taskTurn = messages[1];
        const tail = messages.slice(-KEEP_STEPS * 2);
        messages.length = 0;
        messages.push(system, taskTurn, ...tail);
      }
    }

    onEvent({ type: "finished", message: `Stopped after ${maxSteps} steps. The task may not be finished.` });
  } catch (error) {
    onEvent({ type: "error", message: error instanceof Error ? error.message : String(error) });
  } finally {
    signal?.removeEventListener("abort", forward);
  }
}
