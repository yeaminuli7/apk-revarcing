import { z } from "zod";
import { unload } from "@/lib/engine";
import { readBody, route } from "@/lib/http";
import {
  deleteModel,
  getModel,
  pauseModel,
  renameModel,
  resumeModel,
} from "@/lib/library";

const schema = z.union(
  [
    z.object({ action: z.enum(["pause", "resume"]) }),
    z.object({
      name: z
        .string()
        .trim()
        .min(1, "Enter a name.")
        .max(80, "Use 80 characters or fewer for the name."),
    }),
  ],
  { error: "Enter a name of 1 to 80 characters." },
);

export const PATCH = route<{ id: string }>(async ({ req, params }) => {
  const body = await readBody(req, schema);
  if ("name" in body) return renameModel(params.id, body.name);
  await getModel(params.id);
  if (body.action === "pause") pauseModel(params.id);
  else await resumeModel(params.id);
});

export const DELETE = route<{ id: string }>(async ({ params }) => {
  await unload(params.id);
  await deleteModel(params.id);
});
