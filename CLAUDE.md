# Orbit

Native Android app, Kotlin and Compose, one module in `app/`.

- Before changing anything on screen, read `docs/BRAND.md`. Use the existing colours, tokens and icons only.
- Before building or changing a screen, look at its prototype in `docs/prototypes/README.md`. That is what we are building.
- When something is finished, tick it in `docs/ROADMAP.md` and change "Where we are", "Done" and "Far from complete" in `README.md` in the same pull request.
- Never call the network or `Session.ensure` on the main thread. Offline must never crash a screen or look like an empty account.
- Changes under `supabase/` are applied to the live database by CI, on pull requests too. Say so before making one.
- Finish a feature or leave it out. No placeholder buttons, switches nothing reads, or made-up content.
- Never save settings that weren't loaded first. Change one thing with `SupabaseApi.updatePrivacy`, never the whole set.
- Tests: `gradle :app:testDebugUnitTest`, and `supabase/tests/run.sh` for the server rules.
