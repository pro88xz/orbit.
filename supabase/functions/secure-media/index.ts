// Called by the app after someone changes who can see their videos, takes one down, or makes their account
// private. Files move to match, so the old public address stops working.

import { caller, json } from "../_shared/http.ts";
import { moveDue } from "../_shared/media.ts";

Deno.serve(async (req) => {
  const who = await caller(req);
  if (who instanceof Response) return who;
  try {
    return json(200, await moveDue(who.admin, who.url, who.user.id));
  } catch (_) {
    return json(502, { error: "Couldn't move those videos. Try again." });
  }
});
