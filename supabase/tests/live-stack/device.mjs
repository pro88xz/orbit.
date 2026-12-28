// Hosts a live for one Android device running LiveOnDeviceTest, and checks what comes back. See that test for how to run it.
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { GATE, db, goLive, hostBeat, newPeople, q, until, wait } from "./phone.mjs";

const { ama, ben, viewer } = await newPeople(["ama", "ben", "viewer"]);
const live = await goLive(ama); await ben.join(live);
const beat = setInterval(() => hostBeat(ama, 1), 10_000);
await ama.call(`rest/v1/live_streams?id=eq.${live}`, { title: "Rice from start to finish" }, "PATCH");
const adb = process.env.ADB;
const args = ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.LiveOnDeviceTest", "-e", "live", live, "-e", "token", viewer.jwt, "-e", "user", viewer.id, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"];
let out = ""; const run = spawn(adb, args); run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
const finished = new Promise((r) => run.on("close", r));
const step = async (what, test, ms = 240_000) => { const t = Date.now(); await Promise.race([until(what, test, ms), finished.then(() => { throw new Error(`the device stopped before ${what}\n${out.slice(-3000)}`); })]); console.log(`ok  ${what} (${((Date.now() - t) / 1000).toFixed(1)} s)`); };
const asked = async () => (await (await fetch(`${GATE}/stats`)).json());
try {
  await step("the device joins the streaming room", () => [...ama.room.remoteParticipants.values()].some((p) => p.identity === viewer.id));
  await wait(3000); await ben.say("hello from ben");
  await step("the device sees a comment and answers it", () => ama.words().includes("hello from Android"));
  const poll = (await ama.call("rest/v1/live_polls", { stream_id: live, host_id: ama.id, question: "Rice or cassava?", options: ["Rice", "Cassava"] }, "POST", { Prefer: "return=representation" })).data[0];
  await step("the device sees a poll and votes", async () => (await q("select 1 from public.live_poll_votes where poll_id = $1 and user_id = $2", [poll.id, viewer.id])).length);
  await ben.say("measuring now"); const from = await asked(), t0 = Date.now(); await wait(60_000); const to = await asked();
  console.log(`ok  a minute of watching: ${to[viewer.id] - from[viewer.id]} requests in ${((Date.now() - t0) / 1000).toFixed(0)} s`);
  await ben.say("take this down"); await wait(20_000);
  await ama.call("rest/v1/live_bans", { stream_id: live, user_id: ben.id, banned_by: ama.id });
  await step("ben is removed", () => ben.gone);
  await wait(10_000); await ama.say("goodbye"); await wait(20_000);
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { status: "ended" }, "PATCH");
  await Promise.race([finished, wait(240_000)]);
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(-4000));
  console.log("THE APP WORKS ON ANDROID");
} finally { clearInterval(beat); await Promise.allSettled([ama, ben].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
