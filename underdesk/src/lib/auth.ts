import { createHash, randomBytes, scrypt, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";
import { and, eq, gt } from "drizzle-orm";
import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import { cache } from "react";
import { db } from "@/db";
import { assistants, sessions, users, type User } from "@/db/schema";

const COOKIE = "underdesk_session";
const DAY = 24 * 60 * 60 * 1000;
const LIFETIME = { web: 30 * DAY, cli: 180 * DAY };

const scryptAsync = promisify(scrypt) as (
  password: string,
  salt: Buffer,
  length: number,
) => Promise<Buffer>;

const hashToken = (token: string) =>
  createHash("sha256").update(token).digest("hex");

export async function hashPassword(password: string) {
  const salt = randomBytes(16);
  const key = await scryptAsync(password, salt, 64);
  return `${salt.toString("hex")}:${key.toString("hex")}`;
}

export async function checkPassword(password: string, stored: string) {
  const [salt, key] = stored.split(":");
  const expected = Buffer.from(key, "hex");
  const actual = await scryptAsync(password, Buffer.from(salt, "hex"), 64);
  return timingSafeEqual(expected, actual);
}

/** "Firefox on Windows", so a list of sign-ins can be told apart. */
export async function browserLabel() {
  const agent = (await headers()).get("user-agent") ?? "";
  const find = (pairs: [RegExp, string][]) => pairs.find(([re]) => re.test(agent))?.[1];
  const browser = find([
    [/Edg/, "Edge"],
    [/OPR/, "Opera"],
    [/Firefox|FxiOS/, "Firefox"],
    [/Chrome|CriOS/, "Chrome"],
    [/Safari/, "Safari"],
  ]);
  const system = find([
    [/Android/, "Android"],
    [/iPhone|iPad/, "iOS"],
    [/Windows/, "Windows"],
    [/Mac OS/, "macOS"],
    [/Linux/, "Linux"],
  ]);
  return browser && system ? `${browser} on ${system}` : (browser ?? "Browser");
}

export async function createSession(
  userId: string,
  kind: "web" | "cli",
  label: string,
) {
  const token = `ud_${randomBytes(32).toString("base64url")}`;
  const expiresAt = new Date(Date.now() + LIFETIME[kind]);
  await db
    .insert(sessions)
    .values({ userId, kind, label, expiresAt, tokenHash: hashToken(token) });
  return { token, expiresAt };
}

export async function setSessionCookie(token: string, expiresAt: Date) {
  const proto = (await headers()).get("x-forwarded-proto") ?? "http";
  const https = proto.split(",")[0].trim() === "https";
  (await cookies()).set(COOKIE, token, {
    httpOnly: true,
    path: "/",
    expires: expiresAt,
    // Over https the app may sit inside another page's frame, which needs
    // SameSite=None. Cross-site writes are refused separately in http.ts.
    ...(https
      ? { secure: true, sameSite: "none" as const, partitioned: true }
      : { sameSite: "lax" as const }),
  });
}

export async function clearSession() {
  const jar = await cookies();
  const token = jar.get(COOKIE)?.value;
  if (token) {
    await db.delete(sessions).where(eq(sessions.tokenHash, hashToken(token)));
    // Overwrite with matching attributes, otherwise a partitioned cookie stays.
    await setSessionCookie("", new Date(0));
  }
}

/** Accepts the browser cookie or the command line's bearer token. */
export const getSession = cache(
  async (): Promise<{ user: User; sessionId: string } | null> => {
    const bearer = (await headers())
      .get("authorization")
      ?.match(/^Bearer (.+)$/i)?.[1];
    const token = bearer ?? (await cookies()).get(COOKIE)?.value;
    if (!token) return null;

    const [row] = await db
      .select({ user: users, session: sessions })
      .from(sessions)
      .innerJoin(users, eq(users.id, sessions.userId))
      .where(
        and(
          eq(sessions.tokenHash, hashToken(token)),
          gt(sessions.expiresAt, new Date()),
        ),
      );
    if (!row) return null;

    if (Date.now() - row.session.lastUsedAt.getTime() > 5 * 60 * 1000) {
      await db
        .update(sessions)
        .set({ lastUsedAt: new Date() })
        .where(eq(sessions.id, row.session.id));
    }
    return { user: row.user, sessionId: row.session.id };
  },
);

export async function requireUser(): Promise<User> {
  const session = await getSession();
  if (!session) redirect("/sign-in");
  return session.user;
}

/** Gives a new account something useful to start from. */
export async function addStarterAssistants(userId: string) {
  // Listed in this order, so the first is what a new chat starts with.
  const start = Date.now();
  const starters = [
    {
      userId,
      name: "Everyday helper",
      instructions:
        "You are a helpful assistant. Answer directly and keep it short unless asked for detail. If you are not sure, say so.",
    },
    {
      userId,
      name: "Code partner",
      instructions:
        "You help with programming. Give working code first, then a brief explanation of the parts that matter. Mention any assumption you made.",
      temperature: 0.2,
      maxTokens: 1024,
    },
    {
      userId,
      name: "Plain-words editor",
      instructions:
        "Rewrite the text you are given so it is clear and short. Keep the meaning and the writer's tone. Return only the rewritten text.",
      temperature: 0.4,
      useMemory: false,
    },
  ];
  await db
    .insert(assistants)
    .values(starters.map((a, i) => ({ ...a, createdAt: new Date(start + i) })));
}
