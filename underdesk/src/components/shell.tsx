"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { useEngine } from "@/components/engine-context";
import { Mark, ProgressBar } from "@/components/ui";
import { api, messageOf } from "@/lib/client";
import { bytes } from "@/lib/format";

const LINKS = [
  ["/models", "Models"],
  ["/assistants", "Assistants"],
  ["/memory", "Memory"],
  ["/cli", "Command line"],
  ["/settings", "Settings"],
] as const;

type ChatLink = { id: string; title: string };

export function Shell({ name, chats, children }: { name: string; chats: ChatLink[]; children: ReactNode }) {
  const drawer = useRef<HTMLDialogElement>(null);
  const path = usePathname();

  // Following a link on a phone should reveal the page behind the menu.
  useEffect(() => drawer.current?.close(), [path]);

  return (
    <div className="flex h-dvh flex-col lg:flex-row">
      <a href="#main" className="btn btn-main fixed top-2 left-2 z-10 -translate-y-20 focus:translate-y-0">
        Skip to content
      </a>
      <header className="flex items-center justify-between px-4 py-2 lg:hidden">
        <Link href="/chat" className="flex items-center gap-2 text-lg font-bold tracking-tight">
          <Mark className="size-6" /> Underdesk
        </Link>
        <button type="button" className="btn btn-line" onClick={() => drawer.current?.showModal()}>
          Menu
        </button>
      </header>
      <dialog
        ref={drawer}
        aria-label="Menu"
        onClick={(e) => e.target === e.currentTarget && drawer.current?.close()}
        className="m-0 h-dvh max-h-none w-[min(20rem,88vw)] max-w-none bg-desk text-ink backdrop:bg-ink/50"
      >
        <div className="flex h-full flex-col">
          <button type="button" className="act absolute top-4 right-4" onClick={() => drawer.current?.close()}>
            Close
          </button>
          <Sidebar name={name} chats={chats} />
        </div>
      </dialog>
      <aside className="hidden w-68 shrink-0 flex-col lg:flex">
        <Sidebar name={name} chats={chats} />
      </aside>
      <main id="main" className="min-h-0 min-w-0 flex-1 overflow-y-auto bg-sheet">
        {children}
      </main>
    </div>
  );
}

function Sidebar({ name, chats }: { name: string; chats: ChatLink[] }) {
  const path = usePathname();
  const router = useRouter();
  const item = (active: boolean) =>
    `block truncate rounded-md px-3 py-1.5 ${active ? "bg-sheet font-semibold" : "hover:bg-desk-deep"}`;

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-4 p-3">
      <Link href="/chat" className="flex w-fit items-center gap-2 px-3 pt-2 text-lg font-bold tracking-tight">
        <Mark className="size-6" /> Underdesk
      </Link>
      <nav aria-label="Main">
        <Link href="/chat" className={item(path === "/chat")} aria-current={path === "/chat" ? "page" : undefined}>
          New chat
        </Link>
        {LINKS.map(([href, label]) => (
          <Link
            key={href}
            href={href}
            className={item(path.startsWith(href))}
            aria-current={path.startsWith(href) ? "page" : undefined}
          >
            {label}
          </Link>
        ))}
      </nav>
      <nav aria-label="Chats" className="flex min-h-0 flex-1 flex-col">
        <h2 className="px-3 pb-1 text-sm font-semibold tracking-normal text-soft">Chats</h2>
        {chats.length === 0 ? (
          <p className="px-3 text-[0.9375rem] text-soft">Your chats will be kept here.</p>
        ) : (
          <ul className="min-h-0 flex-1 overflow-y-auto">
            {chats.map((c) => (
              <li key={c.id}>
                <Link
                  href={`/chat/${c.id}`}
                  title={c.title}
                  className={`${item(path === `/chat/${c.id}`)} text-[0.9375rem]`}
                  aria-current={path === `/chat/${c.id}` ? "page" : undefined}
                >
                  {c.title}
                </Link>
              </li>
            ))}
          </ul>
        )}
      </nav>
      <EnginePanel />
      <div className="flex items-center justify-between gap-3 px-3 text-[0.9375rem]">
        <span className="truncate">{name}</span>
        <button
          type="button"
          className="act shrink-0"
          onClick={async () => {
            await api("POST", "/api/auth/sign-out");
            router.replace("/sign-in");
            router.refresh();
          }}
        >
          Sign out
        </button>
      </div>
    </div>
  );
}

function EnginePanel() {
  const { status, refresh } = useEngine();
  const [error, setError] = useState("");
  const { loaded, loading, memory } = status;
  const model = loaded?.sizeBytes ?? 0;
  const other = Math.max(0, memory.total - memory.free);
  const pct = (n: number) => `${Math.min(100, (n / memory.total) * 100)}%`;
  const free = Math.max(0, memory.free - model);

  return (
    <section aria-label="Memory in use" className="rounded-md bg-desk-deep px-3 py-3 text-[0.875rem]">
      <p className="mb-1.5 flex justify-between gap-2 font-medium">
        <span>{bytes(memory.total)} memory</span>
        <span>{bytes(free)} free</span>
      </p>
      <div className="flex h-3 overflow-hidden rounded-[3px] bg-white/80" aria-hidden="true">
        <span className="bg-steel transition-[width] duration-500" style={{ width: pct(other) }} />
        <span className="bg-lamp transition-[width] duration-500" style={{ width: pct(model) }} />
      </div>
      {loading ? (
        <div className="mt-2 grid gap-1.5">
          <p className="truncate">Loading {loading.name}</p>
          <ProgressBar value={loading.progress} label={`Loading ${loading.name}`} />
        </div>
      ) : loaded ? (
        <div className="mt-2 flex items-center justify-between gap-2">
          <span className="min-w-0 truncate" title={loaded.name}>
            {loaded.name}
          </span>
          {status.activity ? (
            <span className="shrink-0 text-soft">
              {status.activity === "tune" ? "testing" : "working"}
            </span>
          ) : (
            <button
              type="button"
              className="act min-h-0 shrink-0 py-0"
              onClick={async () => {
                setError("");
                try {
                  await api("POST", "/api/engine/unload");
                } catch (e) {
                  setError(messageOf(e));
                }
                await refresh();
              }}
            >
              Unload
            </button>
          )}
        </div>
      ) : (
        <p className="mt-2 text-soft">
          {status.activity === "tune" ? "Speed test running" : "No model loaded"}
        </p>
      )}
      {error && (
        <p role="alert" className="mt-1 text-danger">
          {error}
        </p>
      )}
    </section>
  );
}
