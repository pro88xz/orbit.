// One address for everything, the way the real project has: tables and functions of the database, sign-in, and Edge Functions.
import { readFileSync } from "node:fs";
import http from "node:http";
import pg from "pg";

const { PORT, REST, FUNCTIONS, DB, VIDEO } = process.env;
const to = { rest: REST, ...JSON.parse(FUNCTIONS) };
/** Requests for each person. */
const stats = {};
const mailbox = {};
const claimsOf = (req) => { try { return JSON.parse(Buffer.from(req.headers.authorization.split(".")[1], "base64url")); } catch { return {}; } };

http.createServer((req, res) => {
  const [, area, , ...path] = req.url.split("/");
  if (req.url === "/stats") return res.end(JSON.stringify(stats));
  // Just enough of the sign-in service for a forgotten password. The real one is tried in live-check.sh.
  if (area === "auth" && req.method !== "GET") {
    let body = ""; req.on("data", (d) => { body += d; });
    return req.on("end", () => {
      const say = (code, o) => { res.statusCode = code; res.setHeader("Content-Type", "application/json"); res.end(JSON.stringify(o)); }, o = JSON.parse(body || "{}"), what = path[0]?.split("?")[0];
      if (what === "stand-in") { mailbox[o.email] = { ...o, uses: 0 }; return say(200, {}); }
      if (what === "recover") { if (mailbox[o.email]) mailbox[o.email].asked = true; return say(200, {}); }
      if (what === "verify") { const m = mailbox[o.email]; return m?.asked && m.code === o.token && !m.uses++ ? say(200, m.session) : say(403, { code: 403, error_code: "otp_expired", msg: "Token has expired or is invalid" }); }
      if (what === "user") { const m = Object.values(mailbox).find((x) => x.session.user.id === claimsOf(req).sub); if (m) m.password = o.password; return say(m ? 200 : 401, {}); }
      return say(what === "logout" ? 204 : 200, {});
    });
  }
  if (area === "auth" && req.url.startsWith("/auth/v1/stand-in")) return res.end(JSON.stringify(mailbox));
  if (area === "auth") {
    const claims = claimsOf(req);
    res.setHeader("Content-Type", "application/json");
    return res.end(JSON.stringify({ id: claims.sub, aud: "authenticated", role: "authenticated" }));
  }
  // Videos for a device to play: whatever their address, the one made for the test.
  if (area === "storage" && VIDEO) {
    const all = readFileSync(VIDEO); const [, from, to] = /bytes=(\d+)-(\d*)/.exec(req.headers.range ?? "") ?? [];
    if (+(from ?? 0) >= all.length) { res.writeHead(416, { "Content-Range": `bytes */${all.length}` }); return res.end(); }
    const last = to ? Math.min(+to, all.length - 1) : all.length - 1; const part = all.subarray(+(from ?? 0), last + 1);
    res.writeHead(from ? 206 : 200, { "Content-Type": "video/mp4", "Accept-Ranges": "bytes", "Content-Length": part.length, ...(from ? { "Content-Range": `bytes ${from}-${last}/${all.length}` } : {}) });
    return res.end(part);
  }
  const who = claimsOf(req).sub; if (who) stats[who] = (stats[who] ?? 0) + 1;
  const target = area === "rest" ? `${to.rest}/${path.join("/")}` : `${to[path[0]]}/`;
  // Not every function runs here. The app has to live with one that isn't there.
  if (!target.startsWith("http")) { res.statusCode = 404; return res.end("{}"); }
  const headers = { ...req.headers }; delete headers.host;
  // The network in front of the real project says which country a request came from.
  headers["cf-ipcountry"] = "SL";
  const out = http.request(target, { method: req.method, headers }, (back) => {
    console.log(new Date().toISOString().slice(11, 19), back.statusCode, req.method, req.url.slice(0, 90)); // Read it when a device test stops: logs/gateway.log
    res.writeHead(back.statusCode, back.headers); back.pipe(res);
  });
  out.on("error", () => { res.statusCode = 503; res.end("{}"); });
  req.pipe(out);
}).listen(+PORT);

const db = new pg.Client(DB);
await db.connect();
db.on("notification", (n) => {
  const { url, body } = JSON.parse(n.payload);
  // The schema also holds addresses on the real project. Nothing from here may ever reach those.
  if (new URL(url).port !== PORT) return;
  fetch(url, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).catch(() => {});
});
await db.query("listen net");
console.log("ready");
