import type { Metadata } from "next";
import { headers } from "next/headers";
import { SessionsList } from "@/components/sessions-list";
import { CopyButton, PageHead } from "@/components/ui";
import { requireUser } from "@/lib/auth";
import { listSessions } from "@/lib/sessions";

export const metadata: Metadata = { title: "Command line" };

const COMMANDS: [string, string][] = [
  ["status", "Memory, processor and the loaded model"],
  ["models", "What you have, and what you can download"],
  ["pull lfm2.5-1.2b", "Download from the list"],
  ["search gemma", "Search Hugging Face"],
  ["files owner/name", "Files in a Hugging Face model"],
  ["pull owner/name file.gguf", "Download any file it shows"],
  ["load, unload, rm", "Load a model, free the memory, delete a model"],
  ["chat", "Talk in the terminal; add --chat to continue an old one"],
  ['ask "question"', "One answer, then exit. Reads piped text too"],
  ["chats", "List chats; chats show, chats rename, chats rm"],
  ["memory", "List memories; memory add, memory edit, memory rm"],
  ["assistants", "List assistants to use with --as"],
  ["tune", "Find the fastest thread count"],
  ["config", "Show engine settings; config set threads 4"],
];

function Command({ children }: { children: string }) {
  return (
    <div className="flex items-center gap-4 rounded-md bg-ink py-2 pr-4 pl-4 text-[#e6edf0]">
      <code className="min-w-0 flex-1 overflow-x-auto py-1 font-mono text-[0.875rem] whitespace-nowrap">{children}</code>
      <CopyButton text={children} className="shrink-0 text-sm font-medium text-[#c3ced3] hover:text-white" />
    </div>
  );
}

export default async function Page() {
  const user = await requireUser();
  const head = await headers();
  const host = head.get("x-forwarded-host") ?? head.get("host") ?? "localhost:3000";
  const proto = (head.get("x-forwarded-proto") ?? "http").split(",")[0].trim();
  const origin = `${proto}://${host}`;
  const terminals = await listSessions(user.id, "cli");

  return (
    <div className="mx-auto grid max-w-3xl grid-cols-1 gap-10 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead title="Command line">
        Everything here also works from a terminal, with the same account, chats and memory. It needs Node.js 20 or newer
        and nothing else.
      </PageHead>

      <section className="grid grid-cols-1 gap-3">
        <h2 className="text-xl font-bold">Set it up</h2>
        <p>Save the tool, then sign in with your email and password.</p>
        <Command>{`curl -o underdesk.mjs ${origin}/underdesk.mjs`}</Command>
        <Command>{`node underdesk.mjs login --url ${origin}`}</Command>
        <p className="mt-2">On Linux and macOS you can shorten it to one word.</p>
        <Command>chmod +x underdesk.mjs &amp;&amp; sudo mv underdesk.mjs /usr/local/bin/underdesk</Command>
      </section>

      <section className="grid grid-cols-1 gap-3">
        <h2 className="text-xl font-bold">Commands</h2>
        <dl className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
          {COMMANDS.map(([command, text]) => (
            <div key={command} className="grid gap-x-6 bg-white px-4 py-2.5 sm:grid-cols-[17rem_1fr]">
              <dt className="font-mono text-[0.875rem] leading-6 break-words">{command}</dt>
              <dd className="text-[0.9375rem] text-soft">{text}</dd>
            </div>
          ))}
        </dl>
        <p className="text-[0.9375rem] text-soft">For example, to summarise a file without opening the browser:</p>
        <Command>{'cat notes.txt | node underdesk.mjs ask "Summarise this in three points"'}</Command>
      </section>

      <section className="grid grid-cols-1 gap-3">
        <h2 className="text-xl font-bold">Signed-in terminals</h2>
        {terminals.length === 0 ? (
          <p className="text-soft">None yet. A terminal appears here after you sign in from it.</p>
        ) : (
          <SessionsList sessions={terminals} action="Sign out" />
        )}
      </section>
    </div>
  );
}
