import { asc, eq } from "drizzle-orm";
import { z } from "zod";
import { db } from "@/db";
import { chats, messages } from "@/db/schema";
import { checkAssistant, getChat } from "@/lib/chats";
import { readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";
import { stopReply } from "@/lib/replies";

type Params = { id: string };

export const GET = route<Params>(async ({ user, params }) => {
  const chat = await getChat(params.id, user.id);
  return {
    chat,
    messages: await db
      .select()
      .from(messages)
      .where(eq(messages.chatId, chat.id))
      .orderBy(asc(messages.id)),
  };
});

const schema = z.object({
  title: z
    .string()
    .trim()
    .min(1, "Enter a title.")
    .max(120, "Use 120 characters or fewer for the title.")
    .optional(),
  assistantId: z.uuid().nullable().optional(),
  modelId: z.uuid().nullable().optional(),
});

export const PATCH = route<Params>(async ({ req, user, params }) => {
  const patch = await readBody(req, schema);
  const chat = await getChat(params.id, user.id);
  if (patch.assistantId) await checkAssistant(patch.assistantId, user.id);
  if (patch.modelId) await getModel(patch.modelId);
  if (Object.keys(patch).length === 0) return chat;
  const [row] = await db
    .update(chats)
    .set(patch)
    .where(eq(chats.id, chat.id))
    .returning();
  return row;
});

export const DELETE = route<Params>(async ({ user, params }) => {
  const chat = await getChat(params.id, user.id);
  stopReply(chat.id);
  await db.delete(chats).where(eq(chats.id, chat.id));
});
