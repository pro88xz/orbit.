// Behind LiveOnDeviceTest.goesBackIn: a host whose app stopped, and someone watching. See that test for how to run it.
import crypto from "node:crypto";
import { dispose } from "@livekit/rtc-node";
import { onDevice, sh } from "./android.mjs";
import { db, newPeople, q } from "./phone.mjs";

const { hana, ben, cal } = await newPeople(["hana", "ben", "cal"]);
// Two minutes in, so a poll is worth suggesting, and heard from just now.
const live = (await hana.call("rest/v1/live_streams", { host_id: hana.id, room_name: `orbit-${crypto.randomUUID()}`, title: "Rice from start to finish", asks_open: true }, "POST", { Prefer: "return=representation" })).data[0].id;
await q("update public.live_streams set started_at = now() - interval '3 minutes' where id = $1", [live]);
// Until the device is back, nobody else says the host is there. A software device needs longer than two minutes to start.
const alive = setInterval(() => q("update public.live_streams set host_seen_at = now() where id = $1", [live]), 5_000);
await ben.join(live); await cal.join(live);
// Live sound is more than a software device can work through: it freezes. So this host says no to the microphone and has the
// camera off. Sound and picture need a real phone.
await sh("pm revoke com.devbangs.orbit android.permission.RECORD_AUDIO");
const { step, shown, passed } = await onDevice("goesBackIn", { hosting: live, token: hana.jwt, user: hana.id });
try {
  await step("the host is back in the room", () => [...ben.room.remoteParticipants.values()].some((p) => p.identity === hana.id)); clearInterval(alive);
  await step("their first question is on every screen", () => ben.doc.asks.on?.body === "What is everyone cooking?" && ben.doc.asks.on.handle === "hana");
  await step("and finished", () => !ben.doc.asks.on);
  await ben.call("rest/v1/live_guests", { stream_id: live, user_id: ben.id, user_handle: "", status: "requested", about: "Salt and patience" });
  await step("the host lets someone up, and picks a layout", () => ben.me?.seat === "approved" && cal.doc.stream.layout === "side");
  await ben.room.disconnect(); await ben.join(live, "cohost"); await ben.film([40, 120, 116]); await shown("host-side", "and they stand next to each other");
  const rice = await ben.ask("How long does the rice take?");
  await step("one tap puts the next one up", () => cal.doc.asks.on?.id === rice.id);
  await step("the host takes them off the stage again", () => ben.me?.seat === "removed" && !cal.doc.guests.length);
  await step("the prepared poll starts", () => cal.doc.poll?.question === "Rice or cassava?" && cal.doc.poll.options.length === 2);
  const [{ s }] = await q("select extract(epoch from now() - host_seen_at) s from public.live_streams where id = $1", [live]); if (s > 25) throw new Error(`the server hasn't heard from the host for ${s} seconds`);
  console.log("ok  the server hears from the device again");
  await step("and ends when the host says so", () => ben.doc.stream.status === "ended" && ben.doc.stream.end_reason === "host");
  await shown("host-done", "and sees what it came to"); await passed();
  console.log("GOING BACK IN WORKS ON ANDROID");
} finally { clearInterval(alive); await sh("pm grant com.devbangs.orbit android.permission.RECORD_AUDIO"); await Promise.allSettled([ben, cal].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
