import { and, eq } from "drizzle-orm";
import { db } from "@/db";
import { sessions } from "@/db/schema";
import { route } from "@/lib/http";

export const DELETE = route<{ id: string }>(async ({ user, params }) => {
  await db
    .delete(sessions)
    .where(and(eq(sessions.id, params.id), eq(sessions.userId, user.id)));
});
