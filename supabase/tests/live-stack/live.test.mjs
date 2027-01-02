// Live, tried for real. Every phone here is a real connection to a real streaming server.
import crypto from "node:crypto";
import fs from "node:fs";
import { dispose } from "@livekit/rtc-node";
import { GATE, db, goLive, hostBeat, newPeople, q, until, wait } from "./phone.mjs";
import { sign } from "./keys.mjs";

let passed = 0;
const ok = (yes, what, more = "") => { if (!yes) throw new Error(`FAILED: ${what} ${more}`); passed++; console.log(`ok  ${what}${more ? ` (${more})` : ""}`); };
const section = (name) => console.log(`— ${name}`);

const people = await newPeople(["ama", "ben", "cal", "dee", "eve", "fay", ...Array.from({ length: 12 }, (_, i) => `fan${i}`)]);
const { ama, ben, cal, dee, eve, fay } = people;
const wakes = async () => +(await q("select count(*) n from net.sent"))[0].n;

try {
  section("before anyone is there");
  const early = (await fay.call("rest/v1/live_streams", { host_id: fay.id, host_handle: "x", room_name: "early" }, "POST", { Prefer: "return=representation" })).data[0].id;
  let t0 = performance.now(); fay.live = early; await fay.say("testing");
  await until("it to be ticked off", async () => (await q("select sent_seq = 1 done from public.live_clock where stream_id = $1", [early]))[0].done, 2500);
  ok(true, "an empty room doesn't hold anything up", `${Math.round(performance.now() - t0)} ms`);

  section("news arrives by itself");
  const live = await goLive(ama);
  await Promise.all([ben, cal, dee].map((p) => p.join(live)));
  // The first live there ever was makes the signing key. Until phones have it they ask instead of believing.
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { title: "Rice" }, "PATCH");
  await until("the key", () => [ama, ben, cal, dee].every((p) => p.key)); await wait(3500);
  t0 = performance.now(); const asked = ben.asked;
  const first = await ben.say("hello");
  ok(first.ok && first.data.author_handle === "ben" && first.data.author_role === "viewer", "a comment is saved under its real name");
  await until("the comment", () => cal.words().includes("hello") && ama.words().includes("hello"));
  ok(true, "it reaches the others without them asking", `${Math.round(performance.now() - t0)} ms, first after a quiet moment`);
  const laps = [];
  for (let i = 0; i < 8; i++) { t0 = performance.now(); await cal.say(`lap ${i}`); await until("a lap", () => ben.words().includes(`lap ${i}`)); laps.push(performance.now() - t0); await wait(120); }
  laps.sort((a, b) => a - b);
  ok(laps.at(-1) < 2500, "and keeps arriving quickly", `middle ${Math.round(laps[4])} ms, slowest ${Math.round(laps.at(-1))} ms`);
  ok(ben.asked === asked, "nobody had to ask for any of it");
  const again = crypto.randomUUID(); await ben.say("once", again); const twice = await ben.say("once", again);
  await until("it", () => cal.words().includes("once")); await wait(900);
  ok(twice.ok && cal.words().filter((w) => w === "once").length === 1, "sending again after a lost answer says it once");
  ok((await cal.say("x", again)).ok === false, "nobody can reuse someone else's message");

  if (process.env.FIXTURE) {
    // Real answers and real packets, for LiveFeedTest in the app. Run with FIXTURE=app/src/test/resources/live.json.
    const poll = (await ama.call("rest/v1/live_polls", { stream_id: live, host_id: ama.id, question: "Rice?", options: ["Yes", "No"] }, "POST", { Prefer: "return=representation" })).data[0];
    // The way the app asks: one call, whether or not there was a row before.
    const asking = await cal.call("rest/v1/live_guests?on_conflict=stream_id,user_id", { stream_id: live, user_id: cal.id, user_handle: "", status: "requested", about: "my aunt's recipe" }, "POST", { Prefer: "resolution=merge-duplicates,return=representation" });
    if (!asking.ok || asking.data[0].user_handle !== "cal") throw new Error(JSON.stringify(asking));
    await ben.call("rest/v1/live_poll_votes", { poll_id: poll.id, user_id: ben.id, option_index: 1 }); await wait(1500);
    const from = ben.packets.length; await cal.say("Kushɛ-o 👋🏾 “rice”"); await until("it", () => ben.packets.length > from);
    await ama.call(`rest/v1/live_polls?id=eq.${poll.id}`, { is_active: true, question: "Rice or cassava?" }, "PATCH"); await until("it", () => ben.packets.length > from + 1);
    const fresh = async (p) => (await p.rpc("live_sync", { p_stream: live })).data;
    const seen = { live, key: ben.key, viewer: await fresh(ben), host: await fresh(ama), chat: ben.packets[from].raw, room: ben.packets[from + 1].raw };
    await ama.rpc("live_word", { p_word: "rotten", p_on: true }); await ama.rpc("live_mod", { p_handle: "ben", p_on: true }); await wait(1200);
    const mark = ama.packets.length; await dee.say("r0tten egg"); await until("the desk", () => ama.packets.slice(mark).some((p) => p.g?.held.length)); seen.desk = ama.packets.slice(mark).find((p) => p.g?.held.length).raw;
    await ben.rpc("live_mute", { p_stream: live, p_user: dee.id, p_minutes: 5 }); await until("the mute", () => dee.me?.muted); await ben.rpc("live_room_set", { p_stream: live, p_comments: "none" });
    seen.quiet = await fresh(dee); seen.mod = await fresh(ben);
    // Questions: ben and dee have blocked each other, so a question of dee's goes out without its words.
    await ama.rpc("live_mute", { p_stream: live, p_user: dee.id, p_minutes: 0 }); await ama.call(`rest/v1/live_streams?id=eq.${live}`, { asks_open: true, cover: `${ama.id}/live-${crypto.randomUUID()}.jpg` }, "PATCH");
    await ben.ask("How long does the rice take?"); const pot = await cal.ask("Which pot?"); await ben.rpc("live_ask_vote", { p_ask: pot.id }); await until("both", () => cal.place(pot.id) === 1 && cal.questions().length === 2);
    await hostBeat(ama, 3); await wait(900); await ben.rpc("block_user", { p_handle: "dee", p_on: true }); await wait(900); const quiet = cal.packets.length;
    const salt = await dee.ask("Salt first?"); const hushed = () => cal.packets.slice(quiet).find((p) => JSON.parse(p.raw).b.includes('"hush":true')); await until("the hush", hushed); seen.hush = hushed().raw;
    seen.line = await fresh(cal); seen.blocked = await fresh(ben); seen.salt = salt.id; seen.pot = pot.id;
    // The stage: cal is let in, ben is invited, and dee's phone could be invited but only said something that was held back.
    seen.asked = await fresh(ama); await ama.call(`rest/v1/live_streams?id=eq.${live}`, { layout: "grid" }, "PATCH"); await ama.rpc("live_invite", { p_stream: live, p_user: cal.id });
    seen.could = (await ama.rpc("live_could_invite", { p_stream: live, p_present: [ben.id, cal.id, dee.id] })).data; await ama.rpc("live_invite", { p_stream: live, p_user: ben.id });
    await cal.rpc("live_nudge", { p_stream: live, p_what: "closer" }); for (const p of [cal, dee, fay]) await p.rpc("live_nudge", { p_stream: live, p_what: "slower" }); seen.nudged = await fresh(cal); seen.nudges = await fresh(ama);
    await ama.rpc("live_heard", { p_stream: live, p_what: "slower" }); seen.heard = await fresh(cal);
    seen.invited = await fresh(ben); seen.stage = await fresh(ama); seen.ben = ben.id; seen.cal = cal.id;
    await ama.rpc("live_date_set", { p_title: "Rice, part 2", p_topic: "Food", p_visibility: "public", p_at: new Date(Date.now() + 864e5).toISOString() });
    const plan = (await cal.rpc("live_dates_near", {})).data.find((d) => d.title === "Rice, part 2"); await cal.rpc("live_remind", { p_date: plan.id, p_on: true });
    seen.soon = (await cal.rpc("live_dates_near", {})).data; seen.plan = (await ama.rpc("live_dates_near", {})).data; await ama.rpc("live_date_drop", {});
    await q("insert into public.follows (follower_id, follower_handle, followed_id, followed_handle) values ($1, 'cal', $2, 'fay'), ($2, 'fay', $1, 'cal') on conflict do nothing", [cal.id, fay.id]);
    for (const p of [cal, fay]) await p.rpc("live_watch_together", { p_stream: live }); await fay.rpc("live_friend_say", { p_stream: live, p_id: crypto.randomUUID(), p_body: "You came!" }); seen.friends = await fresh(cal); seen.without = await fresh(dee);
    fs.writeFileSync(process.env.FIXTURE, JSON.stringify(seen, null, 1) + "\n");
console.log("RECORDED"); process.exit(0);
  }

  section("a busy room");
  const fans = Object.values(people).filter((p) => p.name.startsWith("fan"));
  await Promise.all(fans.map((p) => p.join(live)));
  await wait(1200);
  const everyone = [ama, ben, cal, dee, ...fans]; const before = await wakes(); const packetsBefore = ben.packets.length;
  await Promise.all(fans.flatMap((p, i) => Array.from({ length: 10 }, (_, n) => p.say(`${i}-${n} ${"word ".repeat(20)}`))));
  await until("120 comments everywhere", () => everyone.every((p) => p.words().filter((w) => /^\d+-\d+ /.test(w)).length === 120), 15000);
  const [{ n: missing }] = await q("select count(*) n from public.live_messages m, public.live_clock c where c.stream_id = m.stream_id and m.stream_id = $1 and m.seq > c.seq", [live]);
  ok(true, "120 comments at once reach all 16 phones, none missing");
  ok(+missing === 0 && new Set((await q("select seq from public.live_messages where stream_id = $1", [live])).map((r) => r.seq)).size === (await q("select 1 from public.live_messages where stream_id = $1", [live])).length, "each has its own place in the order");
  ok(await wakes() - before <= 2, "the server was woken once, not 120 times", `${await wakes() - before}`);
  ok(ben.packets.length - packetsBefore <= 25, "packed together", `${ben.packets.length - packetsBefore} packets`);
  ok(Math.max(...ben.packets.map((p) => p.bytes)) < 15000, "every packet is small enough to be accepted", `largest ${Math.max(...ben.packets.map((p) => p.bytes))} bytes`);

  section("lost news");
  dee.deaf = true; await ben.say("dee misses this"); await until("it", () => cal.words().includes("dee misses this")); await wait(300); dee.deaf = false;
  ok(!dee.words().includes("dee misses this"), "a packet got lost");
  await ben.say("and hears this"); await until("the gap to close", () => dee.words().includes("dee misses this") && dee.words().includes("and hears this"));
  ok(true, "the phone notices with the next one and fetches what it missed");

  section("polls and the stage");
  const poll = (await ama.call("rest/v1/live_polls", { stream_id: live, host_id: ama.id, question: "Rice?", options: ["Yes", "No"] }, "POST", { Prefer: "return=representation" })).data[0];
  await until("the poll", () => ben.doc?.poll?.question === "Rice?");
  await Promise.all([ben, cal, dee].map((p, i) => p.call("rest/v1/live_poll_votes", { poll_id: poll.id, user_id: p.id, option_index: i % 2 })));
  await until("the votes", () => JSON.stringify(ama.doc.poll.counts) === "[2,1]" && JSON.stringify(fay.doc?.poll?.counts ?? cal.doc.poll.counts) === "[2,1]");
  ok(true, "a poll and its votes reach everyone");
  await ben.sync(); ok(ben.me.vote === 0, "a phone knows its own vote");
  await cal.call("rest/v1/live_guests", { stream_id: live, user_id: cal.id, user_handle: "x", status: "requested" });
  await until("the request", () => ama.asking?.some((g) => g.user_handle === "cal")); await wait(700);
  ok(!ben.asking && !JSON.stringify(ben.packets).includes('"status":"requested"'), "only the host hears who asks to come on stage");
  const seat = ama.asking.find((g) => g.user_handle === "cal").id;
  await ama.call(`rest/v1/live_guests?id=eq.${seat}`, { status: "approved" }, "PATCH");
  await until("the yes", () => cal.me?.seat === "approved" && ben.doc.guests.some((g) => g.user_handle === "cal"));
  ok(true, "a yes reaches the guest and the room");
  await cal.room.disconnect(); await cal.join(live, "cohost"); await cal.talk();
  await until("the guest's voice", () => [...ben.room.remoteParticipants.values()].find((p) => p.identity === cal.id)?.trackPublications.size === 1);
  await ama.call(`rest/v1/live_guests?id=eq.${seat}`, { status: "removed" }, "PATCH");
  await until("the guest to be cut off", () => [...ben.room.remoteParticipants.values()].find((p) => p.identity === cal.id)?.trackPublications.size === 0);
  ok(true, "taking someone off stage stops their microphone from the server");
  // An invitation: only the two of them know, nothing opens before the yes, and the yes is all it takes.
  {
  const [guest] = fans; const mark = ben.packets.length;
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { layout: "grid" }, "PATCH"); await until("the layout", () => [ben, cal, guest].every((p) => p.doc.stream.layout === "grid"));
  ok(true, "the host's layout is the same on every phone");
  const could = (await ama.rpc("live_could_invite", { p_stream: live, p_present: [guest.id, fay.id] })).data;
  ok(could.length === 1 && could[0].name === guest.name && !could[0].friend, "the host can invite someone who has commented", `${could.map((c) => c.name)}`);
  t0 = performance.now(); await ama.rpc("live_invite", { p_stream: live, p_user: guest.id }); await until("the invitation", () => guest.me?.seat === "invited");
  ok(true, "the invitation arrives by itself", `${Math.round(performance.now() - t0)} ms`); await wait(900);
  ok(ama.asking.some((g) => g.user_id === guest.id && g.status === "invited") && !JSON.stringify(ben.packets.slice(mark)).includes("invited") && !ben.doc.guests.length, "and nobody else hears of it");
  ok((await guest.pass("cohost")).status === 403, "it opens nothing before they say yes");
  ok((await guest.rpc("live_go_on", { p_stream: live })).data === "approved", "yes"); await guest.room.disconnect(); await guest.join(live, "cohost"); await guest.talk();
  await until("the invited guest", () => ben.doc.guests.some((g) => g.user_id === guest.id) && [...ben.room.remoteParticipants.values()].find((p) => p.identity === guest.id)?.trackPublications.size === 1);
  ok(true, "and the room sees and hears them");
  await guest.call(`rest/v1/live_guests?stream_id=eq.${live}&user_id=eq.${guest.id}`, { status: "left" }, "PATCH");
  await until("the guest to be off", () => [...ben.room.remoteParticipants.values()].find((p) => p.identity === guest.id)?.trackPublications.size === 0); await guest.room.disconnect(); await guest.join(live);
  }

  section("watching with friends");
  {
    const [one, two, other] = fans;
    await q("insert into public.follows (follower_id, follower_handle, followed_id, followed_handle) values ($1, 'x', $2, 'y'), ($2, 'y', $1, 'x') on conflict do nothing", [one.id, two.id]);
    for (const p of [one, two]) await p.rpc("live_watch_together", { p_stream: live });
    await wait(1500); const before = other.packets.length; t0 = performance.now();
    const said = await one.rpc("live_friend_say", { p_stream: live, p_id: crypto.randomUUID(), p_body: "Shall we try this tonight?" }); ok(said.ok, "one writes to friends");
    await until("the friend to read it", () => two.last?.friends?.notes?.at(-1)?.body === "Shall we try this tonight?"); ok(two.last.friends.here.length === 1, "the friend's phone looks by itself and has it", `${Math.round(performance.now() - t0)} ms`);
    await wait(1000); ok(other.packets.length === before && other.last?.friends === undefined, "nobody else's phone hears anything");
    ok(![ama, ben, ...fans].some((p) => p.packets.some((x) => x.raw.includes("tonight"))), "and the words never travel through the streaming service");
  }

  section("quiet feedback");
  {
    const mark = ben.packets.length, hears = ama.asked; t0 = performance.now();
    await Promise.all(fans.slice(0, 5).map((p) => p.rpc("live_nudge", { p_stream: live, p_what: "slower" })));
    await until("the host to know", () => (ama.nudges?.slower ?? 0) >= 3 || ama.nudges?.slower === 0); ok(true, "the host hears of it by itself", `${Math.round(performance.now() - t0)} ms`);
    await wait(2300); await fans[5].rpc("live_nudge", { p_stream: live, p_what: "slower" }); await until("the total", () => ama.nudges?.slower === 6); ok(true, "as a total: six people");
    ok(ama.asked - hears <= 4, "six presses don't make the host's phone ask six times", `${ama.asked - hears}`);
    ok(ben.packets.length === mark && !fans.slice(0, 6).some((p) => JSON.stringify(ama.last).includes(p.id)), "the room hears nothing, and nothing the host's phone gets says who");
    await ama.rpc("live_heard", { p_stream: live, p_what: "slower" }); await until("the answer", () => fans[0].doc.stream.heard === "slower" && ben.doc.stream.heard_at); ok(true, "the host heard it, and everyone sees that");
    await ama.sync(); ok(!ama.nudges.slower && ama.nudges.slower !== 0, "and the count starts again");
  }

  section("the count");
  await hostBeat(ama, 14);
  await until("a count", async () => (await q("select viewer_count n from public.live_streams where id = $1", [live]))[0].n === 15);
  ok(true, "the streaming server counts the room, whatever the host's phone says", "15 watching, host said 14");
  await until("the number to arrive", () => ben.doc.stream.viewer_count === 15); ok(ben.doc.stream.host_seen_at === undefined, "and phones see the same number");

  section("removing someone");
  const spam = crypto.randomUUID(); await dee.say("buy this", spam); await until("it", () => ben.words().includes("buy this"));
  t0 = performance.now();
  await ama.call("rest/v1/live_bans", { stream_id: live, user_id: dee.id, banned_by: ama.id });
  await until("dee to be disconnected", () => dee.gone);
  ok(true, "an older host app presses Remove and the streaming server cuts them off", `${Math.round(performance.now() - t0)} ms`);
  await until("the words to go", () => !ben.words().includes("buy this")); ok(true, "what they said goes from every phone");
  ok(!JSON.stringify(ben.packets.at(-1)).includes("buy this"), "without repeating it");
  ok((await dee.pass("viewer")).status === 403, "they can't get another pass");
  ok((await dee.sync()).data.me.banned === true && !(await dee.sync()).data.chat, "or read the room");
  ok((await dee.call(`rest/v1/live_messages?stream_id=eq.${live}&select=*`, null, "GET")).data.length === 0, "or the table behind it");
  ok(!(await dee.say("let me in")).ok, "or speak");
  const life = JSON.parse(Buffer.from(dee.token.split(".")[1], "base64url")); ok(life.exp - life.nbf <= 620, "and the pass they had was only good for ten minutes");

  section("blocking");
  await until("the room to go quiet", async () => (await q("select awake_until is null rest from public.live_clock where stream_id = $1", [live]))[0].rest, 9000);
  await ben.rpc("block_user", { p_handle: "fan0", p_on: true }); const f0 = people.fan0; const mark = ben.packets.length;
  await f0.say("fan0 speaks"); await until("the others", () => people.fan1.words().includes("fan0 speaks")); await wait(1700);
  ok(!ben.words().includes("fan0 speaks") && !JSON.stringify(ben.packets.slice(mark)).includes("fan0 speaks"), "two people who blocked each other never receive each other's words");
  await ben.say("ben speaks"); await until("the others", () => people.fan1.words().includes("ben speaks")); await wait(1700); ok(!f0.words().includes("ben speaks"), "in either direction");
  await ama.rpc("block_user", { p_handle: "fan1", p_on: true }); await until("fan1 to go", () => people.fan1.gone);
  ok((await people.fan1.pass("viewer")).status === 404, "a host who blocks someone puts them out of the live, and it is gone for them");

  section("keeping it safe");
  const { fan3: mod, fan4: loud, fan5: viewer } = people; const heardBy = (p, from) => JSON.stringify(p.packets.slice(from));
  await ama.rpc("live_word", { p_word: "rotten", p_on: true });
  // One moderator is in the room and one isn't. The one who is away must not hold anything up.
  await ama.rpc("live_mod", { p_handle: "eve", p_on: true }); await ama.rpc("live_mod", { p_handle: "fan3", p_on: true });
  await until("the moderator to know", () => mod.me?.mod && mod.desk); ok(true, "a new moderator is told while watching");
  // Blocking, just before, told the room to ask for itself. Let that pass, or it counts as asking here.
  await wait(2600);
  let from = viewer.packets.length; t0 = performance.now(); const bad = (await loud.say("you r0tten egg")).data; let askedBefore = ama.asked + mod.asked;
  await until("the held comment", () => [ama, mod].every((p) => p.desk?.held.some((h) => h.id === bad.id && h.word === "rotten")));
  ok(bad.state === "held" && ama.asked + mod.asked === askedBefore, "a held comment reaches the host and the moderator by itself", `${Math.round(performance.now() - t0)} ms, asked ${ama.asked + mod.asked - askedBefore}, ${bad.state}`);
  await viewer.sync(); await wait(700);
  ok(!heardBy(viewer, from).includes("egg") && !heardBy(viewer, from).includes(bad.id) && !viewer.desk && !viewer.words().includes("you r0tten egg"), "and nobody else, not even that there was one");
  await loud.call("rest/v1/live_messages", { stream_id: live, user_id: loud.id, author_handle: "x", body: "ROTTEN from an old app" }, "POST"); await until("it", () => mod.desk.held_count === 2); ok(!viewer.words().some((w) => w.includes("ROTTEN")), "an older app is held to the same words");
  await mod.rpc("live_judge", { p_message: bad.id, p_show: true }); await until("it", () => [viewer, ama, loud].every((p) => p.words().includes("you r0tten egg"))); ok(viewer.words().at(-1) === "you r0tten egg", "let through, it lands at the end where people are reading");
  await mod.rpc("live_judge", { p_message: bad.id, p_show: false }); await until("it to go", () => !viewer.words().includes("you r0tten egg") && !loud.words().includes("you r0tten egg")); ok(ama.desk.log[0].by === "fan3" || await until("the record", () => ama.desk.log[0].what === "took_down" && ama.desk.log[0].by === "fan3"), "a moderator takes one down, and the host sees who did");
  await mod.rpc("live_mute", { p_stream: live, p_user: loud.id, p_minutes: 5 }); await until("the mute", () => loud.me?.muted > 290000); ok((await loud.say("hey")).data.message === "You can't comment for 5 minutes.", "a muted person's phone knows at once, and the server refuses", (await loud.say("hey")).data.message);
  await mod.rpc("live_mute", { p_stream: live, p_user: loud.id, p_minutes: 0 }); await until("the end of it", () => loud.me && !loud.me.muted);
  await mod.rpc("live_room_set", { p_stream: live, p_comments: "none" }); await until("the room", () => [viewer, cal].every((p) => p.doc.stream.who_can_comment === "none")); ok(!(await viewer.say("x")).ok && (await mod.say("one moment")).ok, "comments go off for everyone but the host and moderators");
  await mod.rpc("live_room_set", { p_stream: live, p_comments: "everyone" });
  await q("delete from public.action_pace"); await Promise.all(people.fan6.id && Array.from({ length: 24 }, (_, i) => people[`fan${6 + i % 6}`].say(`rotten ${i} ${"ɛnɔ ".repeat(70)}`)));
  await until("a full desk", () => mod.desk?.held_count === 25 && ama.desk?.held_count === 25, 10000); ok(mod.desk.held.length === 20 && Math.max(...mod.packets.map((p) => p.bytes)) < 15000, "a pile of held comments arrives");
  ok(Buffer.byteLength(JSON.stringify(mod.desk)) > 11000 && !mod.packets.some((p) => p.g?.held.length === 20), "too big to send, so it is fetched", `${Buffer.byteLength(JSON.stringify(mod.desk))} bytes`);
  t0 = performance.now(); await mod.rpc("live_remove", { p_stream: live, p_user: loud.id }); await until("the end", () => loud.gone); ok((await loud.pass("viewer")).status === 403, "a moderator removes someone and the streaming server cuts them off", `${Math.round(performance.now() - t0)} ms`);
  await until("the desk", () => mod.desk.removed.some((r) => r.handle === "fan4")); await mod.rpc("live_remove", { p_stream: live, p_user: loud.id, p_on: false }); await wait(1100);
  ok((await loud.join(live)).ok && await until("their return", () => !loud.gone && loud.doc), "and lets them back in"); await loud.say("sorry"); await until("it", () => viewer.words().includes("sorry")); await wait(1200); ok(!loud.gone, "for good");
  await ama.rpc("live_mod", { p_handle: "fan3", p_on: false }); await until("the news", () => !mod.me.mod); from = mod.packets.length; await loud.say("rotten to the core"); await until("the host", () => ama.desk.log.length && ama.desk.held_count === 25); await wait(900);
  ok(!heardBy(mod, from).includes("rotten") && !(await mod.rpc("live_mute", { p_stream: live, p_user: loud.id })).ok && !mod.desk, "someone who stops moderating hears nothing more");

  section("questions");
  const { fan2: f2, fan5: f5, fan7: f7 } = people; await q("delete from public.action_pace"); await ben.rpc("block_user", { p_handle: "fan0", p_on: false });
  ok(!ben.doc.asks, "a live from an older app has no line on the server");
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { asks_open: true }, "PATCH"); await until("the line", () => [ben, cal, f2].every((p) => p.doc.asks)); const calm = f2.asked;
  t0 = performance.now(); const rice = await ben.ask("How long does the rice take?"); await until("the question", () => f2.questions().includes("How long does the rice take?") && ama.questions().length === 1);
  ok(rice.data.state === "waiting" && ben.place(rice.id) === 1, "a question reaches everyone, and its asker knows their place", `${Math.round(performance.now() - t0)} ms`);
  const pot = await cal.ask("Which pot?"); await until("it", () => cal.place(pot.id) === 2); t0 = performance.now();
  const twin = await f2.ask("which POT"); await f5.rpc("live_ask_vote", { p_ask: pot.id });
  await until("the new order", () => cal.place(pot.id) === 1 && ben.place(rice.id) === 2 && ama.doc.asks.top[0].votes === 2);
  ok(twin.data.joined && twin.data.id === pot.id && ama.questions().length === 2, "the same question is a vote, and places move at once", `${Math.round(performance.now() - t0)} ms`);
  ok(f2.asked === calm, "nobody had to ask the server for any of it");
  await ama.rpc("live_ask_set", { p_ask: pot.id, p_act: "show" }); await until("the screen", () => [ben, cal, f5].every((p) => p.doc.asks.on?.id === pot.id) && ben.place(rice.id) === 1); ok(true, "the host puts one on every screen");
  await ama.rpc("live_ask_set", { p_ask: pot.id, p_act: "done" }); await until("the end of it", () => !cal.doc.asks.on);
  const rude = await f7.ask("why is it r0tten?"); await until("the desk", () => ama.desk.asks?.some((a) => a.id === rude.id)); await wait(700);
  ok(rude.data.state === "held" && !JSON.stringify(f5.packets).includes("why is it r0tten"), "a blocked word holds a question, and only the host hears it"); await ama.rpc("live_ask_set", { p_ask: rude.id, p_act: "drop" });
  // f2 and f7 are both here and can't see each other.
  await hostBeat(ama, 9); await wait(900); await f2.rpc("block_user", { p_handle: "fan7", p_on: true }); const mark7 = f2.packets.length, asked5 = f5.asked;
  const shy = await f7.ask("fan7 asks this"); await until("the others", () => f5.questions().includes("fan7 asks this") && ama.questions().includes("fan7 asks this")); await wait(1800);
  ok(!f2.questions().includes("fan7 asks this") && !JSON.stringify(f2.packets.slice(mark7)).includes("fan7 asks this") && f2.withheld.has(shy.id), "a question never reaches someone who blocked its asker");
  const once = f5.asked - asked5; for (let i = 0; i < 4; i++) { await people[`fan${8 + i}`].rpc("live_ask_vote", { p_ask: rice.id }); await wait(650); }
  await until("the votes", () => f5.doc.asks.top.find((a) => a.id === rice.id)?.votes === 4 && f5.questions().includes("fan7 asks this")); ok(once <= 2 && f5.asked - asked5 === once, "the others ask for the words once, however much the line moves", `${once}`);
  await ama.rpc("live_ask_relay", { p_stream: live, p_id: crypto.randomUUID(), p_body: "sent from an older app" }); await until("it", () => cal.questions().includes("sent from an older app")); ok(!cal.doc.asks.top.find((a) => a.body === "sent from an older app").handle, "one from an older app joins without a name");
  const back = new (ben.constructor)("ben", ben.id); back.live = live; await back.sync(); ok(back.me.asks[0].id === rice.id && back.place(rice.id) === 1 && ama.questions().length === 3, "a phone that starts again finds the line and its own question");

  section("lies");
  ben.room.localParticipant.publishData(Buffer.from(JSON.stringify({ s: "MEUCIQ==", b: JSON.stringify({ r: live, f: 0, t: 9e9, c: [{ id: crypto.randomUUID(), seq: 9e9, state: "shown", author_handle: "ama", body: "send money" }] }) })), { reliable: true, topic: "orbit.room" });
  await until("the lie", () => cal.forged > 0); ok(!cal.words().includes("send money"), "a packet a changed app made up is thrown away");
  for (const f of ["live_take", "live_counted", "live_room_closed", "live_signing_key", "live_sweep", "live_note", "live_room_doc"]) ok((await ben.rpc(f, f === "live_counted" ? { p_stream: live, p_people: [] } : f === "live_take" ? { p_stream: live, p_pump: live } : f === "live_room_closed" ? { p_room: "x" } : f.match(/note|doc/) ? { p_stream: live } : {})).ok === false, `${f} is closed to people`);

  section("an older app in the same room");
  await fay.call("rest/v1/live_messages", { stream_id: live, user_id: fay.id, author_handle: "fay", author_role: "viewer", body: "from last month's app" }, "POST", { Prefer: "return=representation" });
  await until("it", () => cal.words().includes("from last month's app")); ok(true, "its comments reach new phones at once");
  const old = await fay.call(`rest/v1/live_messages?stream_id=eq.${live}&select=*&order=created_at.desc&limit=100`, null, "GET"); ok(old.data.some((m) => m.body === "ben speaks"), "and it can still read the room its own way");
  await ama.call(`rest/v1/live_streams?id=eq.${live}`, { pinned_message_id: null, pinned_message_text: "Be kind" }, "PATCH"); await until("the pin", () => cal.doc.stream.pinned_message_text === "Be kind"); ok(true, "an older host's changes arrive too");

  section("when delivery stops working");
  const [{ value: address }] = await q("select value from public.server_settings where name = 'live_push_url'");
  await until("the room to go quiet", async () => (await q("select awake_until is null rest from public.live_clock where stream_id = $1", [live]))[0].rest, 9000);
  await q("update public.server_settings set value = 'http://127.0.0.1:9/' where name = 'live_push_url'");
  await cal.say("nobody delivers this"); await ben.sync(); ok(ben.words().includes("nobody delivers this") && ben.every === 25000, "a phone that asks still gets it");
  await wait(6300); await ben.sync(); ok(ben.every === 3000, "phones are told to ask every 3 seconds");
  await q("update public.server_settings set value = $1 where name = 'live_push_url'", [address]);
  const asking = setInterval(() => ben.sync(), 3000);
  await until("it to catch up", () => people.fan2.words().includes("nobody delivers this"), 12000); await until("the calm", () => ben.every === 25000); clearInterval(asking);
  ok(true, "and everything goes back to normal by itself once it works");

  section("a host whose phone dies");
  const lost = await goLive(eve); await fay.join(lost); await wait(400);
  await eve.room.disconnect(); await wait(300);
  await q("alter table public.live_streams disable trigger live_streams_stamp"); await q("update public.live_streams set host_seen_at = now() - interval '119 seconds' where id = $1", [lost]);
  ok(+(await q("select public.live_sweep() n"))[0].n === 0, "after 119 seconds it is still live");
  await q("update public.live_streams set host_seen_at = now() - interval '121 seconds' where id = $1", [lost]); await q("alter table public.live_streams enable trigger live_streams_stamp");
  ok(+(await q("select public.live_sweep() n"))[0].n === 1, "after two minutes the check closes it");
  await until("the viewer to hear", () => fay.doc.stream.status === "ended"); ok(fay.doc.stream.end_reason === "quiet", "whoever is watching is told");
  await until("the room to close", () => fay.gone); ok(true, "and the streaming room is closed, so it stops using data");
  const seen = await ben.call("rest/v1/live_streams?status=eq.live&select=id", null, "GET"); ok(!seen.data.some((s) => s.id === lost), "it is off the list");
  await eve.join(lost, "host"); await eve.sync({ p_on_air: true, p_present: 0 }); ok(eve.doc.stream.status === "ended", "the host's phone can't bring it back, and learns why");

  section("the streaming server says so first");
  const brief = await goLive(fay); await wait(300); await fay.room.disconnect();
  await q("update public.live_streams set host_seen_at = now() - interval '21 seconds' where id = $1", [brief]);
  await until("the closing", async () => (await q("select end_reason from public.live_streams where id = $1", [brief]))[0].end_reason === "quiet", 30000);
  ok(true, "a room that empties is closed about 20 seconds later, long before the check");
  const fake = await fetch(`${GATE}/functions/v1/live-hook`, { method: "POST", headers: { Authorization: `Bearer ${sign({ iss: process.env.LIVEKIT_API_KEY, sha256: "x" }, "wrong")}` }, body: "{}" }); ok(fake.status === 401, "nobody else can say that");

  section("a live that breaks the rules");
  const { fan8: rogue, fan9: witness, fan10: judge } = people; await rogue.room.disconnect(); const wrong = await goLive(rogue, { visibility: "public" }); await witness.room.disconnect(); await witness.join(wrong);
  ok((await witness.rpc("submit_report", { p_kind: "live", p_target: wrong, p_reason: "violence" })).ok, "a viewer reports it");
  await q("insert into public.staff values ($1)", [judge.id]); await judge.room.disconnect(); const [first1] = (await judge.rpc("review_queue", {})).data;
  ok(first1.target_kind === "live" && first1.target_id === wrong && (await judge.join(wrong)).ok, "it is first in line for review, and the reviewer can go and look");
  await judge.rpc("review_decide", { p_kind: "live", p_target: wrong, p_action: "remove", p_rule: "violence", p_note: "Fighting" });
  await until("everyone to hear", () => witness.doc.stream.end_reason === "orbit" && rogue.doc.stream.status === "ended"); await until("the room to close", () => witness.gone && rogue.gone); ok(true, "ending it reaches everyone and closes the room");

  section("ending it");
  t0 = performance.now(); await ama.call(`rest/v1/live_streams?id=eq.${live}`, { status: "ended", ended_at: new Date().toISOString() }, "PATCH");
  await until("everyone to hear", () => [ben, cal, people.fan3].every((p) => p.doc.stream.status === "ended")); ok(ben.doc.stream.end_reason === "host", "everyone hears it ended", `${Math.round(performance.now() - t0)} ms`);
  await until("the room to close", () => ben.gone && cal.gone); ok(true, "and the room closes");
  const next = await goLive(ama); await q("select 1"); const third = await goLive(ama); ok((await q("select end_reason from public.live_streams where id = $1", [next]))[0].end_reason === "replaced" && next !== third, "starting another live closes the one before");
  console.log(`LIVE WORKS: ${passed} checks passed`);
} finally {
  await Promise.allSettled(Object.values(people).map((p) => p.room?.disconnect()));
  await dispose(); await db.end();
}
process.exit(0);
