import { z } from "zod";
import { engineStatus, loadModel, warmUp } from "@/lib/engine";
import { readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";

const schema = z.object({
  modelId: z.uuid("Choose a model."),
  /** Skip quietly if the engine is busy with something else. */
  ifIdle: z.boolean().default(false),
});

export const POST = route(async ({ req }) => {
  const { modelId, ifIdle } = await readBody(req, schema);
  const model = await getModel(modelId);
  await (ifIdle ? warmUp(model) : loadModel(model));
  return engineStatus();
});
