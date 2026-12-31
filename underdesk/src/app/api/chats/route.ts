import { z } from "zod";
import { db } from "@/db";
import { chats } from "@/db/schema";
import { checkAssistant, listChats, titleFrom } from "@/lib/chats";
import { readBody, route } from "@/lib/http";
import { getModel } from "@/lib/library";
import { resolveModel } from "@/lib/replies";

export const GET = route(async ({ user }) => ({ chats: await listChats(user.id) }));

const schema = z.object({
  title: z.string().trim().max(400).default(""),
  assistantId: z.uuid().nullable().default(null),
  modelId: z.uuid().nullable().default(null),
});

export const POST = route(async ({ req, user }) => {
  const { title, assistantId, modelId } = await readBody(req, schema);
  if (assistantId) await checkAssistant(assistantId, user.id);
  if (modelId) await getModel(modelId);
  // Refuse now rather than leave an empty chat behind.
  await resolveModel({ modelId }, null);
  const [row] = await db
    .insert(chats)
    .values({ userId: user.id, title: titleFrom(title), assistantId, modelId })
    .returning();
  return row;
});
