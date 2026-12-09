import { checkImageSignature, declaredImageMime, IMAGE_LIMIT, IMAGE_MIME_TYPES, InvalidImage } from "./image.ts";

const BUCKET = "box-chat-images-v2";
const LEGACY_BUCKET = "chat-attachments";
const UUID = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const KEY = /^normalized\/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
const SHA256 = /^[0-9a-f]{64}$/;
const NO_CACHE = { "Cache-Control": "private, no-store", "X-Content-Type-Options": "nosniff" };
const KNOWN_CODES = new Set([
  "chat_not_allowed", "chat_reservation_not_found", "chat_reservation_expired",
  "chat_upload_busy", "chat_upload_quota", "chat_upload_incomplete",
  "chat_message_conflict", "chat_invalid_image", "chat_image_unavailable",
]);
class Failure extends Error {
  constructor(readonly status: number, readonly code: string) { super(code); }
}

type Credentials = { origin: string; publicKey: string; serviceKey: string };
type Bytes = Uint8Array<ArrayBuffer>;
type Claim = { ready: boolean; id?: string; size?: number };
type ImageInfo = { path: string; mime: string; size: number; sha256: string };
type LegacyInfo = Omit<ImageInfo, "sha256">;
type Cleanup = { id: string; cleanup_token: string; clean_raw: boolean; clean_final: boolean };

function settings(): Credentials {
  const base = Deno.env.get("SUPABASE_URL")?.replace(/\/$/, "");
  const target = Deno.env.get("BOX_CHAT_PROJECT_REF") ?? "";
  const publicKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!/^[a-z0-9]{20}$/.test(target) || base !== "https://" + target + ".supabase.co" ||
      !publicKey || !serviceKey) throw new Failure(503, "chat_media_unavailable");
  return { origin: base, publicKey, serviceKey };
}

function response(body: object, status = 200) {
  return Response.json(body, { status, headers: NO_CACHE });
}

async function verifiedActor(req: Request, config: Credentials, signal: AbortSignal) {
  const token = req.headers.get("Authorization");
  if (!token || !/^Bearer [A-Za-z0-9_.-]+$/.test(token) || token.length > 8192) {
    throw new Failure(401, "chat_not_allowed");
  }
  const result = await fetch(config.origin + "/auth/v1/user", {
    headers: { apikey: config.publicKey, Authorization: token }, signal, redirect: "error",
  });
  if (!result.ok) {
    await result.body?.cancel();
    if (result.status === 401 || result.status === 403) throw new Failure(401, "chat_not_allowed");
    throw new Failure(503, "chat_media_unavailable");
  }
  const user = await result.json();
  if (!UUID.test(user.id ?? "") || user.is_anonymous === true || !user.email_confirmed_at) {
    throw new Failure(403, "chat_not_allowed");
  }
  return { id: user.id as string, bearer: token };
}

async function rpc<T>(
  config: Credentials, name: string, data: object, signal: AbortSignal, bearer?: string,
): Promise<T> {
  const result = await fetch(config.origin + "/rest/v1/rpc/" + name, {
    method: "POST",
    headers: {
      apikey: bearer ? config.publicKey : config.serviceKey,
      Authorization: bearer ?? ("Bearer " + config.serviceKey),
      "Content-Type": "application/json",
    },
    body: JSON.stringify(data), signal, redirect: "error",
  });
  if (!result.ok) {
    const problem = await result.json().catch(() => null);
    const code = typeof problem?.message === "string" && KNOWN_CODES.has(problem.message)
      ? problem.message : "chat_media_unavailable";
    const status = code === "chat_media_unavailable" ? 503 : result.status;
    throw new Failure(status, code);
  }
  if (result.status === 204) return undefined as T;
  return await result.json() as T;
}

function object(config: Credentials, operation: string, key: string, bucket = BUCKET) {
  return config.origin + "/storage/v1/" + operation + "/" + bucket + "/" + key;
}

function storageHeaders(config: Credentials) {
  return { apikey: config.serviceKey, Authorization: "Bearer " + config.serviceKey };
}

async function store(config: Credentials, key: string, data: Bytes, mime: string, signal: AbortSignal) {
  const result = await fetch(object(config, "object", key), {
    method: "POST",
    headers: { ...storageHeaders(config), "Content-Type": mime, "x-upsert": "false", "Cache-Control": "no-store" },
    body: data, signal, redirect: "error",
  });
  if (!result.ok) {
    await result.body?.cancel();
    throw new Failure(503, "chat_media_unavailable");
  }
  await result.body?.cancel();
}

