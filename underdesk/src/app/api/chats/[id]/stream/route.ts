import { getChat } from "@/lib/chats";
import { route } from "@/lib/http";
import { followReply } from "@/lib/replies";

/** Picks up a reply that is already being written. 204 if there isn't one. */
export const GET = route<{ id: string }>(async ({ user, params }) => {
  const chat = await getChat(params.id, user.id);
  return followReply(chat.id);
});
