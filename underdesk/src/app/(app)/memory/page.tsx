import { count, desc, eq } from "drizzle-orm";
import type { Metadata } from "next";
import { MemoryView } from "@/components/memory-view";
import { db } from "@/db";
import { chats, memories, messages } from "@/db/schema";
import { requireUser } from "@/lib/auth";
import { memoryModel } from "@/lib/library";

export const metadata: Metadata = { title: "Memory" };

export default async function Page() {
  const user = await requireUser();
  const [rows, [{ total }], search] = await Promise.all([
    db
      .select()
      .from(memories)
      .where(eq(memories.userId, user.id))
      .orderBy(desc(memories.pinned), desc(memories.updatedAt)),
    db
      .select({ total: count() })
      .from(messages)
      .innerJoin(chats, eq(chats.id, messages.chatId))
      .where(eq(chats.userId, user.id)),
    memoryModel(),
  ]);
  return <MemoryView memories={rows} messageCount={total} byMeaning={search !== null} />;
}
