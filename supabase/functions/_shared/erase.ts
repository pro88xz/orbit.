// Removes the files of videos their makers deleted.

import type { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { carry, mediaUrl, PRIVATE_BUCKET, PUBLIC_BUCKET, splitKey } from "./media.ts";

type Gone = { id: string; media_key: string; held: boolean };

/** The database says what is due. A file that could not be removed stays on its list and is tried again. */
export async function eraseDue(admin: SupabaseClient, base: string, limit = 20) {
  const { data, error } = await admin.rpc("videos_to_erase", { p_limit: limit });
  if (error) throw new Error(error.message);
  const done = { erased: 0, held: 0, failed: 0 };
  for (const v of (data ?? []) as Gone[]) {
    const at = splitKey(v.media_key);
    if (!at) { done.failed++; continue; }
    if (v.held) {
      // Reported, and nobody has decided yet. It leaves the public folder, and only reviewers can open it.
      if (!await carry(admin, at, PRIVATE_BUCKET)) { done.failed++; continue; }
      const { error: lost } = await admin.rpc("held_video_moved", { p_id: v.id, p_url: mediaUrl(base, PRIVATE_BUCKET, at.path) });
      if (lost) done.failed++; else done.held++;
      continue;
    }
    // Both folders, because it may have been on its way from one to the other when it was deleted.
    const results = await Promise.all([PUBLIC_BUCKET, PRIVATE_BUCKET].map((b) => admin.storage.from(b).remove([at.path])));
    if (results.some((r) => r.error)) { done.failed++; continue; }
    const { error: kept } = await admin.rpc("video_erased", { p_id: v.id });
    if (kept) done.failed++; else done.erased++;
  }
  return done;
}