async function boundedBytes(message: Request | Response, limit: number, signal: AbortSignal, expected?: number) {
  const body = message.body;
  const length = message.headers.get("Content-Length");
  if (!body || (length !== null && (!/^[0-9]+$/.test(length) || Number(length) > limit ||
        (expected !== undefined && Number(length) !== expected)))) {
    await body?.cancel();
    throw new InvalidImage();
  }
  const bytes = new Uint8Array(limit);
  let used = 0;
  const reader = body.getReader();
  const abort = () => { void reader.cancel().catch(() => undefined); };
  signal.addEventListener("abort", abort, { once: true });
  try {
    while (true) {
      signal.throwIfAborted();
      const { value, done } = await reader.read();
      if (done) break;
      if (value.length > limit - used) {
        await reader.cancel();
        throw new InvalidImage();
      }
      bytes.set(value, used);
      used += value.length;
    }
    signal.throwIfAborted();
    if (!used || (expected !== undefined && used !== expected)) throw new InvalidImage();
    return bytes.subarray(0, used);
  } finally {
    signal.removeEventListener("abort", abort);
    reader.releaseLock();
  }
}

async function digest(bytes: Bytes) {
  const hash = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(hash), n => n.toString(16).padStart(2, "0")).join("");
}

async function upload(req: Request, url: URL, config: Credentials, signal: AbortSignal) {
  if (Deno.env.get("BOX_CHAT_IMAGE_VALIDATION_ENABLED") !== "true") {
    await req.body?.cancel();
    throw new Failure(503, "chat_media_unavailable");
  }
  const actor = await verifiedActor(req, config, signal);
  const conversation = url.searchParams.get("conversation") ?? "";
  const message = url.searchParams.get("message") ?? "";
  const position = url.searchParams.get("position") ?? "";
  const mime = declaredImageMime(req.headers.get("Content-Type"), url.searchParams.get("extension"));
  if (!UUID.test(conversation) || !UUID.test(message) || !/^[0-2]$/.test(position) || mime === null) {
    await req.body?.cancel();
    throw new Failure(400, "chat_invalid_image");
  }
  const args = { p_actor: actor.id, p_conversation_id: conversation, p_message_id: message };
  const claim = await rpc<Claim>(config, "claim_box_chat_upload", { ...args, p_position: Number(position) }, signal);
  if (claim.ready) {
    await req.body?.cancel();
    return response({ ready: true });
  }
  if (!claim.id || !UUID.test(claim.id) || !Number.isInteger(claim.size) ||
      claim.size! < 1 || claim.size! > IMAGE_LIMIT) throw new Failure(503, "chat_media_unavailable");
  try {
    const image = await boundedBytes(req, claim.size!, signal, claim.size);
    checkImageSignature(image, mime);
    const hash = await digest(image);
    // Retain the attempt namespace for publish, reads and cleanup. The input bytes are unchanged.
    await store(config, "normalized/" + claim.id, image, mime, signal);
    await rpc(config, "finish_box_chat_upload", {
      ...args, p_attempt: claim.id, p_mime: mime, p_bytes: image.length, p_sha256: hash,
    }, signal);
    return response({ ready: true });
  } catch (error) {
    // A lost success reply must not discard a READY or PUBLISHED attempt.
    await rpc(config, "fail_box_chat_upload", { p_actor: actor.id, p_attempt: claim.id },
      AbortSignal.timeout(5000)).catch(() => undefined);
    throw error;
  }
}

async function read(req: Request, url: URL, config: Credentials, signal: AbortSignal) {
  const actor = await verifiedActor(req, config, signal);
  const message = url.searchParams.get("message") ?? "";
  const position = url.searchParams.get("position") ?? "";
  if (!UUID.test(message) || !/^[0-2]$/.test(position)) throw new Failure(404, "chat_image_unavailable");
  const info = await rpc<ImageInfo>(config, "box_chat_image_for_read",
    { p_message_id: message, p_position: Number(position) }, signal, actor.bearer);
  if (!KEY.test(info.path) || !IMAGE_MIME_TYPES.has(info.mime) || !SHA256.test(info.sha256) ||
      !Number.isInteger(info.size) || info.size < 1 || info.size > IMAGE_LIMIT) {
    throw new Failure(404, "chat_image_unavailable");
  }
  const result = await fetch(object(config, "object/authenticated", info.path), {
    headers: storageHeaders(config), signal, redirect: "error",
  });
  if (!result.ok) {
    await result.body?.cancel();
    throw new Failure(404, "chat_image_unavailable");
  }
  const bytes = await boundedBytes(result, info.size, signal, info.size);
  if (await digest(bytes) !== info.sha256) throw new Failure(404, "chat_image_unavailable");
  return new Response(bytes, { headers: { ...NO_CACHE, "Content-Type": info.mime } });
}

async function readLegacy(req: Request, url: URL, config: Credentials, signal: AbortSignal) {
  const actor = await verifiedActor(req, config, signal);
  const message = url.searchParams.get("message") ?? "";
  if (!UUID.test(message)) throw new Failure(404, "chat_image_unavailable");
  const info = await rpc<LegacyInfo>(config, "box_chat_legacy_for_read", { p_message_id: message },
    signal, actor.bearer);
  const segments = info.path.split("/");
  const mime = info.mime === "image/jpg" ? "image/jpeg" : info.mime;
  if (segments.length < 3 || segments.some(part => !part || part === "." || part === ".." || part.includes("\\")) ||
      (!IMAGE_MIME_TYPES.has(mime) && mime !== "application/pdf") ||
      !Number.isInteger(info.size) || info.size < 1 || info.size > IMAGE_LIMIT) {
    throw new Failure(404, "chat_image_unavailable");
  }
  const result = await fetch(object(config, "object/authenticated", segments.map(encodeURIComponent).join("/"),
    LEGACY_BUCKET), {
    headers: storageHeaders(config), signal, redirect: "error",
  });
  if (!result.ok) {
    await result.body?.cancel();
    throw new Failure(404, "chat_image_unavailable");
  }
  const bytes = await boundedBytes(result, info.size, signal, info.size);
  const headers: Record<string, string> = { ...NO_CACHE, "Content-Type": mime };
  if (mime === "application/pdf") headers["Content-Disposition"] = "attachment";
  return new Response(bytes, { headers });
}

