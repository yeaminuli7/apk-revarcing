import { useCallback, useEffect, useState } from "react";
import { Chat } from "./screens/Chat";
import { Code } from "./screens/Code";
import { Files } from "./screens/Files";
import { Models } from "./screens/Models";
import { SettingsScreen } from "./screens/Settings";
import { Terminal } from "./screens/Terminal";
import { applyAppearance, watchSystemTheme } from "./lib/theme";
import { loadSettings, saveSettings, type Settings as Prefs } from "./lib/store";
import { IconChat, IconFiles, IconModels, IconSettings, IconTerminal, IconPlay } from "./components/icons";

type Tab = "chat" | "code" | "models" | "files" | "terminal" | "settings";

const TABS: { id: Tab; label: string; Icon: typeof IconChat }[] = [
  { id: "chat", label: "Chat", Icon: IconChat },
  { id: "code", label: "Code", Icon: IconPlay },
  { id: "models", label: "Models", Icon: IconModels },
  { id: "files", label: "Files", Icon: IconFiles },
  { id: "terminal", label: "Terminal", Icon: IconTerminal },
  { id: "settings", label: "Settings", Icon: IconSettings },
];

export function App() {
  const [tab, setTab] = useState<Tab>("chat");
  const [prefs, setPrefs] = useState<Prefs | null>(null);

  useEffect(() => {
    void (async () => {
      const loaded = await loadSettings();
      applyAppearance(loaded);
      setPrefs(loaded);
    })();
  }, []);

  useEffect(() => {
    if (!prefs) return;
    return watchSystemTheme(prefs);
  }, [prefs]);

  const updatePrefs = useCallback((next: Prefs) => {
    setPrefs(next);
    applyAppearance(next);
    void saveSettings(next);
  }, []);

  return (
    <div className="flex h-dvh flex-col bg-sheet text-ink">
      <main className="min-h-0 flex-1 overflow-hidden" id="main">
        {tab === "chat" && <Chat onNeedModel={() => setTab("models")} />}
        {tab === "code" && <Code onNeedModel={() => setTab("models")} />}
        {tab === "models" && (
          <div className="h-full overflow-y-auto">
            <Models />
          </div>
        )}
        {tab === "files" && <Files />}
        {tab === "terminal" && <Terminal />}
        {tab === "settings" && prefs && (
          <div className="h-full overflow-y-auto">
            <SettingsScreen prefs={prefs} onChange={updatePrefs} />
          </div>
        )}
      </main>
      <nav aria-label="Main" className="tabbar safe-bottom">
        {TABS.map(({ id, label, Icon }) => (
          <button key={id} type="button" className="tab" data-on={tab === id} aria-current={tab === id ? "page" : undefined} onClick={() => setTab(id)}>
            <Icon size={21} />
            <span>{label}</span>
          </button>
        ))}
      </nav>
    </div>
  );
}
