// Behind DeleteOnDeviceTest: someone with two videos, and someone who watches them. See that test for how to run it.
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { db, newPeople, q, until } from "./phone.mjs";

const { mak, fan } = await newPeople(["mak", "fan"]);
const post = async (name, caption) => (await q(`select (public.publish_video($1::uuid, $2::text, 'https://x.supabase.co/storage/v1/object/public/videos/uploads/' || $1::uuid || '/' || $3::text || '.mp4',
  'video/mp4', 1000, 720, 1280, 5000, true, true, null, null, 'public')).id`, [mak.id, caption, name]))[0].id;
const first = await post("one", "My first video"); await new Promise((r) => setTimeout(r, 50)); const second = await post("two", "My second video");
const args = ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.DeleteOnDeviceTest"];
for (const [name, p] of Object.entries({ mak, fan })) args.push("-e", name, `${p.id},${p.jwt}`);
let out = ""; const run = spawn(process.env.ADB, [...args, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"]);
run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
const finished = new Promise((r) => run.on("close", r));
const posts = async () => (await q("select id from public.posts order by created_at")).map((r) => r.id);
try {
  await Promise.race([until("the second video to go", async () => !(await posts()).includes(second), 200_000), finished.then(() => { throw new Error(out.slice(-3500)); })]);
  if (JSON.stringify(await posts()) !== JSON.stringify([first])) throw new Error("the wrong video went");
  const due = await q("select id, media_key from public.videos_to_erase()");
  if (due.length !== 1 || due[0].id !== second) throw new Error(JSON.stringify(due));
  console.log("ok  one video is deleted, the other is there, and its file is next to go");
  await Promise.race([finished, until("the device to finish", () => /OK \(|FAILURES/.test(out), 200_000)]);
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(-4000));
  console.log("THE MENU WORKS ON ANDROID");
} finally { await dispose(); await db.end(); }
process.exit(0);
