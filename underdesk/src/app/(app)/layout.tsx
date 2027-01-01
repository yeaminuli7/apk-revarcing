import type { ReactNode } from "react";
import { EngineProvider } from "@/components/engine-context";
import { Shell } from "@/components/shell";
import { requireUser } from "@/lib/auth";
import { listChats } from "@/lib/chats";
import { engineStatus } from "@/lib/engine";

export default async function AppLayout({ children }: { children: ReactNode }) {
  const user = await requireUser();
  const chats = await listChats(user.id);
  return (
    <EngineProvider initial={engineStatus()}>
      <Shell name={user.name} chats={chats}>
        {children}
      </Shell>
    </EngineProvider>
  );
}
