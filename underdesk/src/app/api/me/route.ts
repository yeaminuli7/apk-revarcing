import { and, eq, ne } from "drizzle-orm";
import { z } from "zod";
import { db } from "@/db";
import { sessions, users } from "@/db/schema";
import { nameField, newPasswordField } from "@/lib/accounts";
import { checkPassword, clearSession, hashPassword } from "@/lib/auth";
import { ApiError, readBody, route } from "@/lib/http";

export const GET = route(async ({ user }) => ({
  id: user.id,
  name: user.name,
  email: user.email,
}));

const schema = z.object({
  name: nameField.optional(),
  currentPassword: z.string().optional(),
  newPassword: newPasswordField.optional(),
});

export const PATCH = route(async ({ req, user, sessionId }) => {
  const { name, currentPassword, newPassword } = await readBody(req, schema);
  if (newPassword) {
    if (!(await checkPassword(currentPassword ?? "", user.passwordHash))) {
      throw new ApiError(403, "The current password isn't right.");
    }
    await db
      .update(users)
      .set({ passwordHash: await hashPassword(newPassword) })
      .where(eq(users.id, user.id));
    // Anyone else holding a session should have to use the new password.
    await db
      .delete(sessions)
      .where(and(eq(sessions.userId, user.id), ne(sessions.id, sessionId)));
  }
  if (name) await db.update(users).set({ name }).where(eq(users.id, user.id));
});

export const DELETE = route(async ({ req, user }) => {
  const { password } = await readBody(req, z.object({ password: z.string() }));
  if (!(await checkPassword(password, user.passwordHash))) {
    throw new ApiError(403, "That password isn't right.");
  }
  await clearSession();
  await db.delete(users).where(eq(users.id, user.id));
});
