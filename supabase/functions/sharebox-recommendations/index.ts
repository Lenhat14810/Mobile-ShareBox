import { createHandler } from "./recommendations.ts";

const url = Deno.env.get("SUPABASE_URL");
const publicKey = Deno.env.get("SUPABASE_ANON_KEY");
if (!url || !publicKey) throw new Error("Missing Supabase Edge environment");

Deno.serve(createHandler({
  url,
  publicKey,
  geminiKey: Deno.env.get("GEMINI_API_KEY")?.trim(),
  model: Deno.env.get("GEMINI_MODEL")?.trim() || "gemini-3.1-flash-lite",
}));
