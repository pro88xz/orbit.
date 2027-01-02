# How Live works

Read this before changing anything in Live. It says how the parts fit together, what each one promises, and why. The plan it follows is "Build plan for the advanced LIVE" (27 December 2026). What is built is ticked in [ROADMAP.md](ROADMAP.md).

## The one idea

**The database decides. Everything else only carries the news.**

Who may watch, speak, come on stage or be removed is decided in one place, in the same transaction as the change itself. A phone, a function or the streaming service can be late, broken or changed by someone, and the worst that happens is that news arrives a few seconds later.

```
 phone ──── a change ───▶ database ── wakes ──▶ live-push ──▶ streaming service ──▶ every phone
   ▲                         │                 (a function)     (LiveKit)              │
   └────── what did I miss? ─┴──────────────── only when a phone notices a gap ◀───────┘
```

| Part | Where | Its job |
|---|---|---|
| Rules and truth | `supabase/schema.sql`, "Live" | Decides. Numbers every change |
| The pump | `functions/live-push` | Sends news into the room, and does what only the streaming service can: remove someone, stop their camera, count people, close the room |
| The room pass | `functions/live-token` | Lets one person into one room, for ten minutes |
| The hook | `functions/live-hook` | Hears from the streaming service that a room closed |
| The feed | `LiveFeed.kt` | Keeps one phone up to date, and notices when it isn't |
| The engine | `LiveEngine.kt` | Camera, microphone, screen and the streaming connection |
| The room | `LiveRoom.kt`, `LiveRoomScreen.kt`, `LiveRoomPanels.kt`, `LiveRoomStage.kt`, `LiveRoomWatch.kt`, `LiveShare.kt`, `LiveOrder.kt`, `LiveDates.kt` | What this phone knows and can do, the screen, and the panels. Drawing never asks the server for anything by itself |

## The clock

Each live has a row in `live_clock` with two counters.

- `seq` moves with every change to chat. A message carries the tick at which it **last changed**, so taking one down travels exactly like a new one.
- `rev` moves with every change to anything else: title, pin, poll, votes, questions, stage, number watching. All of that is one small document, always sent whole, so the newest simply wins.

A change and its tick are one transaction, and the clock's row is locked until it is saved. So the order of ticks is the order things happened, there are no holes, and "everything after 41" has exactly one answer.

**Lock order: `live_streams`, then `live_clock`.** Anything that needs both must take them in that order, or two people can block each other. A storm of 30 connections doing everything at once found no deadlock at 700 changes a second.

## How news travels

1. The first tick after a quiet moment calls `live-push` through `pg_net`. The call leaves only if the change is saved.
2. `live-push` takes the room (`live_take`), sends what is new, ticks it off, and looks again every 0.6 seconds. While it has the room, further changes don't wake another one: 120 comments at once cost one wake-up and six packets.
3. After about two quiet seconds it gives the room back. If it dies, its hold runs out after five seconds and the next change or question wakes a new one. What it hadn't ticked off is sent again, and phones ignore what they already have.

**Packets** go on the topic `orbit.room`, which older apps ignore. Inside is `{"s": signature, "b": body}`, and the body has short names:

| Name | Meaning |
|---|---|
| `r` | The live it is about |
| `f`, `t`, `c` | Chat from tick `f` up to `t` |
| `v`, `d` | The room document and its `rev` |
| `a` | Who is asking to come on stage. Sent to the host only |
| `g` | The desk: held comments, mutes, removals and the record, with the room's `v`. Sent to the host and moderators only |
| `p` | Ask the server yourself, within this many milliseconds |

**Why they are signed.** Anyone in a room can send packets into it from a changed app, and the Android library reports a packet from someone it doesn't know yet exactly like one from the server. `live-push` signs with a key that never leaves the server (`server_keys`), phones get the public half from `live_sync`, and anything unsigned is dropped. A phone that has no key yet believes nothing and asks.

## What a phone does

It calls `live_sync` on arrival with nothing, and later with the last ticks it has. The answer holds what it missed, where the person stands (banned, on stage, their vote), and **when to ask again**. The server sets that pace: 25 seconds for a viewer, 10 for a host, 3 when news is stuck.

