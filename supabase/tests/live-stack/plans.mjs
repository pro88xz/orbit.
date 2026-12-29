// Behind LiveOnDeviceTest.plansALive: reminders and plans made on a real Android reach the server, and nobody learns who asked. See that test for how to run it.
import { dispose } from "@livekit/rtc-node";
import { onDevice } from "./android.mjs";
import { db, goLive, hostBeat, newPeople } from "./phone.mjs";

const { ama, ben, viewer } = await newPeople(["ama", "ben", "viewer"]);
const live = await goLive(ama, { title: "Rice from start to finish" }); const beat = setInterval(() => hostBeat(ama, 1), 10_000);
const plan = (p, title, hours) => p.rpc("live_date_set", { p_title: title, p_topic: "Food", p_visibility: "public", p_at: new Date(Date.now() + hours * 36e5).toISOString() });
const near = async (p, title) => (await p.rpc("live_dates_near", {})).data.find((d) => d.title === title);
await plan(ama, "Rice, part 2", 5);
const { step, shown, passed } = await onDevice("plansALive", { live, token: viewer.jwt, user: viewer.id });
try {
  await shown("plans-list", "Starting soon shows somebody's plan");
  await step("the host sees that one person wants to be told", async () => (await near(ama, "Rice, part 2")).asked === 1); await shown("plans-reminded", "and the button says so");
  await plan(ama, "Rice, part 3", 6); if ((await near(ama, "Rice, part 3")).asked !== 1) throw new Error("moving it lost whoever asked");
  await step("a plan made on the phone reaches everybody", async () => { const d = await near(ben, "Planned on Android"); return d && d.asked === null && new Date(d.starts_at) > Date.now() + 36e5; });
  await shown("plans-change", "the setup knows about it"); await ben.rpc("live_remind", { p_date: (await near(ben, "Planned on Android")).id, p_on: true });
  await shown("plans-cancel", "calling it off is asked about once"); await step("and then it is gone for everybody", async () => !(await near(ben, "Planned on Android"))); await passed();
  console.log("PLANNED LIVES WORK ON ANDROID");
} finally { clearInterval(beat); await Promise.allSettled([ama].map((p) => p.room?.disconnect())); await dispose(); await db.end(); }
process.exit(0);
