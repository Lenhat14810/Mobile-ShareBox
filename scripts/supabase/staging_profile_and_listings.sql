-- For review. Run with psql only after the staging target and the selected mode are approved.
-- Modes: guard_listing_removal=true OR seed_listings=true. Supply staging_project_ref for either.
-- For seed mode also supply actor_a and actor_b as UUIDs of existing verified staging accounts.
\set ON_ERROR_STOP on
\encoding UTF8

\if :{?staging_project_ref}
\else
    \warn Stopped. Supply an approved staging_project_ref.
    \quit
\endif
\if :{?guard_listing_removal}
\else
    \set guard_listing_removal false
\endif
\if :{?seed_listings}
\else
    \set seed_listings false
\endif

select :'staging_project_ref' ~ '^[a-z0-9]{20}$'
    and :'staging_project_ref' <> 'eonfzgegfdlppsifiqge'
    and :'HOST' = 'db.' || :'staging_project_ref' || '.supabase.co' as staging_confirmed,
    (:'guard_listing_removal'::boolean <> :'seed_listings'::boolean) as one_mode
\gset
\if :staging_confirmed
\else
    \warn Stopped. Connect directly to the approved non-production project before running this file.
    \quit
\endif
\if :one_mode
\else
    \warn Stopped. Select exactly one mode.
    \quit
\endif

\if :guard_listing_removal
begin;
set local lock_timeout = '5s';
set local statement_timeout = '30s';

-- Ordinary API callers cannot remove or restore products through the generic table endpoint.
alter policy "Owners can update their own products" on public.products
    using (owner_id = (select auth.uid()) and status <> 'DELETED')
    with check (owner_id = (select auth.uid()) and status <> 'DELETED');
alter policy "Users can create their own products" on public.products
    with check (owner_id = (select auth.uid()) and status <> 'DELETED');

-- This operation needs to see every related obligation and dispute, including rows hidden by caller RLS.
-- Future trusted writers of rental activity must lock the same product row and validate its current status.
create function public.soft_remove_owned_product(p_product_id uuid)
returns table (id uuid, status text)
language plpgsql
security definer
set search_path = ''
as $function$
declare
    requester uuid := auth.uid();
    current_status text;
begin
    if requester is null then
        raise sqlstate 'PT403' using message = 'listing_access_denied';
    end if;

    select p.status into current_status
    from public.products p
    where p.id = p_product_id and p.owner_id = requester
    for update;

    if not found then
        raise sqlstate 'PT404' using message = 'listing_not_found';
    end if;

    if current_status <> 'DELETED' then
        if exists (
            select 1 from public.transactions t
            where t.product_id = p_product_id
              and t.status not in ('REJECTED', 'EXPIRED', 'COMPLETED', 'CANCELLED')
        ) or exists (
            select 1 from public.rental_reservations r
            where r.product_id = p_product_id and r.status = 'ACTIVE'
        ) or exists (
            select 1
            from public.transactions t
            join public.payment_obligations p on p.transaction_id = t.id
            where t.product_id = p_product_id and p.status in ('PENDING', 'HOLD', 'DISPUTED')
        ) or exists (
            select 1
            from public.transactions t
            join public.payment_obligations p on p.transaction_id = t.id
            where t.product_id = p_product_id and p.status = 'CONFIRMED'
            group by t.id
            having sum(case
                when p.obligation_type = 'DEPOSIT' then p.amount
                when p.obligation_type in ('DEPOSIT_REFUND', 'DEPOSIT_DEDUCTION') then -p.amount
                else 0 end) > 0
        ) or exists (
            select 1
            from public.transactions t
            join public.disputes d on d.transaction_id = t.id
            where t.product_id = p_product_id and d.status in ('OPEN', 'UNDER_REVIEW')
        ) then
            raise sqlstate 'PT409' using message = 'listing_has_unresolved_activity';
        end if;

        update public.products p
        set status = 'DELETED'
        where p.id = p_product_id and p.owner_id = requester;
    end if;

    return query select p.id, p.status
    from public.products p where p.id = p_product_id and p.owner_id = requester;
