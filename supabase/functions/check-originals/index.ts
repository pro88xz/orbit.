// Asked with a few small pictures, just before a video or photos are uploaded: is this somebody else's? The database
// also calls it, with nothing, for posts that still wait for an answer. Anyone may do that: it takes and says nothing.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { readKey } from "../_shared/fcm.ts";
import { caller, json } from "../_shared/http.ts";
import { checkDue, compare, readStills, settle } from "../_shared/originals.ts";

Deno.serve(async (req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  const key = readKey(Deno.env.get("FIREBASE_SERVICE_ACCOUNT"));
  let body: { stills?: unknown; visibility?: string };
  try { body = await req.json(); } catch { return json(400, { error: "That request was not readable." }); }

  if (body?.stills === undefined) {
    if (key) {
      const work = checkDue(createClient(Deno.env.get("SUPABASE_URL") ?? "", Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? ""), key)
        .then((d) => console.log(`originals: ${d.asked} asked, ${d.silent} without an answer, ${d.held} held`))
        .catch((e) => console.error("originals", String(e).slice(0, 300)));
      // deno-lint-ignore no-explicit-any
      (globalThis as any).EdgeRuntime?.waitUntil(work);
    }
    return json(202, { ok: true });
  }

  const who = await caller(req);
  if (who instanceof Response) return who;
  const stills = readStills(body.stills);
  if (!stills) return json(400, { error: "Those pictures can't be read." });
  const { data, error } = await who.admin.rpc("originals_ask", { p_user: who.user.id, p_stills: stills, p_visibility: body.visibility ?? "public" });
  if (error) {
    if (error.code === "P0001") return json(400, { error: error.message });
    console.error("originals", error.code, error.message);
    // Never a reason to keep somebody from posting.
    return json(200, { id: null, stock: false });
  }
  const { id, ask } = data as { id: string | null; ask: boolean };
  let stock = false;
  if (id && ask) try { stock = await settle(who.admin, id, key ? await compare(key, stills) : null); } catch (e) { console.error("originals", String(e).slice(0, 300)); }
  return json(200, { id, stock });
});
