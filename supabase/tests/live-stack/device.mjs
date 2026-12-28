// Hosts a live for one Android device running LiveOnDeviceTest, and checks what comes back. See that test for how to run it.
import { dispose } from "@livekit/rtc-node";
import { onDevice } from "./android.mjs";
import { GATE, db, goLive, hostBeat, newPeople, q, until, wait } from "./phone.mjs";

const { ama, ben, viewer } = await newPeople(["ama", "ben", "viewer"]);
const live = await goLive(ama); await ben.join(live);
await ama.rpc("live_word", { p_word: "rotten", p_on: true }); await ama.call(`rest/v1/live_streams?id=eq.${live}`, { asks_open: true }, "PATCH");
const beat = setInterval(() => hostBeat(ama, 1), 10_000);
await ama.call(`rest/v1/live_streams?id=eq.${live}`, { title: "Rice from start to finish" }, "PATCH");
const { step, shown, passed } = await onDevice("watchesALive", { live, token: viewer.jwt, user: viewer.id });
const asked = async () => (await (await fetch(`${GATE}/stats`)).json());
try {
  await step("the device joins the streaming room", () => [...ama.room.remoteParticipants.values()].some((p) => p.identity === viewer.id));
  await wait(3000); await ben.say("hello from ben");
  await step("the device sees a comment and answers it", () => ama.words().includes("hello from Android"));
  const poll = (await ama.call("rest/v1/live_polls", { stream_id: live, host_id: ama.id, question: "Rice or cassava?", options: ["Rice", "Cassava"] }, "POST", { Prefer: "return=representation" })).data[0];
  await step("the device sees a poll and votes", async () => (await q("select 1 from public.live_poll_votes where poll_id = $1 and user_id = $2", [poll.id, viewer.id])).length);
  await step("a held comment from the device reaches the host alone", () => ama.desk?.held.some((h) => h.body === "r0tten show" && h.handle === "viewer") && !ben.words().includes("r0tten show"));
  await shown("live-held", "and is marked as waiting on it"); await ama.rpc("live_judge", { p_message: ama.desk.held[0].id, p_show: true }); await until("it", () => ben.words().includes("r0tten show"));
  await ama.rpc("live_mod", { p_handle: "viewer", p_on: true });
  await step("the device moderates: it mutes ben from his comment", () => ben.me?.muted > 200_000 && ama.desk.log.some((d) => d.by === "viewer" && d.what === "mute" && d.who === "ben"));
  await ama.rpc("live_mod", { p_handle: "viewer", p_on: false }); await ama.rpc("live_mute", { p_stream: live, p_user: viewer.id, p_minutes: 5 }); await ama.rpc("live_mute", { p_stream: live, p_user: ben.id, p_minutes: 0 });
  await shown("live-muted", "muted itself, it says for how long"); await ama.rpc("live_mute", { p_stream: live, p_user: viewer.id, p_minutes: 0 });
  await step("the device asks a question", () => ama.questions().includes("Which pot is that?")); await shown("live-next", "and sees that it is next");
  const mine = ama.doc.asks.top[0].id; const salt = await ben.ask("Salt first?"); await ama.rpc("live_ask_vote", { p_ask: salt.id }); await shown("live-place", "a vote for another moves it to 2nd");
  await ama.rpc("live_ask_set", { p_ask: mine, p_act: "show" }); await shown("live-turn", "and it says when it's their turn"); await ama.rpc("live_ask_set", { p_ask: mine, p_act: "done" });
  await ben.say("measuring now"); const from = await asked(), t0 = Date.now(); await wait(60_000); const to = await asked();
  console.log(`ok  a minute of watching: ${to[viewer.id] - from[viewer.id]} requests in ${((Date.now() - t0) / 1000).toFixed(0)} s`);
  await ben.say("take this down"); await shown("live-heard", "another comment arrives");
  await ama.call("rest/v1/live_bans", { stream_id: live, user_id: ben.id, banned_by: ama.id });
  await step("ben is removed", () => ben.gone);
  await shown("live-gone", "and everything ben said leaves the screen"); await ama.say("goodbye"); await shown("live-later", "the last words arrive");
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { status: "ended" }, "PATCH");
  await shown("live-ended", "and it says the live is over, with what was answered"); await passed();
  console.log("THE APP WORKS ON ANDROID");
} finally { clearInterval(beat); await Promise.allSettled([ama, ben].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
