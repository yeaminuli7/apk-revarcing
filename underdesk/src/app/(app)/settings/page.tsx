import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { SessionsList } from "@/components/sessions-list";
import { AccountSection, EngineSection } from "@/components/settings-view";
import { PageHead } from "@/components/ui";
import { getSession } from "@/lib/auth";
import { getSettings, latestBenchmark } from "@/lib/engine";
import { readyModels } from "@/lib/library";
import { listSessions } from "@/lib/sessions";

export const metadata: Metadata = { title: "Settings" };

export default async function Page() {
  const session = await getSession();
  if (!session) redirect("/sign-in");
  const { user, sessionId } = session;
  const [settings, models, benchmark, browsers] = await Promise.all([
    getSettings(),
    readyModels(),
    latestBenchmark(),
    listSessions(user.id, "web", sessionId),
  ]);
  return (
    <div className="mx-auto grid max-w-3xl gap-12 px-5 py-8 sm:px-8 sm:py-10">
      <PageHead title="Settings" />
      <EngineSection
        settings={settings}
        models={models.map(({ id, name }) => ({ id, name }))}
        benchmark={benchmark}
      />
      <AccountSection name={user.name} email={user.email} />
      <section className="grid gap-4">
        <h2 className="text-xl font-bold">Signed-in browsers</h2>
        <SessionsList sessions={browsers} action="Sign out" />
      </section>
    </div>
  );
}
