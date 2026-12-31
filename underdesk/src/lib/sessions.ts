import { and, desc, eq, gt } from "drizzle-orm";
import { db } from "@/db";
import { sessions } from "@/db/schema";

export async function listSessions(userId: string, kind: "web" | "cli", currentId?: string) {
  const rows = await db
    .select({ id: sessions.id, label: sessions.label, lastUsedAt: sessions.lastUsedAt })
    .from(sessions)
    .where(
      and(eq(sessions.userId, userId), eq(sessions.kind, kind), gt(sessions.expiresAt, new Date())),
    )
    .orderBy(desc(sessions.lastUsedAt));
  return rows.map((s) => ({ ...s, current: s.id === currentId }));
}
