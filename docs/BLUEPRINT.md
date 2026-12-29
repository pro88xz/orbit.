# The Orbit blueprint

`BRAND.md` says how Orbit should feel. This says how it is built: every size, every button, every movement, and what happens on a small phone, a folded phone, a tablet and a bad connection. The numbers live in code in `Blueprint.kt` and `Design.kt`. `BlueprintTest` fails when a screen stops following them, and `ScreenSizesTest` draws the real screens at five sizes and measures every button on them.

**Before you add a number, look here. If the design needs one that isn't here, change the blueprint first, then the screen.**

## Why it exists

This was counted in the app on 28 December 2026, before the blueprint and after it. Files that draw pictures instead of screens are left out.

| | Before | Now |
|---|---|---|
| Corner sizes typed by hand | 15 | 0. Three sizes and a pill |
| Text sizes typed by hand | 19 | 0. Eight sizes, and four for big numbers |
| Weights | 6 | 4 |
| See-through steps of Bone and Void | 71 | 11, and two the camera was measured with |
| Tap area of Follow in the feed | 20 × 20 | 44 × 44 |
| Screens that knew about tablets or folds | 0 | The frame around all of them |
| Movements between screens | 0 | 3 |

**Not finished:** LIVE, the age and rules pages, Nearby and the choices for Discover keep their own sizes for now, because other branches were working on them. Heights and gaps inside older screens, mostly Settings and the editor, are still typed by hand. They look the same as before. Move them when you work on those screens.

## One idea: the machine

Create and the shutter are one part, made in two sizes. A ring, a gap, a disc, and a satellite at −38°.

| Part | Scale | Ring | What the satellite does |
|---|---|---|---|
| Create, in the bar | 1 | 43 | Waits |
| Shutter, in the camera | 2 | 86 | Comes out when you film and goes round. Once round is the whole length. Before that the ring is plain Bone, for a video as for a photo |

![The machine](blueprint/machine.webp)

Stroke, gap, disc and satellite all scale together. Never draw one by hand: `CreateNavItem`, `ShutterRing`. Follow was one of them until December 2026. A ring with a dot didn't say what it does, so it is a button with its word now.

The satellite is also the mark under the tab you are on. It travels to the tab you choose and draws out like a comet on the way (`OrbitTabs`).

## A profile

![Two profiles](blueprint/profile.webp)

1. **The photo** is the first thing people see. It is 112, on the cover, with a line of page of 4 around it. Nothing goes round it: marks and videos used to, and they looked like something loading and hid the face.
2. **The cover** is two wide to one high and fades into the page. Without one the photo starts higher, so nobody's page opens on an empty space.
3. **A new photo or cover shows at once**, with Saving under the name until the server has it. Without a connection it waits on this phone and goes up later (`ProfilePictures`). Never take a picture away while another loads.
4. **The numbers** are read as phrases on one line, not put in boxes.
5. **The dock** is one piece. On somebody else's profile Follow is in the middle, under either thumb: Signal with its word until you follow, then an outline that says Following, Friends or Requested. On a narrow phone, or with large text, Message and Share keep only their icons.
6. **The mosaic.** Pinned videos first. One lead video, four times the size, with small ones beside it, then two plain rows, then a lead from the other side.

<<<<<<< /tmp/claude-0/s/119771341786/scratchpad/mf/o
Publishing is Create, in the bar. There is no Publish button on a profile.
=======
1. **The print.** Around the photo is one mark for each video. The newest is at −38° and the older ones follow in order. A longer mark was watched more. Marks from the last seven days are lit. The ring has 24 places, then 48, then 72, so somebody's first video already shows and the ring gets finer as they post. Hold it to be told what it is.
2. **The orbit.** Up to five of their videos go round the photo: the ones they pinned, then the most watched. The far side is smaller and passes behind, the near side passes in front. Flick it to turn it. Tap a video to play it. It turns a little as the page scrolls.
3. **The empty place.** On your own profile one place in the orbit is empty and Signal. It is where your next video goes. Publish lives there, and there is no Publish button beside Edit and Share.
4. **The cover** is the sky behind all of it, two wide to one high, and fades into the page. Without one the sky is a chart of faint orbits.
5. **The numbers** are read as phrases on one line, not put in boxes.
6. **The dock** is one piece. On somebody else's profile Follow is in the middle, under either thumb: Signal with its word until you follow, then an outline that says Following, Friends or Requested. On a narrow phone, or with large text, Message and Share keep only their icons.
7. **The mosaic.** One lead video, four times the size, with small ones beside it, then two plain rows, then a lead from the other side.
>>>>>>> /tmp/claude-0/s/119771341786/scratchpad/mf/t