async function authorizedCleanup(req: Request) {
  const supplied = req.headers.get("x-box-chat-cleanup-secret") ?? "";
  const secret = Deno.env.get("BOX_CHAT_CLEANUP_SECRET") ?? "";
  if (secret.length < 32 || supplied.length > 256 || secret.length > 256) return false;
  const hash = async (s: string) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
  const [left, right] = await Promise.all([hash(secret), hash(supplied)]);
  let diff = 0;
  for (let i = 0; i < left.length; i++) diff |= left[i] ^ right[i];
  return diff === 0;
}

async function objectAbsent(config: Credentials, key: string, signal: AbortSignal) {
  const result = await fetch(object(config, "object/authenticated", key), {
    headers: storageHeaders(config), signal, redirect: "error",
  });
  if (result.status !== 400 && result.status !== 404) {
    await result.body?.cancel();
    return false;
  }
  const problem = await result.json().catch(() => null);
  return problem?.code === "NoSuchKey" || problem?.error === "NoSuchKey" ||
    (String(problem?.statusCode) === "404" && problem?.message === "Object not found");
}

async function cleanup(req: Request, config: Credentials, signal: AbortSignal) {
  if (!await authorizedCleanup(req)) throw new Failure(401, "chat_not_allowed");
  const jobs = await rpc<Cleanup[]>(config, "claim_box_chat_cleanup", {}, signal);
  let finished = 0;
  let failed = 0;
  let stale = 0;
  for (const job of jobs) {
    if (signal.aborted) break; // Unattempted leases recover through SQL.
    if (!UUID.test(job.id) || !UUID.test(job.cleanup_token)) {
      failed++;
      continue;
    }
    const raw = "pending/" + job.id;
    const final = "normalized/" + job.id;
    const keys = new Map<string, boolean>();
    if (job.clean_raw === true) keys.set(raw, false);
    if (job.clean_final === true) keys.set(final, false);
    try {
      const itemSignal = AbortSignal.any([signal, AbortSignal.timeout(6000)]);
      if (keys.size > 0) {
        const result = await fetch(config.origin + "/storage/v1/object/" + BUCKET, {
          method: "DELETE", headers: { ...storageHeaders(config), "Content-Type": "application/json" },
          body: JSON.stringify({ prefixes: [...keys.keys()] }), signal: itemSignal, redirect: "error",
        });
        await result.body?.cancel();
        if (result.ok) await Promise.all([...keys.keys()].map(async key => {
          keys.set(key, await objectAbsent(config, key, itemSignal).catch(() => false));
        }));
      }
    } catch {
      // Unconfirmed keys remain eligible with backoff.
    }
    const incomplete = keys.size === 0 || [...keys.values()].some(absent => !absent);
    try {
      const recorded = await rpc<boolean>(config, "finish_box_chat_cleanup", {
        p_attempt: job.id, p_token: job.cleanup_token,
        p_raw: keys.get(raw) === true, p_final: keys.get(final) === true, p_failed: incomplete,
      }, AbortSignal.any([signal, AbortSignal.timeout(2000)]));
      if (recorded !== true) stale++;
      else if (incomplete) failed++;
      else finished++;
    } catch {
      failed++;
    }
  }
  return response({ claimed: jobs.length, finished, failed, stale,
    unattempted: jobs.length - finished - failed - stale }, finished === jobs.length ? 200 : 503);
}

Deno.serve(async (req: Request) => {
  const url = new URL(req.url);
  const action = url.searchParams.get("action");
  try {
    const config = settings();
    const signal = AbortSignal.any([req.signal, AbortSignal.timeout(action === "cleanup" ? 65_000 : 55_000)]);
    if (req.method === "POST" && action === "upload") return await upload(req, url, config, signal);
    if (req.method === "GET" && action === "read") return await read(req, url, config, signal);
    if (req.method === "GET" && action === "legacy_read") return await readLegacy(req, url, config, signal);
    if (req.method === "POST" && action === "cleanup") return await cleanup(req, config, signal);
    return response({ code: "chat_media_unavailable" }, 405);
  } catch (error) {
    if (error instanceof Failure) return response({ code: error.code }, error.status);
    if (error instanceof InvalidImage) {
      const reading = req.method === "GET";
      return response({ code: reading ? "chat_image_unavailable" : "chat_invalid_image" }, reading ? 404 : 400);
    }
    return response({ code: "chat_media_unavailable" }, 503);
  }
});
