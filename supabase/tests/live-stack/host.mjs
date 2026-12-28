// Behind LiveOnDeviceTest.goesBackIn: a host whose app stopped, and someone watching. See that test for how to run it.
import crypto from "node:crypto";
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { db, newPeople, q, until, wait } from "./phone.mjs";

const { hana, ben, cal } = await newPeople(["hana", "ben", "cal"]);
// Two minutes in, so a poll is worth suggesting, and heard from just now.
const live = (await hana.call("rest/v1/live_streams", { host_id: hana.id, room_name: `orbit-${crypto.randomUUID()}`, title: "Rice from start to finish", asks_open: true }, "POST", { Prefer: "return=representation" })).data[0].id;
await q("update public.live_streams set started_at = now() - interval '3 minutes' where id = $1", [live]);
// Until the device is back, nobody else says the host is there. A software device needs longer than two minutes to start.
const alive = setInterval(() => q("update public.live_streams set host_seen_at = now() where id = $1", [live]), 5_000);
await ben.join(live); await cal.join(live);
const args = ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.LiveOnDeviceTest#goesBackIn", "-e", "hosting", live, "-e", "token", hana.jwt, "-e", "user", hana.id, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"];
let out = ""; const run = spawn(process.env.ADB, args); run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
const finished = new Promise((r) => run.on("close", r));
const step = async (what, test, ms = 280_000) => { const t = Date.now(); await Promise.race([until(what, test, ms), finished.then(() => { throw new Error(`the device stopped before ${what}\n${out.slice(-3000)}`); })]); console.log(`ok  ${what} (${((Date.now() - t) / 1000).toFixed(1)} s)`); };
try {
  await step("the host is back in the room", () => [...ben.room.remoteParticipants.values()].some((p) => p.identity === hana.id)); clearInterval(alive);
  await step("with a picture or a voice", () => [...ben.room.remoteParticipants.values()].find((p) => p.identity === hana.id)?.trackPublications.size > 0);
  await step("their first question is on every screen", () => ben.doc.asks.on?.body === "What is everyone cooking?" && ben.doc.asks.on.handle === "hana");
  await step("and finished", () => !ben.doc.asks.on);
  const rice = await ben.ask("How long does the rice take?");
  await step("one tap puts the next one up", () => cal.doc.asks.on?.id === rice.id);
  await step("the prepared poll starts", () => cal.doc.poll?.question === "Rice or cassava?" && cal.doc.poll.options.length === 2);
  const [{ s }] = await q("select extract(epoch from now() - host_seen_at) s from public.live_streams where id = $1", [live]); if (s > 25) throw new Error(`the server hasn't heard from the host for ${s} seconds`);
  console.log("ok  the server hears from the device again");
  await step("and ends when the host says so", () => ben.doc.stream.status === "ended" && ben.doc.stream.end_reason === "host");
  await Promise.race([finished, wait(120_000)]);
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(-4000));
  console.log("GOING BACK IN WORKS ON ANDROID");
} finally { clearInterval(alive); await Promise.allSettled([ben, cal].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
