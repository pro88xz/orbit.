# Orbit roadmap

Everything from ["TikTok platform research: features, flaws and gaps"](plan/orbit-plan-and-tiktok-research.pdf) (27 December 2026), in the order it gives. What the screens should look like is in [prototypes](prototypes/README.md). The promise behind it: **you control your feed, and you always know why.**

A line is ticked when it is built and its automatic tests pass. "Phone" means it still needs trying on real phones.

## Stage 1: Trust

- [x] Private videos really are private: own folder, opens only for people allowed to watch. Phone
- [x] Nobody can list stored videos
- [x] Blocks live on the account and the server enforces them. Phone
- [x] Reports reach a review screen, for a person, video, comment or message. Phone
- [x] Decisions carry a rule and a reason, and can be appealed to a person. Phone
- [x] Private accounts approve each follower. Phone
- [x] Delete my account, for real. Phone
- [x] Location is no longer readable on public posts
- [x] Strangers can no longer write notifications (found while building this)
- [x] Server rules are tested in an empty database before they reach the live one

## Stage 2: Grown-up basics

- [x] Date of birth at sign-up, and once for everyone already here. Under 13 there is no account. From 13 to 17 only friends can message you, you can't be on camera in a live, and Nearby stays off. Corrections go to a reviewer. Phone
- [x] Accounts that never answer are treated as under 18 from 18 January 2027 (`ages_needed_from` in the schema)
- [x] Terms, privacy, community guidelines and child safety on mebs.app, opened from sign-up, Settings, Help and Report. A lawyer has to read them before a big launch
- [x] Delete one video for good, with everything attached to it. A reported one waits for its reviewer, 30 days at most. Phone
- [x] Limits on how fast an account can comment, message, start new chats, follow and report. Phone
- [x] A limit on likes and saves, and one notice for each, so liking over and over can't fill someone's notifications. Phone
- [x] Emails carry a code to type in Orbit instead of a link that led nowhere. "Forgot password" works with it, and so does confirming an email, which stays off until the owner switches it on. Phone
- [x] A mail sender of our own (SMTP), so emails reach everybody and not a few an hour. It allows 30 an hour, and a sender on Orbit's own domain would allow more. Server
- [ ] Originality checked on the server too, not only by the app

## Stage 3: Nothing that pretends

- [x] Autoplay, start muted, reduce motion and Data Saver do what they say. Phone
- [x] Captions, activity status, download mark, push and alert switches removed until they exist
- [x] "Coming soon" buttons, the Templates and Text screens and the cover picker removed until they work
- [x] Drafts keep their own copy of the video, and can be opened, changed, posted and deleted. Phone
- [x] Zoom button on the camera. Phone
- [ ] The camera keeps exactly what its preview shows, takes cleaner photos in dim light and films steadier. Built, needs checking on phones. Phone
- [x] Unread counts can be switched off
- [x] Uploading no longer asks for the whole gallery
- [x] Changing one privacy setting can no longer reset the others on a weak signal
- [x] Offline is no longer shown as "account removed", "nothing nearby" or "no videos"
- [x] One icon set, the six colours, nothing smaller than 11
- [ ] Ask once, accept no, for location and the camera too
- [x] Corners: 12 and 18 only, outside the camera and editor

## Stage 3C: Built like Orbit

- [x] A blueprint for every size, button and movement, and tests that hold screens to it
- [x] The feed never shows another video's picture, on slow or fast swipes. Phone
- [x] Every screen opens without a connection, and kept videos play. Phone
- [x] Profiles with the photo first, on its cover. Phone
- [x] Comments and the video move together. Phone
- [x] Screens come and go, and the back gesture carries them. Phone
- [x] Android 17, tablets, foldables, keyboards and more than one window. Needs a real foldable and tablet
- [ ] The camera on a half folded phone, and a choice of microphone and outside camera

## Stage 3B: Create studio

Everything taken out in Stage 3 comes back here, one at a time, each when it works. They share one editor between recording and posting, so a video is only processed once. It runs on the phone and costs nothing to run.

**1. The editor**
- [x] The editor itself: see changes live, then make one finished video. Everything below plugs into it. Phone
- [x] Trim, and sound on or off. Phone
- [x] Videos over 50 MB are made to fit instead of refused. Phone
- [x] Photo posts: take or choose up to ten, put them in order, and post them as a video. Phone
- [ ] Photos people swipe through by hand. Needs the server
- [x] Looks: eight colour looks with a strength slider, and hold to see the original. Phone
- [x] Text on video: Orbit's type and colours, with a guide that shows where the name and buttons sit. Phone
- [x] Cover: choose the moment people see on the profile. One number per video, no extra files. Phone
- [x] Download mark: the wordmark and the maker's name on saved copies. A switch in Settings covers your own videos. Other people's always carry it. Phone

**2. Sound and words**
- [x] Add sound: a sound from the phone, with separate volume for it and the video, and a choice of where it starts. Orbit asks people to use only sound they made or may use, and cannot check it yet. Phone
- [x] The songs on the phone inside Orbit: search them, listen, and choose the part while the video plays along. Orbit asks for the music on the phone only after Add a sound, and the list never leaves it. Phone
- [x] Record to a song: it plays while the camera films, a part can be any length up to three minutes, and takes carry on where the last one stopped. The microphone hears the song, so the clean one is put exactly there. Phone
- [x] Sync video: Orbit watches a video for cuts and sudden moves, listens for the beat of the chosen part, and bends the video's time a little so that they meet. Natural or Tight, and always back to the original. All of it on the phone. Phone
- [x] Text posts: words on Void or on a Bone card, posted as a short video. Drafts keep the words so they can be changed. Phone
- [x] Captions typed by the maker, before or after posting, that viewers can switch off. Phone

