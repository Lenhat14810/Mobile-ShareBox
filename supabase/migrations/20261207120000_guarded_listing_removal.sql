-- REVIEW DRAFT. Target: ShareBox Supabase (eonfzgegfdlppsifiqge).
-- Standalone SQL Editor draft. Withhold execution pending review and runtime validation.
begin
;

set local lock_timeout = '5s'
;

set local statement_timeout = '30s'
;

do $owner$
begin
    if current_user <> 'postgres' then
        raise exception 'Run this migration as the inspected postgres role';
    end if;
end;
$owner$
;

-- Restrictive policies are ANDed with the existing permissive policies.
-- Leave all ownership and visibility expressions as deployed.
create policy "Products cannot be inserted as deleted"
    on public.products as restrictive for insert to public
    with check (status <> 'DELETED')
;

create policy "Deleted products cannot be changed through RLS"
    on public.products as restrictive for update to public
    using (status <> 'DELETED')
    with check (status <> 'DELETED')
;

-- Preserve the existing permissive participant and transaction-state check.
-- Column grants prevent clients from even supplying database-owned values.
revoke insert on table public.disputes from authenticated
;

grant insert (id, transaction_id, opened_by, reason, description)
    on table public.disputes to authenticated
;

create policy "Disputes must start open and unresolved"
    on public.disputes as restrictive for insert to public
    with check (
        status = 'OPEN'
        and resolution is null
        and resolved_by is null
        and resolved_at is null
    )
;

-- Fail closed if ACL inheritance or column grants drifted since the last audit.
do $dispute_grants$
begin
    if exists (
        select 1
        from unnest(array['status', 'resolution', 'resolved_by', 'resolved_at', 'created_at', 'updated_at'])
            as protected(column_name)
        where has_column_privilege('authenticated', 'public.disputes', protected.column_name, 'INSERT, UPDATE')
    ) then
        raise exception 'authenticated retains a protected dispute column write privilege';
    end if;
end;
$dispute_grants$
;

create schema sharebox_listing_private
;

revoke all on schema sharebox_listing_private from public, anon, authenticated, service_role
;

-- All callers of this helper inspect authoritative rows while holding the
-- product lock. Keep the function VOLATILE for a fresh read after lock waits.
create function sharebox_listing_private.has_removal_blockers(p_product_id uuid)
returns boolean
language sql
volatile
set search_path = ''
as $body$
    select exists (
        select 1
        from public.transactions t
        where t.product_id = p_product_id
          and t.status not in ('REJECTED', 'EXPIRED', 'COMPLETED', 'CANCELLED')
    ) or exists (
        select 1
        from public.rental_reservations r
        where r.product_id = p_product_id
          and r.status = 'ACTIVE'
    ) or exists (
        -- Independent foreign keys can admit a legacy reservation whose
        -- product differs from its transaction. Block removal on either side.
        select 1
        from public.transactions t
        join public.rental_reservations r on r.transaction_id = t.id
        where t.product_id = p_product_id
          and r.product_id <> p_product_id
          and r.status = 'ACTIVE'
    ) or exists (
        select 1
        from public.transactions t
        join public.payment_obligations o on o.transaction_id = t.id
        where t.product_id = p_product_id
          and o.status in ('PENDING', 'HOLD', 'DISPUTED')
    ) or exists (
        select 1
        from public.transactions t
        join public.payment_obligations o on o.transaction_id = t.id
        where t.product_id = p_product_id
          and o.status = 'CONFIRMED'
          and o.obligation_type in ('DEPOSIT', 'DEPOSIT_REFUND', 'DEPOSIT_DEDUCTION')
        group by t.id
        -- Positive is outstanding. Negative indicates inconsistent settlement.
        having sum(case when o.obligation_type = 'DEPOSIT' then o.amount else -o.amount end) <> 0
    ) or exists (
        select 1
        from public.transactions t
        join public.disputes d on d.transaction_id = t.id
        where t.product_id = p_product_id
          and d.status in ('OPEN', 'UNDER_REVIEW')
    );
