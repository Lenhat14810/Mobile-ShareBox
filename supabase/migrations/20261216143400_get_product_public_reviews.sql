-- A bounded public projection for authenticated product detail views.
-- Keep direct table access under the existing participant policies.
create function public.get_product_public_reviews(p_product_id uuid)
returns table (
    review_id uuid,
    score integer,
    comment text,
    created_at timestamptz,
    reviewer_name text,
    reviewer_avatar_url text
)
language sql
stable
security definer
set search_path = ''
as $function$
    select r.id, r.score, r.comment, r.created_at,
           coalesce(nullif(pg_catalog.btrim(p.display_name), ''), 'Người dùng ShareBox'),
           p.avatar_url
    from public.ratings as r
    join public.transactions as t on t.id = r.transaction_id
    join public.profiles as p on p.id = r.reviewer_id
    join public.products as item on item.id = t.product_id
    where (select auth.uid()) is not null
      and t.product_id = p_product_id
      and item.status = 'PUBLISHED'
      and r.reviewee_id = t.owner_id
      and r.reviewer_id = t.requester_id
    order by r.created_at desc, r.id desc
    limit 50
$function$;

revoke execute on function public.get_product_public_reviews(uuid) from public, anon;
grant execute on function public.get_product_public_reviews(uuid) to authenticated;