**3. On top of the editor**
- [x] Camera effects while you film: warm, mono, smoother skin, a blurred background and shades. All of it on the phone. Phone
- [x] Templates: six of our own mixes of look, words and timing, and every text can now come and go at its own time. Phone
- [x] Layout: two or three clips on one screen, framed by dragging, with a choice of whose sound is heard. Phone

**4. Needs something first**
- [x] Phone alerts for messages, comments and replies, and lives by people you follow, each with a switch. Google delivers them and never sees what anyone wrote. Needs the secret `FIREBASE_SERVICE_ACCOUNT` in this repository. Phone
- [ ] Activity status: Public, Friends or No one, starting at No one. Needs a database change
- [ ] Automatic captions. Needs a speech service, chosen and priced, that is good at the languages people here speak

**5. Last**
- [ ] Retouch: the hardest, because it has to follow a moving face on low-cost phones without heating them. Off by default and never hidden

## Stage 4: A feed that obeys

- [x] Topics and an AI-made mark on videos, when posting and later
- [x] Your Discover: Never, Less, Normal or More for each topic; AI off; new creators
- [x] A line under every video saying why you see it, with quick choices and Undo
- [x] Never show this creator, this topic or this video, and it lasts
- [x] Gravity: Discover learns from watching, comments, shares and saves, and can be switched off or made to forget
- [x] Topics from hashtags, also for older videos
- [x] Discover mixes topics, gives new creators a turn, and loads more as you scroll
- [x] Reach: every video earns how far it travels, in steps
- [x] Discover has no end
- [x] How your video did, with a plain reason when it slowed down
- [ ] Topics in search

## Stage 5: Reach and comfort

- [x] Promote, free: a maker sends a video further, a reviewer looks first, it is always marked, and every number is counted. Phone
- [ ] Promote shows only what is real: its page has prices, a balance, Pay, an audience and a link, and nothing uses them
- [ ] Paid Promote. Only once Orbit has about 10,000 views a day, or it would sell what it can't give. Pay for views that happened, and the rest back
- [ ] Orbit links that open the video, or a simple page without the app
- [ ] Lighter versions of videos for slow networks

## Stage 6: Live

How it all fits together is in [LIVE.md](LIVE.md).

1. **Solid ground**. Phone
   - [x] Live tables and their rules are in this repository
   - [x] Names, HOST badges and counts are written by the server, so nobody can speak as anyone else
   - [x] Followers-only lives, blocks, bans and slow mode are enforced by the server
   - [x] Counts start from zero, and hosts cannot spark themselves
   - [x] Viewers are told when a live ends
   - [x] Dead lives closed by the server, two to three minutes after the host was last heard
   - [x] Updates pushed instead of polled: about 2 requests a minute for each viewer instead of about 118
   - [x] Removing or blocking someone disconnects them on the streaming service, whatever app they use
   - [x] The number watching comes from the streaming service, not from the host's phone
2. **Safety**. Phone
   - [x] Report a live, a comment or a person from the room, on the review screen. A live that is still on comes first
   - [x] Block from the room
   - [x] Up to 30 moderators, and a record of who did what
   - [x] Blocked words, with comments held for the host and moderators. Tricks with spelling are caught
   - [x] Timed mutes, comments off, slow mode during a live, letting someone back in
   - [x] Lives for followers, friends or adults only
3. **Hosting**. Phone
   - [x] Setup that is remembered, with cover, rules, moderators, comments, and what is still missing
   - [x] Questions kept by the server in every live, checked like comments, with a prepared first one
   - [x] A prepared poll, and "what to do next"
   - [x] Going back into a live after Orbit stopped
   - [x] What the live came to, for the host and for viewers
   - [x] Invited guests, four layouts, four guests, and a look at yourself before going on stage
   - [ ] Eight guests, after half an hour with eight on a low-cost phone
4. **Viewers**. Phone
   - [x] Place in line, and repeated questions become votes
   - [x] Quiet feedback: the host sees how many and never who
   - [x] Full, clean, a small window over other apps, or listening with the phone locked
   - [x] Lighter data, whose comments you see, and how large they are
5. **Bringing people in**
   - [x] Follower alerts, and lives as pictures
   - [x] Planned lives under Starting soon, with reminders
   - [x] The next live follows who you follow and your Discover choices, and says why
   - [x] Watching with friends: a chat only they can read, gone when the live ends
   - [x] A lasting link for each host, by message or in other apps, that opens Orbit
   - [x] Search in the live list
   - [ ] Inviting friends, one moving preview in the list
6. **Replays**: only when the host turns it on, chapters by question, catch up, send me the answer
7. Later: live captions, once a speech service is chosen and priced

**Left out on purpose:** paid rankings, guardian contests, masked comments.

## Decided

- `orbit.me` is the first reviewer
- One video in ten at most is promoted, never the first, and people under 18 aren't shown any
- OneDevs, the prototype that shared this database, is removed. Its logins stay, because Orbit uses the same ones
- Streaming stays on LiveKit's free plan. That is about 50 GB of video a month, 100 people connected at once and 60 minutes of recording, so replays wait until there is a budget

## Waiting on a decision

- How long replays are kept (30 days suggested)
