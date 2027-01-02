// Asks Google where else a picture is on the web. Google is sent the picture and nothing about who posts it.

import type { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { accessToken, type Key } from "./fcm.ts";

/** Where stock is sold or given away, and where those sites keep their pictures. */
const STOCK = [
  "shutterstock.com", "gettyimages.com", "istockphoto.com", "stock.adobe.com", "ftcdn.net", "depositphotos.com", "dreamstime.com", "alamy.com", "123rf.com", "bigstockphoto.com", "pond5.com", "storyblocks.com",
  "videoblocks.com", "videohive.net", "elements.envato.com", "freepik.com", "vecteezy.com", "stocksy.com", "eyeem.com", "canstockphoto.com", "pexels.com", "pixabay.com", "unsplash.com", "mixkit.co", "coverr.co",
  "videvo.net", "motionarray.com", "artgrid.io", "rawpixel.com", "agefotostock.com", "colourbox.com", "stockvault.net", "stocksnap.io", "picjumbo.com", "burst.shopify.com",
];

/** The stock site an address belongs to, or null. "notpexels.com" and "pexels.com.example.org" are not pexels.com. */
export function stockSite(address: string): string | null {
  let host = "";
  try { host = new URL(address).hostname.toLowerCase(); } catch { return null; }
  // Getty and others have a site for each country.
  const plain = host.replace(/\.(co|com)\.[a-z]{2}$/, ".com").replace(/^(.*\b(?:gettyimages|istockphoto|alamy|freepik|depositphotos))\.[a-z]{2}$/, "$1.com");
  return STOCK.find((s) => plain === s || plain.endsWith(`.${s}`)) ?? null;
}

type Found = { url?: string };
type Web = { fullMatchingImages?: Found[]; partialMatchingImages?: Found[]; pagesWithMatchingImages?: (Found & { fullMatchingImages?: Found[]; partialMatchingImages?: Found[] })[] };
export type Verdict = { state: "clear" | "stock"; site: string | null; near: string | null };

/** Only the very same picture on a stock site counts. One that is only like it is written down, to learn from. */
export function judge(all: Web[]): Verdict {
  let near: string | null = null;
  for (const w of all) {
    const same = [...(w.fullMatchingImages ?? []), ...(w.pagesWithMatchingImages ?? []).filter((p) => p.fullMatchingImages?.length)];
    for (const f of same) { const site = stockSite(f.url ?? ""); if (site) return { state: "stock", site, near: null }; }
    for (const f of [...(w.partialMatchingImages ?? []), ...(w.pagesWithMatchingImages ?? [])]) near ??= stockSite(f.url ?? "");
  }
  return { state: "clear", site: null, near };
}

/** What the web says about [stills], or null when there is no answer, or only half of one. */
export async function compare(key: Key, stills: string[], wait = 8000): Promise<Verdict | null> {
  try {
    const res = await fetch("https://vision.googleapis.com/v1/images:annotate", {
      method: "POST",
      headers: { Authorization: `Bearer ${await accessToken(key, Date.now(), "https://www.googleapis.com/auth/cloud-vision")}`, "Content-Type": "application/json" },
      body: JSON.stringify({ requests: stills.map((content) => ({ image: { content }, features: [{ type: "WEB_DETECTION", maxResults: 20 }] })) }),
      signal: AbortSignal.timeout(wait),
    });
    if (!res.ok) { console.error("originals", res.status, (await res.text()).slice(0, 300)); return null; }
    const answers = ((await res.json()).responses ?? []) as { webDetection?: Web; error?: { message?: string } }[];
    const verdict = judge(answers.map((a) => a.webDetection ?? {}));
    if (verdict.state === "stock") return verdict;
    const broken = answers.find((a) => a.error);
    if (broken || answers.length !== stills.length) { console.error("originals", broken?.error?.message?.slice(0, 200) ?? "short answer"); return null; }
    return verdict;
  } catch (e) {
    console.error("originals", String(e).slice(0, 200));
    return null;
  }
}

/** Small JPEGs as text, and nothing else. */
export function readStills(given: unknown): string[] | null {
  if (!Array.isArray(given) || given.length < 1 || given.length > 10) return null;
  return given.every((s) => typeof s === "string" && s.length > 100 && s.length <= 400_000 && s.startsWith("/9j/") && /^[A-Za-z0-9+/]+={0,2}$/.test(s)) ? given : null;
}

/** Tells the database, and gives back whether the post is refused. */
export async function settle(admin: SupabaseClient, id: string, v: Verdict | null): Promise<boolean> {
  const { data, error } = await admin.rpc("originals_answer", { p_check: id, p_state: v?.state ?? null, p_site: v?.site ?? null, p_near: v?.near ?? null });
  if (error) throw new Error(error.message);
  return data === true;
}

/** Posts that still wait for an answer. */
export async function checkDue(admin: SupabaseClient, key: Key) {
  const { data, error } = await admin.rpc("originals_due", { p_limit: 5 });
  if (error) throw new Error(error.message);
  const done = { asked: 0, silent: 0, held: 0 };
  for (const c of (data ?? []) as { id: string; stills: string[] }[]) {
    const v = await compare(key, c.stills);
    done.asked++;
    if (!v) done.silent++;
    if (await settle(admin, c.id, v)) done.held++;
  }
  return done;
}
