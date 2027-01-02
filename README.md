# Orbit

Orbit is a short-video app for Android, built to compete directly with TikTok.

**Original videos only.** Videos carrying another app’s watermark, under 480p, or blurred all the way through are refused at upload. Publishing now goes through a server-side Edge Function so a modified app cannot skip those rules.

## How Orbit is different

- **Quality bar.** Re-uploads and low-quality clips don’t get in.
- **Your Orbit is private.** It is your own published videos, visible only to you. Discover is worldwide, Nearby is local, and Friends are mutual follows.
- **Watch without an account.** The first screen plays a video, and “Just watch” goes straight to the feed.

## What works today

- Vertical video feed with like, save, share, seek and real view counts
- **Your Orbit** (private publishing history), **Nearby** (opt-in, city-level), **Discover** (worldwide), and **Friends** (mutual follows)
- Record in the app (15 s and 60 s at 1080p, 3 min at 720p, flash and flip) or pick a video, then share it (up to 50 MB)
- Email and password accounts, Continue with Google, saved passwords
- Database-generated unique usernames, plus username editing on Edit profile
- Profile name, bio, link, photo and cover synced to Supabase
- Server-side comments, likes, saves, orbit rings, messages and notifications
- Privacy controls: private account, who can message or comment, hide liked videos, Nearby opt-in
- Light, Dark and System themes (the video feed stays black)
- Live with guests on stage, chat, polls and tools for each type of live: screen share and scoreboard for Gaming, questions for Q&A, song requests for Music, and more

## Plan

**[docs/ROADMAP.md](docs/ROADMAP.md)** is what is built, what is next, and why.

## Look and feel

**[docs/BRAND.md](docs/BRAND.md)** is the brand guide: colours, type, spacing, icons, motion and wording. Read it before changing anything on screen.

## Usernames

Every new account gets a unique, pronounceable username from Postgres, such as `sunnyotter`, unless the sign-up form already claimed a free name. Change it later from **Edit profile**. Availability is checked on the server, and a case-insensitive unique index stops two people sharing a name.

## Setup

### Database

In the Supabase SQL editor, run **all** of `supabase/schema.sql`. The file is idempotent: `CREATE TABLE IF NOT EXISTS`, `CREATE OR REPLACE FUNCTION`, and safe policy drops, so it can be applied on top of the existing project.

That script:

- Tightens row-level security so every write checks `auth.uid()`
- Adds comments, views, saves, orbit rings, messaging, notifications and privacy settings
- Creates the `profiles` storage bucket policies and locks video uploads to `uploads/<user id>/…`
- Leaves `posts` as the videos table (the live feed already uses that name) and exposes a `videos` view

### Edge Function

Deploy the authenticated publish gate:

```bash
supabase functions deploy publish-video --project-ref yfdofrwksaimftitgzkb
```

The function verifies the caller’s JWT, checks MIME type, 50 MB size, 480p dimensions, duration, and the client’s watermark/quality attestation, then inserts the `posts` row with the service role. Direct inserts into `posts` are revoked.

Until the function is deployed, the app shows a clear error instead of publishing.

`secure-media` moves a video's file between the public and the private folder when its audience changes, and `orbit-delete-account` removes an account. The Supabase setup workflow deploys them with `supabase/deploy.sh`, which refuses to replace a live function whose code is not in this repository.

### Tests for the server rules

`supabase/tests/run.sh` builds an empty Postgres and tries what people must not be able to do. The Supabase setup workflow runs it first, and only touches the live project if it passes.

### One change to the server at a time

A pull request that touches `supabase/` lays its whole schema over the live database when it opens. `supabase/alone.sh` stops it before that if another open pull request changes the server too and isn't part of this one, or if main has moved on. To carry on, merge one into the other, or finish the first one.

### Reviewers

Reports are reviewed in the app, under Settings, by people on the reviewers list. To add someone: **Actions → Orbit reviewers → Run workflow**, then type their username.

### Google sign-in

1. In Google Cloud, create an **Android** OAuth client (package `com.devbangs.orbit` and your signing key’s SHA-1) and a **Web application** client. Orbit's release key has SHA-1 `7F:86:95:AB:AC:91:EC:AB:7E:52:E7:9B:C3:65:CE:BF:1B:9E:D5:47`.
2. In Supabase, open **Authentication → Providers → Google** and add the Web client ID and secret.
3. Put the Web client ID in `GOOGLE_CLIENT_ID` in `app/build.gradle.kts`. Never commit the secret.

### Production signing (GitHub Actions)

