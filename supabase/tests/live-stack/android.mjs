// Runs one test of LiveOnDeviceTest on a device, and knows how far it is: the test takes a picture at every step.
import { execFile, spawn } from "node:child_process";
import { until, wait } from "./phone.mjs";

const adb = process.env.ADB, APP = "com.devbangs.orbit";
export const sh = (...a) => new Promise((r) => execFile(adb, ["shell", ...a], (_, out) => r(String(out))));

export async function onDevice(test, extras) {
  await sh(`run-as ${APP} sh -c 'rm -f cache/live-*.png cache/host-*.png'`);
  const args = ["shell", "am", "instrument", "-w", "-e", "class", `${APP}.LiveOnDeviceTest#${test}`, ...Object.entries(extras).flatMap(([k, v]) => ["-e", k, v]), `${APP}.test/androidx.test.runner.AndroidJUnitRunner`];
  let out = ""; const run = spawn(adb, args); run.stdout.on("data", (d) => { out += d; }); run.stderr.on("data", (d) => { out += d; });
  const finished = new Promise((r) => run.on("close", r));
  const step = async (what, check, ms = 280_000) => {
    const t = Date.now();
    await Promise.race([until(what, check, ms), finished.then(async () => { await wait(1000); if (!await check()) throw new Error(`the device stopped before ${what}\n${out.slice(0, 3000)}`); })]);
    console.log(`ok  ${what} (${((Date.now() - t) / 1000).toFixed(1)} s)`);
  };
  return {
    step,
    /** Waits until the device has seen this on its own screen. Fixed waits are guesswork on a software device. */
    shown: (picture, what) => step(what, async () => { await wait(700); return (await sh(`run-as ${APP} ls cache`)).split(/\s+/).includes(`${picture}.png`); }),
    async passed() { await Promise.race([finished, wait(240_000)]); if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(0, 4000)); },
  };
}
