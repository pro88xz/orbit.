// The streaming service calls this when a room closes, so a live whose host has gone ends straight away. It is only
// quicker than the check every minute, never needed for it: these calls are not guaranteed to arrive.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { json } from "../_shared/http.ts";
import { liveKit, readHook } from "../_shared/livekit.ts";

Deno.serve(async (req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  const kit = liveKit();
  if (!kit) return json(200, { configured: false });
  const event = await readHook(kit, req.headers.get("Authorization") ?? "", await req.text());
  if (!event) return json(401, { error: "Not from the streaming service." });
  if (event.event !== "room_finished" || !event.room?.name) return json(200, { ok: true });
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
  const { data, error } = await db.rpc("live_room_closed", { p_room: event.room.name });
  // An error makes it try again later.
  return error ? json(500, { error: "Try again." }) : json(200, { ended: data });
});
