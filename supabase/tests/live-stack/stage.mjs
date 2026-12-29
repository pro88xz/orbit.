// Behind LiveOnDeviceTest.goesOnStage: a host and a guest with a picture, who invite the device up. See that test for how to run it.
import { dispose } from "@livekit/rtc-node";
import { onDevice, sh } from "./android.mjs";
import { db, goLive, hostBeat, newPeople, q, until, wait } from "./phone.mjs";

const { ama, ben, viewer } = await newPeople(["ama", "ben", "viewer"]);
const live = await goLive(ama, { title: "Rice from start to finish" }); await ama.film([150, 84, 40]); await ben.join(live);
await ben.call("rest/v1/live_guests", { stream_id: live, user_id: ben.id, user_handle: "", status: "requested", about: "Salt" });
const set = (status, who) => ama.call(`rest/v1/live_guests?stream_id=eq.${live}&user_id=eq.${who.id}`, { status }, "PATCH");
const seat = async (who) => (await q("select status from public.live_guests where user_id = $1", [who.id]))[0]?.status;
const layout = (l) => ama.call(`rest/v1/live_streams?id=eq.${live}`, { layout: l }, "PATCH");
await set("approved", ben); await ben.room.disconnect(); await ben.join(live, "cohost"); await ben.film([40, 120, 116], true);
const beat = setInterval(() => hostBeat(ama, 1), 10_000);
/** What the device itself receives in fifteen seconds. */
const received = async () => {
  const total = async () => (await sh("cat /proc/net/dev")).split("\n").filter((l) => /^\s*\w+:/.test(l) && !/^\s*lo:/.test(l)).reduce((a, l) => a + +l.split(":")[1].trim().split(/\s+/)[0], 0);
  const from = await total(); await wait(15_000); return Math.round((await total() - from) / 1024);
};
const { step, shown, passed } = await onDevice("goesOnStage", { live, token: viewer.jwt, user: viewer.id });
try {
  await step("the device joins the streaming room", () => [...ama.room.remoteParticipants.values()].some((p) => p.identity === viewer.id));
  await shown("stage-spotlight", "it draws the host large and the guest below"); await layout("side");
  await shown("stage-side", "the host picks side by side and the device follows"); const both = await received(); await layout("full");
  await shown("stage-full", "and full, where only the host is drawn"); await wait(3000); const one = await received();
  if (one > both * 0.5) throw new Error(`the guest nobody draws is still being received: ${both} KB, then ${one} KB`);
  console.log(`ok  someone who isn't drawn isn't received either: ${both} KB in fifteen seconds on the device, then ${one} KB`); ama.calm = ben.calm = true; await layout("side");
  await step("it comments", () => ama.words().includes("hello from Android"));
  await ama.rpc("live_invite", { p_stream: live, p_user: viewer.id }); await shown("stage-invited", "the invitation arrives and opens nothing by itself");
  if (await seat(viewer) !== "invited") throw new Error("it answered by itself"); await shown("stage-check", "they see themselves first");
  if (await seat(viewer) !== "invited" || ama.doc.guests.length > 1) throw new Error("a look at yourself put them on stage");
  await step("they go on stage", async () => await seat(viewer) === "approved" && ben.doc.guests.some((g) => g.user_id === viewer.id)); await shown("stage-on", "and stand there with the others");
  await step("they leave it", async () => await seat(viewer) === "left"); await shown("stage-off", "and watch on");
  await step("they ask, and say why", () => ama.asking?.some((g) => g.user_id === viewer.id && g.status === "requested" && g.about === "My aunt's recipe")); await shown("stage-waiting", "it says so while they wait");
  await set("approved", viewer); await shown("stage-next", "the host lets them in, and they're asked once more"); await step("they say not now", async () => await seat(viewer) === "left");
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { status: "ended" }, "PATCH"); await passed();
  console.log("THE STAGE WORKS ON ANDROID");
} finally { clearInterval(beat); await Promise.allSettled([ama, ben].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
