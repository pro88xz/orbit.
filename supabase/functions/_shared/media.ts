// Moves a video's file between the public folder and the private one, and records its new address.

import type { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

export const PUBLIC_BUCKET = "videos";
export const PRIVATE_BUCKET = "private_videos";

/** The address the app stores for a file. Private ones only open with the viewer's own sign-in. */
export function mediaUrl(base: string, bucket: string, path: string): string {
  return `${base}/storage/v1/object/${bucket === PRIVATE_BUCKET ? "authenticated" : "public"}/${bucket}/${path}`;
}

export function splitKey(key: string): { bucket: string; path: string } | null {
  const at = key.indexOf("/");
  const bucket = key.slice(0, at);
  const path = key.slice(at + 1);
  if (at < 0 || !path.startsWith("uploads/") || path.includes("..")) return null;
  return bucket === PUBLIC_BUCKET || bucket === PRIVATE_BUCKET ? { bucket, path } : null;
}

type Due = { id: string; media_key: string; make_private: boolean };

/**
 * Puts files where their video's audience says they belong: this person's first, then a few others left over
 * from earlier. Safe to call at any time and by anyone, because it only ever does what the database says is due.
 */
export async function moveDue(admin: SupabaseClient, base: string, user: string | null, limit = 20) {
  const { data, error } = await admin.rpc("media_to_move", { p_user: user, p_limit: limit });
  if (error) throw new Error(error.message);
  let moved = 0;
  let failed = 0;
  for (const due of (data ?? []) as Due[]) {
    const from = splitKey(due.media_key);
    if (!from) continue;
    const bucket = due.make_private ? PRIVATE_BUCKET : PUBLIC_BUCKET;
    const { error: moveError } = await admin.storage.from(from.bucket).move(from.path, from.path, { destinationBucket: bucket });
    if (moveError) {
      // A run that stopped halfway leaves the file moved and the address old. Then only the address is left to fix.
      const folder = from.path.slice(0, from.path.lastIndexOf("/"));
      const name = from.path.slice(from.path.lastIndexOf("/") + 1);
      const { data: there } = await admin.storage.from(bucket).list(folder, { search: name, limit: 1 });
      if (!there?.some((f) => f.name === name)) {
        failed++;
        continue;
      }
    }
    const { error: urlError } = await admin.rpc("set_media_url", {
      p_post: due.id,
      p_old_key: due.media_key,
      p_url: mediaUrl(base, bucket, from.path),
    });
    if (urlError) failed++;
    else moved++;
  }
  return { moved, failed, more: (data ?? []).length === limit };
}
