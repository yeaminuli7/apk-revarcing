// The small pieces every screen is built from. Keeping them here means the
// chat, the model list and the settings all feel like one app.
import { useEffect, useRef, useState, type ButtonHTMLAttributes, type ReactNode } from "react";
import { IconCheck, IconCopy, IconX } from "./icons";

/* ------------------------------------------------------------------ button */

type Variant = "main" | "accent" | "line" | "ghost" | "danger";

export function Button({
  variant = "line",
  small,
  block,
  children,
  className = "",
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; small?: boolean; block?: boolean }) {
  const map: Record<Variant, string> = {
    main: "btn-main",
    accent: "btn-accent",
    line: "btn-line",
    ghost: "btn-ghost",
    danger: "btn-danger",
  };
  return (
    <button
      type="button"
      className={`btn ${map[variant]} ${small ? "btn-sm" : ""} ${block ? "w-full" : ""} ${className}`}
      {...rest}
    >
      {children}
    </button>
  );
}

export function IconButton({
  label,
  children,
  className = "",
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { label: string }) {
  return (
    <button type="button" aria-label={label} title={label} className={`icon-btn ${className}`} {...rest}>
      {children}
    </button>
  );
}

/* ------------------------------------------------------------------- sheet */

export function Sheet({
  title,
  subtitle,
  onClose,
  children,
  footer,
}: {
  title: string;
  subtitle?: string;
  onClose(): void;
  children: ReactNode;
  footer?: ReactNode;
}) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      window.removeEventListener("keydown", onKey);
      document.body.style.overflow = previous;
    };
  }, [onClose]);

  return (
    <div
      className="scrim"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="sheet" ref={ref}>
        <div className="grab" />
        <div className="mb-3 flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="truncate text-lg font-bold">{title}</h2>
            {subtitle && <p className="mt-0.5 text-sm text-soft">{subtitle}</p>}
          </div>
          <IconButton label="Close" onClick={onClose}>
            <IconX size={18} />
          </IconButton>
        </div>
        {children}
        {footer && <div className="mt-4 flex justify-end gap-2">{footer}</div>}
      </div>
    </div>
  );
}

/* ------------------------------------------------------------------ toggle */

export function Toggle({
  checked,
  onChange,
  label,
  hint,
  disabled,
}: {
  checked: boolean;
  onChange(next: boolean): void;
  label: string;
  hint?: string;
  disabled?: boolean;
}) {
  return (
    <label className={`flex min-h-11 items-center justify-between gap-4 py-2 ${disabled ? "opacity-50" : ""}`}>
      <span className="min-w-0">
        <span className="block text-[0.9375rem] font-medium">{label}</span>
        {hint && <span className="mt-0.5 block text-[0.8125rem] text-soft">{hint}</span>}
      </span>
      <button
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label={label}
        disabled={disabled}
        onClick={() => onChange(!checked)}
        className="relative h-7 w-12 shrink-0 rounded-full border transition-colors"
        style={{
          background: checked ? "var(--lamp)" : "var(--desk)",
          borderColor: checked ? "var(--lamp)" : "var(--line-strong)",
        }}
      >
        <span
          className="absolute top-0.5 h-5.5 w-5.5 rounded-full bg-white shadow transition-[left]"
          style={{ left: checked ? "1.4rem" : "0.2rem", width: "1.35rem", height: "1.35rem" }}
        />
      </button>
    </label>
  );
}

/* ------------------------------------------------------------------ slider */

export function Slider({
  label,
  hint,
  value,
  min,
  max,
  step = 1,
  format,
  onChange,
  disabled,
}: {
  label: string;
  hint?: string;
  value: number;
  min: number;
  max: number;
  step?: number;
  format?: (value: number) => string;
  onChange(next: number): void;
  disabled?: boolean;
}) {
  const id = `slider-${label.replace(/\W+/g, "-").toLowerCase()}`;
  return (
    <div className={`py-3 ${disabled ? "opacity-50" : ""}`}>
      <div className="flex items-baseline justify-between gap-3">
        <label htmlFor={id} className="text-[0.9375rem] font-medium">
          {label}
        </label>
        <span className="font-mono text-[0.8125rem] text-soft tabular-nums">{format ? format(value) : value}</span>
      </div>
      <input
        id={id}
        type="range"
        min={min}
        max={max}
        step={step}
        value={value}
        disabled={disabled}
        onChange={(event) => onChange(Number(event.target.value))}
        className="mt-2 w-full accent-[var(--lamp)]"
        style={{ accentColor: "var(--lamp)" }}
      />
      {hint && <p className="mt-1 text-[0.8125rem] text-soft">{hint}</p>}
    </div>
  );
}

/* --------------------------------------------------------------- segmented */

