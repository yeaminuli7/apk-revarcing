import { useMemo, useState } from "react";
import { detect, heapLimitMb, heapUsedMb, TIER_LABEL, type Dtype } from "../lib/device";
import { applySettings, unloadAll } from "../lib/engine";
import { DEFAULT_SETTINGS, clearChat, type Settings as Prefs } from "../lib/store";
import { ROLES } from "../lib/capabilities";
import { Button, Confirm, Row, Section, Segmented, Slider, Toggle } from "../components/ui";
import { IconChip, IconInfo, IconMonitor, IconMoon, IconRefresh, IconSliders, IconStorage, IconSun, IconTrash } from "../components/icons";

const DTYPE_OPTIONS: { value: Dtype | "auto"; label: string }[] = [
  { value: "auto", label: "Auto" },
  { value: "q4", label: "4-bit" },
  { value: "q8", label: "8-bit" },
  { value: "fp32", label: "Full" },
];

const MEMORY_OPTIONS = [0, 2, 3, 4, 6, 8];

export function SettingsScreen({ prefs, onChange }: { prefs: Prefs; onChange(next: Prefs): void }) {
  const [confirmModels, setConfirmModels] = useState(false);
  const [confirmChat, setConfirmChat] = useState(false);
  const [saved, setSaved] = useState(false);
  const [modelsOnDisk, setModelsOnDisk] = useState(
    () => (JSON.parse(localStorage.getItem("downloaded-models") ?? "[]") as string[]).length,
  );

  const profile = useMemo(() => detect({ manualMemoryGb: prefs.engine.manualMemoryGb ?? null }), [prefs]);

  function update(next: Prefs) {
    applySettings(next.engine);
    onChange(next);
    setSaved(true);
    setTimeout(() => setSaved(false), 1400);
  }

  const engine = prefs.engine;
  const setEngine = (patch: Partial<Prefs["engine"]>) => void update({ ...prefs, engine: { ...engine, ...patch } });

  return (
    <div className="mx-auto grid max-w-2xl gap-5 px-4 py-5 pb-10">
      <header className="flex items-end justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold">Settings</h1>
          <p className="mt-0.5 text-[0.875rem] text-soft">Everything is stored on this phone.</p>
        </div>
        {saved && <span className="badge badge-ok">Saved</span>}
      </header>

      {/* ------------------------------------------------------------ role */}
      <Section title="The job">
        <Row label="Default role" hint="Sets the instruction the model is given. Auto reads each question instead.">
          <select
            className="field w-auto min-w-28 text-[0.875rem]"
            value={prefs.role}
            onChange={(e) => update({ ...prefs, role: e.target.value as Prefs["role"] })}
          >
            {ROLES.map((r) => (
              <option key={r.id} value={r.id}>
                {r.name}
              </option>
            ))}
          </select>
        </Row>
        <p className="pb-3 text-[0.8125rem] text-soft">
          {ROLES.find((r) => r.id === prefs.role)?.about ?? ""}
        </p>
      </Section>

      {/* ---------------------------------------------------------- device */}
      <Section title="This phone">
        <div className="flex items-center gap-3 py-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-xl bg-lamp-pale">
            <IconChip size={18} />
          </span>
          <div className="min-w-0 flex-1">
            <p className="text-[0.9375rem] font-semibold">
              {profile.memoryGb} GB · {profile.cores} cores · {TIER_LABEL[profile.tier]}
            </p>
            <p className="truncate text-[0.8125rem] text-soft">
              {profile.memorySource === "navigator"
                ? "Reported by Android"
                : profile.memorySource === "heap"
                  ? "Worked out from the browser heap"
                  : profile.memorySource === "manual"
                    ? "Set by hand"
                    : "Assumed — set it below for better results"}
            </p>
          </div>
          <Button small variant="line" onClick={() => applySettings(engine)}>
            <IconRefresh size={14} />
            Re-check
          </Button>
        </div>
        <Row label="Memory" hint="Used to decide which models fit and how much context they get.">
          <select
            className="field w-auto min-w-24 text-[0.875rem]"
            value={engine.manualMemoryGb ?? 0}
            onChange={(e) => setEngine({ manualMemoryGb: Number(e.target.value) || null })}
          >
            {MEMORY_OPTIONS.map((gb) => (
              <option key={gb} value={gb}>
                {gb === 0 ? "Auto" : `${gb} GB`}
              </option>
            ))}
          </select>
        </Row>
        <div className="grid grid-cols-3 divide-x divide-line py-3 text-center text-[0.8125rem]">
          <Cell label="Heap in use" value={heapUsedMb() ? `${heapUsedMb()} MB` : "—"} />
          <Cell label="Heap limit" value={heapLimitMb() ? `${Math.round((heapLimitMb() ?? 0) / 1024)} GB` : "—"} />
          <Cell label="WASM threads" value={profile.wasmThreads ? "Yes" : "No"} />
        </div>
      </Section>

      {/* ---------------------------------------------------------- engine */}
      <Section title="Model">
        <div className="grid gap-1 py-3">
          <p className="text-[0.9375rem] font-medium">Weight format</p>
          <p className="text-[0.8125rem] text-soft">
            Auto picks 4-bit on small phones and 8-bit on larger ones. 4-bit is smaller and a little less accurate.
          </p>
          <div className="mt-2">
            <Segmented label="Weight format" value={engine.dtype} options={DTYPE_OPTIONS} onChange={(dtype) => setEngine({ dtype })} />
          </div>
        </div>
        <Row label="Worker threads" hint="0 lets the phone decide. More threads help only on isolated pages.">
          <select
            className="field w-auto min-w-20 text-[0.875rem]"
            value={engine.threads}
            onChange={(e) => setEngine({ threads: Number(e.target.value) })}
          >
            {[0, 1, 2, 4].map((n) => (
              <option key={n} value={n}>
                {n === 0 ? "Auto" : n}
              </option>
            ))}
          </select>
        </Row>
        <Slider
          label="Context window"
          hint="How much of the conversation the model can see. Bigger needs more memory."
          value={engine.contextTokens || profile.budget.contextTokens}
          min={512}
          max={8192}
          step={256}
          format={(v) => `${v} tokens`}
          onChange={(v) => setEngine({ contextTokens: v })}
        />
        <Slider
          label="Longest reply"
          value={engine.maxNewTokens}
          min={64}
          max={1024}
          step={32}
          format={(v) => `${v} tokens`}
          onChange={(v) => setEngine({ maxNewTokens: v })}
        />
        <Slider
          label="Randomness"
          hint="0 repeats the most likely words; higher wanders further."
          value={engine.temperature}
          min={0}
          max={1.5}
          step={0.05}
          format={(v) => v.toFixed(2)}
          onChange={(v) => setEngine({ temperature: v })}
        />
        <Slider
          label="Word choice"
          value={engine.topP}
          min={0.1}
          max={1}
          step={0.05}
          format={(v) => v.toFixed(2)}
          onChange={(v) => setEngine({ topP: v })}
        />
        <Slider
          label="Repeat penalty"
          value={engine.repetitionPenalty}
          min={1}
          max={1.6}
          step={0.05}
          format={(v) => v.toFixed(2)}
          onChange={(v) => setEngine({ repetitionPenalty: v })}
        />
        <Slider
          label="Unload after"
          hint="Minutes of quiet before the model leaves memory. Keeps a small phone free."
          value={engine.autoUnloadMin}
          min={0}
          max={30}
          step={1}
          format={(v) => (v === 0 ? "Never" : `${v} min`)}
          onChange={(v) => setEngine({ autoUnloadMin: v })}
        />
        <Toggle
          label="Free memory under pressure"
          hint="Unloads the model when the browser heap gets close to its limit."
          checked={engine.guardMemory}
          onChange={(guardMemory) => setEngine({ guardMemory })}
        />
        <Toggle
          label="Answer without thinking"
          hint="Reasoning models skip their working out, which is much faster on a phone."
          checked={engine.directAnswers}
          onChange={(directAnswers) => setEngine({ directAnswers })}
        />
        <div className="flex justify-end py-3">
          <Button small variant="line" onClick={() => void update(DEFAULT_SETTINGS)}>
            <IconSliders size={14} />
            Reset to defaults
          </Button>
        </div>
      </Section>

      {/* ------------------------------------------------------ appearance */}
      <Section title="Appearance">
        <div className="grid gap-1 py-3">
          <p className="text-[0.9375rem] font-medium">Theme</p>
          <div className="mt-2">
            <Segmented
              label="Theme"
              value={prefs.theme}
              options={[
                { value: "system", label: "System" },
                { value: "light", label: "Light" },
                { value: "dark", label: "Dark" },
              ]}
              onChange={(theme) => update({ ...prefs, theme })}
            />
          </div>
        </div>
        <div className="grid gap-1 py-3">
          <p className="text-[0.9375rem] font-medium">Text size</p>
          <div className="mt-2">
            <Segmented
              label="Text size"
              value={prefs.textSize}
              options={[
                { value: "s", label: "Small" },
                { value: "m", label: "Normal" },
                { value: "l", label: "Large" },
              ]}
              onChange={(textSize) => void update({ ...prefs, textSize })}
            />
          </div>
        </div>
        <Toggle
          label="Buzz when a reply finishes"
          checked={prefs.haptics}
          onChange={(haptics) => void update({ ...prefs, haptics })}
        />
      </Section>

      {/* --------------------------------------------------------- storage */}
      <Section title="Storage">
        <Row label="Models on this phone" hint={`${modelsOnDisk} downloaded`}>
          <Button small variant="line" onClick={() => setConfirmModels(true)}>
            <IconTrash size={14} />
            Delete all
          </Button>
        </Row>
        <Row label="Conversation" hint="The chat kept on this phone.">
          <Button small variant="line" onClick={() => setConfirmChat(true)}>
            <IconTrash size={14} />
            Clear
          </Button>
        </Row>
        <Row label="App folder" hint="Files you created in the Files screen or the terminal.">
          <span className="flex items-center gap-1.5 text-[0.8125rem] text-soft">
            <IconStorage size={15} />
            In the app's own folder
          </span>
        </Row>
      </Section>

      {/* ----------------------------------------------------------- about */}
      <Section title="About">
        <div className="grid gap-2 py-3 text-[0.875rem] text-soft">
          <p className="flex items-start gap-2">
            <IconInfo size={16} className="mt-0.5 shrink-0" />
            <span>
              Underdesk runs language models on the phone's own processor with WebAssembly. Once a model is downloaded,
              nothing leaves the device and no connection is needed.
            </span>
          </p>
          <p className="flex items-start gap-2">
            <IconMonitor size={16} className="mt-0.5 shrink-0" />
            <span>
              Speed depends on the processor. On a 4 GB phone expect a few words a second; on a 2 GB phone, use the
              smallest model at 4-bit.
            </span>
          </p>
          <p className="flex items-center gap-2">
            <IconSun size={16} className="shrink-0" />
            <IconMoon size={16} className="shrink-0" />
            <span>Version 1.1 · offline · no account, no tracking</span>
          </p>
        </div>
      </Section>

      <Confirm
        open={confirmModels}
        title="Delete every downloaded model?"
        body="They will need to be downloaded again, which needs a connection."
        action="Delete"
        onCancel={() => setConfirmModels(false)}
        onConfirm={async () => {
          await unloadAll();
          const names = await caches.keys();
          for (const n of names) if (n.includes("transformers")) await caches.delete(n);
          localStorage.removeItem("downloaded-models");
          setModelsOnDisk(0);
          setConfirmModels(false);
        }}
      />
      <Confirm
        open={confirmChat}
        title="Clear the conversation?"
        body="Messages are removed from this phone. Remembered facts stay."
        action="Clear"
        onCancel={() => setConfirmChat(false)}
        onConfirm={() => {
          void clearChat();
          setConfirmChat(false);
        }}
      />
    </div>
  );
}

function Cell({ label, value }: { label: string; value: string }) {
  return (
    <div className="px-1">
      <p className="font-mono text-[0.875rem] font-semibold tabular-nums">{value}</p>
      <p className="text-[0.6875rem] tracking-wide text-faint uppercase">{label}</p>
    </div>
  );
}
