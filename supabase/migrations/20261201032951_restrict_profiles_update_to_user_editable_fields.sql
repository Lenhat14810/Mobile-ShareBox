REVOKE UPDATE ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
REVOKE UPDATE (id, display_name, avatar_url, bio, region, rating_average, rating_count, created_at, updated_at) ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT UPDATE (display_name, avatar_url, bio, region) ON TABLE public.profiles TO authenticated;