- A packet that starts after the last tick a phone has means one was lost. The phone keeps it, waits a moment, and asks.
- Without the streaming connection it asks every 4 seconds until it is back.
- Every wait has some chance in it, so a room never asks all at once.

A phone used to ask about 118 times a minute. Now it is about 2.4.

## When a live is live

A live is live while its host is heard from: `host_seen_at`. The host's phone says so every 10 seconds while it is on air, and the streaming service confirms it when it counts the room. Older apps keep theirs open through the count they already send.

After **two minutes** of silence it is over, and it ended when the host was last heard. Three things can close it, and any one is enough:

| Who | When |
|---|---|
| `live-hook` | About 20 seconds after the room empties |
| `pg_cron`, every minute | Two to three minutes after the last sign |
| Anyone who asks about it | At once, if two minutes have passed |

Even if none of them runs, it leaves the list after three minutes by the row rule itself.

## Removing someone

One row in `live_bans` does everything, whichever app version wrote it: their words go from every phone, they lose their place on stage, the streaming service disconnects them and cancels their pass, and no new pass is given. This is why a pass lasts **ten minutes**: a cancelled one stays cancelled for ten, so a longer one would work again. It only has to last until they connect.

A host who blocks someone from anywhere in Orbit does the same to the live they are hosting. Two people who blocked each other never receive each other's words: when both are in the room, the packet leaves the words out and each phone asks for itself.

## Keeping a live safe

| | Host | Moderator | Viewer |
|---|---|---|---|
| Report or block, from any comment or the live itself | yes | yes | yes |
| Let a held comment through, or take one down | yes | yes | only take back their own |
| Stop someone commenting for 1, 5 or 30 minutes, or the whole live | yes | yes | |
| Remove someone, or let them back in | yes | yes | |
| Slow mode, comments on or off | yes | yes | |
| Blocked words and choosing moderators | yes | | |
| End the live, rename it, pin, the stage | yes | | |

A moderator can't act on the host or another moderator. The app only hides buttons. `live_guard` is what refuses.

**Moderators and words belong to the host** (`live_mods`, `live_words`) and hold for every live they do. **Mutes, removals and the record belong to one live** (`live_mutes`, `live_bans`, `live_actions`) and go with it. Nobody can read these tables. Phones get the desk (`live_desk`) if `live_power` says they are the host or a moderator, and are told to look again when that changes.

**A held comment** is saved with `state = 'held'` and gets no tick, so nothing about it travels: not the words, not the name, not that it happened. The desk moves instead. Let through, it gets its tick and a new time, so it lands where people are reading. Whoever wrote it sees it marked as waiting. Orbit doesn't hide things from people behind their back.

**Blocked words** are compared in one plain form (`live_fold`): small letters, no accents, no invisible characters, digits used as letters turned back. `live_caught` also joins up `i d i o t` and `id.iot`, and shortens `idiooot`. Whole words only, so "classic" isn't caught by a word inside it. Emoji, and languages written without spaces, count anywhere. The host's own list decides. Orbit has no list of its own.

**Everything is written down** by `live_record`, once, with who did it. Removing from an older host app is written down too, because that goes through the same trigger.

**Reports** about a live or a comment in one go to the same review screen as the rest. A live that is still on is always first in line, and the reviewer can watch it, even if it is for followers. Ending it, or pausing the account, closes it for everyone with `end_reason = 'orbit'`, and the host sees the reason and can appeal.

**Lock order for comments:** `live_guests`, then `live_clock`, then `live_messages`. Take the clock before changing a comment.

**What a run has in its hands is kept apart from what is waiting** (`pulling`, `kicking`, `demoting`). Someone muted and unmuted within a second is told twice. Before, the second one was ticked off with the first.

Someone muted can't ask questions either, and removing someone takes theirs out of the line.

## Questions

The line belongs to the server (`live_asks`, `live_ask_votes`), so it is the same on every phone, survives a host restarting Orbit, and is checked like comments.

