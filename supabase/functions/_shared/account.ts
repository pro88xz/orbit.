import type { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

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

/** Files, then rows, then the login. The login goes last, so if anything before it fails it can be tried again. */
export async function removeAccount(admin: SupabaseClient, id: string) {
  await emptyFolder(admin, "videos", `uploads/${id}`);
  await emptyFolder(admin, "private_videos", `uploads/${id}`);
  await emptyFolder(admin, "profiles", id);
  const { error: rows } = await admin.rpc("purge_account", { p_user: id });
  if (rows) throw new Error(rows.message);
  const { error: login } = await admin.auth.admin.deleteUser(id);
  if (login) throw new Error(login.message);
}
