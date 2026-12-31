import { route } from "@/lib/http";
import { searchHub } from "@/lib/hub";

export const GET = route(async ({ req }) => {
  const query = new URL(req.url).searchParams.get("q")?.trim() ?? "";
  return { results: query ? await searchHub(query) : [] };
});