Never commit a real keystore or passwords. Generate a private keystore on your machine:

```bash
keytool -genkeypair -v -keystore orbit-release.keystore -alias orbit -keyalg RSA -keysize 2048 -validity 10000 -storetype pkcs12
base64 -w0 orbit-release.keystore
```

In the GitHub repo, open **Settings → Secrets and variables → Actions** and add:

| Secret | Value |
| --- | --- |
| `ORBIT_KEYSTORE_BASE64` | the base64 output from the command above |
| `ORBIT_KEYSTORE_PASSWORD` | the keystore password |
| `ORBIT_KEY_ALIAS` | `orbit` (or the alias you chose) |
| `ORBIT_KEY_PASSWORD` | the key password |

The **Build Orbit Android APK** workflow requires those four secrets on pushes to `main`, `workflow_dispatch`, and pull requests from this repository. Release assemble and bundle tasks fail if any secret is missing. Debug builds use the standard Android debug key and do not need the production keystore. Fork pull requests cannot read repository secrets, so they skip the signed release APK.

Also keep `SUPABASE_ACCESS_TOKEN` and `SUPABASE_SECRET_KEY` set so the Supabase setup workflow can apply schema and verify the feed.

## Build

GitHub Actions (**Build Orbit Android APK**) builds a signed release APK on pushes to `main` and on pull requests. It runs on 64-bit ARM phones, Android 7.0 or later. Each build also saves `orbit-r8-mapping` for 90 days, which turns a release crash report back into readable names.

## Testing the editor on Android

`app/src/androidTest` makes real videos and measures their colours, words, length and sound. With a phone or an emulator connected:

```bash
gradle :app:connectedDebugAndroidTest -Porbit.emulator
```

On a slimmed-down test image (`aosp_atd`), switch drawing on first, or every screen stays black:

```bash
adb root && adb shell setprop debug.hwui.drawing_enabled 1
```

## Phone alerts

A new message, comment or live adds a row to `alerts_due`. The database then calls `supabase/functions/send-alerts`, which asks Google to deliver it. Google is told who and what kind. The phone fetches the words itself, with its owner's sign-in.

- `app/src/main/res/values/firebase.xml` names the Firebase project. It is not secret.
- The key that may send alerts is the GitHub secret `FIREBASE_SERVICE_ACCOUNT`: the whole private key file from Firebase, under Project settings, Service accounts. The Supabase workflow hands it to the server. Never put it in the repository.

Test the sender against a stand-in Google with `npx deno@2 test -A supabase/tests/fcm.test.ts`.

## Ages and the pages people agree to

The server decides what someone's age allows, in the "Ages" part of `supabase/schema.sql`. Dates of birth sit in `birth_dates`, which no app can read. An account that says it is under 13 disappears for everyone else at once, and `supabase/functions/close-accounts` deletes it after 14 days unless its owner asked for a correction. The database checks once a day.

Everything people agree to is on the web, and the app opens those pages: [Privacy](https://mebs.app/nalipo/privacy) with its `#account-deletion` part, [Terms](https://mebs.app/nalipo/terms), and the [Community guidelines](https://mebs.app/nalipo/guidelines) with their `#child-safety` part. The addresses are only in `OrbitWeb.kt`. Google Play is given the same ones. [`docs/legal`](docs/legal) keeps in short what those pages have to say. `AgesTest` checks it against the code, so when a feature changes, change it there and on the web. When something changes in a way that matters, raise `RULES_VERSION` in `Ages.kt`.

To walk through the age step on an emulator against the real rules, see `AgesOnDeviceTest`.

## Deleting a video

`delete_post` removes the video and everything attached to it at once and leaves one row in `deleted_videos`. `supabase/functions/erase-videos` then removes the file. The database calls it straight away and again every ten minutes while anything is left, so a file is never forgotten because something was down.

## Emails

The words are in `supabase/emails`, and the Supabase workflow puts them on the project with `apply.sh`. They carry a 6-digit code, never a link. The workflow says whether the project has a mail sender of its own. Without one, only a few emails an hour go out, and maybe only to the project's own team. Set it in Supabase under Authentication, Emails, SMTP settings. Its password belongs there and nowhere else.

## Go-live checklist

1. Run `supabase/schema.sql` in the SQL editor.
2. Deploy `publish-video`.
3. Add the four `ORBIT_*` signing secrets.
4. Confirm Google OAuth SHA-1 matches the **production** keystore.
5. Install a release build and check sign-in, upload, comments, Nearby opt-in, Inbox and Settings.
