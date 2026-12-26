# Orbit

Native Android app, Kotlin and Compose, one module in `app/`.

- Before changing anything on screen, read `docs/BRAND.md`. Use the existing colours, tokens and icons only.
- Never call the network or `Session.ensure` on the main thread. Offline must never crash a screen or look like an empty account.
- Changes under `supabase/` are applied to the live database by CI, on pull requests too. Say so before making one.
- Tests: `gradle :app:testDebugUnitTest`.
