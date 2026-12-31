// Applies the chosen theme and text size to the page. Kept apart from the
// settings screen so the app can start with the right colours before React has
// painted anything.
import type { Settings } from "./store";

function systemDark(): boolean {
  try {
    return window.matchMedia("(prefers-color-scheme: dark)").matches;
  } catch {
    return false;
  }
}

export function resolveTheme(theme: Settings["theme"]): "light" | "dark" {
  if (theme === "system") return systemDark() ? "dark" : "light";
  return theme;
}

export function applyAppearance(prefs: Settings) {
  const root = document.documentElement;
  const dark = resolveTheme(prefs.theme) === "dark";
  root.dataset.theme = dark ? "dark" : "light";
  root.dataset.text = prefs.textSize;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute("content", dark ? "#0c161c" : "#f6f8f8");
}

/** Watches the system theme while the app is open. */
export function watchSystemTheme(prefs: Settings) {
  if (prefs.theme !== "system") return () => {};
  try {
    const query = window.matchMedia("(prefers-color-scheme: dark)");
    const listener = () => applyAppearance(prefs);
    query.addEventListener("change", listener);
    return () => query.removeEventListener("change", listener);
  } catch {
    return () => {};
  }
}
