// Delivers a live's news to everyone in it. The database wakes this when a room changes (see "The clock" in schema.sql).
// It keeps the room while things happen, looks again every moment, and gives it back when it goes quiet.
//
// Anyone may call it. It only ever does what the database already decided, so there is nothing to gain.

import { createClient, type SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { json } from "../_shared/http.ts";
import { ask, base64, type LiveKit, liveKit } from "../_shared/livekit.ts";

/** Phones listen for this name. Older apps ignore it. */
const TOPIC = "orbit.room";
/** The streaming service refuses reliable packets over 15 KB. The signature and base64 around the text need some of it. */
const MAX_BODY = 11_000;
const LOOK_AGAIN_MS = 600;
const QUIET_ROUNDS = 4;
const HAND_OVER_MS = 60_000;
/** A packet can tell phones to ask for themselves, within this long. A whole room spreads itself out. */
const ROOM_ASKS_MS = 1500;
const ONE_ASKS_MS = 1;

const text = new TextEncoder();
const pause = (ms: number) => new Promise((done) => setTimeout(done, ms));
let signer: Promise<CryptoKey> | null = null;

/** One pair of keys for all of Orbit, made the first time it is needed. */
async function loadSigner(db: SupabaseClient): Promise<CryptoKey> {
  const kind = { name: "ECDSA", namedCurve: "P-256" };
  let { data, error } = await db.rpc("live_signing_key");
  if (error) throw new Error(error.message);
  if (!data) {
    const pair = await crypto.subtle.generateKey(kind, true, ["sign", "verify"]);
    const open = base64(new Uint8Array(await crypto.subtle.exportKey("spki", pair.publicKey)));
    ({ data, error } = await db.rpc("live_signing_key", { p_private: await crypto.subtle.exportKey("jwk", pair.privateKey), p_public: open }));
    if (error || !data) throw new Error(error?.message ?? "No signing key");
  }
  return crypto.subtle.importKey("jwk", data, kind, false, ["sign"]);
}

/** Android reads signatures as DER. The web's come as two bare numbers. */
export function der(raw: Uint8Array): Uint8Array {
  const number = (n: Uint8Array) => {
    let i = 0;
    while (i < n.length - 1 && n[i] === 0) i++;
    const bare = n.slice(i);
    const bytes = bare[0] & 0x80 ? [0, ...bare] : [...bare];
    return [2, bytes.length, ...bytes];
  };
  const both = [...number(raw.slice(0, 32)), ...number(raw.slice(32))];
  return new Uint8Array([0x30, both.length, ...both]);
}

async function seal(key: CryptoKey, body: Record<string, unknown>): Promise<string> {
  const b = JSON.stringify(body);
  const s = base64(der(new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, text.encode(b)))));
  return base64(text.encode(JSON.stringify({ s, b })));
}

type Batch = {
  room_name: string; from: number; seq: number; rev: number; chat?: { seq: number }[]; ask?: boolean; room?: unknown; crew?: string[]; asking?: unknown[]; guards?: string[]; desk?: unknown;
  pull: string[]; kick: string[]; demote: string[]; close: boolean; count: boolean;
};

/** Cuts chat into packets that fit. Each says which ticks it covers, so a phone can tell when one is missing. */
export function packets(stream: string, b: Batch): Record<string, unknown>[] {
  const out: Record<string, unknown>[] = [];
  const size = (o: unknown) => text.encode(JSON.stringify(o)).length;
  if (b.chat?.length) {
    let part: { seq: number }[] = [], bytes = 0, from = b.from;
    for (const m of b.chat) {
      const more = size(m) + 1;
      if (part.length && bytes + more > MAX_BODY - 200) {
        const to = part[part.length - 1].seq;
        out.push({ r: stream, f: from, t: to, c: part });
        [part, bytes, from] = [[], 0, to];
      }
      part.push(m);
      bytes += more;
    }
    out.push({ r: stream, f: from, t: b.seq, c: part });
  } else if (b.seq > b.from && !b.ask) out.push({ r: stream, f: b.from, t: b.seq, c: [] });
  if (b.room) {
    const doc = { r: stream, v: b.rev, d: b.room };
    // A room that doesn't fit in a packet is fetched instead.
    out.push(size(doc) <= MAX_BODY ? doc : { r: stream, p: ROOM_ASKS_MS });
  }
  if (b.ask) out.push({ r: stream, p: ROOM_ASKS_MS });
  return out;
}

/** Who is connected, or null when the streaming service can't say. */
async function whoIsHere(kit: LiveKit, room: string): Promise<string[] | null> {
  const r = await ask(kit, room, "ListParticipants", { room });
  if (r.missing) return [];
  return r.ok ? (r.data.participants ?? []).filter((p: any) => p.state !== "DISCONNECTED" && p.state !== 3).map((p: any) => p.identity) : null;
}

