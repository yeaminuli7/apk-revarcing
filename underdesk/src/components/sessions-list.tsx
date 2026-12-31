"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { ErrorNote } from "@/components/ui";
import { api, messageOf } from "@/lib/client";
import { ago } from "@/lib/format";

export type SessionRow = {
  id: string;
  label: string;
  lastUsedAt: Date;
  current: boolean;
};

export function SessionsList({ sessions, action }: { sessions: SessionRow[]; action: string }) {
  const router = useRouter();
  const [error, setError] = useState("");
  return (
    <div className="grid gap-3">
      <ErrorNote>{error}</ErrorNote>
      <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
        {sessions.map((s) => (
          <li key={s.id} className="flex flex-wrap items-center justify-between gap-x-6 bg-white px-4 py-2.5">
            <span className="min-w-0">
              <span className="break-words">{s.label}</span>{" "}
              <span className="text-[0.9375rem] text-soft" suppressHydrationWarning>
                {s.current ? "this one" : `used ${ago(s.lastUsedAt)}`}
              </span>
            </span>
            {!s.current && (
              <button
                type="button"
                className="act act-danger"
                onClick={async () => {
                  setError("");
                  try {
                    await api("DELETE", `/api/sessions/${s.id}`);
                    router.refresh();
                  } catch (e) {
                    setError(messageOf(e));
                  }
                }}
              >
                {action}
              </button>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
