import { and, desc, eq } from "drizzle-orm";
import { db } from "@/db";
import { assistants, chats } from "@/db/schema";
import { ApiError } from "./http";

export async function getChat(id: string, userId: string) {
  const [chat] = await db
    .select()
    .from(chats)
    .where(and(eq(chats.id, id), eq(chats.userId, userId)));
  if (!chat) throw new ApiError(404, "That chat doesn't exist any more.");
  return chat;
}

export async function checkAssistant(id: string, userId: string) {
  const [row] = await db
    .select({ id: assistants.id })
    .from(assistants)
    .where(and(eq(assistants.id, id), eq(assistants.userId, userId)));
  if (!row) throw new ApiError(404, "That assistant doesn't exist any more.");
}

export const listChats = (userId: string) =>
  db
    .select({ id: chats.id, title: chats.title, updatedAt: chats.updatedAt })
    .from(chats)
    .where(eq(chats.userId, userId))
    .orderBy(desc(chats.updatedAt));

/** The opening line of the first message, cut at a word. */
export function titleFrom(text: string) {
  const first = text.trim().split("\n")[0].replace(/\s+/g, " ");
  if (first.length <= 52) return first || "New chat";
  return `${first.slice(0, 52).replace(/\s+\S*$/, "")}…`;
}
