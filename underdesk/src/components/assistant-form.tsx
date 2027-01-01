"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import type { Assistant } from "@/db/schema";
import { ConfirmButton, ErrorNote } from "@/components/ui";
import { api, messageOf } from "@/lib/client";

export function AssistantForm({
  assistant,
  models,
}: {
  assistant?: Assistant;
  models: { id: string; name: string }[];
}) {
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [temperature, setTemperature] = useState(assistant?.temperature ?? 0.6);

  return (
    <form
      className="grid gap-6"
      noValidate
      onSubmit={async (event) => {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        setBusy(true);
        setError("");
        try {
          await api(assistant ? "PATCH" : "POST", `/api/assistants${assistant ? `/${assistant.id}` : ""}`, {
            name: data.get("name"),
            instructions: data.get("instructions"),
            modelId: data.get("modelId") || null,
            temperature,
            maxTokens: Number(data.get("maxTokens")),
            thinking: data.has("thinking"),
            useMemory: data.has("useMemory"),
          });
          router.push("/assistants");
          router.refresh();
        } catch (e) {
          setError(messageOf(e));
          setBusy(false);
        }
      }}
    >
      <label className="grid gap-1.5 font-medium">
        Name
        <input name="name" className="field font-normal" defaultValue={assistant?.name} autoFocus={!assistant} />
      </label>
      <label className="grid gap-1.5 font-medium">
        Instructions
        <textarea
          name="instructions"
          rows={6}
          className="field font-normal"
          defaultValue={assistant?.instructions}
          placeholder="You help me plan meals. Suggest dishes that take under 30 minutes."
          aria-describedby="instructions-hint"
        />
        <span id="instructions-hint" className="text-sm font-normal text-soft">
          Sent at the start of every chat. Small models follow short, direct instructions best.
        </span>
      </label>
      <div className="grid gap-6 sm:grid-cols-2">
        <label className="grid content-start gap-1.5 font-medium">
          Model
          <select name="modelId" className="field font-normal" defaultValue={assistant?.modelId ?? ""}>
            <option value="">Best one installed</option>
            {models.map((m) => (
              <option key={m.id} value={m.id}>
                {m.name}
              </option>
            ))}
          </select>
        </label>
        <label className="grid content-start gap-1.5 font-medium">
          Longest reply
          <select name="maxTokens" className="field font-normal" defaultValue={assistant?.maxTokens ?? 768}>
            {[...new Set([256, 768, 1024, 2048, 4096, assistant?.maxTokens ?? 768])]
              .sort((a, b) => a - b)
              .map((n) => (
                <option key={n} value={n}>
                  {n.toLocaleString("en")} tokens, about {(Math.round((n * 0.75) / 50) * 50).toLocaleString("en")} words
                </option>
              ))}
          </select>
        </label>
      </div>
      <label className="grid gap-1.5 font-medium">
        <span className="flex justify-between">
          Creativity <span className="font-normal">{temperature.toFixed(1)}</span>
        </span>
        <input
          type="range"
          min={0}
          max={1.5}
          step={0.1}
          value={temperature}
          onChange={(e) => setTemperature(Number(e.target.value))}
          className="h-8 w-full accent-ink"
        />
        <span className="flex justify-between text-sm font-normal text-soft">
          <span>Predictable, for code and facts</span>
          <span>Varied, for ideas</span>
        </span>
      </label>
      <fieldset className="grid gap-4">
        <legend className="sr-only">Behaviour</legend>
        <label className="flex gap-3">
          <input type="checkbox" name="useMemory" className="check" defaultChecked={assistant?.useMemory ?? true} />
          <span>
            <span className="font-medium">Remember earlier chats</span>
            <span className="block text-[0.9375rem] text-soft">
              Looks up your saved memories and past messages that relate to what you ask.
            </span>
          </span>
        </label>
        <label className="flex gap-3">
          <input type="checkbox" name="thinking" className="check" defaultChecked={assistant?.thinking ?? false} />
          <span>
            <span className="font-medium">Think before answering</span>
            <span className="block text-[0.9375rem] text-soft">
              Better on hard questions and several times slower. Only reasoning models can do this.
            </span>
          </span>
        </label>
      </fieldset>
      <ErrorNote>{error}</ErrorNote>
      <div className="flex flex-wrap items-center gap-3">
        <button className="btn btn-main min-h-11" disabled={busy}>
          {assistant ? "Save changes" : "Create assistant"}
        </button>
        <Link href="/assistants" className="btn btn-line min-h-11">
          Cancel
        </Link>
        <span className="flex-1" />
        {assistant && (
          <DeleteAssistant id={assistant.id} name={assistant.name} onDone={() => router.push("/assistants")} />
        )}
      </div>
    </form>
  );
}

export function DeleteAssistant({ id, name, onDone }: { id: string; name: string; onDone?: () => void }) {
  const router = useRouter();
  return (
    <ConfirmButton
      label="Delete"
      title={`Delete ${name}?`}
      body="Chats you had with it are kept. They continue without its instructions."
      action="Delete assistant"
      onConfirm={async () => {
        await api("DELETE", `/api/assistants/${id}`);
        onDone?.();
        router.refresh();
      }}
    />
  );
}
