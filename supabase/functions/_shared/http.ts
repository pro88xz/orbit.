import { createClient, type SupabaseClient, type User } from "https://esm.sh/@supabase/supabase-js@2.49.1";

export function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

export type Caller = { user: User; admin: SupabaseClient; url: string };

/** Who is calling, checked with the sign-in service. Returns a ready refusal when there is nobody. */
export async function caller(req: Request): Promise<Caller | Response> {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const anon = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !anon || !service) return json(500, { error: "This part of Orbit is not set up yet." });
  const auth = req.headers.get("Authorization") ?? "";
  if (!auth.toLowerCase().startsWith("bearer ")) return json(401, { error: "Sign in first." });
  const { data, error } = await createClient(url, anon, { global: { headers: { Authorization: auth } } }).auth.getUser();
  if (error || !data.user) return json(401, { error: "Sign in first." });
  return { user: data.user, admin: createClient(url, service), url };
}
