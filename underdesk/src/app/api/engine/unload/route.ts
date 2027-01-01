import { engineStatus, unload } from "@/lib/engine";
import { route } from "@/lib/http";

export const POST = route(async () => {
  await unload();
  return engineStatus();
});