Your own page and other people's use the same `ProfileHead`. Never build a second one.

## Promote

A video goes out into the world, so the page is a map of it. The video is in the middle, and **every dot is one person** who came to Discover in the last seven days.

1. **The ring** is how far it goes. Pull the satellite, at the usual −38°, outwards to go from the maker's country to everywhere. The view draws back as it does. Two tabs under it do the same.
2. **A dot is lit** when the chosen days and distance reach that person. Past 300 people a dot stands for more than one, and the page says how many. The same people keep the same places, so nothing jumps while the days change.
3. **One number** says it in figures: `OrbitText.reach`, 80. It keeps its size when letters are set large and gives way when it gets long. On a poster it is `OrbitText.poster`, 56.
4. **Two dials**: the days, on a ruler of seven, and what the video asks people for.
5. **Afterwards** the same map shows the people it reached.

| Part | Size (`OrbitMap`) |
|---|---|
| The map | 200 to 380, whatever the words leave. 150 on a very short screen |
| A person | 9, down to two fifths of it in a crowd |
| The satellite you pull | 24 |
| The ring, in halves of the video | 3.2 for the country, 6 for everywhere, 4.4 when the country isn't known |
| The card on a profile | 132 high |

A phone on its side has the map at the left and everything else at the right. The page takes its colours from the video: the glow has a brightness of 35% and the rest 13%, which is the most that keeps small words at 4.5:1 on any video. `PromoteTest` measures it on every hue.

A launched video has reached somebody once it has **played** for two seconds. In Discover the first is fifth at the earliest, the next is ten further on, and it is never the one right after the video on screen (`LaunchMix`). How many there may be is decided on the server.

## Colour on buttons

What a button is for decides its colour. Nobody picks one. `buttonPaint` is the only place it is decided.

| Role | For | Dark | Light |
|---|---|---|---|
| `Signal` | Publish, record, go live, sign in. One on a screen | Void on Signal, 17.2:1 | Void on Signal, with a soft shadow |
| `Solid` | The main thing where nothing goes out into the world | Void on Bone, 17.1:1 | Bone on Void, 17.1:1 |
| `Quiet` | Something else you can do | Bone on 10%, 13.9:1 | Void on 10%, 13.8:1 |
| `Outline` | Already done, or the lesser of two | Bone, edge 24% | Void, edge 24% |
| `Danger` | Can't be undone | Void on Clay, 5.3:1 | Void on Clay, 5.3:1 |
| `Plain` | The way out | Bone | Void |

Switched off, every role is the same quiet shape, so none of them looks like the one to press.

What the measuring found, and what follows from it:

- Signal on Bone is **1.0:1**. A Signal shape on a light page can only be seen by its shadow, and Signal is never a line, a dot or a word on Bone.
- Clay words on Bone are 3.2:1 and Signal Dark ones 2.8:1. Both need 4.5. On light they are laid over Void (`colors.clay`, `colors.signalText`), which keeps the colour and passes. **Use those, not `OrbitClay`, for words on a page that follows the theme.**
- The phone's own clock and buttons are drawn over Orbit, and only `OrbitState.barShades` says whether they are light or dark. A screen that is Void whatever the theme has to be known there, or the back button vanishes on it. Add it to `SystemBarsTest`, which draws every screen and looks.
- Muted on light is 62%, not 55%, which was 4.2:1.
- A Bone icon over a white video needs 55% Void behind it to reach 3:1. 45% gave 2.7.

![Buttons in both themes](blueprint/buttons.webp)

## Sizes

Everything sits on a grid of 4.

| Button | Seen | Side | Icon | Words |
|---|---|---|---|---|
| `Large` | 52 | 24 | 20 | 16 Bold |
| `Medium` | 44 | 20 | 20 | 15 SemiBold |
| `Small` | 36 | 16 | 16 | 13 SemiBold |

What takes the tap is at least 48, however small the part you see. Inside a comment or beside a photo in the feed it may be 44. A hashtag or a name inside a caption is as tall as its line.

