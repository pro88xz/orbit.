// Asking where else a picture is, against a stand-in for Google. deno test -A supabase/tests/originals.test.ts
import { checkDue, compare, judge, readStills, stockSite } from "../functions/_shared/originals.ts";

const is = (a: unknown, b: unknown, what: string) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`${what}: got ${JSON.stringify(a)}, wanted ${JSON.stringify(b)}`); };

async function key() {
  const pair = await crypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign", "verify"]);
  const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  return { project_id: "p", client_email: "a@p", private_key: `-----BEGIN PRIVATE KEY-----\n${btoa(String.fromCharCode(...der))}\n-----END PRIVATE KEY-----\n` };
}

/** Google answers with [answer]. Gives back what it was sent. */
function google(answer: () => Response) {
  const sent: { url: string; body: string }[] = [];
  globalThis.fetch = ((url: string, o: RequestInit) => {
    sent.push({ url: String(url), body: String(o.body) });
    return Promise.resolve(String(url).includes("oauth2") ? Response.json({ access_token: "pass", expires_in: 3600 }) : answer());
  }) as typeof fetch;
  return sent;
}

Deno.test("stock sites are known by their address, and nothing that only looks like one", () => {
  is(["https://www.pexels.com/photo/1", "https://images.unsplash.com/photo-1", "https://media.gettyimages.com/id/1.jpg", "https://www.gettyimages.co.uk/photo", "https://www.istockphoto.fr/x", "https://t3.ftcdn.net/1.jpg", "https://burst.shopify.com/x"].map(stockSite),
    ["pexels.com", "unsplash.com", "gettyimages.com", "gettyimages.com", "istockphoto.com", "ftcdn.net", "burst.shopify.com"], "stock");
  is(["https://notpexels.com/1", "https://pexels.com.example.org/1", "https://www.instagram.com/ama", "https://example.org/?u=pexels.com", "https://cdn.shopify.com/1", "https://www.adobe.com", "nonsense", ""].map(stockSite), Array(8).fill(null), "not stock");
});

Deno.test("only the very same picture on a stock site counts", () => {
  const same = [{ url: "https://x.org/a.jpg" }];
  is(judge([{}, { fullMatchingImages: [{ url: "https://images.pexels.com/1.jpg" }] }]).state, "stock", "one of several");
  is(judge([{ pagesWithMatchingImages: [{ url: "https://unsplash.com/photos/1", fullMatchingImages: same }] }]), { state: "stock", site: "unsplash.com", near: null }, "a page that shows it");
  is(judge([{ pagesWithMatchingImages: [{ url: "https://unsplash.com/photos/1", partialMatchingImages: same }] }]), { state: "clear", site: null, near: "unsplash.com" }, "only like it");
  is(judge([{ fullMatchingImages: [{ url: "https://www.instagram.com/p/1" }], pagesWithMatchingImages: [{ url: "https://blog.example/me", fullMatchingImages: same }] }]).state, "clear", "their own older post");
  is(judge([]).state, "clear", "nothing");
});

Deno.test("Google gets the pictures and nothing else, and a silent Google is no answer", async () => {
  const k = await key();
  let sent = google(() => Response.json({ responses: [{ webDetection: { fullMatchingImages: [{ url: "https://images.pexels.com/1" }] } }, {}] }));
  is((await compare(k, ["AAA", "BBB"]))?.site, "pexels.com", "found");
  is(JSON.parse(sent.at(-1)!.body), { requests: ["AAA", "BBB"].map((content) => ({ image: { content }, features: [{ type: "WEB_DETECTION", maxResults: 20 }] })) }, "sent");
  is(sent.length, 2, "one pass and one question");
  google(() => new Response("down", { status: 503 })); is(await compare(k, ["AAA"]), null, "down");
  google(() => Response.json({ responses: [{ error: { message: "bad" } }] })); is(await compare(k, ["AAA"]), null, "could not read it");
  google(() => Response.json({ responses: [{}] })); is(await compare(k, ["AAA", "BBB"]), null, "half an answer");
  google(() => { throw new Error("no line"); }); is(await compare(k, ["AAA"]), null, "no connection");
  sent = google(() => Response.json({ responses: [{}] })); is((await compare(k, ["AAA"]))?.state, "clear", "clear");
});

Deno.test("only small JPEGs are taken", () => {
  const ok = "/9j/" + "A".repeat(200);
  is(readStills([ok, ok])?.length, 2, "two");
  is([null, [], "x", Array(11).fill(ok), ["iVBOR" + "A".repeat(200)], ["/9j/"], [ok + "\""], ["/9j/" + "A".repeat(400_001)], [5]].map(readStills), Array(9).fill(null), "anything else");
});

Deno.test("posts that wait are asked about, and one that Google can't answer doesn't stop the rest", async () => {
  const told: unknown[] = []; let n = 0;
  google(() => n++ === 0 ? new Response("", { status: 500 }) : Response.json({ responses: [{ fullMatchingImages: [], webDetection: { fullMatchingImages: [{ url: "https://pixabay.com/1" }] } }] }));
  const admin = { rpc: (name: string, a: Record<string, unknown>) => {
    if (name === "originals_due") return Promise.resolve({ data: [{ id: "one", stills: ["A"] }, { id: "two", stills: ["B"] }], error: null });
    told.push([a.p_check, a.p_state, a.p_site]); return Promise.resolve({ data: a.p_state === "stock", error: null });
  } };
  // deno-lint-ignore no-explicit-any
  is(await checkDue(admin as any, await key()), { asked: 2, silent: 1, held: 1 }, "counted");
  is(told, [["one", null, null], ["two", "stock", "pixabay.com"]], "told");
});
