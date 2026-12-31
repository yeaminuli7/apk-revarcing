import { createHash } from "node:crypto";
import { createReadStream, createWriteStream } from "node:fs";
import {
  mkdir,
  readdir,
  rename,
  rm,
  stat,
  statfs,
} from "node:fs/promises";
import { homedir, totalmem } from "node:os";
import { join } from "node:path";
import { and, asc, eq } from "drizzle-orm";
import { db } from "@/db";
import { models, type Model } from "@/db/schema";
import { MEMORY_MODEL } from "./catalog";
import { fitFor } from "./fit";
import { ApiError } from "./http";
import { fileUrl, hubHeaders, listHubFiles } from "./hub";

type Active = {
  controller: AbortController;
  received: number;
  total: number;
  /** Bytes per second, smoothed. */
  speed: number;
  phase: "downloading" | "verifying";
};

const globalForLibrary = globalThis as typeof globalThis & {
  __underdeskDownloads?: Map<string, Active>;
};
const active = (globalForLibrary.__underdeskDownloads ??= new Map());

export function modelsDir() {
  return (
    process.env.MODELS_DIR ??
    join(/* turbopackIgnore: true */ homedir(), ".underdesk", "models")
  );
}

export const modelPath = (model: Pick<Model, "filename">) =>
  join(/* turbopackIgnore: true */ modelsDir(), model.filename);

const sizeOf = (path: string) =>
  stat(/* turbopackIgnore: true */ path).then(
    (s) => s.size,
    () => null,
  );

const nameFromFile = (filename: string) =>
  filename.replace(/\.gguf$/i, "").replace(/-/g, " ");

export type LibraryModel = Model & { speed: number | null };

/**
 * The files on disk are the truth. This brings the table in line with them, so
 * a .gguf copied in by hand appears, and one deleted by hand stops being "ready".
 */
export async function listModels(): Promise<LibraryModel[]> {
  const dir = modelsDir();
  await mkdir(/* turbopackIgnore: true */ dir, { recursive: true });
  const files = (await readdir(/* turbopackIgnore: true */ dir)).filter((f) =>
    /\.gguf$/i.test(f),
  );
  const rows = await db.select().from(models).orderBy(asc(models.name));
  const known = new Set(rows.map((r) => r.filename));

  const added = files.filter((f) => !known.has(f));
  for (const filename of added) {
    const size = (await sizeOf(join(dir, filename))) ?? 0;
    const [row] = await db
      .insert(models)
      .values({
        name: nameFromFile(filename),
        filename,
        sizeBytes: size,
        downloadedBytes: size,
        status: "ready",
      })
      .onConflictDoNothing()
      .returning();
    if (row) rows.push(row);
  }

  return Promise.all(
    rows.map(async (row) => {
      const live = active.get(row.id);
      if (live) {
        return {
          ...row,
          status: live.phase,
          downloadedBytes: live.received,
          speed: live.speed,
        };
      }
      const next: Partial<Model> = {};
      if (row.status === "ready") {
        if (!files.includes(row.filename)) {
          next.status = "failed";
          next.downloadedBytes = 0;
          next.error = "The file is no longer in the models folder.";
        }
      } else {
        const partial = await sizeOf(`${modelPath(row)}.part`);
        if (partial === null && files.includes(row.filename)) {
          next.status = "ready";
          next.downloadedBytes = row.sizeBytes;
          next.error = null;
        } else if (row.status !== "failed") {
          // The server stopped partway. What arrived is kept and can continue.
          next.status = "paused";
          next.downloadedBytes = partial ?? 0;
        }
      }
      const changed = Object.entries(next).some(
        ([key, value]) => row[key as keyof Model] !== value,
      );
      if (changed) await db.update(models).set(next).where(eq(models.id, row.id));
      return { ...row, ...next, speed: null };
    }),
  );
}

/** Models that can be used now. The first is the one to use by default. */
export async function readyModels() {
  const easy = (m: Model) => fitFor(m.sizeBytes, totalmem()) === "easy";
  const general = (m: Model) => m.kind === "chat";
  return (await listModels())
    .filter((m) => m.status === "ready" && m.kind !== "memory")
    .sort((a, b) => {
      if (general(a) !== general(b)) return general(a) ? -1 : 1;
      if (easy(a) !== easy(b)) return easy(a) ? -1 : 1;
      // The largest that runs comfortably, otherwise the smallest there is.
      return easy(a) ? b.sizeBytes - a.sizeBytes : a.sizeBytes - b.sizeBytes;
    });
}

