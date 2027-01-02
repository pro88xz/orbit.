// Runs one test of LiveOnDeviceTest on a device, and knows how far it is: the test takes a picture at every step.
import { execFile, spawn } from "node:child_process";
import { until, wait } from "./phone.mjs";

const adb = process.env.ADB, APP = "com.devbangs.orbit";
/** The app under test is built the way people get it and lets nobody into its folders, so this needs an emulator that allows `adb root`. */
const PICTURES = `/data/media/0/Android/data/${APP}/cache`;
export const sh = (...a) => new Promise((r) => execFile(adb, ["shell", ...a], (_, out) => r(String(out))));

/** What the device itself receives in fifteen seconds. */
export const received = async () => {
  const total = async () => (await sh("cat /proc/net/dev")).split("\n").filter((l) => /^\s*\w+:/.test(l) && !/^\s*lo:/.test(l)).reduce((a, l) => a + +l.split(":")[1].trim().split(/\s+/)[0], 0);
  const from = await total(); await wait(15_000); return Math.round((await total() - from) / 1024);
};

export async function onDevice(test, extras) {
  await new Promise((r) => execFile(adb, ["root"], () => r())); await wait(3000);
  await sh(`rm -f ${PICTURES}/live-*.png ${PICTURES}/host-*.png ${PICTURES}/stage-*.png ${PICTURES}/watch-*.png ${PICTURES}/plans-*.png`);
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
    shown: (picture, what) => step(what, async () => { await wait(700); return (await sh(`ls ${PICTURES}`)).split(/\s+/).includes(`${picture}.png`); }),
    async passed() { await Promise.race([finished, wait(240_000)]); if (!/OK \(1 test\)/.test(out)) throw new Error(out.slice(0, 4000)); },
  };
}
