// The parts of the streaming service's server API that Orbit uses, without its SDK.

export type LiveKit = { url: string; key: string; secret: string };

/** Null until the streaming service has been set up. */
export function liveKit(): LiveKit | null {
  const [url, key, secret] = ["LIVEKIT_URL", "LIVEKIT_API_KEY", "LIVEKIT_API_SECRET"].map((k) => Deno.env.get(k)?.trim() ?? "");
  if (!url || !key || !secret) return null;
  const host = url.replace(/\/+$/, "").replace(/^ws(s?):\/\//, "http$1://");
  return { url: /^https?:\/\//.test(host) ? host : `https://${host}`, key, secret };
}

const text = new TextEncoder();
export const base64 = (bytes: Uint8Array) => {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
};
const url64 = (bytes: Uint8Array) => base64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const from64 = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
const hmac = (secret: string, use: KeyUsage) => crypto.subtle.importKey("raw", text.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, [use]);

async function adminPass(kit: LiveKit, room: string): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const part = (o: unknown) => url64(text.encode(JSON.stringify(o)));
  const body = `${part({ alg: "HS256", typ: "JWT" })}.${part({ iss: kit.key, nbf: now - 10, exp: now + 300, video: { roomAdmin: true, roomCreate: true, room } })}`;
  return `${body}.${url64(new Uint8Array(await crypto.subtle.sign("HMAC", await hmac(kit.secret, "sign"), text.encode(body))))}`;
}

/** One call for one room. "missing" means the room or person isn't there, which for sending or removing is as good as done. */
export async function ask(kit: LiveKit, room: string, method: string, body: Record<string, unknown>): Promise<{ ok: boolean; missing: boolean; data: any }> {
  const res = await fetch(`${kit.url}/twirp/livekit.RoomService/${method}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${await adminPass(kit, room)}` },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(5000),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok && data?.code !== "not_found") console.warn(method, res.status, JSON.stringify(data).slice(0, 300));
  return { ok: res.ok, missing: data?.code === "not_found", data };
}

/** What a webhook says, or null when it didn't come from our streaming service. */
export async function readHook(kit: LiveKit, auth: string, raw: string): Promise<any | null> {
  try {
    const [head, claims, sig] = auth.replace(/^Bearer\s+/i, "").split(".");
    if (JSON.parse(new TextDecoder().decode(from64(head))).alg !== "HS256") return null;
    if (!await crypto.subtle.verify("HMAC", await hmac(kit.secret, "verify"), from64(sig), text.encode(`${head}.${claims}`))) return null;
    const c = JSON.parse(new TextDecoder().decode(from64(claims)));
    const now = Date.now() / 1000;
    if (c.iss !== kit.key || !(c.exp > now - 60) || c.nbf > now + 60) return null;
    const sum = new Uint8Array(await crypto.subtle.digest("SHA-256", text.encode(raw)));
    if (base64(sum) !== c.sha256) return null;
    return JSON.parse(raw);
  } catch {
    return null;
  }
}
