import { and, eq } from "drizzle-orm";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { AssistantForm } from "@/components/assistant-form";
import { PageHead } from "@/components/ui";
import { db } from "@/db";
import { assistants } from "@/db/schema";
import { requireUser } from "@/lib/auth";
import { isUuid } from "@/lib/http";
import { readyModels } from "@/lib/library";

export const metadata: Metadata = { title: "Edit assistant" };

export default async function Page({ params }: PageProps<"/assistants/[id]">) {
  const user = await requireUser();
  const { id } = await params;
  if (!isUuid(id)) notFound();
  const [assistant] = await db
    .select()
    .from(assistants)
    .where(and(eq(assistants.id, id), eq(assistants.userId, user.id)));
  if (!assistant) notFound();
  const models = (await readyModels()).map(({ id, name }) => ({ id, name }));
  return (
    <div className="mx-auto grid max-w-2xl gap-7 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead title={`Edit ${assistant.name}`} />
      <AssistantForm assistant={assistant} models={models} />
    </div>
  );
}
