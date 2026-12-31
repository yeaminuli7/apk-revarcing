import { z } from "zod";
import type { User } from "@/db/schema";
import { getSession } from "./auth";

/** An error whose message is written for the person using the app. */
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}

const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

export function errorResponse(error: unknown) {
  if (error instanceof ApiError) {
    return Response.json({ error: error.message }, { status: error.status });
  }
  console.error(error);
  return Response.json(
    { error: "Something went wrong on the server. Try again." },
    { status: 500 },
  );
}

/** Browsers label where a request came from. Refuse writes from other sites. */
function refuseCrossSite(req: Request) {
  if (req.method === "GET" || req.method === "HEAD") return;
  const site = req.headers.get("sec-fetch-site");
  if (site && site !== "same-origin" && site !== "none") {
    throw new ApiError(403, "This request came from another site.");
  }
}

type Context<P> = { params: Promise<P> };

export function publicRoute(handler: (req: Request) => Promise<unknown>) {
  return async (req: Request) => {
    try {
      refuseCrossSite(req);
      const out = await handler(req);
      return out instanceof Response ? out : Response.json(out ?? { ok: true });
    } catch (error) {
      return errorResponse(error);
    }
  };
}

export function route<P extends Record<string, string> = Record<string, never>>(
  handler: (c: {
    req: Request;
    user: User;
    sessionId: string;
    params: P;
  }) => Promise<unknown>,
) {
  return async (req: Request, ctx: Context<P>) => {
    try {
      refuseCrossSite(req);
      const session = await getSession();
      if (!session) throw new ApiError(401, "Sign in to continue.");
      const params = await ctx.params;
      if (params?.id && !UUID.test(params.id)) {
        throw new ApiError(404, "That item doesn't exist.");
      }
      const out = await handler({ req, params, ...session });
      return out instanceof Response ? out : Response.json(out ?? { ok: true });
    } catch (error) {
      return errorResponse(error);
    }
  };
}

export async function readBody<T extends z.ZodType>(
  req: Request,
  schema: T,
): Promise<z.infer<T>> {
  let json: unknown;
  try {
    json = await req.json();
  } catch {
    throw new ApiError(400, "The request body wasn't valid JSON.");
  }
  const parsed = schema.safeParse(json);
  if (!parsed.success) {
    throw new ApiError(400, parsed.error.issues[0].message);
  }
  return parsed.data;
}

export const isUuid = (value: string) => UUID.test(value);
