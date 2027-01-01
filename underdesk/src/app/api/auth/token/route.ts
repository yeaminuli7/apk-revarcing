import { z } from "zod";
import { credentials, verifyCredentials } from "@/lib/accounts";
import { createSession } from "@/lib/auth";
import { publicRoute, readBody } from "@/lib/http";

const schema = credentials.extend({
  label: z.string().trim().min(1).max(80).default("Command line"),
});

/** `underdesk login` trades a password for a token it can keep. */
export const POST = publicRoute(async (req) => {
  const { email, password, label } = await readBody(req, schema);
  const user = await verifyCredentials(email, password);
  const { token } = await createSession(user.id, "cli", label);
  return { token, name: user.name };
});
