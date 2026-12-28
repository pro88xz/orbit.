// The database calls this when someone deletes a video, and again every ten minutes while anything is left. Anyone else
// may call it too: it takes nothing, says nothing, and the database alone decides which files go.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { json } from "../_shared/http.ts";
import { eraseDue } from "../_shared/erase.ts";

Deno.serve((req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  // The database only waits a few seconds, so it gets its answer now and the work carries on.
  const work = eraseDue(createClient(url, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? ""), url)
    .then((d) => console.log(`videos: ${d.erased} erased, ${d.held} held for a reviewer, ${d.failed} failed`))
    .catch((e) => console.error("erase-videos", String(e).slice(0, 300)));
  // deno-lint-ignore no-explicit-any
  (globalThis as any).EdgeRuntime?.waitUntil(work);
  return json(202, { ok: true });
});
