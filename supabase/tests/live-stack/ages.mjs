// Behind AgesOnDeviceTest: two people who were never asked how old they are, and a reviewer. See that test for how to run it.
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { db, newPeople, q, until } from "./phone.mjs";

const { teen, kid } = await newPeople(["teen", "kid"], false);
const { rev, ama } = await newPeople(["rev", "ama"]);
await q("insert into public.staff values ($1)", [rev.id]);
const args = ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.AgesOnDeviceTest"];
for (const [name, p] of Object.entries({ teen, kid })) args.push("-e", name, `${p.id},${p.jwt}`);
let out = ""; const run = spawn(process.env.ADB, [...args, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"]);
run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
const finished = new Promise((r) => run.on("close", r));
const step = async (what, test, ms = 200_000) => { await Promise.race([until(what, test, ms), finished.then(() => { throw new Error(`the device stopped before ${what}\n${out.slice(-3500)}`); })]); console.log(`ok  ${what}`); };
const says = async (who) => (await q("select public.age_group(user_id) g, wanted from public.birth_dates where user_id = $1", [who.id]))[0];
const sees = async (name) => (await ama.call(`rest/v1/orbit_profiles?username=eq.${name}&select=id`, undefined, "GET")).data.length;
try {
  await step("the 16-year-old's answer is saved", async () => (await says(teen))?.g === "teen");
  await step("the 12-year-old's answer is saved", async () => (await says(kid))?.g === "child");
  if (await sees("kid") !== 0 || await sees("teen") !== 1) throw new Error("the wrong account disappeared");
  console.log("ok  nobody sees that account now, and the other one is still there");
  await step("they ask for a correction", async () => (await says(kid)).wanted);
  const [ask] = (await rev.call("rest/v1/rpc/review_appeals", {})).data;
  if (ask.action !== "age" || JSON.stringify(ask).includes("-05-")) throw new Error(JSON.stringify(ask));
  await new Promise((r) => setTimeout(r, 6000));
  await rev.call("rest/v1/rpc/review_answer_appeal", { p_action: ask.id, p_overturn: true, p_note: "" });
  await Promise.race([finished, until("the device to finish", () => /OK \(|FAILURES/.test(out), 200_000)]);
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(-4000));
  if (await sees("kid") !== 1) throw new Error("they did not come back");
  console.log("THE AGE STEP WORKS ON ANDROID");
} finally { await dispose(); await db.end(); }
process.exit(0);
