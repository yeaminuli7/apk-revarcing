import { availableParallelism } from "node:os";
import { z } from "zod";
import { getSettings, saveSettings } from "@/lib/engine";
import { readBody, route } from "@/lib/http";

const schema = z.object({
  threads: z
    .int("Threads must be a whole number.")
    .min(0, "Threads can't be negative.")
    .max(availableParallelism(), `This processor has ${availableParallelism()} threads.`)
    .optional(),
  contextSize: z
    .int("Conversation length must be a whole number.")
    .min(1024, "Conversation length must be at least 1,024 tokens.")
    .max(32768, "Conversation length can be at most 32,768 tokens.")
    .optional(),
  keepAliveMinutes: z
    .int("Minutes must be a whole number.")
    .min(0, "Minutes can't be negative.")
    .max(1440, "Use 1,440 minutes or fewer.")
    .optional(),
  useGpu: z.boolean().optional(),
});

export const GET = route(async () => getSettings());

export const PATCH = route(async ({ req }) => {
  const patch = await readBody(req, schema);
  return Object.keys(patch).length ? saveSettings(patch) : getSettings();
});
