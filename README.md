# Nalipo

Nalipo is a short-video and LIVE app for Android, built to compete with TikTok. Until January 2027 it was called **Orbit**, and the code, the database and some of the app's sentences still say so.

**The promise: you control your feed, and you always know why.** Original videos only.

[What we are building](#what-we-are-building) · [Design rules](#design-rules) · [Where we are](#where-we-are) · [Done](#done) · [Far from complete](#far-from-complete) · [Future work](#future-work) · [For developers](#for-developers)

## What we are building

![Six prototype screens: a video that says why you see it, a live with quiet feedback, hosting a live, a replay split by question, choosing the part of a song, and the menu of Home](docs/prototypes/pictures/overview.webp)

These are prototype screens: the design, not the app. Tap a picture to see it large. People and numbers in them are made up.

| | |
|---|---|
| **The plan** | [The full plan and the TikTok research](docs/plan/orbit-plan-and-tiktok-research.pdf), 29 pages, 27 December 2026. What it calls missing was true on that day. Most of it is built since |
| **The prototypes** | [Every prototype next to the app as it is today](docs/prototypes/README.md), with pictures and files you can click through |
| **The list** | [ROADMAP.md](docs/ROADMAP.md): every line of the plan, ticked or open |
| **LIVE** | [LIVE.md](docs/LIVE.md): how it fits together and why |
| **Sizes and movement** | [BLUEPRINT.md](docs/BLUEPRINT.md): every size, button and movement |
| **The look** | [Design rules](#design-rules) first, then [BRAND.md](docs/BRAND.md): type, icons and wording. Read both before changing anything on screen |

## Design rules

**Every screen follows these, the ones we have and the ones still to come.** They are short so that nobody has to guess. `OneAccentTest` reads the whole app and fails when a screen breaks one. GitHub runs it with all the other app tests on every pull request (**App tests and design rules**). **Don't merge while that is red.** Want something they don't allow? Ask the owner, change it here first, then build it.

![The six colours: Void, Bone, Signal, Signal Dark, Clay and Heart Red](docs/blueprint/palette.webp)

| Colour | Hex | What it is for |
|---|---|---|
| **Void** | `#0B0B0C` | The dark page. Words and icons on light, and on Signal |
| **Bone** | `#F2EFE9` | The light page, our white. Words and icons on dark |
| **Signal** | `#D9FF3D` | **The one accent.** The main button, what is chosen or on, what is new, LIVE, and progress |
| **Signal Dark** | `#7A9A00` | Signal by day, for a dot, an edge or a word with nothing on it. Signal itself can't be seen on Bone |
| **Clay** | `#E4572E` | Errors, and what can't be undone |
| **Heart Red** | `#FF2D55` | Likes, and nothing else |

There is no seventh colour.

### One accent

1. **Signal is the only accent.** Void and Bone are for pages, words and icons. A button, chip, switch, dot or count is never filled with white or black.
2. **The same thing looks the same everywhere.** Follow is Signal in a list, on a profile and in a live. The main button is the same lime by day and by night.
3. **One main button at a time:** one on a page, one in a sheet, one in a card, one in a row. Never two beside each other. The second one is quiet.
4. **Filled lime does something. A lime edge is chosen.** That is how people tell a button from a choice.
5. **New is lime:** the unread dot, the number on Inbox, a count on a button.
6. **Cards are quiet.** The page's own colour a step lighter, corners of 12, and no colour of their own. Sheets have corners of 18, buttons and chips are pills.

### Which part to use

Nobody picks a colour for a button. Say what it is for, and the part paints itself.

| For | Use | Looks like |
|---|---|---|
| The main thing: post, follow, send, save, next, log in, try again | `OrbitButton`, `Signal` | Void on lime |
| Something else you can do | `OrbitButton`, `Quiet` | A faint fill |
| Already done: Following, Requested | `OrbitButton`, `Outline` | A thin edge |
| Can't be undone | `OrbitButton`, `Danger` | Void on Clay |
| Taking something away, in a list with other choices | `OrbitButton`, `Remove` | Clay words |
| The way out: Not now, Cancel | `OrbitButton`, `Plain` | Words alone |
| A button in a live | `LiveButton` | The same colours |
| One of several | `OrbitChip`, in a live `LiveChoice`, anything else `Modifier.choice` | Lime edge when chosen |
| On or off | `OrbitSwitch` | Lime when on |
| Something new | `NewDot`, or `CountBadge` with a number | Lime |

### Adding a screen or a feature

1. Look at its [prototype](docs/prototypes/README.md) for what is on it and where. **Colours come from here**, also where a prototype shows a white button.
2. Build it from the parts above. If a part is missing, add it once to `Components.kt`, and to this table.
3. Look at it by day and by night, with no connection and with nothing to show.
4. Run the tests. `OneAccentTest` says which part to use instead. Never add a file to its lists to get past it.

Wording, type, movement and every size are in [BRAND.md](docs/BRAND.md) and [BLUEPRINT.md](docs/BLUEPRINT.md). If they ever disagree with this page, this page is right.

## Where we are

On 2 January 2027. "Built" means the lines of the roadmap that are ticked.

| Part | Built | What is still open |
|---|---|---|
| Trust: private videos, blocks, reports, appeals, deleting | 10 of 10 | Trying it on real phones |
| Ages, rules, limits, emails | 8 of 9 | Checking on the server that a video is original |
| Nothing that pretends | 11 of 13 | What the camera keeps, on real phones. Asking once for location and camera. And see Promote [below](#far-from-complete) |
| Built for every screen size, and offline | 7 of 8 | The camera on a half folded phone, and a choice of microphone |
| Create studio | 18 of 22 | Photos to swipe by hand, automatic captions, activity status, retouch |
| A feed that obeys | 10 of 11 | Topics in search |
| Reach and comfort | 1 of 5 | Promote's prices, paid Promote, links to a video, lighter videos |
| LIVE, steps 1 to 4 | 31 of 33 | Eight guests. Inviting friends and a moving preview |
| LIVE, step 5: replays | Not started | All of it. Needs a budget |

**38 finished things still have to be tried on real phones.** They pass their automatic tests, and the roadmap marks them "Phone".

## Done

**Watching**
- Discover says under every video why you see it. Topics can be set to Never, Less, Normal or More, and never showing a creator, a topic or a video lasts.
- It learns from what you watch (Gravity), and can be switched off or made to forget. It has no end, and new creators get a turn.
- Your Orbit, Nearby and Discover are in one menu. Friends are people who follow each other. You can watch without an account.
- Captions, autoplay, start muted, reduced motion and Data Saver do what they say. Videos you kept play without a connection.

**Creating**
- A camera for 15 seconds, 60 seconds, 3 minutes and photos, with zoom, timer, grid and effects: Warm, Mono, Smooth, Blur and Shades.
- One editor: trim, eight looks, text, captions, six templates, cover, and two or three clips on one screen.
- Photo posts with up to ten photos, text posts, and drafts that can be finished later.
- Songs from the phone, recording to a song, and Sync video, which moves cuts and moves onto the beat.

**LIVE**
- Hosting: a setup that is remembered, cover, prepared poll and question, "what to do next", up to four guests in four layouts, and going back in after the app stopped.
- Watching: a place in line for questions, quiet feedback, lighter data, sound only, a small window, and a chat only friends can read.
- Bringing people in: alerts, planned lives with reminders, a lasting link for each host, search, and a next live that says why.
- Safety: up to 30 moderators with a record, blocked words, held comments, mutes, reports, and lives for followers, friends or adults.

**Reaching people**
- Reach: every public video gets a fair start, and its maker sees how it did and why it slowed down.
- Promote, free: a reviewer looks first, and a promoted video always says so.
- Phone alerts for messages, comments, replies and lives.

**One look**
- One accent on every screen: main buttons, what is chosen, switches that are on and what is new are Signal, by day and by night. White and black buttons are gone.
- The [design rules](#design-rules) are written down, and a test holds every new screen to them.

**Trust**
- Videos for friends or only for you sit in a private place. Blocks and reports work on the server. A person decides, with a reason, and can be asked to look again.
- Date of birth at sign-up, with limits for people under 18. Private accounts approve each follower. Deleting an account or a video is real.
- The phone refuses videos with another app's mark, stock marks, under 480p, or blurred all the way through.

**Checked by machines on every change:** 578 app tests, 867 rules on the server, 14 tests of the small server programs, and a live on real streaming software.

## Far from complete

What people could trip over comes first.

1. **Promote shows prices, and there is nothing to pay.** The page has a daily budget, a balance, Pay and "Confirm and pay". No money is taken, and it says so only in small print. Of the choices, only the goal, the days and the distance are used. Age, gender, interests and the link are not. Before the app is public, either take the prices off or build paying.
2. **Real phones.** Guests with camera and voice, the friends' chat, shared links, reminders and photo posts have not been tried on two real phones. Neither has a live of one hour, for heat, battery and data.
3. **Sharing a video sends the raw file.** A live has its own page, a video has not. It needs a link that opens the app, or a simple page.
4. **Every phone gets the same large file,** up to 50 MB for a video. Slow networks need smaller versions.
5. **Originality can still be fooled.** The mark check runs on the phone, and the server trusts it. Comparing posts with the web is built and [switched off](docs/ORIGINALS.md). It needs billing at Google and a line in the privacy policy.
6. **Replays of lives.** Nothing is built: no recording, no jumping to an answer, no "send me the answer", no catching up. Streaming is on a free plan with 60 minutes of recording.
7. **English only.** The app and its rules are not in the other languages its people speak.
8. **The legal pages** have to be read by a lawyer before a big launch.

## Future work

In this order, unless something above changes it.

1. A link and a page for every video
2. Smaller versions of videos for slow networks
3. Checking on the server that a video is original
4. Inviting friends to a live, and one moving preview in the list
5. Replays: only when the host turns it on, with chapters by question, catching up, and the answer sent to who asked
6. Topics in search
7. Photos people swipe through by hand
8. Activity status, starting at No one
9. Captions made automatically, for videos and then for lives, in the languages people here speak
10. Eight guests, after half an hour with eight on a low-cost phone
11. Paid Promote, once there are about 10,000 views a day, so it never sells what it can't give
12. Retouch, off by default and never hidden

**Not in the plan yet:** ways for creators to earn, and an iPhone app.

**Left out on purpose:** paid rankings, guardian contests and masked comments. They push spending and hide conversations.

**Waiting on a decision:** how long replays are kept (30 days suggested), and how much streaming may cost a month.

# For developers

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
