import type { Metadata } from "next";
import { AssistantForm } from "@/components/assistant-form";
import { PageHead } from "@/components/ui";
import { requireUser } from "@/lib/auth";
import { readyModels } from "@/lib/library";

export const metadata: Metadata = { title: "New assistant" };

export default async function Page() {
  await requireUser();
  const models = (await readyModels()).map(({ id, name }) => ({ id, name }));
  return (
    <div className="mx-auto grid max-w-2xl gap-7 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead title="New assistant" />
      <AssistantForm models={models} />
    </div>
  );
}
