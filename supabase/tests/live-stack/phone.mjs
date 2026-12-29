import crypto from "node:crypto";
import pg from "pg";
import { AudioFrame, AudioSource, LocalAudioTrack, LocalVideoTrack, Room, RoomEvent, TrackPublishOptions, TrackSource, VideoBufferType, VideoFrame, VideoSource } from "@livekit/rtc-node";
import { sign } from "./keys.mjs";

export const { GATE, DB } = process.env;
export const db = new pg.Client(DB); await db.connect();
export const q = async (text, args) => (await db.query(text, args)).rows;
export const wait = (ms) => new Promise((r) => setTimeout(r, ms));
export const until = async (what, test, ms = 8000) => {
  const end = Date.now() + ms;
  for (;;) { const got = await test(); if (got) return got; if (Date.now() > end) throw new Error(`FAILED: waited ${ms} ms for ${what}`); await wait(25); }
};

/** A phone with the new app. It follows the same rules as LiveFeed.kt. */
export class Phone {
  constructor(name, id) { Object.assign(this, { name, id, jwt: sign({ sub: id, role: "authenticated" }), seq: null, rev: null, chat: new Map(), parked: [], packets: [], said: new Map(), withheld: new Set(), unsaid: [], asked: 0, forged: 0, deaf: false, events: [] }); }
  async call(path, body, method = "POST", headers = {}) {
    const r = await fetch(`${GATE}/${path}`, { method, headers: { Authorization: `Bearer ${this.jwt}`, "Content-Type": "application/json", ...headers }, body: body && JSON.stringify(body) });
    const text = await r.text();
    return { status: r.status, ok: r.ok, data: text ? JSON.parse(text) : null };
  }
  rpc(name, args) { return this.call(`rest/v1/rpc/${name}`, args); }
  pass(role) { return this.call("functions/v1/live-token", { stream_id: this.live, role }); }
  async sync(more = {}) {
    this.asked++;
    const r = await this.rpc("live_sync", { p_stream: this.live, p_seq: this.seq, p_rev: this.unsaid.length ? null : this.rev, ...more });
    if (!r.ok) return (this.refused = r.data.message, r);
    const d = r.data; this.me = d.me; this.every = d.every; this.last = d; if (d.nudges) this.nudges = d.nudges;
    if (d.me.banned) return r;
    if (d.key) this.key = d.key;
    if (d.reset) this.chat.clear();
    this.take(d.chat); this.seq = Math.max(this.seq ?? 0, d.seq);
    if (d.room && (this.rev ?? -1) <= d.rev) {
      // Asked for, and still not told: it is from someone they blocked, or who blocked them.
      const told = new Set([d.room.asks?.on, ...(d.room.asks?.top ?? [])].filter(Boolean).map((a) => a.id));
      for (const id of this.unsaid) if (!told.has(id)) this.withheld.add(id);
      this.unsaid = []; this.doc = d.room; this.rev = d.rev; this.mend();
    }
    if (d.asking) this.asking = d.asking;
    this.desk = d.desk ?? null;
    this.unpark();
    return r;
  }
  take(rows) { for (const m of rows) if (m.state !== "removed") this.chat.set(m.id, m); else this.chat.delete(m.id); }
  /** Questions that came without their words are filled in from what this phone already knows, or asked about once. */
  mend() {
    const q = this.doc?.asks; if (!q) return;
    const fill = (a) => { if (!a?.hush) { if (a) this.said.set(a.id, a); return a; } const had = this.said.get(a.id); if (had) return { ...had, votes: a.votes }; if (!this.withheld.has(a.id) && !this.unsaid.includes(a.id)) this.unsaid.push(a.id); return null; };
    q.on = fill(q.on); q.top = q.top.map(fill).filter(Boolean);
    if (this.unsaid.length) { clearTimeout(this.wonder); this.wonder = setTimeout(() => this.sync(), Math.random() * 600); }
  }
  /** 1 is next. */
  place(id) { return (this.doc?.asks?.line.indexOf(id.slice(0, 8)) ?? -1) + 1; }
  questions() { return (this.doc?.asks?.top ?? []).map((a) => a.body); }
  ask(body, id = crypto.randomUUID()) { return this.rpc("live_ask", { p_stream: this.live, p_id: id, p_body: body }).then((r) => ({ ...r, id })); }
  unpark() {
    this.parked.sort((a, b) => a.f - b.f);
    while (this.parked.length && this.parked[0].f <= this.seq) { const p = this.parked.shift(); if (p.t > this.seq) { this.take(p.c); this.seq = p.t; } }
  }
  heard(bytes) {
    const { s, b } = JSON.parse(Buffer.from(bytes).toString());
    // Without the key nothing can be checked, so nothing is believed. Ask instead.
    if (!this.key) { clearTimeout(this.soon); this.soon = setTimeout(() => this.sync(), 200); return; }
    const key = crypto.createPublicKey({ key: Buffer.from(this.key, "base64"), format: "der", type: "spki" });
    if (!crypto.verify("sha256", Buffer.from(b), key, Buffer.from(s, "base64"))) { this.forged++; return; }
    const p = JSON.parse(b);
    if (p.r !== this.live) { this.forged++; return; }
    if (this.deaf) return;
    this.packets.push({ ...p, bytes: bytes.length, at: performance.now(), raw: Buffer.from(bytes).toString() });
    if (p.c) { this.parked.push(p); this.unpark(); if (this.parked.length) setTimeout(() => this.parked.length && this.sync(), 700); }
    if (p.d && p.v > (this.rev ?? -1)) { this.doc = p.d; this.rev = p.v; this.mend(); }
    if (p.g) this.desk = p.g;
    if (p.a) this.asking = p.a;
    if (p.p) setTimeout(() => this.sync(), Math.random() * p.p);
  }
  async join(live, role = "viewer") {
    // Every live has its own clock.
    if (this.live !== live) { Object.assign(this, { live, seq: null, rev: null, doc: null, desk: null, parked: [], unsaid: [] }); this.chat.clear(); }
    await this.sync();
    const t = await this.pass(role);
    if (!t.ok) return t;
    this.token = t.data.token; this.gone = null;
    this.room = new Room();
    this.room.on(RoomEvent.DataReceived, (bytes, from, _kind, topic) => { if (topic === "orbit.room") this.heard(bytes); else this.events.push({ topic, from: from?.identity }); });
    this.room.on(RoomEvent.Disconnected, (why) => { this.gone = why ?? "gone"; });
    await this.room.connect(t.data.url, t.data.token, { autoSubscribe: true, dynacast: false });
    return t;
  }
  say(body, id = crypto.randomUUID()) { return this.rpc("live_say", { p_stream: this.live, p_id: id, p_body: body }); }
  words() { return [...this.chat.values()].sort((a, b) => a.created_at < b.created_at ? -1 : 1).map((m) => m.body); }
  async talk() {
    const source = new AudioSource(48000, 1);
    const track = LocalAudioTrack.createAudioTrack("mic", source);
    const options = new TrackPublishOptions(); options.source = TrackSource.SOURCE_MICROPHONE;
    await this.room.localParticipant.publishTrack(track, options);
    await source.captureFrame(AudioFrame.create(48000, 1, 480));
  }
  /** A moving picture in one colour, so a screen shows who is where. Slow, because software phones have to keep up. In more than one size, like the app's: this server reads a single one with its repair data as something else and hangs up. A busy one has snow in it, which takes a lot of data, until [calm]. */
  async film([r, g, b], busy = false, width = 360, height = 640) {
    const source = new VideoSource(width, height), track = LocalVideoTrack.createVideoTrack("camera", source);
    const options = new TrackPublishOptions(); options.source = TrackSource.SOURCE_CAMERA; options.simulcast = true;
    await this.room.localParticipant.publishTrack(track, options);
    const data = new Uint8Array(width * height * 4), ink = new Uint32Array(data.buffer), room = this.room; let n = 0;
    const colour = (0xff000000 | b << 16 | g << 8 | r) >>> 0;
    const timer = setInterval(() => {
      if (this.room !== room || this.gone) return clearInterval(timer);
      if (this.calm) { busy = false; if (n % 5) return n++; }
      const bar = (n++ * 12) % (height - 20);
      ink.fill(colour).fill(0xffffffff, bar * width, (bar + 20) * width);
      if (busy) for (let i = 0; i < ink.length / 4; i++) ink[i] = (0xff000000 | Math.random() * 0xffffff) >>> 0;
      source.captureFrame(new VideoFrame(data, width, height, VideoBufferType.RGBA));
    }, 200);
    timer.unref();
  }
}

export async function newPeople(names, grown = true) {
  const people = {};
  for (const name of names) {
    const [{ id }] = await q("insert into auth.users (email, raw_user_meta_data) values ($1, jsonb_build_object('username', $1::text)) returning id", [name]);
    // Only adults may be on camera, and most people here never see the question.
    if (grown) await q("insert into public.birth_dates (user_id, born) values ($1, '1990-05-03')", [id]);
    people[name] = new Phone(name, id);
  }
  return people;
}
export const goLive = async (host, more = {}) => {
  const r = await host.call("rest/v1/live_streams", { host_id: host.id, host_handle: "x", room_name: `orbit-${crypto.randomUUID()}`, title: "Test", viewer_count: 1, peak_viewers: 1, ...more }, "POST", { Prefer: "return=representation" });
  if (!r.ok) throw new Error(JSON.stringify(r));
  await host.join(r.data[0].id, "host"); await host.talk();
  return r.data[0].id;
};
export const hostBeat = (host, seen = 0) => host.sync({ p_on_air: true, p_present: seen });
