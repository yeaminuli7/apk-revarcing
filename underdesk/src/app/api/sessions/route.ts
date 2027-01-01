import { desc, eq } from "drizzle-orm";
import { db } from "@/db";
import { sessions } from "@/db/schema";
import { route } from "@/lib/http";

export const GET = route(async ({ user, sessionId }) => {
  const rows = await db
    .select({
      id: sessions.id,
      kind: sessions.kind,
      label: sessions.label,
      createdAt: sessions.createdAt,
      lastUsedAt: sessions.lastUsedAt,
    })
    .from(sessions)
    .where(eq(sessions.userId, user.id))
    .orderBy(desc(sessions.lastUsedAt));
  return { sessions: rows.map((s) => ({ ...s, current: s.id === sessionId })) };
});