end;
$function$;

revoke all on function public.soft_remove_owned_product(uuid) from public, anon, authenticated;
grant execute on function public.soft_remove_owned_product(uuid) to authenticated;
commit;
\endif

\if :seed_listings
\if :{?actor_a}
\else
    \warn Stopped. actor_a is required for seed mode.
    \quit
\endif
\if :{?actor_b}
\else
    \warn Stopped. actor_b is required for seed mode.
    \quit
\endif

begin;
set local lock_timeout = '5s';
set local statement_timeout = '30s';

select :'actor_a'::uuid <> :'actor_b'::uuid and (
    select count(*) = 2 from auth.users u
    join public.profiles p on p.id = u.id
    where u.id in (:'actor_a'::uuid, :'actor_b'::uuid) and u.email_confirmed_at is not null
) as verified_actors
\gset
\if :verified_actors
\else
    rollback;
    \warn Stopped. Two distinct verified staging accounts with profiles are required.
    \quit
\endif

insert into public.categories (name, is_active)
values ('Điện tử', true), ('Dụng cụ', true)
on conflict (name) do nothing;

select count(*) = 2 as active_categories
from public.categories
where name in ('Điện tử', 'Dụng cụ') and is_active
\gset
\if :active_categories
\else
    rollback;
    \warn Stopped. Existing inactive categories need an explicit staging decision.
    \quit
\endif

with fixtures (id, owner_id, category, title, description, condition, region, daily_rate, deposit_amount) as (
    values
        ('34848acb-f9e7-451d-841a-dff14fc6de14'::uuid, :'actor_a'::uuid, 'Điện tử',
         '[STAGE] Máy ảnh du lịch', 'Máy ảnh thử nghiệm kèm pin', 'GOOD', 'Thủ Đức, TP.HCM', 90000, 0),
        ('98ef8060-b5f1-4c58-9a9d-a24ea60801cc'::uuid, :'actor_b'::uuid, 'Điện tử',
         '[STAGE] Máy ảnh compact', 'Máy ảnh thử nghiệm kèm sạc', 'LIKE_NEW', 'Thủ Đức, TP.HCM', 110000, 250000),
        ('a1d0027a-baba-4683-8394-3d203f195f41'::uuid, :'actor_b'::uuid, 'Điện tử',
         '[STAGE] Máy ảnh cầm tay', 'Máy ảnh thử nghiệm kèm dây đeo', 'NEW', 'Thủ Đức, TP.HCM', 130000, 300000),
        ('66d68d27-adf9-46a7-9e8c-451025be6a74'::uuid, :'actor_a'::uuid, 'Dụng cụ',
         '[STAGE] Máy khoan cầm tay', 'Máy khoan thử nghiệm kèm mũi khoan', 'FAIR', 'Bình Thạnh, TP.HCM', 75000, 100000)
)
insert into public.products (id, owner_id, category_id, title, description, condition, region, daily_rate, deposit_amount, status)
select f.id, f.owner_id, c.id, f.title, f.description, f.condition, f.region, f.daily_rate, f.deposit_amount, 'PUBLISHED'
from fixtures f
join public.categories c on c.name = f.category and c.is_active
on conflict (id) do nothing;

select count(*) = 4 and count(*) filter (where owner_id = :'actor_a'::uuid) = 2
    and count(*) filter (where owner_id = :'actor_b'::uuid) = 2 as fixtures_present
from public.products
where id in (
    '34848acb-f9e7-451d-841a-dff14fc6de14'::uuid, '98ef8060-b5f1-4c58-9a9d-a24ea60801cc'::uuid,
    'a1d0027a-baba-4683-8394-3d203f195f41'::uuid, '66d68d27-adf9-46a7-9e8c-451025be6a74'::uuid
) and left(title, 8) = '[STAGE] '
\gset
\if :fixtures_present
    commit;
\else
    rollback;
    \warn Stopped. Existing fixture IDs do not match the requested staging accounts.
\endif
\endif
