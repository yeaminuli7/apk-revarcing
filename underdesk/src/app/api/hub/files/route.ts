import { totalmem } from "node:os";
import { fitFor } from "@/lib/fit";
import { route } from "@/lib/http";
import { listHubFiles } from "@/lib/hub";

export const GET = route(async ({ req }) => {
  const repo = new URL(req.url).searchParams.get("repo") ?? "";
  const files = await listHubFiles(repo);
  return {
    files: files.map((f) => ({ ...f, fit: fitFor(f.sizeBytes, totalmem()) })),
  };
});
