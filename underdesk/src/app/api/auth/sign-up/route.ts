import { z } from "zod";
import { db } from "@/db";
import { users } from "@/db/schema";
import { emailField, nameField, newPasswordField } from "@/lib/accounts";
import {
  addStarterAssistants,
  browserLabel,
  createSession,
  hashPassword,
  setSessionCookie,
} from "@/lib/auth";
import { ApiError, publicRoute, readBody } from "@/lib/http";

const schema = z.object({
  name: nameField,
  email: emailField,
  password: newPasswordField,
});

export const POST = publicRoute(async (req) => {
  if (process.env.ALLOW_SIGNUP === "false") {
    throw new ApiError(403, "New accounts are turned off on this machine.");
  }
  const { name, email, password } = await readBody(req, schema);
  const [user] = await db
    .insert(users)
    .values({ name, email, passwordHash: await hashPassword(password) })
    .onConflictDoNothing()
    .returning();
  if (!user) {
    throw new ApiError(409, "There's already an account with that email. Sign in instead.");
  }
  await addStarterAssistants(user.id);
  const { token, expiresAt } = await createSession(user.id, "web", await browserLabel());
  await setSessionCookie(token, expiresAt);
});