- **Order**: most votes first, then who asked first. A vote is one per person, free, and never for your own.
- **The same question twice** becomes a vote for the first. Compared in the same plain form as blocked words, so capitals and question marks don't matter.
- **Blocked words** hold a question back exactly like a comment. The desk shows both.
- **What travels**: the one on screen, the first 20 with their words, and the first eight letters of every id in line. That is how a phone knows it is 34th without being told 33 other questions.
- **Blocks**: if anyone in the room is blocked with whoever asked, the packet says only that a question is there (`hush`), and each phone asks for its own copy.
- **The line holds 50**, three of them from one person, who can ask 5 a minute and 100 a day.

**Older apps.** `asks_open` is null on a live started by an app from before this, and then questions stay on the host's phone as they were. A question sent by an older viewer to a newer host goes through the host's phone (`live_ask_relay`) and joins without a name, because nothing proves who asked.

**Lock order for questions:** `live_streams`, then the lock on the line (`live_asks_lock`), then `live_guests`, `live_asks`, `live_clock` and `live_messages`. A change to `live_guests` moves the clock by itself, so the line has to come before it.

`live_story` says what was answered and when, for the end screens. Only the host is told how many were left and how many people followed during the live. The times are what chapters in a replay would be made of.

## The stage

Up to four guests stand next to the host. Nobody is on it without having said yes themselves, and nothing of theirs is sent before that.

| Way up | What happens |
|---|---|
| **They ask** | They look at themselves first, say what they want to talk about, and wait. The host lets them in. Their phone asks once more ("You're next"), then connects |
| **They are invited** | A bar appears in their live. It opens nothing by itself: they tap it, look at themselves, and only "Go on stage" (`live_go_on`) lets them up |

One row in `live_guests` per person and live says where they stand: `requested`, `invited`, `approved`, `declined`, `left` or `removed`. Every change, from any version of the app, goes through one trigger (`stamp_live_guest`), and that is where the rules are:

- `approved` only follows `requested`, or `invited` when the person themselves says so.
- **Four places.** An invitation holds one, so a yes always fits. The host can take it back. The trigger takes the live's clock before it counts, so two changes at once can't both get the last place.
- **One no is enough** (`said_no`). Someone who said not now can't be invited again in that live. They can still ask.
- What someone wants to talk about (`about`) is for the host, is checked against the blocked words, and is emptied the moment they are let in, because everyone can read who is on stage.
- Closing the stage to guests answers everyone who was waiting. Whoever is on it stays.

**Who the host can invite** (`live_could_invite`): friends who are watching, and people who have commented. Nobody who only watches is pointed out to the host. When someone can't come up (their age, a block, a paused account) the host is told "They can't come on stage right now" and never why.

**A look at yourself** (`LiveEngine.check`) is a camera picture on this phone's own screen and a microphone meter. Nobody else gets either. What is switched off there is off on stage.

**Layouts** (`live_streams.layout`): Spotlight, Grid, Side by side and Full, the same on every phone. `LiveStageLogic.places` holds the measures from the prototype. Names stay above the comments. In Full only the host is drawn, and the guests are still heard.

**Data.** Every viewer receives every guest, so a guest sends a smaller picture than a host (`LivePictureSize`), phones receive a picture as large as they draw it, and one that isn't drawn isn't received (`adaptiveStream`). Eight guests only after half an hour with eight on a low-cost phone.

People stand on the stage once their phone may send (`LiveEngineState.stage`), not when they are let in. Until then the host sees "Getting ready".

## Quiet feedback

Four buttons for people watching (`live_nudge`): say it again, slower, show it closer, loving this. The host sees how many, and never who.

- **Nobody can find out who.** Only functions can read `live_nudges`. It never goes through the streaming service, where a changed app could see the sender. With one or two people the host isn't even told the number (`live_nudges_doc` says 0, the app "someone watching"): in a small room it would name them. All of it is deleted when the live ends.
- A press counts for two minutes. Pressing again takes it back.
- **Lock order:** `live_streams`, then `live_nudges`, then anything that moves the clock, also the stage. Removing someone once took the stage first, and the host saying "I heard" at that moment could undo the removal. Half of `storm.sh` now does nothing but this.
- The room hears nothing. Only the host's phone is told to ask, at most every two seconds (`live_clock.nudged_at`), so a crowd pressing at once costs a call or two.
- **OK** (`live_heard`) starts the count again and tells everyone, so whoever asked reads "ama is slowing down" and their button comes up.