/** The small model that searches past messages, if it has been downloaded. */
export async function memoryModel(): Promise<Model | null> {
  const [row] = await db
    .select()
    .from(models)
    .where(and(eq(models.kind, "memory"), eq(models.status, "ready")))
    .limit(1);
  return row && (await sizeOf(modelPath(row))) !== null ? row : null;
}

export const addMemoryModel = () => addModel(MEMORY_MODEL);

export async function getModel(id: string): Promise<Model> {
  const [row] = await db.select().from(models).where(eq(models.id, id));
  if (!row) throw new ApiError(404, "That model isn't on this machine.");
  return row;
}

export async function addModel(input: {
  repo: string;
  path: string;
  name?: string;
  kind?: string;
}): Promise<Model> {
  const files = await listHubFiles(input.repo);
  const file = files.find((f) => f.path === input.path);
  if (!file) {
    throw new ApiError(
      404,
      "That file isn't available, or it's split into parts. Choose a single .gguf file.",
    );
  }

  const base = file.path.split("/").pop()!;
  const [clash] = await db.select().from(models).where(eq(models.filename, base));
  if (clash && clash.repo === input.repo) {
    if (clash.status !== "ready") await resumeModel(clash.id);
    return getModel(clash.id);
  }
  const filename = clash ? `${input.repo.split("/")[0]}_${base}` : base;

  await requireDiskSpace(file.sizeBytes);
  const [row] = await db
    .insert(models)
    .values({
      name: input.name ?? nameFromFile(base),
      repo: input.repo,
      remotePath: file.path,
      filename,
      kind: input.kind ?? "chat",
      sizeBytes: file.sizeBytes,
      sha256: file.sha256,
      status: "downloading",
    })
    .onConflictDoNothing()
    .returning();
  if (!row) throw new ApiError(409, "That model is already being added.");
  begin(row);
  return row;
}

async function requireDiskSpace(bytes: number) {
  await mkdir(/* turbopackIgnore: true */ modelsDir(), { recursive: true });
  const disk = await statfs(/* turbopackIgnore: true */ modelsDir());
  const free = disk.bavail * disk.bsize;
  // Leave room so the computer itself doesn't run out.
  if (bytes + 500e6 > free) {
    throw new ApiError(
      507,
      `This needs ${(bytes / 1e9).toFixed(1)} GB of disk and only ${(free / 1e9).toFixed(1)} GB is free. Remove a model you don't use first.`,
    );
  }
}

export async function resumeModel(id: string) {
  const row = await getModel(id);
  if (active.has(id) || row.status === "ready") return;
  if (!row.repo || !row.remotePath) {
    throw new ApiError(409, "This model was added by hand, so there's nowhere to download it from.");
  }
  const partial = (await sizeOf(`${modelPath(row)}.part`)) ?? 0;
  await requireDiskSpace(row.sizeBytes - partial);
  await db
    .update(models)
    .set({ status: "downloading", error: null })
    .where(eq(models.id, id));
  begin(row);
}

export function pauseModel(id: string) {
  active.get(id)?.controller.abort();
}

export async function renameModel(id: string, name: string) {
  const [row] = await db
    .update(models)
    .set({ name })
    .where(eq(models.id, id))
    .returning();
  if (!row) throw new ApiError(404, "That model isn't on this machine.");
  return row;
}

/** The caller makes sure the engine has let go of the file first. */
export async function deleteModel(id: string) {
  const row = await getModel(id);
  pauseModel(id);
  while (active.has(id)) await new Promise((r) => setTimeout(r, 50));
  await rm(/* turbopackIgnore: true */ modelPath(row), { force: true });
  await rm(/* turbopackIgnore: true */ `${modelPath(row)}.part`, { force: true });
  await db.delete(models).where(eq(models.id, id));
}

