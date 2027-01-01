import { z } from "zod";
import { tune } from "@/lib/engine";
import { readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";
import { streamTask } from "@/lib/replies";

export const POST = route(async ({ req }) => {
  const { modelId } = await readBody(
    req,
    z.object({ modelId: z.uuid("Choose a model to test with.") }),
  );
  const model = await getModel(modelId);
  const abort = new AbortController();
  return streamTask(
    (send) => tune(model, abort.signal, (step) => send({ type: "step", ...step })),
    () => abort.abort(),
  );
});
