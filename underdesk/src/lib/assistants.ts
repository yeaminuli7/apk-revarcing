import { z } from "zod";

export const assistantSchema = z.object({
  name: z
    .string({ error: "Give the assistant a name." })
    .trim()
    .min(1, "Give the assistant a name.")
    .max(60, "Use 60 characters or fewer for the name."),
  instructions: z
    .string()
    .trim()
    .max(8000, "Use 8,000 characters or fewer for the instructions.")
    .default(""),
  modelId: z.uuid("Choose a model from the list.").nullable().default(null),
  temperature: z
    .number({ error: "Creativity must be a number." })
    .min(0, "Creativity can't be below 0.")
    .max(1.5, "Creativity can be at most 1.5.")
    .default(0.6),
  maxTokens: z
    .int("Longest reply must be a whole number.")
    .min(64, "Longest reply must be at least 64 tokens.")
    .max(4096, "Longest reply can be at most 4,096 tokens.")
    .default(768),
  thinking: z.boolean().default(false),
  useMemory: z.boolean().default(true),
});

export type AssistantInput = z.infer<typeof assistantSchema>;
