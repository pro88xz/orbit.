// Validates a signed-in upload and publishes it. A modified app cannot skip these checks:
// the videos table has no client INSERT policy, and publish_video is service-role only.

import { createClient, type SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { mediaUrl, moveDue, PRIVATE_BUCKET, PUBLIC_BUCKET } from "../_shared/media.ts";

const MAX_BYTES = 50 * 1024 * 1024;
const MIN_SIDE = 470;
const MIN_DURATION_MS = 500;
const MAX_DURATION_MS = 10 * 60 * 1000;
const ALLOWED_MIME = new Set([
  "video/mp4",
  "video/quicktime",
  "video/webm",
  "video/3gpp",
  "video/x-matroska",
]);

type Body = {
  path?: string;
  /** Which folder the app uploaded to. Older apps don't say, and always use the public one. */
  bucket?: string;
  caption?: string;
  mime?: string;
  size?: number;
  width?: number;
  height?: number;
  duration_ms?: number;
  watermark_clear?: boolean;
  quality_ok?: boolean;
  /** What check-originals gave, and whether the maker says it is theirs. Older apps send neither. */
  check?: string;
  mine?: boolean;
  geohash?: string | null;
  region?: string | null;
  visibility?: string | null;
  /** The moment people see before it plays. Older apps don't send one. */
  cover_ms?: number | null;
  /** What is said, with its times. The database checks every line. */
  captions?: unknown;
  /** What the video is about, and whether its maker says it is AI-made. Older apps send neither. */
  topic?: unknown;
  ai_made?: unknown;
};

function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function readU32(buf: Uint8Array, offset: number) {
  return ((buf[offset] << 24) | (buf[offset + 1] << 16) | (buf[offset + 2] << 8) | buf[offset + 3]) >>> 0;
}

/** Walk ISO-BMFF boxes for tkhd width/height and mvhd duration. Best-effort; missing values stay 0. */
function inspectMp4(buf: Uint8Array): { width: number; height: number; durationMs: number } {
  let width = 0;
  let height = 0;
  let durationMs = 0;

  const walk = (start: number, end: number) => {
    let offset = start;
    while (offset + 8 <= end) {
      let size = readU32(buf, offset);
      const type = String.fromCharCode(buf[offset + 4], buf[offset + 5], buf[offset + 6], buf[offset + 7]);
      let header = 8;
      if (size === 1 && offset + 16 <= end) {
        // 64-bit size: skip the high word; Orbit files are well under 4 GB.
        size = readU32(buf, offset + 12);
        header = 16;
      }
      if (size < header || offset + size > end) break;
      const content = offset + header;
      if (type === "moov" || type === "trak" || type === "mdia" || type === "minf" || type === "stbl") {
        walk(content, offset + size);
      } else if (type === "mvhd" && content + 24 <= offset + size) {
        const version = buf[content];
        if (version === 1 && content + 32 <= offset + size) {
          const timescale = readU32(buf, content + 20);
          const duration = readU32(buf, content + 28);
          if (timescale > 0) durationMs = Math.round((duration / timescale) * 1000);
        } else {
          const timescale = readU32(buf, content + 12);
          const duration = readU32(buf, content + 16);
          if (timescale > 0) durationMs = Math.round((duration / timescale) * 1000);
        }
      } else if (type === "tkhd" && content + 84 <= offset + size) {
        const version = buf[content];
        const dimAt = version === 1 ? content + 88 : content + 76;
        if (dimAt + 8 <= offset + size) {
          const w = readU32(buf, dimAt) >>> 16;
          const h = readU32(buf, dimAt + 4) >>> 16;
          if (w > width) width = w;
          if (h > height) height = h;
        }
      }
      offset += size;
    }
  };

  walk(0, buf.length);
  return { width, height, durationMs };
}

/** With a check, both happen together, so a post that has to wait for a reviewer is never public in between. */
function publish(admin: SupabaseClient, body: Body, post: Record<string, unknown>) {
  const check = typeof body.check === "string" && /^[0-9a-f-]{36}$/.test(body.check) ? body.check : null;
  return check ? admin.rpc("publish_checked", { p_check: check, p_mine: body.mine === true, p_post: post }) : admin.rpc("publish_video", post);
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") {
    return new Response(null, {
      headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Headers": "authorization, apikey, content-type",
      },
    });
  }
  if (req.method !== "POST") return json(405, { error: "POST a video to publish." });

  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const anon = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !anon || !service) return json(500, { error: "Publish service is not configured." });

  const auth = req.headers.get("Authorization") ?? "";
  if (!auth.toLowerCase().startsWith("bearer ")) {
    return json(401, { error: "Sign in to publish a video." });
  }

  const userClient = createClient(url, anon, { global: { headers: { Authorization: auth } } });
  const { data: userData, error: userError } = await userClient.auth.getUser();
  const user = userData?.user;
  if (userError || !user) return json(401, { error: "Sign in to publish a video." });

  let body: Body;
  try {
    body = await req.json();
  } catch {
    return json(400, { error: "Publish request was not valid JSON." });
  }

  const path = (body.path ?? "").replace(/^\/+/, "");
  const mime = (body.mime ?? "").toLowerCase();
  const caption = (body.caption ?? "").slice(0, 2200);
  if (!path.startsWith(`uploads/${user.id}/`) || path.includes("..")) {
    return json(403, { error: "Upload the video into your own folder first." });
  }
  if (!ALLOWED_MIME.has(mime)) return json(415, { error: "That video format isn't supported." });
  if (body.watermark_clear !== true) {
    return json(422, { error: "This video did not pass the originality check." });
  }
  if (body.quality_ok !== true) {
    return json(422, { error: "This video did not pass the quality check." });
  }

  const admin = createClient(url, service);
  const bucket = body.bucket === PRIVATE_BUCKET ? PRIVATE_BUCKET : PUBLIC_BUCKET;
  const { data: file, error: downloadError } = await admin.storage.from(bucket).download(path);
  if (downloadError || !file) return json(404, { error: "The uploaded video was not found. Try sharing again." });

  const bytes = new Uint8Array(await file.arrayBuffer());
  if (bytes.byteLength <= 0 || bytes.byteLength > MAX_BYTES) {
    return json(413, { error: "Orbit accepts videos up to 50 MB." });
  }
  if (typeof body.size === "number" && body.size > 0 && Math.abs(body.size - bytes.byteLength) > 4096) {
    return json(422, { error: "The uploaded file size did not match. Try sharing again." });
  }

  let width = Number(body.width) || 0;
  let height = Number(body.height) || 0;
  let durationMs = Number(body.duration_ms) || 0;
  if (mime === "video/mp4" || mime === "video/quicktime" || mime === "video/3gpp") {
    const probed = inspectMp4(bytes);
    if (probed.width > 0) width = probed.width;
    if (probed.height > 0) height = probed.height;
    if (probed.durationMs > 0) durationMs = probed.durationMs;
  }
  if (Math.min(width, height) < MIN_SIDE) {
    return json(422, { error: "Orbit needs 480p or higher." });
  }
  if (durationMs < MIN_DURATION_MS || durationMs > MAX_DURATION_MS) {
    return json(422, { error: "Video length is outside Orbit limits." });
  }

  const { data: post, error: publishError } = await publish(admin, body, {
    p_author: user.id,
    p_caption: caption,
    p_video_url: mediaUrl(url, bucket, path),
    p_mime: mime,
    p_size: bytes.byteLength,
    p_width: width,
    p_height: height,
    p_duration_ms: durationMs,
    p_watermark_attested: true,
    p_quality_attested: true,
    p_geohash: body.geohash ?? null,
    p_region: body.region ?? null,
    p_visibility: body.visibility ?? "public",
    p_cover_ms: Number.isInteger(body.cover_ms) ? body.cover_ms : null,
    p_captions: Array.isArray(body.captions) ? body.captions : null,
    p_topic: typeof body.topic === "string" ? body.topic.slice(0, 40) : null,
    p_ai_made: body.ai_made === true,
  });
  if (publishError) {
    // Our own refusals are written for people. Anything else is for the log, never for someone's screen.
    if (publishError.code === "P0001") return json(400, { error: publishError.message });
    console.error("publish-video", publishError.code, publishError.message);
    return json(502, { error: "Orbit can't post videos right now. Your video is still on this phone. Try again later." });
  }
  // An older app, or a private account, may have put a private video in the public folder. Move it now.
  try {
    if ((await moveDue(admin, url, user.id, 5)).moved > 0) {
      const { data: settled } = await admin.from("posts").select("*").eq("id", post.id).maybeSingle();
      if (settled) return json(200, { post: settled });
    }
  } catch (e) {
    console.error("publish-video move", e);
  }
  return json(200, { post });
});
