import { z } from "zod";
import { catalogFor } from "@/lib/catalog";
import { ApiError, readBody, route } from "@/lib/http";
import { addMemoryModel, addModel, listModels, modelsDir } from "@/lib/library";

export const GET = route(async () => ({
  models: await listModels(),
  catalog: catalogFor(),
  folder: modelsDir(),
}));

const schema = z.union(
  [
    z.object({ catalogId: z.string() }),
    z.object({ repo: z.string(), path: z.string() }),
  ],
  { error: "Say which model to download." },
);

export const POST = route(async ({ req }) => {
  const body = await readBody(req, schema);
  const first = (await listModels()).length === 0;
  const model = await add(body);
  // Remembering is part of the app, so it comes with the first model. Without
  // it past messages are still searched, only by word.
  if (first && model.kind !== "memory") {
    await addMemoryModel().catch((error) => console.error(error));
  }
  return model;
});

async function add(body: z.infer<typeof schema>) {
  if ("catalogId" in body) {
    const entry = catalogFor().find((m) => m.id === body.catalogId);
    if (!entry) throw new ApiError(404, "That model isn't in the list.");
    return addModel({
      repo: entry.repo,
      path: entry.path,
      name: entry.name,
      kind: entry.kind,
    });
  }
  return addModel(body);
}
