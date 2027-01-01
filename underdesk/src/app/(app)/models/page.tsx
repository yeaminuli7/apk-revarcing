import { totalmem } from "node:os";
import type { Metadata } from "next";
import { ModelsView } from "@/components/models-view";
import { requireUser } from "@/lib/auth";
import { catalogFor } from "@/lib/catalog";
import { listModels, modelsDir } from "@/lib/library";

export const metadata: Metadata = { title: "Models" };

export default async function Page() {
  await requireUser();
  return (
    <ModelsView
      totalMemory={totalmem()}
      initial={{ models: await listModels(), catalog: catalogFor(), folder: modelsDir() }}
    />
  );
}
