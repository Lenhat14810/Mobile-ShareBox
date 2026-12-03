const origin = "https://lenhat14810.github.io";
const proofPattern = /^[A-Za-z0-9_-]{43}$/;
const uuidPattern = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;
const tokenPattern = /^(?:pkce_)?(?:[a-f0-9]{56}|[a-f0-9]{64})$/i;
const ticketPattern = /^\d{10}\.[a-f0-9]{32}\.[a-f0-9]{64}$/;
const encoder = new TextEncoder();

type Config = { url: string; anonKey: string; adminKey: string; };

function base64Url(bytes: Uint8Array) {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

function hex(bytes: Uint8Array) {
  return Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join("");
}

function equal(a: string, b: string) {
  if (a.length !== b.length) return false;
  let difference = 0;
  for (let i = 0; i < a.length; i++) difference |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return difference === 0;
}

export function createHandler(config: Config, requestAuth = fetch) {
  const url = config.url.replace(/\/$/, "");
  const signature = crypto.subtle.importKey(
    "raw", encoder.encode(config.adminKey), { name: "HMAC", hash: "SHA-256" }, false, ["sign"],
  );

  async function sign(value: string) {
    return hex(new Uint8Array(await crypto.subtle.sign(
      "HMAC", await signature, encoder.encode("sharebox-email-confirmation-v1:" + value),
    )));
  }

  async function checkStatus(userId: string, proof: string) {
    if (!uuidPattern.test(userId) || !proofPattern.test(proof)) return false;
    const response = await requestAuth(url + "/auth/v1/admin/users/" + userId, {
      headers: { apikey: config.adminKey, Authorization: "Bearer " + config.adminKey },
    });
    if (response.status === 404) return false;
    if (!response.ok) throw new Error("Auth status unavailable");
    const user = await response.json();
    const expected = user.user_metadata?.sharebox_verification_hash;
    const supplied = base64Url(new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(proof))));
    return typeof expected === "string" && equal(expected, supplied) && !!user.email_confirmed_at;
  }

  async function checkTicket(ticket: string) {
    if (!ticketPattern.test(ticket)) return false;
    const [expiry, random, signed] = ticket.split(".");
    if (Number(expiry) <= Date.now() / 1000) return false;
    return equal(await sign(expiry + "." + random), signed);
  }

  async function confirm(tokenHash: string) {
    if (!tokenPattern.test(tokenHash)) return null;
    const headers = { apikey: config.anonKey, "Content-Type": "application/json" };
    const response = await requestAuth(url + "/auth/v1/verify", {
      method: "POST",
      headers,
      body: JSON.stringify({ type: "signup", token_hash: tokenHash }),
    });
    if ([400, 403, 422].includes(response.status)) return null;
    if (!response.ok) throw new Error("Auth verification unavailable");
    const result = await response.json();
    if (typeof result.access_token === "string" && result.access_token) {
      // Verification may issue a temporary session. Keep it on this server and revoke it.
      try {
        await requestAuth(url + "/auth/v1/logout?scope=local", {
          method: "POST",
          headers: { ...headers, Authorization: "Bearer " + result.access_token },
        });
      } catch {
        // A failed revoke does not expose the temporary session to the client.
      }
    }
    if (!result.user?.email_confirmed_at) return null;
    const ticket = Math.floor(Date.now() / 1000 + 300) + "." + hex(crypto.getRandomValues(new Uint8Array(16)));
    return ticket + "." + await sign(ticket);
  }

  return async (request: Request) => {
    const headers = {
      "Access-Control-Allow-Origin": origin, "Access-Control-Allow-Methods": "POST, OPTIONS",
      "Access-Control-Allow-Headers": "content-type, apikey, authorization", "Cache-Control": "no-store",
      "Content-Type": "application/json", Vary: "Origin",
    };
    const reply = (data: object, status = 200) => new Response(JSON.stringify(data), { status, headers });
    const source = request.headers.get("Origin");
    if (source && source !== origin) return reply({ error: "origin_not_allowed" }, 403);
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers });
    if (request.method !== "POST") return reply({ error: "method_not_allowed" }, 405);

    let body;
    try {
      const raw = await request.text();
      if (raw.length > 4096) return reply({ error: "invalid_request" }, 400);
      body = JSON.parse(raw);
    } catch {
      return reply({ error: "invalid_request" }, 400);
    }

    try {
      if (body?.action === "status") {
        const verified = typeof body.user_id === "string" && typeof body.proof === "string"
          && await checkStatus(body.user_id, body.proof);
        return reply({ verified });
      }
      if (body?.action === "result") {
        const verified = typeof body.ticket === "string" && await checkTicket(body.ticket);
        return reply({ verified });
      }
      if (body?.action === "confirm" && typeof body.token_hash === "string") {
        const ticket = await confirm(body.token_hash);
        return ticket ? reply({ verified: true, ticket }) : reply({ error: "invalid_link" }, 400);
      }
      return reply({ error: "invalid_request" }, 400);
    } catch {
      return reply({ error: "temporarily_unavailable" }, 503);
    }
  };
}

const url = Deno.env.get("SUPABASE_URL");
const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
const adminKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
if (!url || !anonKey || !adminKey) throw new Error("Missing Supabase Edge environment");
Deno.serve(createHandler({ url, anonKey, adminKey }));