function begin(row: Model) {
  const job: Active = {
    controller: new AbortController(),
    received: 0,
    total: row.sizeBytes,
    speed: 0,
    phase: "downloading",
  };
  active.set(row.id, job);
  void run(row, job)
    .then(
      () => ({ status: "ready" as const, downloadedBytes: row.sizeBytes, error: null }),
      (error) =>
        job.controller.signal.aborted
          ? { status: "paused" as const, downloadedBytes: job.received, error: null }
          : {
              status: "failed" as const,
              downloadedBytes: job.received,
              error:
                error instanceof ApiError
                  ? error.message
                  : "The connection dropped. What arrived is saved, so you can continue from there.",
            },
    )
    .then((next) => db.update(models).set(next).where(eq(models.id, row.id)))
    .catch((error) => console.error("Saving download state failed", error))
    .finally(() => active.delete(row.id));
}

async function run(row: Model, job: Active) {
  const target = modelPath(row);
  const part = `${target}.part`;

  for (let attempt = 0; ; attempt++) {
    const before = job.received;
    try {
      await transfer(row, part, job);
      break;
    } catch (error) {
      if (job.controller.signal.aborted || error instanceof ApiError) throw error;
      // Only give up after several tries in a row that brought nothing new.
      if (job.received > before) attempt = 0;
      if (attempt >= 4) throw error;
      await new Promise((r) => setTimeout(r, 1000 * 2 ** attempt));
    }
  }

  if (row.sha256) {
    job.phase = "verifying";
    const hash = createHash("sha256");
    for await (const chunk of createReadStream(/* turbopackIgnore: true */ part, {
      highWaterMark: 4 << 20,
      signal: job.controller.signal,
    })) {
      hash.update(chunk as Buffer);
    }
    if (hash.digest("hex") !== row.sha256) {
      await rm(/* turbopackIgnore: true */ part, { force: true });
      job.received = 0;
      throw new ApiError(502, "The file arrived damaged and was removed. Download it again.");
    }
  }
  await rename(
    /* turbopackIgnore: true */ part,
    /* turbopackIgnore: true */ target,
  );
}

async function transfer(row: Model, part: string, job: Active) {
  let offset = (await sizeOf(part)) ?? 0;
  if (offset > row.sizeBytes) {
    await rm(/* turbopackIgnore: true */ part, { force: true });
    offset = 0;
  }
  job.received = offset;
  if (offset === row.sizeBytes) return;

  // Abort when the person pauses, or when nothing arrives for 30 seconds.
  const stall = new AbortController();
  let stallTimer = setTimeout(() => stall.abort(), 30_000);
  const signal = AbortSignal.any([job.controller.signal, stall.signal]);
  try {
    const res = await fetch(fileUrl(row.repo!, row.remotePath!), {
      headers: {
        ...hubHeaders(),
        ...(offset ? { Range: `bytes=${offset}-` } : {}),
      },
      signal,
      cache: "no-store",
    });
    if ([401, 403, 404].includes(res.status)) {
      throw new ApiError(502, "Hugging Face no longer offers this file, or it needs an accepted licence.");
    }
    if (!res.ok || !res.body) throw new Error(`Status ${res.status}`);
    const resumed = res.status === 206;
    if (!resumed) job.received = 0;

    const out = createWriteStream(/* turbopackIgnore: true */ part, {
      flags: resumed ? "a" : "w",
      highWaterMark: 4 << 20,
    });
    const failed = new Promise<never>((_, reject) => out.once("error", reject));
    failed.catch(() => {});
    try {
      let markTime = Date.now();
      let markBytes = job.received;
      const reader = res.body.getReader();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        clearTimeout(stallTimer);
        stallTimer = setTimeout(() => stall.abort(), 30_000);
        if (!out.write(value)) {
          await Promise.race([
            new Promise<void>((resolve) => out.once("drain", () => resolve())),
            failed,
          ]);
        }
        job.received += value.byteLength;
        const elapsed = Date.now() - markTime;
        if (elapsed >= 500) {
          const now = ((job.received - markBytes) / elapsed) * 1000;
          job.speed = job.speed ? job.speed * 0.7 + now * 0.3 : now;
          markTime = Date.now();
          markBytes = job.received;
        }
      }
    } finally {
      await new Promise<void>((resolve) => {
        out.once("close", () => resolve());
        out.end(() => out.destroy());
      });
    }
    if (job.received !== row.sizeBytes) throw new Error("Ended early");
  } finally {
    clearTimeout(stallTimer);
  }
}
