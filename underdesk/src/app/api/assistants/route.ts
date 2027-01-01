import { asc, eq } from "drizzle-orm";
import { db } from "@/db";
import { assistants } from "@/db/schema";
import { assistantSchema } from "@/lib/assistants";
import { readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";

export const GET = route(async ({ user }) => ({
  assistants: await db
    .select()
    .from(assistants)
    .where(eq(assistants.userId, user.id))
    .orderBy(asc(assistants.name)),
}));

export const POST = route(async ({ req, user }) => {
  const input = await readBody(req, assistantSchema);
  if (input.modelId) await getModel(input.modelId);
  const [row] = await db
    .insert(assistants)
    .values({ ...input, userId: user.id })
    .returning();
  return row;
});
