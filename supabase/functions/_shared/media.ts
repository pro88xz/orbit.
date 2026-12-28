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

// Written after "max-age=". A private file must be asked for every time, or a copy kept along the way would go on
// opening for someone who has since been blocked. A public one is kept for a day, not for ever, because it can
// become private later.
const KEEP: Record<string, string> = { [PUBLIC_BUCKET]: "86400, public", [PRIVATE_BUCKET]: "0, private, no-store" };

type Due = { id: string; media_key: string; make_private: boolean };

/**
 * Copies a file to the other folder, then removes the original. A plain move would keep the old rule about how
 * long copies may live. If a run stops halfway the next one finds the file already there and carries on.
 */
export async function carry(admin: SupabaseClient, from: { bucket: string; path: string }, to: string): Promise<boolean> {
  const { data: file } = await admin.storage.from(from.bucket).download(from.path);
  if (!file) {
    const at = from.path.lastIndexOf("/");
    const name = from.path.slice(at + 1);
    const { data: there } = await admin.storage.from(to).list(from.path.slice(0, at), { search: name, limit: 5 });
    return there?.some((f) => f.name === name) ?? false;
  }
  const { error: copyError } = await admin.storage.from(to).upload(from.path, await file.arrayBuffer(), {
    contentType: file.type || "video/mp4",
    cacheControl: KEEP[to],
    upsert: true,
  });
  if (copyError) return false;
  const { error: removeError } = await admin.storage.from(from.bucket).remove([from.path]);
  return !removeError;
}

/**
 * Puts files where their video's audience says they belong: this person's first, then a few others left over
 * from earlier. Safe to call at any time and by anyone, because it only ever does what the database says is due.
 */
export async function moveDue(admin: SupabaseClient, base: string, user: string | null, limit = 8) {
  const { data, error } = await admin.rpc("media_to_move", { p_user: user, p_limit: limit });
  if (error) throw new Error(error.message);
  let moved = 0;
  let failed = 0;
  for (const due of (data ?? []) as Due[]) {
    const from = splitKey(due.media_key);
    if (!from) continue;
    const bucket = due.make_private ? PRIVATE_BUCKET : PUBLIC_BUCKET;
    if (!await carry(admin, from, bucket)) {
      failed++;
      continue;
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
