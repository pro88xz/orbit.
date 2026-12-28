// Deletes the caller's own account: files, then rows, then the login. The login goes last, so if anything
// before it fails the person can still sign in and try again.

import { caller, json } from "../_shared/http.ts";
import { removeAccount } from "../_shared/account.ts";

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
    await removeAccount(admin, user.id);
  } catch (e) {
    console.error("orbit-delete-account", user.id, e);
    return json(502, { error: "Couldn't finish deleting your account. Try again." });
  }
  return json(200, { deleted: true });
});
