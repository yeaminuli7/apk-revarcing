import { clearSession } from "@/lib/auth";
import { publicRoute } from "@/lib/http";

export const POST = publicRoute(async () => {
  await clearSession();
});
