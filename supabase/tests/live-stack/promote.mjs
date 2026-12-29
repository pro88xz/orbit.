// Behind PromoteOnDeviceTest: somebody with a video, somebody who watches, and a reviewer. See that test for how to run it.
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { GATE, db, newPeople, q, until } from "./phone.mjs";

const { mak, fan, rev } = await newPeople(["mak", "fan", "rev"]);
// Discover never shows one maker twice in a row, so there have to be enough of them, or it comes round by itself.
const others = Object.values(await newPeople(["ann", "bob", "cat", "dan", "eve", "fay"]));
await q("insert into public.staff (user_id) values ($1) on conflict do nothing", [rev.id]);
const host = GATE.replace("127.0.0.1", "10.0.2.2");
const post = async (who, name, caption) => (await q(`select (public.publish_video($1::uuid, $2::text, $4::text || '/storage/v1/object/public/videos/uploads/' || $1::uuid || '/' || $3::text || '.mp4',
  'video/mp4', 1000, 720, 1280, 6000, true, true, null, null, 'public')).id`, [who.id, caption, name, host]))[0].id;
const track = await post(mak, "track", "Track day");
// Older than the others, and by somebody who has been here for months: Discover gives a new creator an early turn by itself, and
// then there is nothing left to promote. This way it would only come after all of them.
await q("update public.posts set created_at = now() - interval '9 days' where id = $1", [track]);
await q("update public.posts set created_at = now() - interval '90 days' where id = $1", [await post(mak, "first", "My first one")]);
for (let i = 1; i <= 12; i++) await post(others[i % others.length], `v${i}`, `Ordinary ${i}`);

const short = process.env.FROM === "feed";
if (short) await q("insert into public.launches (post_id, owner_id, goal, reach, country, days, state, starts_at, ends_at) values ($1, $2, 'follows', 'country', 'SL', 3, 'run', now(), now() + interval '3 days')", [track, mak.id]);
const args = ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.PromoteOnDeviceTest"];
for (const [name, p] of Object.entries({ mak, fan, rev })) args.push("-e", name, `${p.id},${p.jwt}`);
if (short) args.push("-e", "from", "feed");
let out = ""; const run = spawn(process.env.ADB, [...args, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"]);
run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
const finished = new Promise((r) => run.on("close", r));
// A software device takes half a minute for each video.
const step = async (what, check, ms = 700_000) => {
  await Promise.race([until(what, check, ms), finished.then(async () => { if (!await check()) throw new Error(`the device stopped before ${what}\n${out.slice(0, 3500)}`); })]);
  console.log(`ok  ${what}`);
};
const launch = async () => (await q("select * from public.launches where post_id = $1", [track]))[0];
try {
  if (!short) await step("somebody opens Discover and is counted, without a country beside their name", async () => (await q("select 1 from public.discover_people where user_id = $1", [fan.id])).length === 1);
  if (!short) await step("the maker sends a video off from the app", async () => (await launch())?.state === "check");
  const l = await launch(); if (l.reach !== "country" || l.country !== "SL" || l.goal !== "follows" || l.days !== 3) throw new Error(JSON.stringify(l));
  await step("a reviewer lets it through in the app", async () => (await launch()).state === "run");
  await step("it plays in somebody's Discover and is counted once", async () => (await q("select 1 from public.launch_views where launch_id = $1 and viewer_id = $2", [l.id, fan.id])).length === 1);
  await step("its button follows the maker", async () => (await q("select 1 from public.follows where follower_id = $1 and followed_id = $2", [fan.id, mak.id])).length === 1);
  await Promise.race([finished, until("the device to finish", () => /OK \(|FAILURES/.test(out), 300_000)]);
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(0, 4000));
  console.log("PROMOTE WORKS ON ANDROID");
} catch (e) { console.log("counted so far:", JSON.stringify(await q("select (select count(*) from public.launch_views) as reached, (select count(*) from public.video_views) as watched")), "\n", out.slice(0, 1500)); throw e; }
finally { await dispose(); await db.end(); }
process.exit(0);
