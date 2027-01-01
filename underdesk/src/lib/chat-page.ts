import { totalmem } from "node:os";
import { asc, eq } from "drizzle-orm";
import { db } from "@/db";
import { assistants } from "@/db/schema";
import { catalogFor } from "./catalog";
import { listModels, readyModels } from "./library";

/** What both chat pages need besides the messages. */
export async function chatPageData(userId: string) {
  const [mine, ready] = await Promise.all([
    db
      .select()
      .from(assistants)
      .where(eq(assistants.userId, userId))
      .orderBy(asc(assistants.createdAt), asc(assistants.name)),
    readyModels(),
  ]);
  return {
    assistants: mine,
    models: ready.map(({ id, name }) => ({ id, name })),
    firstModel: ready.length
      ? null
      : {
          suggestion: catalogFor().find((m) => m.recommended)!,
          totalMemory: totalmem(),
          current: (await listModels()).find((m) => m.repo && m.kind !== "memory") ?? null,
        },
  };
}
