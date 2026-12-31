"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { usePoll } from "@/components/engine-context";
import { ErrorNote, ProgressBar, ScaleBar } from "@/components/ui";
import type { CatalogModel } from "@/lib/catalog";
import { api, messageOf } from "@/lib/client";
import { bytes, duration } from "@/lib/format";
import type { LibraryModel } from "@/lib/library";

export type FirstModelProps = {
  suggestion: CatalogModel;
  totalMemory: number;
  /** A download that was already running when the page opened. */
  current: LibraryModel | null;
};

/** Shown in place of the chat until this computer has a model. */
export function FirstModel({ suggestion, totalMemory, current }: FirstModelProps) {
  const router = useRouter();
  const [model, setModel] = useState(current);
  const [error, setError] = useState("");
  const running = model?.status === "downloading" || model?.status === "verifying";

  usePoll(
    async () => {
      if (!model) return;
      try {
        const { models } = await api<{ models: LibraryModel[] }>("GET", "/api/models");
        const next = models.find((m) => m.id === model.id) ?? null;
        setModel(next);
        if (next?.status === "ready") router.refresh();
      } catch (e) {
        setError(messageOf(e));
      }
    },
    running ? 1000 : null,
  );

  async function start() {
    setError("");
    try {
      if (model) {
        await api("PATCH", `/api/models/${model.id}`, { action: "resume" });
        setModel({ ...model, status: "downloading", error: null });
      } else {
        const made = await api<LibraryModel>("POST", "/api/models", { catalogId: suggestion.id });
        setModel({ ...made, speed: null });
      }
    } catch (e) {
      setError(messageOf(e));
    }
  }

  const name = model?.name ?? suggestion.name;
  const size = model?.sizeBytes ?? suggestion.sizeBytes;

  return (
    <div className="grid gap-5 rounded-lg border border-line bg-white p-5 sm:p-6">
      <div>
        <h2 className="text-xl font-bold">{name}</h2>
        {!model && <p className="mt-1 text-soft">{suggestion.note}</p>}
      </div>
      {running && model ? (
        <div className="grid gap-1.5">
          <ProgressBar
            value={model.status === "verifying" ? null : model.downloadedBytes / model.sizeBytes}
            label={`Downloading ${name}`}
          />
          <p className="text-[0.9375rem] text-soft" role="status">
            {model.status === "verifying"
              ? "Checking the file"
              : `${bytes(model.downloadedBytes)} of ${bytes(size)}`}
            {model.status === "downloading" && model.speed
              ? `, ${duration((size - model.downloadedBytes) / model.speed)}`
              : ""}
          </p>
        </div>
      ) : (
        <>
          <ScaleBar sizeBytes={size} total={totalMemory} fit={suggestion.fit} />
          <ErrorNote>{error || model?.error}</ErrorNote>
          <div className="flex flex-wrap items-center gap-x-5 gap-y-2">
            <button type="button" className="btn btn-main" onClick={start}>
              {model ? "Continue the download" : `Download ${bytes(size)}`}
            </button>
            <Link href="/models" className="act">
              See all models
            </Link>
          </div>
          <p className="text-[0.9375rem] text-soft">
            A 117 MB helper comes with it, so your assistants can find things you said in earlier chats.
          </p>
        </>
      )}
    </div>
  );
}
