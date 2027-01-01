import { and, eq } from "drizzle-orm";
import { db } from "@/db";
import { assistants } from "@/db/schema";
import { assistantSchema } from "@/lib/assistants";
import { ApiError, readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";

const mine = (id: string, userId: string) =>
  and(eq(assistants.id, id), eq(assistants.userId, userId));

export const PATCH = route<{ id: string }>(async ({ req, user, params }) => {
  const input = await readBody(req, assistantSchema);
  if (input.modelId) await getModel(input.modelId);
  const [row] = await db
    .update(assistants)
    .set({ ...input, updatedAt: new Date() })
    .where(mine(params.id, user.id))
    .returning();
  if (!row) throw new ApiError(404, "That assistant doesn't exist any more.");
  return row;
});

export const DELETE = route<{ id: string }>(async ({ user, params }) => {
  await db.delete(assistants).where(mine(params.id, user.id));
});
