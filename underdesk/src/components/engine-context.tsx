"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { api } from "@/lib/client";
import type { EngineStatus } from "@/lib/types";

const Context = createContext<{
  status: EngineStatus;
  refresh: () => Promise<void>;
} | null>(null);

/** Keeps every part of the page in step with what the engine is doing. */
export function EngineProvider({ initial, children }: { initial: EngineStatus; children: ReactNode }) {
  const [status, setStatus] = useState(initial);
  const refresh = useCallback(async () => {
    try {
      setStatus(await api<EngineStatus>("GET", "/api/engine"));
    } catch {
      // The next check will catch up.
    }
  }, []);

  const busy = Boolean(status.loading || status.activity || status.waiting);
  usePoll(refresh, busy ? 1000 : 5000);

  return <Context value={{ status, refresh }}>{children}</Context>;
}

export function useEngine() {
  const value = useContext(Context);
  if (!value) throw new Error("useEngine needs EngineProvider");
  return value;
}

/** Repeats a task while the page is visible. Pass null to stop. */
export function usePoll(task: () => Promise<void>, delay: number | null) {
  const latest = useRef(task);
  useEffect(() => {
    latest.current = task;
  });
  useEffect(() => {
    if (delay === null) return;
    let timer: ReturnType<typeof setTimeout>;
    let live = true;
    const loop = async () => {
      if (!document.hidden) await latest.current();
      if (live) timer = setTimeout(loop, delay);
    };
    timer = setTimeout(loop, delay);
    const onVisible = () => {
      if (!document.hidden) void latest.current();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      live = false;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [delay]);
}
