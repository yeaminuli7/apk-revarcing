// Keeps the app alive in the background while model work is running.
//
// Every download, load and reply calls hold() and releases the returned
// function when it ends. The native service starts with the first holder and
// stops when the last one lets go. On the web there is no service, so this
// does nothing there.

import { Capacitor, registerPlugin } from "@capacitor/core";

type KeepAlivePlugin = {
  start(): Promise<void>;
  stop(): Promise<void>;
};

const KeepAlive = Capacitor.isNativePlatform() ? registerPlugin<KeepAlivePlugin>("KeepAlive") : null;

let holders = 0;
let starting: Promise<void> | null = null;

export function hold(): () => void {
  holders++;
  if (holders === 1 && KeepAlive) {
    starting = KeepAlive.start().catch(() => {
      // The work still runs while the app is open; only the background part is lost.
    });
  }
  let released = false;
  return () => {
    if (released) return;
    released = true;
    holders = Math.max(0, holders - 1);
    if (holders === 0 && KeepAlive) {
      // Wait for a pending start, so a stop never overtakes it.
      const stopping = starting ?? Promise.resolve();
      void stopping.then(() => (holders === 0 ? KeepAlive.stop() : undefined)).catch(() => {});
    }
  };
}