| Part | Size |
|---|---|
| Top bar | 56. A back arrow, a title at the left, and actions at the right: `OrbitTopBar` on every page |
| Tab | 48, satellite 4 |
| Field | 48, grows with the words |
| Photo of a person | 28 in an answer, 36 in a bar, 44 in a list, 56 in messages, 112 on a profile |
| Icon | 16, 20, 24, and 28 in the feed's column |
| An action in the feed's column | 56 × 56 |
| Buttons beside the shutter | 52 |

**Widest:** a button 400, words 560, a sheet 640. Past that they only get harder to use.

**Words** (`OrbitText`): display 28/32, title 22/28, section 18/24, name 16/20, body 15/20, label 13/16, meta 12/16, micro 11/16. Three are only for one large number: poster 56, reach 80 and countdown 96. The second number is the line and is part of the role. Weights are Normal, Medium, SemiBold and Bold. The gap between letters is 0 or less: Google's own +0.5 is switched off in `Themed`.

**See-through** (`OrbitAlpha`): ink on the page is wash 6, fill 10, line 14, edge 24, off 40, muted 60, soft 80. Void over a picture is shade 24, control 55, panel 72, cover 88.

**The top line of Home** (`HomeHeader`). One word, LIVE while somebody is, and search. The word is the name of the page, so it has the size of a title (22) and stands on the page's margin, over the names on the video. It gets smaller only when the longest of the three feeds wouldn't fit, and LIVE is always counted, so it never changes size from one feed to the next. The bar at the side carries the wordmark on wide screens. On phones it isn't on Home.

**Its menu** (`FeedMenuLayer`) is one panel with the word in it. It starts as large as the word and opens to its full size, so nothing new appears beside the word: the word opens. Its pictures stand under the word's first letter. Lines are 48. A tap opens it. Press, slide to a line and let go is one movement, so it costs no more than three words side by side. It is solid, because words can lie behind it. It lies over all of Home, so a touch beside it closes it and doesn't reach the video. Back and the word close it too.

**Follow in the feed** (`FollowPlus`) is a Signal disc of 20 on Void of 24, under the photo. It is there only while there is somebody to follow, and goes when you do, with Undo in the notice. It never turns into a check: a mark on every video of everybody you follow says nothing. Its place stays, so the photo doesn't move. It waits until your list has loaded. Unfollowing is on the profile, where Follow stays and changes. In a live it is the same plus beside the host's name, 28 across.

**The words on a video** stand close: each takes one line of room and 44 of the finger's (`closeSet`). Waiting for the network is a short Bone light that breathes in the middle, never one that starts at the left like progress.

**Over a video** (`Shade`, `overVideoShadow`, `OverVideoIcon`). Nothing with words in it is see-through there, because the shadow behind a letter would show in the letter. Words and icons carry one soft shadow. Behind them the video is darkened by what it needs and no more, measured on its own picture: next to nothing on a dark one, half on a white one. The shade belongs to the page, so it moves with the video, and it falls away slowly at both ends so no edge shows.

**The edges of the phone** (`clearOfEdges`, `AnswerArea`). A page asks for room for the clock, the phone's buttons and the keyboard itself, because not every page opens inside `OrbitShell`. A question, its field and its button stay together above the keyboard. The words and buttons on a video do the same where Orbit's own bar isn't under them. `EdgesTest` opens every page with a clock, buttons and a keyboard, and `KeyboardOnDeviceTest` does it with a real one. Add new pages there.

## Movement

| What | How long | How |
|---|---|---|
| A press | 120 | Shrinks to 0.98. A large surface never does |
| A part changing | 180 | |
| Between tabs | 180 | Fades through. They are beside each other |
| Opening a screen | 320 | Comes from the right, and the one under it moves a quarter as far. The back gesture carries it |
| A job of its own: film, live | 320 | Comes up from the bar and goes back down |
| Comments | A spring that doesn't bounce | See below |

**Comments and the video are moved by one number**, `CommentStage.open`. The finger, the back gesture and the closing movement all change that number and nothing else does. The video is drawn smaller and never laid out smaller, and the bar stays where it is underneath. Lay either of them out again and the jump comes back.

Somebody who asked for less movement gets a short fade everywhere. A phone with little memory leaves the lower screen still.

## The feed

- A player belongs to a video, not to a page number, and is never taken from a page that can still be seen (`SlotPlan`).
- A page only gets a player once that player holds the page's own video.
- Until the video has drawn, its own first picture stands in front of it (`Stills`). Never black, and never the last video.
- Nothing that follows the finger is read while composing. Read it in `snapshotFlow`, `derivedStateOf`, a layer or a drawing.
- The seek bar and captions are built when a page has come to rest, not during the swipe.