## Watching your way

What someone chose (`LiveChoices`) is kept on their phone and is the same in every live. The server isn't told.

| | What happens |
|---|---|
| Full, Clean | Everything, or only the picture. A swipe does the same |
| **Small window** | Android's own, over other apps. Only the host is in it, and the button there turns the sound off. With "Small window when I leave Orbit" it opens by itself |
| **Listen** | No picture is drawn, so none is received. `LiveService` keeps the sound going behind a locked screen, with a notice that has Stop on it |

**Leaving Orbit silences a live at once** and lets go of it after 20 seconds (`AWAY_MS`), unless it is in the small window, somebody listens, or they are on stage. Before this, its sound played on with no way to stop it.

**Data.** `LiveSight` tells the streaming service how large the picture is drawn, and never more than the cap: none on Wi-Fi, 720p on a connection people pay for, 360p on Light or with Data Saver on. The figures people read come from what the host really sends (`LiveWatchLogic.perHour`), and a test fails when the two part ways. A shared screen isn't capped, or nobody could read what is on it.

**Comments** from everyone, people you follow, friends, or none. The host and your own words always show. Hiding someone's comments is for this live and this phone. All of that only changes what is shown here: what you write still goes to everyone.

## Watching with friends

A chat in a live that only friends can read (`live_watch_together`, `live_friend_say`). Friends are two people who follow each other and haven't blocked each other (`live_friend_of`).

- **Nobody is shown as watching until they turn it on,** in this live. Then only their friends who turned it on too see them. It is off again in the next live.
- **Everybody has their own circle.** What someone writes reaches their friends here and nobody else. Two people who both know the writer but not each other don't see each other's answers.
- People see what is written from the moment they turn it on, never what was said before.
- **The host and moderators can't read it,** and can't moderate it. A friend can report it, and the report keeps a copy for the reviewer. Being removed from the live, or a paused account, ends it.
- All of it is deleted when the live ends. `live_sweep` takes what was written at that very moment.
- Friends' phones are told to ask again through the same targeted push as everything personal. The words never travel through the streaming service, and nobody else's phone hears that anything happened.
- A phone that hasn't asked for 70 seconds isn't shown any more.
- **In the app the two chats have a box each** (`friendDraft`). With one box, words meant for friends could end up in everyone's chat when the friends chat closes.
- Lock order: `live_together` and `live_friend_notes` come before `live_nudges`, so before anything that moves the clock.

A moderator's dock is full, so they find it under More.

## Planned lives

A host plans one live at a time (`live_dates`), up to 30 days ahead, with a title. It shows under **Starting soon** for seven days before, to the people who could watch it (`live_dates_near`). The host changes it or calls it off in the same place. Whoever asked to be told stays on the list when it moves.

- **Remind me** (`live_remind`) means: tell me when it really starts. The alert leaves when the host goes live, between half an hour before the time and an hour after (`queue_live_alerts`). A host who doesn't show up costs nobody an alert, and going live for something else days before doesn't use the plan up.
- **Everyone is told once,** also when they follow the host too. Asking for this one counts even with alerts about lives switched off, because it is the newer wish. Nobody is told about a live they can't watch any more.
- The host sees how many asked, never who.
- A quarter of an hour before, the host's own phone says so. That is an alert of the kind `plan`, which older apps ignore.
- An hour after a no-show the plan is gone (`live_sweep`). So is the list of who asked.
- While Orbit is open it says these two itself, with a button. Other alerts stay quiet then (`LiveReminded`).
- A phone that isn't allowed to show alerts is asked when somebody taps Remind me, because the reminder is no use without it.

## The next live

A swipe up, or **Next live** under More, leads to another live (`LiveOrder`). In this order: somebody you follow, a topic you set to More in Discover, the same kind as the live you opened, and then where most people are. A topic set to Less comes last. **Never means never,** also when you follow the host, and a creator you hid in Discover isn't shown here either.

Each live nobody opened themselves says once why it came up, and "Why you're seeing this" under More says it again. All of it is worked out on the phone from what it already has. Nothing is sent and nothing is learned.

Lives that start later join at the end, so nobody is moved out of the one they are watching.

