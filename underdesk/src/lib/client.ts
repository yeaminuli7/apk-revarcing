/** Browser-side calls to the app's own API. */

export async function request(method: string, path: string, body?: unknown, signal?: AbortSignal) {
  let res: Response;
  try {
    res = await fetch(path, {
      method,
      signal,
      headers: body === undefined ? undefined : { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (error) {
    if (signal?.aborted) throw error;
    throw new Error("The app isn't responding. Check that it's still running, then try again.");
  }
  if (res.status === 401 && !path.startsWith("/api/auth/")) {
    window.location.assign("/sign-in");
  }
  if (!res.ok) {
    const data = await res.json().catch(() => null);
    throw new Error(data?.error ?? "Something went wrong. Try again.");
  }
  return res;
}

export async function api<T = unknown>(method: string, path: string, body?: unknown): Promise<T> {
  return (await request(method, path, body)).json();
}

/** Reads a response made of one JSON object per line. */
export async function readLines<T>(res: Response, onEvent: (event: T) => void) {
  const reader = res.body!.pipeThrough(new TextDecoderStream()).getReader();
  let rest = "";
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    const lines = (rest + value).split("\n");
    rest = lines.pop()!;
    for (const line of lines) if (line) onEvent(JSON.parse(line) as T);
  }
}

export const messageOf = (error: unknown) =>
  error instanceof Error ? error.message : "Something went wrong. Try again.";