`FeedScrollOnDeviceTest` swipes through six solid colours and reads the screen the whole way.

## A bad connection, or none

| | |
|---|---|
| Nothing at all | Every screen comes up as it was last time. Videos that are all here play, and they come first in the feed |
| Weak | The video on screen gets the connection to itself. The next two openings follow. Orbit asks for news four times less often |
| Mobile data | Openings of the next three. Never whole videos nobody asked for |
| Wi-Fi | The next five are kept whole. Those are the ones that play later without a signal |
| It comes back | Whatever stopped carries on from where it was, by itself |

- What is only **shown** may come from the phone: `SupabaseApi.shown`. What is **compared and sent back**, such as likes, follows and privacy, never may. Old news there would undo what somebody chose since. `OfflineTest` checks the list.
- Failing is not the same as having none. Throw, or return null. Never return an empty list.
- Likes and saves made without a signal are sent later (`Pending`).
- Everything kept belongs to one account and goes when they sign out.
- Photos and stills are in the app's own storage, not the cache. The system empties the cache on a full phone, which is the phone that needs it most.

## Every screen people own

The window decides, not the device. On a split screen a tablet can be as narrow as a phone. Read `orbitWindow`.

| Window | Navigation | Inbox | Comments | Videos in a row |
|---|---|---|---|---|
| Under 600 wide | Bar | One pane | Over the video | 3 |
| 600 to 839, or a phone on its side | Side, icons over names | One pane | Over, or beside on a phone on its side | 3 to 5 |
| 840 and up | Side | Two panes, drag the line between | Beside the video | 5 to 7 |
| 1200 and up | Side, names beside icons | Two panes | Beside | Up to 8 |
| Held like a book | Side | The hinge parts the panes | Beside | |
| Half folded on a table | | | On the lower half | Video on the upper half |

An upright video keeps its shape on a wide screen, with the actions beside it. Stretching it to fill would cut most of it away.

Cheap phones (`PhoneTier.Entry`: under about 3 GB) get two players instead of three, a smaller buffer, and stiller transitions. Nothing is missing.

## Google's adaptive quality tiers

From Google's list as it read in December 2026. From April 2027 an app has to meet Tier 3 on foldables to be updated on Google Play. **Built** means it is in the code. Only what is marked *tested* has been checked by a test or on an emulator. **The rest still needs a real foldable, tablet or keyboard.**

| Tier 3, ready | |
|---|---|
| Config_Changes, Config_Combinations | Built. Rotating, folding and resizing never restart Orbit. Sizes *tested* |
| Multi-Window_Functionality | Built |
| Multi-Resume | Built. The feed plays on while another window is in front |
| Camera_Preview | The camera screen fills any window. Needs checking on a foldable |
| Media_Projection | Unchanged in Live |
| Keyboard_Input, Mouse_Trackpad_Basic, Stylus_Basic | Built |
| Stylus_Text_Input | Comes with Android's own fields |

| Tier 2, optimized | |
|---|---|
| Responsive_adaptive_layouts, UI_Secondary_Elements | Built, sizes *tested* |
| Touch_Targets | Built, *tested* on home, profiles, Inbox, chat and comments |
| Drawable_Focus, Hover_States | Built, once, in `OrbitIndication` |
| Keyboard_Navigation, Keyboard_Shortcuts, Keyboard_Media_Playback, Keyboard_Send, Keyboard_Exit | Built. Android's own shortcut list shows them |
| Context_Menus | Built. The other mouse button opens what holding opens |
| Content_Zoom | Built for videos: two fingers, or Ctrl and the wheel |

| Tier 1, differentiated | |
|---|---|
| Scrollbar_Display, Hover_Parity, Desktop_Menus | Built |
| UI_Config | Inbox panes can be resized. Grid or list is not a choice yet |
| Request_Fullscreen_Mode | Built, from the video's menu or F11 |
| Multitasking_PiP, Foldables_PiP | Built, with last, play and next on the small window |
| Multi-Instance | Built |
| Foldables_Postures | Built for the feed, comments and Inbox. Not for the camera |
| Stylus_Drag_Drop | A video dropped on Orbit opens in the editor. Dragging out is not built |
| Camera_Switcher, Audio_Switcher | Not built |
| Audio_Background_Playback, Stylus_Draw_Write, Stylus_Enhanced, cars, TV, headsets, games, widgets | Not what Orbit is for |