/** Returns what to tick off. Anything left out is tried again on the next look. */
async function deliver(kit: LiveKit, db: SupabaseClient, stream: string, b: Batch, seen: { people: boolean }): Promise<Record<string, unknown>> {
  const room = b.room_name;
  const key = await (signer ??= loadSigner(db).catch((e) => { signer = null; throw e; }));
  // Sending into an empty room takes three seconds and gets the same answer as a broken service. So look first.
  if (!seen.people) seen.people = (await whoIsHere(kit, room))?.length !== 0;
  const send = async (body: Record<string, unknown>, to?: string[]) => {
    if (!seen.people) return;
    const r = await ask(kit, room, "SendData", { room, data: await seal(key, body), kind: "RELIABLE", topic: TOPIC, destination_identities: to ?? [] });
    if (r.ok || r.missing) return;
    seen.people = (await whoIsHere(kit, room))?.length !== 0;
    if (seen.people) throw new Error("SendData");
  };
  const done: Record<string, unknown> = {};
  // Removed people go first, so they never hear about it from the chat.
  const gone: string[] = [];
  for (const identity of b.kick) {
    const r = await ask(kit, room, "RemoveParticipant", { room, identity, revoke_token_ts: Math.floor(Date.now() / 1000) });
    if (r.ok || r.missing) gone.push(identity);
  }
  done.kick = gone;
  for (const p of packets(stream, b)) await send(p);
  if (b.crew?.length && b.asking) await send({ r: stream, a: b.asking }, b.crew);
  if (b.guards?.length && b.desk) {
    // Held comments and who was muted or removed. For the host and moderators alone.
    const desk = { r: stream, v: b.rev, g: b.desk };
    await send(text.encode(JSON.stringify(desk)).length <= MAX_BODY ? desk : { r: stream, p: ONE_ASKS_MS }, b.guards);
  }
  if (b.pull.length) await send({ r: stream, p: ONE_ASKS_MS }, b.pull);
  Object.assign(done, { seq: b.seq, rev: b.rev, pull: b.pull });
  const lowered: string[] = [];
  for (const identity of b.demote) {
    const r = await ask(kit, room, "UpdateParticipant", { room, identity, permission: { can_subscribe: true, can_publish: false, can_publish_data: true } });
    if (r.ok || r.missing) lowered.push(identity);
  }
  done.demote = lowered;
  if (b.close) {
    // Long enough for phones to read that it ended before the connection goes.
    await pause(1500);
    const r = await ask(kit, room, "DeleteRoom", { room });
    done.closed = r.ok || r.missing;
  }
  if (b.count) {
    const people = await whoIsHere(kit, room);
    // A count that failed is dropped, not repeated. The host's phone asks for another soon.
    done.counted = true;
    if (people) await db.rpc("live_counted", { p_stream: stream, p_people: people.filter((id) => UUID.test(id)) });
  }
  return done;
}

async function pump(kit: LiveKit, db: SupabaseClient, stream: string) {
  const me = crypto.randomUUID();
  const until = Date.now() + HAND_OVER_MS;
  const seen = { people: false };
  let ack: Record<string, unknown> | null = null, quiet = 0, trouble = 0;
  while (true) {
    const over = Date.now() > until;
    const { data: b, error } = await db.rpc("live_take", { p_stream: stream, p_pump: me, p_ack: ack, p_rest: quiet >= QUIET_ROUNDS || over, p_over: over });
    if (error) return console.error("live_take", error.message);
    if (b.gone || b.busy || b.rest) return;
    ack = null;
    if (b.idle) quiet++;
    else {
      quiet = 0;
      try {
        ack = await deliver(kit, db, stream, b, seen);
      } catch (e) {
        console.error("deliver", String(e));
      }
      const stuck = !ack || (ack.kick as string[]).length < b.kick.length || (ack.demote as string[]).length < b.demote.length || (b.close && !ack.closed);
      trouble = stuck ? trouble + 1 : 0;
      // Phones are asking more often by now. Give the streaming service longer each time, then leave it to the next wake-up.
      if (trouble > 5) return;
      if (trouble) await pause(500 * trouble);
    }
    await pause(LOOK_AGAIN_MS);
  }
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

Deno.serve(async (req) => {
  if (req.method !== "POST") return json(405, { error: "POST only" });
  const { stream } = await req.json().catch(() => ({}));
  if (typeof stream !== "string" || !UUID.test(stream)) return json(400, { error: "stream is required." });
  const kit = liveKit();
  if (!kit) return json(200, { configured: false });
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
  const work = pump(kit, db, stream).catch((e) => console.error("pump", String(e)));
  (globalThis as any).EdgeRuntime?.waitUntil?.(work);
  return json(202, { ok: true });
});
