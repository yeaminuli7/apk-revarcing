import { and, eq } from "drizzle-orm";
import { z } from "zod";
import { db } from "@/db";
import { memories } from "@/db/schema";
import { ApiError, readBody, route } from "@/lib/http";
import { rememberMemory } from "@/lib/recall";

const schema = z.object({
  content: z
    .string()
    .trim()
    .min(1, "Write what should be remembered.")
    .max(1000, "Use 1,000 characters or fewer.")
    .optional(),
  pinned: z.boolean().optional(),
});

const mine = (id: string, userId: string) =>
  and(eq(memories.id, id), eq(memories.userId, userId));

export const PATCH = route<{ id: string }>(async ({ req, user, params }) => {
  const input = await readBody(req, schema);
  const [row] = await db
    .update(memories)
    .set({ ...input, updatedAt: new Date() })
    .where(mine(params.id, user.id))
    .returning();
  if (!row) throw new ApiError(404, "That memory doesn't exist any more.");
  if (input.content) await rememberMemory(user.id, row.id, row.content);
  return row;
});

export const DELETE = route<{ id: string }>(async ({ user, params }) => {
  await db.delete(memories).where(mine(params.id, user.id));
});
