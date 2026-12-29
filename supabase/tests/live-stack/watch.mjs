// Behind LiveOnDeviceTest.watchesTheirWay: what the phone receives, whether sound goes on behind a locked screen, and the small window. See that test for how to run it.
import { dispose } from "@livekit/rtc-node";
import { onDevice, received, sh } from "./android.mjs";
import { db, goLive, hostBeat, newPeople, wait } from "./phone.mjs";

const { ama, viewer } = await newPeople(["ama", "viewer"]);
// Large enough to come in three sizes, with snow in it so that the sizes differ.
const live = await goLive(ama, { title: "Rice from start to finish" }); await ama.film([150, 84, 40], true, 720, 1280);
const beat = setInterval(() => hostBeat(ama, 1), 10_000);
const here = () => [...ama.room.remoteParticipants.values()].some((p) => p.identity === viewer.id);
const open = () => sh("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.devbangs.orbit/.MainActivity");
const { step, shown, passed } = await onDevice("watchesTheirWay", { live, token: viewer.jwt, user: viewer.id });
const claim = (yes, what) => { if (!yes) throw new Error(`FAILED: ${what}`); console.log(`ok  ${what}`); };
try {
  await step("the device joins the streaming room", here); await shown("watch-full", "and shows the live");
  const auto = await received(); await ama.say("lighter now"); await shown("watch-light", "it picks Light"); const light = await received();
  claim(light < auto * 0.6, `Light takes less: ${auto} KB in fifteen seconds, then ${light} KB`);
  await ama.say("tell me quietly"); await step("the host hears that somebody wants it slower", () => ama.nudges?.slower === 0); await shown("watch-react", "the button stays down");
  await ama.rpc("live_heard", { p_stream: live, p_what: "slower" }); await shown("watch-heard", "until the host has heard it");
  await ama.say("just listen"); await shown("watch-listen", "it listens, without the picture"); const sound = await received(); claim(sound < light * 0.3, `and receives only sound: ${sound} KB in fifteen seconds`);
  claim(/com.devbangs.orbit\/.LiveService[\s\S]*isForeground=true/.test(await sh("dumpsys activity services com.devbangs.orbit")), "Android keeps it going with a notice");
  await sh("input keyevent 223"); await wait(40_000); claim(here(), "with the screen off for forty seconds, it still listens");
  await sh("input keyevent 224"); await sh("wm dismiss-keyguard"); await wait(2000); await ama.say("welcome back");
  await shown("watch-small", "the small window"); claim(/mWindowingMode=pinned|windowingMode=pinned|pinned/i.test(await sh("dumpsys activity activities | grep -i -m3 pinned")), "Android has it in its small window"); await sh("input keyevent 3"); await wait(25_000); claim(here(), "and it plays on over other apps");
  await open(); await wait(3000); await ama.say("in full again"); await shown("watch-back", "Orbit in full again");
  await sh("input keyevent 3"); await wait(8000); claim(here(), "a look at another app doesn't cost the connection"); await step("a live nobody watches lets go", () => !here(), 90_000);
  await open(); await step("and comes back when they do", here); await ama.call(`rest/v1/live_streams?id=eq.${live}`, { status: "ended" }, "PATCH"); await passed();
  console.log("WATCHING WORKS ON ANDROID");
} finally { clearInterval(beat); await sh("input keyevent 224"); await Promise.allSettled([ama].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