$body$
;

revoke all on function sharebox_listing_private.has_removal_blockers(uuid)
    from public, anon, authenticated, service_role
;

create function public.soft_remove_owned_product(p_product_id uuid)
returns table (id uuid, status text)
language plpgsql
volatile
security definer
set search_path = ''
as $body$
declare
    v_actor uuid := auth.uid();
    v_status text;
begin
    if v_actor is null then
        raise sqlstate 'PT403' using message = 'listing_access_denied';
    end if;

    -- READ COMMITTED lets blocker checks see writers that committed while
    -- this call waited for the listing lock.
    if current_setting('transaction_isolation') <> 'read committed' then
        raise feature_not_supported using message = 'listing_guard_requires_read_committed';
    end if;

    select p.status into v_status
    from public.products p
    where p.id = p_product_id and p.owner_id = v_actor
    for no key update;

    if not found then
        raise sqlstate 'PT404' using message = 'listing_not_found';
    end if;

    if v_status = 'DELETED' then
        return query select p_product_id, v_status;
        return;
    end if;

    if sharebox_listing_private.has_removal_blockers(p_product_id) then
        raise sqlstate 'PT409' using message = 'listing_has_unresolved_activity';
    end if;

    return query
    update public.products p
    set status = 'DELETED'
    where p.id = p_product_id and p.owner_id = v_actor
    returning p.id, p.status;
end;
$body$
;

revoke all on function public.soft_remove_owned_product(uuid)
    from public, anon, authenticated, service_role
;

grant execute on function public.soft_remove_owned_product(uuid) to authenticated
;

-- Serialize writes that add, remove, or move a blocker. Trusted multi-row
-- writers should pre-lock all affected products in UUID order before child rows.
-- AFTER ROW runs after caller RLS checks and can inspect the statement's writes.
create function sharebox_listing_private.guard_related_write()
returns trigger
language plpgsql
volatile
security definer
set search_path = ''
as $body$
declare
    v_product_ids uuid[];
    v_transaction_ids uuid[];
    v_product_id uuid;
    v_transaction_product_id uuid;
    v_status text;
