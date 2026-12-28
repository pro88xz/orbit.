// The sending code against a stand-in Google. Run: npx deno test -A supabase/tests/fcm.test.ts
import { accessToken, type Alert, each, envelope, readKey, send } from "../functions/_shared/fcm.ts";

function same(got: unknown, want: unknown, what: string) {
  if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`${what}\n got  ${JSON.stringify(got)}\n want ${JSON.stringify(want)}`);
}

const pair = await crypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign", "verify"]);
const pem = btoa(String.fromCharCode(...new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey)))).replace(/(.{64})/g, "$1\n");
const raw = JSON.stringify({ type: "service_account", project_id: "orbit-test", client_email: "a@orbit-test.iam", private_key: `-----BEGIN PRIVATE KEY-----\n${pem}\n-----END PRIVATE KEY-----\n` });
const key = readKey(raw)!;
const alert: Alert = { token: "phone-1", recipient: "u1", kind: "message", actor: "ama", notification: "n1", conversation: "c1", post: null, stream: null };

type Call = { url: string; init: RequestInit };
let calls: Call[] = [];
function google(answers: Array<() => Response>) {
  calls = [];
  globalThis.fetch = ((url: string | URL | Request, init: RequestInit = {}) => {
    calls.push({ url: String(url), init });
    if (String(url).includes("oauth2")) return Promise.resolve(Response.json({ access_token: "pass", expires_in: 3600 }));
    return Promise.resolve((answers.shift() ?? (() => Response.json({ name: "ok" })))());
  }) as typeof fetch;
}
const sends = () => calls.filter((c) => c.url.includes("fcm"));

Deno.test("only a real key is a key", () => {
  same([undefined, "", "nonsense", "{}", '{"type":"service_account"}', '{"project_info":{}}'].map((r) => readKey(r)), [null, null, null, null, null, null], "junk");
  same(key.project_id, "orbit-test", "the real one");
});

Deno.test("the pass is signed properly, and asked for once an hour", async () => {
  google([]);
  const now = Date.now();
  same(await accessToken(key, now), "pass", "pass");
  await accessToken(key, now + 50 * 60_000);
  same(calls.length, 1, "kept for the hour");
  await accessToken(key, now + 59.5 * 60_000);
  same(calls.length, 2, "and renewed before it runs out");
  const [h, c, s] = new URLSearchParams(String(calls[0].init.body)).get("assertion")!.split(".");
  const un = (x: string) => Uint8Array.from(atob(x.replace(/-/g, "+").replace(/_/g, "/")), (ch) => ch.charCodeAt(0));
  same(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", pair.publicKey, un(s), new TextEncoder().encode(`${h}.${c}`)), true, "signature");
  const claim = JSON.parse(new TextDecoder().decode(un(c)));
  same([claim.iss, claim.scope, claim.exp - claim.iat], ["a@orbit-test.iam", "https://www.googleapis.com/auth/firebase.messaging", 3600], "claim");
});

Deno.test("Google is told who and what kind, and nothing else", async () => {
  google([]);
  same(await send(key, alert), "sent", "sent");
  same(sends()[0].url, "https://fcm.googleapis.com/v1/projects/orbit-test/messages:send", "address");
  const m = JSON.parse(String(sends()[0].init.body)).message;
  same(m.data, { kind: "message", to: "u1", actor: "ama", notification: "n1", conversation: "c1" }, "data");
  same(Object.keys(m).sort(), ["android", "data", "token"], "no title and no text");
  same(m.android, { priority: "HIGH", ttl: "3600s", collapse_key: "message-c1" }, "how");
  const live = envelope({ ...alert, kind: "live", conversation: null, notification: null, stream: "s1" }) as { message: { data: unknown } };
  same(live.message.data, { kind: "live", to: "u1", actor: "ama", stream: "s1" }, "live");
});

Deno.test("a phone that is gone is told apart from Google having a bad minute", async () => {
  google([() => new Response('{"error":{"status":"NOT_FOUND"}}', { status: 404 })]);
  same(await send(key, alert), "gone", "Orbit removed");
  google([() => new Response('{"error":{"message":"The registration token is not a valid FCM registration token"}}', { status: 400 })]);
  same(await send(key, alert), "gone", "not an address");
  google([() => new Response("busy", { status: 503 })]);
  same([await send(key, alert), sends().length], ["sent", 2], "busy, then fine");
  google([() => new Response("busy", { status: 503 }), () => new Response("busy", { status: 503 })]);
  same([await send(key, alert), sends().length], ["failed", 2], "busy twice is not gone");
  google([() => new Response('{"error":{"message":"Invalid JSON payload"}}', { status: 400 })]);
  same([await send(key, alert), sends().length], ["failed", 1], "our own mistake never costs a phone its alerts");
  google([() => new Response('{"error":{"status":"PERMISSION_DENIED"}}', { status: 403 })]);
  same(await send(key, alert), "failed", "nor does a wrong key");
});

Deno.test("many at once, and one that breaks doesn't stop the rest", async () => {
  let now = 0, most = 0;
  const out = await each(Array.from({ length: 50 }, (_, i) => i), 8, async (i) => {
    most = Math.max(most, ++now); await new Promise((r) => setTimeout(r, 1)); now--;
    if (i === 7) throw new Error("broken");
    return i;
  });
  same([out.length, out[7], out[49], most], [50, null, 49, 8], "all but the broken one");
});
