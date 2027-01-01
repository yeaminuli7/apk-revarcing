import { ApiError } from "./http";

const HUB = "https://huggingface.co";

export type HubRepo = {
  repo: string;
  downloads: number;
  parameters: number | null;
  architecture: string | null;
  gated: boolean;
};

export type HubFile = {
  path: string;
  sizeBytes: number;
  sha256: string | null;
  quant: string | null;
};

export function hubHeaders(): Record<string, string> {
  const token = process.env.HF_TOKEN;
  return token ? { Authorization: `Bearer ${token}` } : {};
}

async function hubJson(path: string) {
  let res: Response;
  try {
    res = await fetch(`${HUB}/api${path}`, {
      headers: hubHeaders(),
      signal: AbortSignal.timeout(20_000),
      cache: "no-store",
    });
  } catch {
    throw new ApiError(
      502,
      "Couldn't reach Hugging Face. Check the internet connection and try again. Models you already have still work offline.",
    );
  }
  if (res.status === 401 || res.status === 403 || res.status === 404) {
    throw new ApiError(
      404,
      "Hugging Face doesn't have that model, or it needs an accepted licence. Set HF_TOKEN on the server to use licensed models.",
    );
  }
  if (!res.ok) {
    throw new ApiError(502, `Hugging Face replied with error ${res.status}.`);
  }
  return res.json();
}

const REPO = /^[\w.-]+\/[\w.-]+$/;
/** Kinds of model that write text. Speech, image and video models can't chat. */
const TEXT_TASKS = new Set([
  "text-generation",
  "image-text-to-text",
  "any-to-any",
]);

export async function searchHub(query: string): Promise<HubRepo[]> {
  const params = new URLSearchParams({
    filter: "gguf",
    search: query,
    sort: "downloads",
    limit: "40",
  });
  for (const field of ["gguf", "downloads", "gated", "pipeline_tag"]) {
    params.append("expand[]", field);
  }
  const rows = (await hubJson(`/models?${params}`)) as {
    id: string;
    downloads?: number;
    gated?: boolean | string;
    pipeline_tag?: string;
    gguf?: { total?: number; architecture?: string };
  }[];
  return rows
    .filter((r) => !r.pipeline_tag || TEXT_TASKS.has(r.pipeline_tag))
    .slice(0, 20)
    .map((r) => ({
      repo: r.id,
      downloads: r.downloads ?? 0,
      parameters: r.gguf?.total ?? null,
      architecture: r.gguf?.architecture ?? null,
      gated: Boolean(r.gated),
    }));
}

export async function listHubFiles(repo: string): Promise<HubFile[]> {
  if (!REPO.test(repo)) {
    throw new ApiError(400, "Write the model as owner/name.");
  }
  const rows = (await hubJson(`/models/${repo}/tree/main?recursive=true`)) as {
    path: string;
    size: number;
    lfs?: { oid?: string };
  }[];
  return rows
    .filter(
      (f) =>
        /\.gguf$/i.test(f.path) &&
        // Split files, image adapters and draft models can't run on their own.
        !/-\d{5}-of-\d{5}/.test(f.path) &&
        !/mmproj|(^|\/)mtp|dflash|dspark|imatrix/i.test(f.path),
    )
    .map((f) => ({
      path: f.path,
      sizeBytes: f.size,
      sha256: f.lfs?.oid ?? null,
      quant:
        f.path.match(/(IQ\d\w*|Q\d(?:_[A-Z0-9]+)*|BF16|F16|F32)(?=[.-])/i)?.[1] ??
        null,
    }))
    .sort((a, b) => a.sizeBytes - b.sizeBytes);
}

export const fileUrl = (repo: string, path: string) =>
  `${HUB}/${repo}/resolve/main/${path.split("/").map(encodeURIComponent).join("/")}`;
