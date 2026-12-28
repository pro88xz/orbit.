// Sends the alerts that are waiting. The database calls this when there is something to send. Anyone else may call it
// too: it takes nothing, says nothing, and at most sends what was about to leave anyway.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { json } from "../_shared/http.ts";
import { type Alert, each, readKey, send } from "../_shared/fcm.ts";

async function sendWaiting() {
  const key = readKey(Deno.env.get("FIREBASE_SERVICE_ACCOUNT"));
  // Without the key the alerts stay where they are. The database clears them after an hour.
  if (!key) return console.warn("send-alerts: FIREBASE_SERVICE_ACCOUNT is not saved yet");
  const admin = createClient(Deno.env.get("SUPABASE_URL") ?? "", Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "");
  for (let round = 0; round < 20; round++) {
    const { data, error } = await admin.rpc("take_alerts", { p_limit: 200 });
    if (error) return console.error("take_alerts", error.message);
    const alerts = (data ?? []) as Alert[];
    if (alerts.length === 0) return;
    const results = await each(alerts, 20, (a) => send(key, a));
    const gone = [...new Set(alerts.filter((_, i) => results[i] === "gone").map((a) => a.token))];
    await each(gone, 10, async (t) => { await admin.rpc("drop_phone", { p_token: t }); });
    console.log(`alerts: ${results.filter((r) => r === "sent").length} sent, ${gone.length} phones gone, ${results.filter((r) => r === "failed" || r === null).length} failed`);
  }
}

Deno.serve((req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  // The database only waits a few seconds, so it gets its answer now and the sending carries on.
  const work = sendWaiting().catch((e) => console.error("send-alerts", String(e).slice(0, 300)));
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil(work);
  return json(202, { ok: true });
});
