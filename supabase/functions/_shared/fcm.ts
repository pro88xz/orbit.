// Sends alerts to phones through Firebase Cloud Messaging. Google is told who the alert is for and what kind it is.
// It is never told what anyone wrote.

export type Key = { project_id: string; client_email: string; private_key: string; token_uri?: string };

/** One phone to alert, as the database hands it out. */
export type Alert = {
  token: string;
  recipient: string;
  kind: "message" | "comment" | "live";
  actor: string | null;
  notification: string | null;
  conversation: string | null;
  post: string | null;
  stream: string | null;
};

export type Outcome = "sent" | "gone" | "failed";

/** The saved key, or null when it is missing or isn't one. */
export function readKey(raw: string | undefined): Key | null {
  try {
    const k = JSON.parse(raw ?? "");
    return k?.type === "service_account" && k.project_id && k.client_email && k.private_key ? k : null;
  } catch {
    return null;
  }
}

const b64url = (data: ArrayBuffer | string) => {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : new Uint8Array(data);
  let s = "";
  bytes.forEach((b) => (s += String.fromCharCode(b)));
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

const ALERTS = "https://www.googleapis.com/auth/firebase.messaging";
/** One for each thing Orbit asks of Google. */
const passes = new Map<string, { token: string; until: number; whose: string }>();

/** Google's pass for an hour of one kind of work. Kept, so a busy minute asks once. */
export async function accessToken(key: Key, now = Date.now(), scope = ALERTS): Promise<string> {
  const pass = passes.get(scope);
  if (pass && pass.whose === key.client_email && pass.until > now + 60_000) return pass.token;
  const aud = key.token_uri ?? "https://oauth2.googleapis.com/token";
  const iat = Math.floor(now / 1000);
  const claim = { iss: key.client_email, scope, aud, iat, exp: iat + 3600 };
  const unsigned = `${b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }))}.${b64url(JSON.stringify(claim))}`;
  const der = Uint8Array.from(atob(key.private_key.replace(/-----[A-Z ]+-----|\s/g, "")), (c) => c.charCodeAt(0));
  const signer = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const signed = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", signer, new TextEncoder().encode(unsigned));
  const res = await fetch(aud, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${unsigned}.${b64url(signed)}` }),
  });
  const got = await res.json().catch(() => ({}));
  if (!res.ok || !got.access_token) throw new Error(`Google refused the key: ${res.status} ${got.error ?? ""}`);
  passes.set(scope, { token: got.access_token, until: now + (Number(got.expires_in) || 3600) * 1000, whose: key.client_email });
  return got.access_token;
}

/** What is sent for one alert. Only names and addresses inside Orbit, and all of it as text, as Google requires. */
export function envelope(a: Alert): Record<string, unknown> {
  const data: Record<string, string> = { kind: a.kind, to: a.recipient };
  for (const part of ["actor", "notification", "conversation", "post", "stream"] as const) if (a[part]) data[part] = String(a[part]);
  return {
    message: {
      token: a.token,
      data,
      // Several from one chat become one while a phone is off. After an hour nobody needs to hear it.
      android: { priority: "HIGH", ttl: "3600s", collapse_key: `${a.kind}-${a.conversation ?? a.post ?? a.stream ?? ""}`.slice(0, 60) },
    },
  };
}

export async function send(key: Key, a: Alert): Promise<Outcome> {
  for (let attempt = 0; attempt < 2; attempt++) {
    const res = await fetch(`https://fcm.googleapis.com/v1/projects/${key.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${await accessToken(key)}`, "Content-Type": "application/json" },
      body: JSON.stringify(envelope(a)),
    });
    if (res.ok) { await res.body?.cancel(); return "sent"; }
    const why = await res.text();
    // Orbit was removed from that phone, or the address was never one. Anything else may be Google having a bad minute.
    if (res.status === 404 || (res.status === 400 && why.includes("registration token"))) return "gone";
    if (res.status === 401) passes.delete(ALERTS);
    else if (res.status !== 429 && res.status < 500) { console.error("alert refused", res.status, why.slice(0, 300)); return "failed"; }
    if (attempt === 0) await new Promise((r) => setTimeout(r, 800));
  }
  return "failed";
}

/** Runs [work] over everything, a few at a time. One that breaks doesn't stop the rest. */
export async function each<T, R>(all: T[], atOnce: number, work: (one: T) => Promise<R>): Promise<(R | null)[]> {
  const out: (R | null)[] = new Array(all.length).fill(null);
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(atOnce, all.length) }, async () => {
    while (next < all.length) {
      const i = next++;
      try { out[i] = await work(all[i]); } catch (e) { console.error("alert", String(e).slice(0, 200)); }
    }
  }));
  return out;
}
