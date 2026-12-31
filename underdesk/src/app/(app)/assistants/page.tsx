import { asc, eq } from "drizzle-orm";
import type { Metadata } from "next";
import Link from "next/link";
import { DeleteAssistant } from "@/components/assistant-form";
import { PageHead } from "@/components/ui";
import { db } from "@/db";
import { assistants } from "@/db/schema";
import { requireUser } from "@/lib/auth";
import { listModels } from "@/lib/library";

export const metadata: Metadata = { title: "Assistants" };

export default async function Page() {
  const user = await requireUser();
  const [rows, models] = await Promise.all([
    db.select().from(assistants).where(eq(assistants.userId, user.id)).orderBy(asc(assistants.name)),
    listModels(),
  ]);
  const modelName = (id: string | null) =>
    models.find((m) => m.id === id)?.name ?? "Best one installed";

  return (
    <div className="mx-auto grid max-w-4xl gap-7 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead
        title="Assistants"
        action={
          <Link href="/assistants/new" className="btn btn-main">
            New assistant
          </Link>
        }
      >
        Each one has its own instructions, model and style, so you don&rsquo;t have to explain yourself every time.
      </PageHead>
      {rows.length === 0 ? (
        <p className="rounded-md bg-lamp-pale px-4 py-3">
          You have no assistants. Chats still work, with plain instructions.
        </p>
      ) : (
        <ul className="grid gap-px overflow-hidden rounded-md border border-line bg-line">
          {rows.map((a) => (
            <li key={a.id} className="flex flex-wrap items-center gap-x-8 gap-y-3 bg-white px-4 py-4 sm:px-5">
              <div className="min-w-0 flex-[1_1_20rem]">
                <h2 className="font-semibold break-words">
                  <Link href={`/assistants/${a.id}`} className="hover:underline">
                    {a.name}
                  </Link>
                </h2>
                <p className="line-clamp-2 text-[0.9375rem] text-soft">{a.instructions || "No instructions"}</p>
                <p className="mt-1 text-[0.8125rem] text-soft">
                  {modelName(a.modelId)}
                  {a.thinking && ", thinks first"}
                  {!a.useMemory && ", doesn’t use memory"}
                </p>
              </div>
              <div className="flex items-center gap-5">
                <DeleteAssistant id={a.id} name={a.name} />
                <Link href={`/assistants/${a.id}`} className="act">
                  Edit
                </Link>
                <Link href={`/chat?assistant=${a.id}`} className="btn btn-line">
                  Chat
                </Link>
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
