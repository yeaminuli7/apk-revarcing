import { asc, eq } from "drizzle-orm";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { cache } from "react";
import { ChatView } from "@/components/chat-view";
import { db } from "@/db";
import { messages } from "@/db/schema";
import { requireUser } from "@/lib/auth";
import { chatPageData } from "@/lib/chat-page";
import { getChat } from "@/lib/chats";
import { ApiError, isUuid } from "@/lib/http";
import { isReplying } from "@/lib/replies";

const load = cache(async (id: string) => {
  const user = await requireUser();
  if (!isUuid(id)) notFound();
  try {
    return { user, chat: await getChat(id, user.id) };
  } catch (error) {
    if (error instanceof ApiError) notFound();
    throw error;
  }
});

export async function generateMetadata({ params }: PageProps<"/chat/[id]">): Promise<Metadata> {
  return { title: (await load((await params).id)).chat.title };
}

export default async function Page({ params }: PageProps<"/chat/[id]">) {
  const { user, chat } = await load((await params).id);
  // Asked before reading the messages, so a reply that finishes in between is
  // at worst checked twice rather than missed.
  const replying = isReplying(chat.id);
  const [list, data] = await Promise.all([
    db.select().from(messages).where(eq(messages.chatId, chat.id)).orderBy(asc(messages.id)),
    chatPageData(user.id),
  ]);
  return (
    <ChatView key={chat.id} chat={chat} initialMessages={list} replying={replying} {...data} />
  );
}
