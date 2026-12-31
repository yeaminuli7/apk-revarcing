import { z } from "zod";
import { getChat } from "@/lib/chats";
import { readBody, route } from "@/lib/http";
import { followReply, startReply } from "@/lib/replies";

const schema = z.object({
  /** Leave out to answer the last message again. */
  content: z
    .string()
    .trim()
    .min(1, "Write a message first.")
    .max(60_000, "That message is too long. Use 60,000 characters or fewer.")
    .optional(),
});

export const POST = route<{ id: string }>(async ({ req, user, params }) => {
  const { content } = await readBody(req, schema);
  const chat = await getChat(params.id, user.id);
  await startReply({ chat, content });
  return followReply(chat.id);
});
