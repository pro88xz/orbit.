// Deletes the caller's own account: files, then rows, then the login. The login goes last, so if anything
// before it fails the person can still sign in and try again.

import type { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { caller, json } from "../_shared/http.ts";

async function emptyFolder(admin: SupabaseClient, bucket: string, folder: string) {
  for (let round = 0; round < 100; round++) {
    const { data, error } = await admin.storage.from(bucket).list(folder, { limit: 100 });
    if (error) throw new Error(error.message);
    const names = (data ?? []).map((f) => `${folder}/${f.name}`);
    if (!names.length) return;
    const { error: removeError } = await admin.storage.from(bucket).remove(names);
    if (removeError) throw new Error(removeError.message);
  }
}

Deno.serve(async (req) => {
  const who = await caller(req);
  if (who instanceof Response) return who;
  const { user, admin } = who;
  const body = await req.json().catch(() => ({})) as { username?: string };
  const { data: profile, error: unread } = await admin.from("orbit_profiles").select("username").eq("id", user.id).maybeSingle();
  // Not being able to check is a reason to stop, never a reason to skip the check.
  if (unread) return json(502, { error: "Couldn't check your account. Nothing was deleted." });
  // Typing the name is the last safety catch, and it is checked here too so no app can skip it.
  if (profile && (body.username ?? "").trim().toLowerCase() !== profile.username.toLowerCase()) {
    return json(400, { error: "That isn't your username. Nothing was deleted." });
  }
  try {
    await emptyFolder(admin, "videos", `uploads/${user.id}`);
    await emptyFolder(admin, "private_videos", `uploads/${user.id}`);
    await emptyFolder(admin, "profiles", user.id);
    const { error: rows } = await admin.rpc("purge_account", { p_user: user.id });
    if (rows) throw new Error(rows.message);
    const { error: login } = await admin.auth.admin.deleteUser(user.id);
    if (login) throw new Error(login.message);
  } catch (e) {
    console.error("orbit-delete-account", user.id, e);
    return json(502, { error: "Couldn't finish deleting your account. Try again." });
  }
  return json(200, { deleted: true });
});
