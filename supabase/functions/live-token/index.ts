// Issues a LiveKit access token for an Orbit live room.
// When LIVEKIT_URL / LIVEKIT_API_KEY / LIVEKIT_API_SECRET are missing, returns configured:false
// so the Android client can keep Studio, chat, polls, guests, and reactions working in local preview.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

type Role = "host" | "cohost" | "viewer";

function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function missingSecrets(): string[] {
  return ["LIVEKIT_URL", "LIVEKIT_API_KEY", "LIVEKIT_API_SECRET"].filter((k) => !Deno.env.get(k)?.trim());
}

function b64url(bytes: ArrayBuffer | Uint8Array): string {
  const arr = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let s = "";
  arr.forEach((b) => (s += String.fromCharCode(b)));
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function signLiveKitJwt(apiKey: string, apiSecret: string, payload: Record<string, unknown>): Promise<string> {
  const header = b64url(new TextEncoder().encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const body = b64url(new TextEncoder().encode(JSON.stringify(payload)));
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(apiSecret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(`${header}.${body}`));
  return `${header}.${body}.${b64url(sig)}`;
}

Deno.serve(async (req) => {
  if (req.method == "OPTIONS") return new Response("ok");
  if (req.method != "POST") return json(405, { error: "POST only" });

  const auth = req.headers.get("Authorization") ?? "";
  const jwt = auth.replace(/^Bearer\s+/i, "");
  if (!jwt) return json(401, { error: "Sign in to join live." });

  const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_ANON_KEY")!, {
    global: { headers: { Authorization: `Bearer ${jwt}` } },
  });
  const { data: userData, error: userError } = await supabase.auth.getUser(jwt);
  if (userError || !userData.user) return json(401, { error: "Sign in to join live." });
  const uid = userData.user.id;

  let body: { stream_id?: string; role?: string } = {};
  try {
    body = await req.json();
  } catch {
    return json(400, { error: "Invalid JSON body." });
  }
  const streamId = body.stream_id?.trim();
  const role = (body.role ?? "viewer") as Role;
  if (!streamId) return json(400, { error: "stream_id is required." });
  if (!["host", "cohost", "viewer"].includes(role)) return json(400, { error: "role must be host, cohost, or viewer." });

  const { data: stream, error: streamError } = await supabase
    .from("live_streams")
    .select("id, host_id, room_name, status")
    .eq("id", streamId)
    .maybeSingle();
  if (streamError || !stream) return json(404, { error: "Live room not found." });
  if (stream.status != "live" && role != "host") return json(409, { error: "This live has ended." });

  if (role == "host" && stream.host_id != uid) return json(403, { error: "Only the host can publish as host." });
  if (role == "cohost") {
    const { data: guest } = await supabase
      .from("live_guests")
      .select("status")
      .eq("stream_id", streamId)
      .eq("user_id", uid)
      .maybeSingle();
    if (guest?.status != "approved") return json(403, { error: "The host has not approved this seat." });
  }

  const { data: ban } = await supabase
    .from("live_bans")
    .select("user_id")
    .eq("stream_id", streamId)
    .eq("user_id", uid)
    .maybeSingle();
  if (ban) return json(403, { error: "You can't join this live." });

  const missing = missingSecrets();
  if (missing.length) {
    return json(200, { configured: false, room_name: stream.room_name, role, missing });
  }

  const apiKey = Deno.env.get("LIVEKIT_API_KEY")!;
  const apiSecret = Deno.env.get("LIVEKIT_API_SECRET")!;
  const url = Deno.env.get("LIVEKIT_URL")!;
  const now = Math.floor(Date.now() / 1000);
  const canPublish = role != "viewer";
  const token = await signLiveKitJwt(apiKey, apiSecret, {
    iss: apiKey,
    sub: uid,
    nbf: now - 10,
    // Short on purpose. Removing someone cancels their pass for ten minutes, so a longer one would let them back in.
    // It only has to last until they connect. After that the streaming service renews it by itself.
    exp: now + 60 * 10,
    name: uid,
    video: {
      roomJoin: true,
      room: stream.room_name,
      canPublish,
      canSubscribe: true,
      canPublishData: true,
    },
  });

  return json(200, {
    configured: true,
    url,
    token,
    room_name: stream.room_name,
    role,
  });
});