## Sharing a live

`https://mebs.app/nalipo/live/<handle>` is one lasting address for each host. It shows the live that is on, or the next one that is planned, and opens Orbit where it is installed. The page itself is in the repository of mebs.app.

- **Nothing new gets anybody in.** The link only says who. `can_view_live` still decides, so a live for followers stays one, and the sheet says so.
- **What the page may show** comes from `live_card` and nowhere else: lives and plans open to everyone, by somebody 18 or over with an open account who is live, has a plan, or has hosted before. Everyone else gives the same answer as a name that doesn't exist.
- Copy link, Send to friends (as a message in Orbit, ten at a time) and Other apps. A message with such a link has **Open the live** under it.
- `LiveLink.host` only accepts exactly our own address. A link comes from outside, so anything else is nobody's.
- Android opens these links in Orbit by itself once `mebs.app/.well-known/assetlinks.json` names the key the app is signed with. Google Play signs with a key of its own, so both belong there.
- A host with fewer than eight people is reminded once to invite some.

The page has been up since 2 January 2027. If it ever moves, the old address has to keep working, because shared links can't be changed.

## Who can watch

`visibility` is `public`, `followers`, `friends` (you follow each other) or `adults` (18 or over, by the date of birth they gave). `can_view_live` decides, for the list, the room pass and every call, and `queue_live_alerts` only tells people who can get in. A host can also turn alerts off for a live (`tell_followers`).

## The host's setup

Title, light and microphone start fresh. Everything else is remembered per account on the phone (`LiveSetup`): type, cover, rules, who can watch, comments, slow mode, guests, the prepared poll and first question. "n of 4 ready" waits until the server has said which moderators and words there are, so it never claims something is missing that isn't.

**What to do next** (`LiveNextLogic`) is one suggestion at a time: someone wanting to join, then comments held back, then the top question, then what was prepared. Nothing while a poll runs. Hiding one hides it for a while.

**Coming back.** If Orbit stops while hosting, it offers to go back in or end the live. What was on screen (timer, score, song) is kept on the phone for that.

## What the free plans allow

| Limit | What it means here |
|---|---|
| 100 people connected, 50 GB of video a month | The real ceiling. A 30-minute live with 20 viewers is about 8 GB |
| 500,000 function calls a month | A busy live uses about 60 an hour, a quiet one about 120, so thousands of hours |
| 15 KB for a packet | Chat is cut to fit. A room that doesn't fit is asked for |
| 60 minutes of recording | Why replays wait for a budget |

Supabase has its own way to push (Realtime). It isn't used because the free plan stops at 100 messages a second for the whole project, which 50 viewers and three comments a second already pass, and because a person keeps receiving for up to an hour after losing the right to.

## Trying it

- `supabase/tests/run.sh` checks the rules in seconds, in an empty Postgres.
- `supabase/tests/live-stack/run.sh` runs the real streaming server, database API and functions on your machine, with real clients in the room. The pipeline runs it before anything reaches the live project.
- `supabase/tests/storm.sh` is a very busy live for 20 seconds. Run it after changing anything that locks: it once found 219 deadlocks that every other test missed.
- On a device or emulator, `live-stack/run.sh device.mjs` watches a live, `host.mjs` goes back into one and `stage.mjs` goes on somebody's stage and `watch.mjs` watches with less data, a locked screen and the small window, all through `LiveOnDeviceTest`. Run them after changing the room: `FunctionSizeTest` catches one function growing past what Android will load, `LoadsOnDeviceTest` asks a real Android about every screen, and only a device shows the rest. The device receives real pictures from the test host and guest. Its own camera and microphone are more than a software one can work through, so sending those still needs a real phone.
- `LiveFeedTest` checks the app against packets recorded from that run. Record them again after changing what is sent: `FIXTURE=$PWD/app/src/test/resources/live.json supabase/tests/live-stack/run.sh`.

## What comes next, and what it stands on

| Step | Builds on |
|---|---|
| 4. Bringing people in: inviting friends into a live, and a moving preview in the list | A preview takes one of the streaming connections viewers need |
| 5. Replays | Needs a budget. The time each question went on screen is what makes chapters |
