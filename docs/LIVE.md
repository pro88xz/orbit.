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
| The room | `LiveRoomScreen.kt` | Draws the feed. It never asks the server for anything by itself |

## The clock

Each live has a row in `live_clock` with two counters.

- `seq` moves with every change to chat. A message carries the tick at which it **last changed**, so taking one down travels exactly like a new one.
- `rev` moves with every change to anything else: title, pin, poll, votes, stage, number watching. All of that is one small document, always sent whole, so the newest simply wins.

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
- `LiveFeedTest` checks the app against packets recorded from that run. Record them again after changing what is sent: `FIXTURE=$PWD/app/src/test/resources/live.json supabase/tests/live-stack/run.sh`.

## What comes next, and what it stands on

| Step | Builds on |
|---|---|
| 2. Safety: moderators, held comments, timed mutes, comments off, reporting a live | `state = 'held'` already travels to nobody. Moderators join the host in the list that hears `a`. A mute is a personal `p` |
| 3. Hosting: questions kept by the server, prepared polls, what to do next, invitations, layouts | Questions become part of the room document. An invitation is a `live_guests` row the host makes |
| 3. Watching: place in line, quiet feedback, lighter data, watch your way | The place in line comes with the question's own ticks |
| 4. Bringing people in: covers, schedule, share link, alerts | Alerts need a free Firebase project, the link needs a web address |
| 5. Replays | Needs a budget. The time each question went on screen is what makes chapters |
