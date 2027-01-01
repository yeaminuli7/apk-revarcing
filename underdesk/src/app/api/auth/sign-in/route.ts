import { credentials, verifyCredentials } from "@/lib/accounts";
import { browserLabel, createSession, setSessionCookie } from "@/lib/auth";
import { publicRoute, readBody } from "@/lib/http";

export const POST = publicRoute(async (req) => {
  const { email, password } = await readBody(req, credentials);
  const user = await verifyCredentials(email, password);
  const { token, expiresAt } = await createSession(user.id, "web", await browserLabel());
  await setSessionCookie(token, expiresAt);
});
