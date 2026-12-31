import { getChat } from "@/lib/chats";
import { route } from "@/lib/http";
import { stopReply } from "@/lib/replies";

export const POST = route<{ id: string }>(async ({ user, params }) => {
  const chat = await getChat(params.id, user.id);
  stopReply(chat.id);
});
