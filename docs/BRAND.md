# Orbit brand guide

Read this before changing anything a person can see. It describes the app as it is built, and the code is the source of truth: `Theme.kt` holds the colours, `Design.kt` the spacing, radius, type and motion, `PhosphorIcons.kt` the icons. `DesignTokensTest` fails if a locked value changes. **The short version, and the one that wins if they disagree, is [Design rules in the README](../README.md#design-rules).** **Exact sizes, button roles, movement, wide screens and bad connections are in [`BLUEPRINT.md`](BLUEPRINT.md).**

**The feeling:** near-black, quiet, confident. The video is the loudest thing on screen. One bright colour, and only one, so it always means something: do this, this is chosen, this is new, this is happening.

## Colour

Six colours. There is no seventh. Results of a launch may still take the colour of the video being sent (`VideoTint`), always darkened until Bone reads on it. Nothing else may.

| Name | Hex | In code | Use it for |
|---|---|---|---|
| Void | `#0B0B0C` | `OrbitVoid` | Dark background, text on Bone or Signal, scrims over video |
| Bone | `#F2EFE9` | `OrbitBone` | Light background, text and icons on Void. Orbit's white |
| Signal | `#D9FF3D` | `OrbitSignal` | The one accent: the main action, what is chosen or on, what is new, and things happening right now |
| Signal Dark | `#7A9A00` | `OrbitSignalDark` | Signal as text, an icon, a dot or an edge on Bone, where Signal itself can't be seen |
| Clay | `#E4572E` | `OrbitClay` | Errors, destructive actions, something switched off that matters |
| Heart Red | `#FF2D55` | `OrbitHeartRed` | Likes only |

### When Signal is allowed

- The main button, whatever it does: post, record, Go LIVE, sign in, follow, send, save, next, try again. In the feed and in a live Follow is the plus by the photo, until you follow them
- What is chosen: a lime edge and a breath of lime, with the words in ink. Never a full lime fill, because that is a button
- A switch or a tool that is on
- What is new: the unread dot, the number on Inbox, a count on a button
- The LIVE badge, and the ring around someone who is speaking
- Progress: seek bar, upload, loader, a live goal
- A saved bookmark and a spark

Not for: links, headings, cards, backgrounds or decoration. One filled Signal button on a page, in a sheet, in a card or in a row, and never two beside each other. Two marks are Signal too because they say something: the satellite under the tab you are on, and this week's videos in an orbit print.

**White and black are never an accent.** Until January 2027 the main button was Signal on some screens, Bone on others and Void by day, and chosen chips, switches, the unread dot and the number on Inbox were Bone or Void. It looked like several apps. What stays Bone: the disc of Create and the shutter, what you wrote yourself in a chat, the light card of a text post, Host, Mod and Guest beside a name, and the handles of the trim strip.

### Light and dark

Screens read colours from `OrbitTheme.colors`, never directly, so both themes work.

| Token | Dark | Light |
|---|---|---|
| `bg`, `panel`, `tile` | Void | Bone |
| `ink` | Bone | Void |
| `muted` | Bone 60% | Void 62% |
| `line` | Bone 14% | Void 12% |
| `signal` / `onSignal`, with something on it | Signal / Void | Signal / Void |
| `signalText`, with nothing on it: a dot, an edge, a word | Signal | Signal Dark at 70% over Void |
| `clay` | Clay | Clay at 78% over Void |
| `raised` | Bone 10% | White 62% over Bone |

The feed, camera, video player and everything in Live are **always Void**, whatever the theme. Profile, Inbox, Settings, Search and sign-in follow Light, Dark or System.

### Over video

- Controls: Void at 55% behind Bone icons. Panels with text to read: Void at 72%.
- Hairlines: Bone at 14%, 1 dp.
- Fade to Void at the bottom under text. No blur, no glass, no colour gradients, except the glow behind a video in Promote. A profile cover fades into the page.

## Type

The system font. Weight and size do the work.

| Token | Size | Use |
|---|---|---|
| `OrbitType.display` | 28 | Big numbers, hero titles |
| `title` | 22 | Screen titles |
| `section` | 18 | Sheet and section titles |
| `name` | 16 | People, and rows in a list |
| `body` | 15 | Reading text, fields |
| `label` | 13 | Buttons, chips, captions |
| `meta` | 12 | Time, counts, small print |

With `OrbitText` a size comes with its line height and weight. Use that in new code. Nothing below 11. Titles are Bold, names and buttons SemiBold or Bold. Any number that changes uses `OrbitType.tabular`, so it doesn't jiggle.

## Space, corners, touch

- `OrbitSpace`: 4, 8, 12, 16, 20, 24, 32. Screen edge is 20 (`gutter`).
- `OrbitRadius`: 8 small, 12 fields and cards, 18 sheets, pill for buttons and chips. Circles for icon buttons and avatars.
- Anything you can tap is at least 48 dp (`OrbitSpace.touch`), or 44 for a text button.

## Icons

Phosphor, through `Ph`. **Bold** when off, **Fill** when on, 24 on a 256 grid. One icon per job. Add new ones to `PhosphorIcons.kt` from the same set and weight. The actions on a video in the feed are the exception: always Fill, and colour says they are on, because an outline is lost on a busy picture. Don't add Material icons.

## Motion

`OrbitMotion`: 120 ms for a tap, 180 for a component, 260 for a screen, 320 for media. Presses shrink to 0.98. No ripples: use `noRippleClickable`, which also shows a mouse and a keyboard where they are. Check `rememberReducedMotion()` before anything that loops or flies.

## Signature pieces

- **Mark and name**: `NalipoMark` is the app icon, cut as the phone cuts it. `NalipoName` puts the word Nalipo beside it. Use one of these wherever the app shows who it is. The old orbit wordmark (`ic_orbit_wordmark`) is only left in the mark on saved videos.
- **App icon**: the Nalipo ribbon N, a lime capital N with a pill-shaped counter and fold segments, on dark grey `#1B1B1B`, kept inside the adaptive safe zone. Lit strokes are Signal `#D9FF3D`. The folds use `#AACC1E`, the mid-tone of Signal and Signal Dark, because Signal Dark `#7A9A00` is too dark beside the lime. The master is `brand/orbit-icon.svg`. The adaptive foreground and monochrome silhouette are vector drawables. The launch screen, legacy mipmaps and Google Play (`brand/play-store-icon-512.png`) are drawn by `brand/make_icons.py`. One half of the N is drawn there and turned around the middle for the other, so its two ends always match. Change the paths there and run it, never edit a generated file. `OrbitIconTest` fails if they stop matching. The in-app wordmark is still the Orbit letters.
- **Ring and satellite**: a ring with one dot at −38°. It is the Create button, the loader, the broken ring for errors and the notification icon.
- **The machine**: Create and, while you film, the shutter are that ring at 1 and 2 times the size. See the blueprint.
- **Bottom bar**: Home, Friends, Create, Inbox, You. Order, names and sizes are frozen in `OrbitNav`.
- **Home filters**: Your Orbit, Nearby, Discover. Also frozen. Home shows the one you are in as a word with an arrow, and the rest are in its menu. No wordmark, no icon beside the word and no three dots there.

## States

Every screen that loads something needs all of these. Use the shared ones in `States.kt`.

| State | Use |
|---|---|
| Loading | `OrbitLoader`, or `SkeletonList` / `SkeletonGrid`. No "Loading…" text |
| Empty | `EmptyState`: what goes here, and one way to start |
| Failed | `ErrorState` with Try again |
| Offline | Keep showing what is already on the phone. If there is nothing, `OfflineState`. Never look like an empty account |
| Short news | `Notice.show`, never Android's toast |

## Live

- Somebody who is live has a Signal ring around their photo in the feed, only while it is true. The way to every live always stands beside search on Home.
- LIVE is Signal, and so is the main button of a sheet or a card. Everything else in the room is Bone on Void.
- A tool that is on is a Signal icon in a Signal edge. A mic, camera or sound that is off is a Clay icon.
- Ending a live is Clay and always asks first.
- The bar under the top is for the host's next step, and there is only ever one. It is Void with a Signal button. A viewer's place in line is a pill with a Signal edge in the same spot.
- A question or poll on screen is a `LiveCard` at the top. Whoever asked it sees it outlined in Signal. Smaller things go in `LiveToolShelf`. Panels open in `LiveSheet`, questions in `LiveConfirm`, buttons are `LiveButton`, one of several is `LiveChoice`. Don't draw a new kind.
- Each live type lists its tools in `LiveToolLogic.toolsFor`.
- Tapping a comment opens what can be done about it. Tapping the host's name opens what can be done about the live. Rows are `LiveSheetRow`, with Clay for what puts someone out.
- Names in a live have no @. A comment is one line: the name in Bold, then the words. Host, Mod and Guest are small Bone badges.
- Numbers on buttons are `CountBadge`, never a dot.
- The list shows covers as pictures: one large, then two side by side. Without a cover it is the host's photo.
- Someone who can't comment is told why, and for how long, where they would have typed.

## Discover

- On the video: the name and the caption. A number under an action only when there is one, else the word. No view count, which belongs on a profile. Shares count people who really sent it, each of them once.
- Why a video is there stands above the name, and only when it says something about this person (`Why.worthSaying`). The rest is in the menu you hold for. Its words are in `Why`, one for each reason the server really used. Never write a reason the picking didn't use.
- Hashtags and names in a caption are Bold and open.
- Tapping that line opens what can be changed. Your Discover, with everything someone chose, is the last line of the menu at the top of Home.
- **Gravity** is the default: Discover learns from what people do, and topics they leave alone say Gravity. It is always a word, never a mode with its own look. What somebody chose always beats it, and what it learned is shown and can be forgotten.
- **Reach** decides how many people a video goes to, Gravity which ones. A maker sees it in How it's doing: where it stands, one plain reason and one thing to try. Never blame them, and never show a number that says who.
- Never is a Clay outline. Less, Gravity or Normal, and More have the Signal edge when chosen.
- Whatever takes a video away says so with Undo, and nobody is told they were turned off.
- Topics are in `Topic` and in `known_topic` on the server. Only add to them.

## Promote

- The Create, Dashboard and Mine tabs sit on Bone, with raised cards, Void words, the lime edge around what is chosen, and one Signal Pay button.
- **Launching** a video sends it further. On a promoted video in Discover the words stay take it further, launch, on its way, reach.
- A promoted video always says Promoted, in the line above the name, and that word is never cut short. It is the one reason that always shows. Its button stands under the caption. Tapping it says why, and how to see less.
- That holds however somebody comes to it in Discover: brought by the launch, or by itself while it is out. Only what the launch brought is counted for its maker.
- While it is out, Discover doesn't show it to its maker or to anyone under 18. The maker's own page of the video says "You're promoting this", with the day, and leads to what came of it.
- Dashboard and Mine show only what the server counted. Create may show an estimate range for the chosen budget, and says that results are estimates.
- Pay stays off until a goal, at least one video, and a destination are set. Confirming sends the chosen videos for review.
- A no from a reviewer is said to the person, not about them, with its reason, and that it doesn't count against them.

## Lists of people

Inbox sets the pattern. Everything starts at the 20 gutter and the text lines up under itself all the way down.

- Photo, 12, then two lines: the name (16, SemiBold) over what happened and when (15, muted): "liked your video · 16:15". Long words shorten, the time never does.
- Photos are 56 in Messages and 44 in Notifications, with a small mark for what kind of news it is. Video thumbnails are 40 by 48 with 8 corners.
- One thing at most on the right: a thumbnail, or a small button. In Messages it is the time, with `NewDot` under it for unread. Unread notifications also lie on a 6% wash.
- Several people liking one video is one row: "ama and 3 others".
- Day headings are 13, SemiBold, muted. No lines or cards between rows. Space does that.

## Words

- Short and plain. Say what happened, then what to do: "Couldn't send. Try again."
- Sentence case. No full stop on buttons and titles. No exclamation marks.
- Orbit's words: **sparks** (live reactions), **stage** (people on camera in a live), **Your Orbit** (your own videos), **Share** a video.
- Never show a vendor name, an error code or a key name to a person using the app. That goes for other apps too: "another app's mark", never which one.

## Known drift

LIVE, the age and rules pages, Nearby and the choices for Discover keep their own corners, text sizes and see-through steps. Heights and gaps inside older screens, mostly Settings and the editor, are still typed by hand.

Off-palette colours, icons from another set, text under 11, "coming soon" buttons and vendor names are gone, and `NothingPretendsTest` fails if one comes back.

## The camera

- The preview fills the screen. A photo is exactly what fills it, through the `ViewPort` in `CameraQuality.bind`. A video is 9 by 16, and a taller screen trims its sides in the preview as the feed does. No bars around the picture, and only a light shade over it (25% at the top, 35% at the bottom): words use `OverPicture`, which carries its own shadow.
- Dim photos use the phone's own night mode if it shares one, and `NightMerge` if it doesn't. Grain goes, then the whole photo comes up to normal brightness along one curve. Never brighten faces on their own, and never make a photo yellower to do it. Pale walls lose part of the lamp's colour; skin is never used to judge it.

## The editor

- Always Void. The video sits in the middle with 18 corners, tools along the bottom, one panel open at a time.
- Looks are set in `Look`, as numbers that the preview and the finished video share. A look may change the mood. It may not lighten or darken people, and `EditTest` checks that on five skin tones.
- Words on a video are Bone, Bone on a Void card, or Void on a Bone card. All three are drawn by `TextPainter`, never anywhere else, so what people see is what gets posted.
- A text post is always on a Void stage, with the words in Bone or in Void on a Bone card. `PostPainter` keeps them clear of the feed's tabs, buttons, name and caption.
- Saved copies carry the wordmark and the maker's name in the bottom left corner, drawn by `OrbitMark`. It never moves around the picture.
- Photos are drawn by `PhotoPainter`, for the preview and the finished video alike. Upright ones fill the screen, wide ones start out whole on Void. They fade over 300 ms and drift by 7%, never more, and that can be switched off.
- Trim and Cover share the same strip: 8 corners, a Bone outline around what is chosen, Void over what is left out. Nothing sits on top of the picture while a cover is chosen.
- Captions are Bone on a Void card with 8 corners, always through `CaptionLabel`, above the name in the feed. They are never drawn into the video, so people can switch them off.
- Templates live in `Template`. A new one has to be something people here would use, keep its words between the tabs and the buttons, and leave empty suggestions out of the video. Words that come and go fade over 160 ms.
- Clips that share a screen meet at a fine Void line and are never stretched. `ClipLayout.frame` decides what shows, for the preview and the finished video alike.
- Next is the Signal button while you edit, and Post is on the screen after it. Everything else in the editor is quiet.

## Nothing pretends

- A button does its job or isn't there. No "coming soon".
- A switch in Settings changes something. Device switches live in `Comfort`.
- A page in Settings holds everything about one subject. Never make a page for one switch: put it where it belongs and let search find it. Every switch has one line that says what follows from it.
- Parts of a page are `SettingsPart`, `SwitchRow`, `GoRow` and `PageRow`. A row that opens the web shows the arrow out of the square.
- An answer in `HelpCentre` changes together with the feature it is about.
- Not knowing is said as not knowing. A failed load is never shown as empty, "no results" or "this account was removed", and a guess is never saved.
- Nothing is made up: no invented suggestions, counts or trends.

## Before you ship a screen

1. Only the six colours, only the tokens.
2. One filled Signal button on a page, in a sheet, in a card or in a row. No white or black one.
3. Looks right in Light and Dark, or is one of the always-Void screens.
4. Works with no signal and with no content.
5. Every tap target is 44 or more, and every icon button has a label for screen readers.
