"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { messageOf } from "@/lib/client";
import { memoryNeeded, type Fit } from "@/lib/fit";
import { bytes } from "@/lib/format";

export function Mark({ className = "size-7" }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 20" className={className} aria-hidden="true">
      <path d="M0 0h24v3.4H0zM2 3.4h3V20H2zM19 3.4h3V20h-3z" fill="var(--color-ink)" />
      <rect x="7.5" y="9" width="9" height="11" rx="1" fill="var(--color-lamp)" />
    </svg>
  );
}

export function ErrorNote({ children }: { children: ReactNode }) {
  if (!children) return null;
  return (
    <p role="alert" className="rounded-md bg-[#fbe6e3] px-3 py-2 text-[0.9375rem] text-[#7c1a12]">
      {children}
    </p>
  );
}

export function PageHead({ title, children, action }: { title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <header className="flex flex-wrap items-end justify-between gap-x-6 gap-y-4">
      <div className="max-w-[62ch]">
        <h1 className="text-[1.75rem] leading-tight font-bold">{title}</h1>
        {children && <p className="mt-1.5 text-soft">{children}</p>}
      </div>
      {action}
    </header>
  );
}

/** A model drawn to scale against the memory in this computer. */
export function ScaleBar({ sizeBytes, total, fit }: { sizeBytes: number; total: number; fit: Fit }) {
  const needed = memoryNeeded(sizeBytes);
  const share = Math.min(1, needed / total);
  const text =
    fit === "too-large"
      ? `Too large: needs ${bytes(needed)} of ${bytes(total)}`
      : fit === "tight"
        ? `Tight fit: ${bytes(needed)} of ${bytes(total)}`
        : `${bytes(needed)} of ${bytes(total)} memory`;
  return (
    <div className="min-w-0">
      <div className="h-2.5 overflow-hidden rounded-[3px] bg-desk" aria-hidden="true">
        <div
          className={`h-full rounded-[3px] ${fit === "too-large" ? "bg-steel" : "bg-lamp"}`}
          style={{ width: `${share * 100}%` }}
        />
      </div>
      <p className="mt-1 text-[0.8125rem] text-soft">{text}</p>
    </div>
  );
}

export function ProgressBar({ value, label }: { value: number | null; label: string }) {
  return (
    <div
      role="progressbar"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={value === null ? undefined : Math.round(value * 100)}
      className="h-2.5 overflow-hidden rounded-[3px] bg-desk"
    >
      {value === null ? (
        <div className="h-full w-1/3 animate-[drift_1.4s_linear_infinite] bg-lamp" />
      ) : (
        <div
          className="h-full bg-lamp transition-[width] duration-500"
          style={{ width: `${value * 100}%` }}
        />
      )}
    </div>
  );
}

/** Asks before something is removed for good. */
export function ConfirmButton({
  label,
  title,
  body,
  action,
  onConfirm,
  className = "act act-danger",
  disabled,
  children,
}: {
  label: string;
  title: string;
  body: string;
  action: string;
  onConfirm: () => Promise<void>;
  className?: string;
  disabled?: boolean;
  children?: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (open) ref.current?.showModal();
  }, [open]);

  return (
    <>
      <button type="button" className={className} disabled={disabled} onClick={() => setOpen(true)}>
        {label}
      </button>
      {open && (
        <dialog
          ref={ref}
          onClose={() => {
            setOpen(false);
            setError("");
          }}
          className="m-auto w-[min(26rem,calc(100vw-2rem))] rounded-lg bg-white p-6 text-ink backdrop:bg-ink/50"
        >
          <form
            className="grid gap-3"
            onSubmit={async (event) => {
              event.preventDefault();
              setBusy(true);
              setError("");
              try {
                await onConfirm();
                ref.current?.close();
              } catch (e) {
                setError(messageOf(e));
              } finally {
                setBusy(false);
              }
            }}
          >
            <h2 className="text-lg font-bold break-words">{title}</h2>
            <p className="text-soft">{body}</p>
            {children}
            <ErrorNote>{error}</ErrorNote>
            <div className="mt-2 flex justify-end gap-2">
              <button type="button" className="btn btn-line" onClick={() => ref.current?.close()}>
                Cancel
              </button>
              <button className="btn btn-danger" disabled={busy}>
                {action}
              </button>
            </div>
          </form>
        </dialog>
      )}
    </>
  );
}

export function CopyButton({ text, className = "act" }: { text: string; className?: string }) {
  const [state, setState] = useState<"idle" | "done" | "failed">("idle");
  return (
    <button
      type="button"
      className={className}
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(text);
          setState("done");
        } catch {
          setState("failed");
        }
        setTimeout(() => setState("idle"), 1600);
      }}
    >
      {state === "done" ? "Copied" : state === "failed" ? "Couldn’t copy" : "Copy"}
    </button>
  );
}
