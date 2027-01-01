import type { Metadata } from "next";
import { ChatView } from "@/components/chat-view";
import { requireUser } from "@/lib/auth";
import { chatPageData } from "@/lib/chat-page";

export const metadata: Metadata = { title: "New chat" };

export default async function Page({ searchParams }: PageProps<"/chat">) {
  const user = await requireUser();
  const data = await chatPageData(user.id);
  const { assistant } = await searchParams;
  const startWith = data.assistants.find((a) => a.id === assistant)?.id;
  return (
    <ChatView
      key={startWith ?? "new"}
      chat={null}
      initialMessages={[]}
      replying={false}
      startWith={startWith}
      {...data}
    />
  );
}
