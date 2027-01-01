import { totalmem } from "node:os";
import { redirect } from "next/navigation";
import type { ReactNode } from "react";
import { Mark } from "@/components/ui";
import { getSession } from "@/lib/auth";
import { catalogFor } from "@/lib/catalog";
import { memoryNeeded } from "@/lib/fit";
import { bytes } from "@/lib/format";

export default async function AuthLayout({ children }: { children: ReactNode }) {
  if (await getSession()) redirect("/chat");
  const total = totalmem();
  const shown = catalogFor(total)
    .filter((m) => m.kind === "chat")
    .sort((a, b) => a.sizeBytes - b.sizeBytes);

  return (
    <div className="grid min-h-dvh lg:grid-cols-[1.25fr_1fr]">
      <section className="flex flex-col gap-8 px-6 py-8 sm:px-10 lg:justify-between lg:p-14">
        <p className="flex items-center gap-2.5 text-xl font-bold tracking-tight">
          <Mark /> Underdesk
        </p>
        <div className="max-w-2xl">
          <h1 className="text-[clamp(2.1rem,5vw,3.6rem)] leading-[1.04] font-bold tracking-[-0.03em]">
            AI that runs on the computer you already have
          </h1>
          <p className="mt-4 max-w-[52ch] text-lg text-soft">
            Download a model once and chat with it here or from your terminal. It
            uses your processor, keeps your history, and works offline.
          </p>
        </div>
        <figure className="hidden max-w-2xl lg:block">
          <figcaption className="mb-4 font-semibold">
            What fits in this computer&rsquo;s {bytes(total)} of memory
          </figcaption>
          <ul className="grid gap-2">
            {shown.map((m) => (
              <li key={m.id} className="grid grid-cols-[8rem_1fr_9rem] items-center gap-4 text-[0.9375rem]">
                <span>{m.name}</span>
                <span className="h-4 overflow-hidden rounded-[3px] bg-white/75" aria-hidden="true">
                  <span
                    className={`block h-full ${m.fit === "too-large" ? "bg-steel" : "bg-lamp"}`}
                    style={{ width: `${Math.min(100, (memoryNeeded(m.sizeBytes) / total) * 100)}%` }}
                  />
                </span>
                <span className="text-soft">
                  {bytes(memoryNeeded(m.sizeBytes))}
                  {m.fit === "tight" && ", tight"}
                  {m.fit === "too-large" && ", too large"}
                </span>
              </li>
            ))}
          </ul>
        </figure>
      </section>
      <main className="grid place-items-start bg-sheet px-6 py-10 sm:px-10 lg:place-items-center">
        {children}
      </main>
    </div>
  );
}