begin
    if tg_relid = 'public.transactions'::regclass then
        if tg_op = 'DELETE' then
            v_product_ids := array[old.product_id];
        else
            v_product_ids := array[new.product_id];
        end if;

        if tg_op = 'UPDATE' then
            -- Payments and disputes use this link to identify their product lock.
            if new.product_id is distinct from old.product_id then
                raise check_violation using message = 'transaction_product_cannot_change';
            end if;
            if new.status = old.status
                and new.owner_id = old.owner_id
                and new.requester_id = old.requester_id then
                return null;
            end if;
        end if;

    elsif tg_relid = 'public.rental_reservations'::regclass then
        -- Include transaction products as well as reservation products in
        -- case a legacy row links different products and is released or moved.
        if tg_op = 'DELETE' then
            v_product_ids := array[old.product_id];
            v_transaction_ids := array[old.transaction_id];
        elsif tg_op = 'INSERT' then
            v_product_ids := array[new.product_id];
            v_transaction_ids := array[new.transaction_id];
        else
            if new.status = old.status
                and new.transaction_id = old.transaction_id
                and new.product_id = old.product_id then
                return null;
            end if;
            v_product_ids := array[old.product_id, new.product_id];
            v_transaction_ids := array[old.transaction_id, new.transaction_id];
        end if;

        if tg_op <> 'DELETE' then
            if new.status = 'ACTIVE' then
                select t.product_id into v_transaction_product_id
                from public.transactions t
                where t.id = new.transaction_id;
                if v_transaction_product_id is distinct from new.product_id then
                    raise check_violation using message = 'reservation_product_must_match_transaction';
                end if;
            end if;
        end if;

    elsif tg_relid = 'public.disputes'::regclass then
        if tg_op = 'INSERT' then
            -- Also enforce initial shape on writes made by the table owner.
            if new.status is distinct from 'OPEN'
                or new.resolution is not null
                or new.resolved_by is not null
                or new.resolved_at is not null then
                raise check_violation using message = 'dispute_must_start_open';
            end if;
            v_transaction_ids := array[new.transaction_id];
        elsif tg_op = 'DELETE' then
            v_transaction_ids := array[old.transaction_id];
        else
            if new.transaction_id = old.transaction_id and new.status = old.status then
                return null;
            end if;
            v_transaction_ids := array[old.transaction_id, new.transaction_id];
        end if;

    elsif tg_relid = 'public.payment_obligations'::regclass then
        -- Both sides matter if reassigned. Deleting or changing a confirmed
        -- refund/deduction can make an old deposit outstanding again.
        if tg_op = 'INSERT' then
            v_transaction_ids := array[new.transaction_id];
        elsif tg_op = 'DELETE' then
            v_transaction_ids := array[old.transaction_id];
        else
            if new.transaction_id = old.transaction_id
                and new.status = old.status
                and new.obligation_type = old.obligation_type
                and new.amount = old.amount then
                return null;
            end if;
            v_transaction_ids := array[old.transaction_id, new.transaction_id];
        end if;
    else
        raise feature_not_supported using message = 'unexpected_listing_guard_table';
    end if;

    -- Resolve linked rows using the immutable transaction product association.
    if v_transaction_ids is not null then
        v_product_ids := coalesce(v_product_ids, array[]::uuid[]) || array(
            select t.product_id
            from public.transactions t
            where t.id = any (v_transaction_ids)
        );
    end if;

    if current_setting('transaction_isolation') <> 'read committed' then
        raise feature_not_supported using message = 'listing_guard_requires_read_committed';
    end if;

    for v_product_id in
        select distinct candidate.id
        from unnest(v_product_ids) as candidate(id)
        order by candidate.id
    loop
        select p.status into v_status
        from public.products p
        where p.id = v_product_id
        for no key update;

        if v_status = 'DELETED' and (
            (tg_relid = 'public.transactions'::regclass and tg_op = 'INSERT')
            or sharebox_listing_private.has_removal_blockers(v_product_id)
        ) then
            raise sqlstate 'PT409' using message = 'listing_already_removed';
        end if;
    end loop;

    -- The original caller policy already verified auth.uid(). Its statement
    -- snapshot can predate a close or participant change, so recheck the
    -- relationship and eligible state after locking the product.
    if tg_relid = 'public.disputes'::regclass and tg_op = 'INSERT' then
        if not exists (
            select 1
            from public.transactions t
            where t.id = new.transaction_id
              and new.opened_by in (t.owner_id, t.requester_id)
              and t.status in ('IN_PROGRESS', 'OVERDUE', 'HOLD')
        ) then
            raise insufficient_privilege using message = 'dispute_insert_not_authorized';
        end if;
    end if;

    return null;
end;
$body$
;

revoke all on function sharebox_listing_private.guard_related_write()
    from public, anon, authenticated, service_role
;

create trigger guard_listing_transaction_write
    after insert or update or delete on public.transactions
    for each row execute function sharebox_listing_private.guard_related_write()
;

create trigger guard_listing_reservation_write
    after insert or update or delete on public.rental_reservations
    for each row execute function sharebox_listing_private.guard_related_write()
;

create trigger guard_listing_payment_write
    after insert or update or delete on public.payment_obligations
    for each row execute function sharebox_listing_private.guard_related_write()
;

create trigger guard_listing_dispute_write
    after insert or update or delete on public.disputes
    for each row execute function sharebox_listing_private.guard_related_write()
;

notify pgrst, 'reload schema'
;

commit
;
