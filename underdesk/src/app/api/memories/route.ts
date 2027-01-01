import { desc, eq } from "drizzle-orm";
import { z } from "zod";
import { db } from "@/db";
import { memories } from "@/db/schema";
import { readBody, route } from "@/lib/http";
import { rememberMemory } from "@/lib/recall";

const schema = z.object({
  content: z
    .string({ error: "Write what should be remembered." })
    .trim()
    .min(1, "Write what should be remembered.")
    .max(1000, "Use 1,000 characters or fewer."),
  pinned: z.boolean().default(false),
});

export const GET = route(async ({ user }) => ({
  memories: await db
    .select()
    .from(memories)
    .where(eq(memories.userId, user.id))
    .orderBy(desc(memories.pinned), desc(memories.updatedAt)),
}));

export const POST = route(async ({ req, user }) => {
  const input = await readBody(req, schema);
  const [row] = await db
    .insert(memories)
    .values({ ...input, userId: user.id })
    .returning();
  await rememberMemory(user.id, row.id, row.content);
  return row;
});