export function Segmented<T extends string>({
  value,
  options,
  onChange,
  label,
}: {
  value: T;
  options: { value: T; label: string }[];
  onChange(next: T): void;
  label: string;
}) {
  return (
    <div role="group" aria-label={label} className="flex gap-1 rounded-xl border border-line bg-sheet p-1">
      {options.map((option) => (
        <button
          key={option.value}
          type="button"
          aria-pressed={value === option.value}
          onClick={() => onChange(option.value)}
          className="flex-1 rounded-lg px-2 py-2 text-[0.8125rem] font-semibold transition-colors"
          style={{
            background: value === option.value ? "var(--card)" : "transparent",
            color: value === option.value ? "var(--ink)" : "var(--soft)",
            boxShadow: value === option.value ? "var(--shadow)" : "none",
          }}
        >
          {option.label}
        </button>
      ))}
    </div>
  );
}

/* ---------------------------------------------------------------- progress */

export function Progress({ value, label }: { value: number | null; label: string }) {
  return (
    <div
      role="progressbar"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={value === null ? undefined : Math.round(value * 100)}
      className="track"
    >
      {value === null ? <div className="fill-indeterminate" /> : <div className="fill" style={{ width: `${Math.round(value * 100)}%` }} />}
    </div>
  );
}

/** A model drawn against the memory this phone has. */
export function FitBar({ share, fit, text }: { share: number; fit: "easy" | "tight" | "too-large"; text: string }) {
  const width = Math.min(100, Math.round(share * 100));
  const colour = fit === "easy" ? "var(--ok)" : fit === "tight" ? "var(--lamp)" : "var(--danger)";
  return (
    <div>
      <div className="track" aria-hidden="true">
        <div className="fill" style={{ width: `${width}%`, background: colour }} />
      </div>
      <p className="mt-1 text-[0.75rem] text-soft">{text}</p>
    </div>
  );
}

/* ----------------------------------------------------------------- confirm */

export function Confirm({
  open,
  title,
  body,
  action,
  danger = true,
  busy,
  onConfirm,
  onCancel,
}: {
  open: boolean;
  title: string;
  body: string;
  action: string;
  danger?: boolean;
  busy?: boolean;
  onConfirm(): void;
  onCancel(): void;
}) {
  if (!open) return null;
  return (
    <div
      className="scrim"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onClick={(event) => {
        if (event.target === event.currentTarget) onCancel();
      }}
    >
      <div className="card m-4 w-[min(26rem,calc(100vw-2rem))] p-5" style={{ animation: "pop 160ms ease" }}>
        <h2 className="text-lg font-bold">{title}</h2>
        <p className="mt-2 text-[0.9375rem] text-soft">{body}</p>
        <div className="mt-5 flex justify-end gap-2">
          <Button variant="line" onClick={onCancel}>
            Cancel
          </Button>
          <Button variant={danger ? "danger" : "main"} onClick={onConfirm} disabled={busy}>
            {busy ? "Working…" : action}
          </Button>
        </div>
      </div>
    </div>
  );
}

/* -------------------------------------------------------------------- misc */

export function CopyButton({ text, small }: { text: string; small?: boolean }) {
  const [state, setState] = useState<"idle" | "done" | "failed">("idle");
  return (
    <button
      type="button"
      className="icon-btn"
      style={{ width: small ? "1.9rem" : undefined, height: small ? "1.9rem" : undefined }}
      aria-label="Copy"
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
      {state === "done" ? <IconCheck size={16} /> : state === "failed" ? <IconX size={16} /> : <IconCopy size={16} />}
    </button>
  );
}

export function Spinner({ size = 18 }: { size?: number }) {
  return (
    <span
      aria-hidden="true"
      className="inline-block animate-spin rounded-full border-2 border-current border-t-transparent"
      style={{ width: size, height: size }}
    />
  );
}

export function Row({
  label,
  hint,
  children,
}: {
  label: string;
  hint?: string;
  children: ReactNode;
}) {
  return (
    <div className="flex items-center justify-between gap-4 py-3">
      <div className="min-w-0">
        <p className="text-[0.9375rem] font-medium">{label}</p>
        {hint && <p className="mt-0.5 text-[0.8125rem] text-soft">{hint}</p>}
      </div>
      <div className="shrink-0">{children}</div>
    </div>
  );
}

export function Section({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return (
    <section className="grid gap-2">
      <div className="flex items-end justify-between gap-3 px-1">
        <h2 className="text-[0.75rem] font-bold tracking-[0.08em] text-faint uppercase">{title}</h2>
        {action}
      </div>
      <div className="card divide-y divide-line px-4 py-1">{children}</div>
    </section>
  );
}

export function Empty({ icon, title, body, children }: { icon?: ReactNode; title: string; body?: string; children?: ReactNode }) {
  return (
    <div className="grid justify-items-center gap-2 px-6 py-14 text-center">
      {icon && <div className="mb-1 text-faint">{icon}</div>}
      <h3 className="text-lg font-bold">{title}</h3>
      {body && <p className="max-w-[34ch] text-[0.9375rem] text-soft">{body}</p>}
      {children}
    </div>
  );
}
