import { engineStatus } from "@/lib/engine";
import { route } from "@/lib/http";

export const GET = route(async () => engineStatus());
