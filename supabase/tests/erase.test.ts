// Deleting files, against a stand-in for storage. deno test -A supabase/tests/erase.test.ts
import { eraseDue } from "../functions/_shared/erase.ts";

const is = (a: unknown, b: unknown, what: string) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`${what}: got ${JSON.stringify(a)}, wanted ${JSON.stringify(b)}`); };

function world(files: string[], due: { id: string; media_key: string; held: boolean }[], broken: string[] = []) {
  const kept = new Set(files); const said: unknown[] = [];
  const admin = {
    rpc: (name: string, args: Record<string, unknown>) => {
      if (name === "videos_to_erase") return Promise.resolve({ data: due, error: null });
      said.push([name, ...Object.values(args)]);
      return Promise.resolve({ data: null, error: null });
    },
    storage: {
      from: (b: string) => ({
        remove: (paths: string[]) => { if (broken.includes(b)) return Promise.resolve({ error: { message: "down" } }); paths.forEach((p) => kept.delete(`${b}/${p}`)); return Promise.resolve({ error: null }); },
        download: (p: string) => Promise.resolve({ data: kept.has(`${b}/${p}`) ? new Blob(["x"], { type: "video/mp4" }) : null }),
        upload: (p: string) => { kept.add(`${b}/${p}`); return Promise.resolve({ error: null }); },
        list: (folder: string, o: { search: string }) => Promise.resolve({ data: [...kept].filter((f) => f === `${b}/${folder}/${o.search}`).map(() => ({ name: o.search })) }),
      }),
    },
  };
  // deno-lint-ignore no-explicit-any
  return { admin: admin as any, kept: () => [...kept].sort(), said };
}

Deno.test("a deleted video's file goes from both folders, and nobody else's does", async () => {
  const w = world(["videos/uploads/a/1.mp4", "private_videos/uploads/a/1.mp4", "videos/uploads/a/2.mp4", "videos/uploads/b/1.mp4"], [{ id: "one", media_key: "videos/uploads/a/1.mp4", held: false }]);
  is(await eraseDue(w.admin, "https://x"), { erased: 1, held: 0, failed: 0 }, "counted");
  is(w.kept(), ["videos/uploads/a/2.mp4", "videos/uploads/b/1.mp4"], "what is left"); is(w.said, [["video_erased", "one"]], "told");
});

Deno.test("a file that is already gone counts as gone", async () => {
  const w = world([], [{ id: "one", media_key: "private_videos/uploads/a/1.mp4", held: false }]);
  is(await eraseDue(w.admin, "https://x"), { erased: 1, held: 0, failed: 0 }, "counted");
});

Deno.test("a reported one leaves the public folder and waits", async () => {
  const w = world(["videos/uploads/a/1.mp4"], [{ id: "one", media_key: "videos/uploads/a/1.mp4", held: true }]);
  is(await eraseDue(w.admin, "https://x"), { erased: 0, held: 1, failed: 0 }, "counted");
  is(w.kept(), ["private_videos/uploads/a/1.mp4"], "where it is"); is(w.said, [["held_video_moved", "one", "https://x/storage/v1/object/authenticated/private_videos/uploads/a/1.mp4"]], "told");
});

Deno.test("one that fails stays on the list and doesn't stop the next", async () => {
  const w = world(["videos/uploads/a/1.mp4"], [{ id: "odd", media_key: "videos/uploads/../b/1.mp4", held: false }, { id: "one", media_key: "videos/uploads/a/1.mp4", held: false }]);
  is(await eraseDue(w.admin, "https://x"), { erased: 1, held: 0, failed: 1 }, "counted"); is(w.said, [["video_erased", "one"]], "told");
  const down = world(["videos/uploads/a/1.mp4"], [{ id: "one", media_key: "videos/uploads/a/1.mp4", held: false }], ["private_videos"]);
  is(await eraseDue(down.admin, "https://x"), { erased: 0, held: 0, failed: 1 }, "storage is down"); is(down.said, [], "nothing is ticked off");
});
