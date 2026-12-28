// Deletes accounts that said they belong to someone under 13, once their 14 days are over. The database calls this once
// a day when there are any. Anyone else may call it too: it takes nothing, says nothing, and the database alone decides
// which accounts are due.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { json } from "../_shared/http.ts";
import { removeAccount } from "../_shared/account.ts";

async function closeDue() {
  const admin = createClient(Deno.env.get("SUPABASE_URL") ?? "", Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "");
  const due = async () => {
    const { data, error } = await admin.rpc("accounts_to_close", { p_limit: 50 });
    if (error) throw new Error(error.message);
    return (data ?? []).map((r: { id: string }) => r.id) as string[];
  };
  for (const id of await due()) {
    // Deleting can't be taken back, so ask again right before it. They may have just asked for a correction.
    if (!(await due()).includes(id)) continue;
    try { await removeAccount(admin, id); } catch (e) { console.error("close-accounts", id, String(e).slice(0, 300)); }
  }
}

Deno.serve((req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  // The database only waits a few seconds, so it gets its answer now and the work carries on.
  const work = closeDue().catch((e) => console.error("close-accounts", String(e).slice(0, 300)));
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil(work);
  return json(202, { ok: true });
});
