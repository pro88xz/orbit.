// Behind CodeOnDeviceTest: someone who forgot their password, and the code from the email they got. See that test for how to run it.
import { spawn } from "node:child_process";
import { dispose } from "@livekit/rtc-node";
import { GATE, db, newPeople } from "./phone.mjs";

const { ama } = await newPeople(["ama"]), email = "ama@example.com";
await fetch(`${GATE}/auth/v1/stand-in`, { method: "POST", body: JSON.stringify({ email, code: "482913", session: { access_token: ama.jwt, refresh_token: "none", expires_in: 3600, user: { id: ama.id, email, app_metadata: { provider: "email" }, user_metadata: { username: "ama" } } } }) });
let out = ""; const run = spawn(process.env.ADB, ["shell", "am", "instrument", "-w", "-e", "class", "com.devbangs.orbit.CodeOnDeviceTest", "-e", "ama", `${ama.id},${ama.jwt}`, "com.devbangs.orbit.test/androidx.test.runner.AndroidJUnitRunner"]);
run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
await Promise.race([new Promise((r) => run.on("close", r)), new Promise((r) => setTimeout(r, 200_000))]);
const kept = (await (await fetch(`${GATE}/auth/v1/stand-in`)).json())[email];
try {
  if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(-3500));
  if (kept.password !== "a brand new one") throw new Error(`the password became ${kept.password}`);
  console.log("ok  the new password reached the service\nFORGOT PASSWORD WORKS ON ANDROID");
} finally { await dispose(); await db.end(); }
process.exit(0);
