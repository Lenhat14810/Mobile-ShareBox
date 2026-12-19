// User requests are authorized by PostgREST with the caller's own JWT.
// Only the worker may read cleanup paths, and it never accepts paths or IDs from clients.
const base = Deno.env.get("SUPABASE_URL")!;
const anon = Deno.env.get("SUPABASE_ANON_KEY")!;
const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const cron = Deno.env.get("ACCOUNT_DELETION_CRON_SECRET");

function reply(status: string, code = 200, scheduled_purge_at?: string) {
  return Response.json({ status, scheduled_purge_at }, {
    status: code, headers: { "Cache-Control": "no-store" },
  });
}

async function post(path: string, key: string, authorization: string, body: unknown) {
  return await fetch(base + path, {
    method: path.startsWith("/storage/") ? "DELETE" : "POST",
    headers: { apikey: key, Authorization: authorization, "Content-Type": "application/json" },
    body: JSON.stringify(body), signal: AbortSignal.timeout(7000), redirect: "error",
  });
}

async function finish(requestId?: string): Promise<string> {
  for (let i = 0; i < 6; ++i) {
    const res = await post("/rest/v1/rpc/purge_expired_account_deletions", service,
      "Bearer " + service, { p_request_id: requestId ?? null });
    if (!res.ok) throw new Error("worker_failed");
    const job = await res.json();
    if (job.status !== "CLEANUP_REQUIRED") return job.status;
    requestId = job.request_id;
    if (!requestId || !job.objects?.length) throw new Error("invalid_job");
    const groups = new Map<string, string[]>();
    for (const { bucket, path } of job.objects) {
      if (!["avatar", "product-media", "chat-attachments", "box-chat-images-v2"].includes(bucket)
          || typeof path !== "string" || !path) throw new Error("invalid_storage_target");
      if (!groups.has(bucket)) groups.set(bucket, []);
      groups.get(bucket)!.push(path);
    }
    for (const [bucket, prefixes] of groups) {
      const result = await post("/storage/v1/object/" + bucket, service, "Bearer " + service, { prefixes });
      if (!result.ok) throw new Error("storage_failed");
      await result.body?.cancel();
    }
    // SQL checks storage.objects again before finalizing. A partial DELETE is retryable.
  }
  return "CLEANUP_PENDING";
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return reply("METHOD_NOT_ALLOWED", 405);
  const worker = req.headers.get("x-account-cleanup");
  if (worker !== null) {
    if (!cron || cron.length < 32 || worker !== cron) return reply("FORBIDDEN", 403);
    try {
      return reply(await finish());
    } catch {
      return reply("RETRY_REQUIRED", 503);
    }
  }
  const auth = req.headers.get("Authorization");
  if (!auth?.startsWith("Bearer ")) return reply("UNAUTHORIZED", 401);
  try {
    const res = await post("/rest/v1/rpc/request_account_deletion", anon, auth, {});
    if (!res.ok) return reply("REQUEST_FAILED", res.status);
    const data = await res.json();
    if (data.status === "CLEANUP_REQUIRED" && data.request_id) {
      try {
        if (await finish(data.request_id) === "DELETED_IMMEDIATELY") return reply("DELETED_IMMEDIATELY");
      } catch {
        // Durable PROCESSING request. The scheduler can resume after a partial failure.
      }
      return reply("CLEANUP_PENDING");
    }
    return reply(data.status, 200, data.scheduled_purge_at);
  } catch {
    return reply("REQUEST_FAILED", 503);
  }
});
