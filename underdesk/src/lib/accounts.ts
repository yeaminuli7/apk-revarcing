import { eq } from "drizzle-orm";
import { z } from "zod";
import { db } from "@/db";
import { users } from "@/db/schema";
import { checkPassword, hashPassword } from "./auth";
import { ApiError } from "./http";

export const emailField = z
  .string({ error: "Enter your email address." })
  .trim()
  .toLowerCase()
  .pipe(z.email("Enter a valid email address."));

export const newPasswordField = z
  .string({ error: "Enter a password." })
  .min(8, "Use at least 8 characters for the password.")
  .max(200, "That password is too long.");

export const nameField = z
  .string({ error: "Enter your name." })
  .trim()
  .min(1, "Enter your name.")
  .max(60, "Use 60 characters or fewer for the name.");

export const credentials = z.object({
  email: emailField,
  password: z.string({ error: "Enter your password." }).min(1, "Enter your password.").max(200),
});

const WINDOW = 10 * 60 * 1000;
const LIMIT = 8;
const globalForAccounts = globalThis as typeof globalThis & {
  __underdeskFailures?: Map<string, number[]>;
};
const failures = (globalForAccounts.__underdeskFailures ??= new Map());

/** Used by the sign-in page and by `underdesk login`. */
export async function verifyCredentials(email: string, password: string) {
  const recent = (failures.get(email) ?? []).filter((t: number) => Date.now() - t < WINDOW);
  if (recent.length >= LIMIT) {
    throw new ApiError(429, "Too many wrong passwords. Wait ten minutes and try again.");
  }
  const [user] = await db.select().from(users).where(eq(users.email, email));
  // Do the same work for unknown emails so the timing doesn't reveal them.
  const ok = user
    ? await checkPassword(password, user.passwordHash)
    : (await hashPassword(password), false);
  if (!user || !ok) {
    failures.set(email, [...recent, Date.now()]);
    throw new ApiError(401, "That email and password don't match an account.");
  }
  failures.delete(email);
  return user;
}
