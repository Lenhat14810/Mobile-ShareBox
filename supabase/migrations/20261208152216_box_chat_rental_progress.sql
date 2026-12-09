-- Candidate only. Apply after 20261208072037 under the same reviewed owner.
begin;

-- The recorded Production baseline has ordinary administrative privileges on
-- disputes. They would bypass INSERT policy and trigger enforcement.
revoke truncate, trigger on public.disputes from public, anon, authenticated;

do $preflight$
declare
    ordinary_role text;
begin
    if current_user in ('anon','authenticated','authenticator','service_role')
       or current_setting('transaction_isolation') <> 'read committed'
       or to_regprocedure('sharebox_chat_private.create_box_chat_rent(uuid,uuid)') is null
       or to_regprocedure('sharebox_chat_private.require_rental_write_access()') is null
       or not exists (select 1 from pg_class where oid='sharebox_chat_private.rental_write_cohort'::regclass
                      and relrowsecurity and pg_get_userbyid(relowner)=current_user)
       or row_security_active('public.transactions'::regclass)
       or row_security_active('public.rental_reservations'::regclass)
       or row_security_active('public.disputes'::regclass)
       or row_security_active('public.ratings'::regclass)
       or not exists (select 1 from pg_class
           where oid in ('public.transactions'::regclass,'public.disputes'::regclass,'public.ratings'::regclass)
           group by relrowsecurity having relrowsecurity and count(*)=3)
       or not exists (select 1 from pg_publication where pubname='supabase_realtime') then
        raise exception 'Box Chat rental progress requires the reviewed deployment owner and baseline';
    end if;
    foreach ordinary_role in array array['anon','authenticated'] loop
        if has_any_column_privilege(ordinary_role,'public.transactions','INSERT,UPDATE')
           or has_table_privilege(ordinary_role,'public.transactions','DELETE,TRUNCATE,TRIGGER')
           or has_any_column_privilege(ordinary_role,'public.rental_reservations','INSERT,UPDATE')
           or has_table_privilege(ordinary_role,'public.rental_reservations','DELETE,TRUNCATE,TRIGGER')
           or has_any_column_privilege(ordinary_role,'public.disputes','UPDATE')
           or has_table_privilege(ordinary_role,'public.disputes','DELETE,TRUNCATE,TRIGGER') then
            raise exception 'Box Chat rental progress requires protected transaction, reservation and dispute writes';
        end if;
    end loop;
end;
$preflight$;

create table sharebox_chat_private.rental_progress (
    transaction_id uuid primary key references public.transactions(id) on delete restrict,
    owner_handover_at timestamptz,
    requester_handover_at timestamptz,
    requester_return_at timestamptz,
    owner_return_at timestamptz,
    check ((requester_return_at is null and owner_return_at is null)
        or (owner_handover_at is not null and requester_handover_at is not null))
);
alter table sharebox_chat_private.rental_progress enable row level security;
revoke all on sharebox_chat_private.rental_progress from public, anon, authenticated, service_role;

create function sharebox_chat_private.rental_progress_snapshot(p_transaction_id uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $body$
declare
    caller_id uuid := sharebox_chat_private.actor();
    result jsonb;
begin
    perform sharebox_chat_private.require_active(caller_id);
    select jsonb_build_object(
        'transaction_id',t.id, 'status',t.status, 'version',t.version,
        'owner_response_required',t.terms_snapshot @> '{"owner_response_required":true}',
        'request_deadline_at',t.request_deadline_at,
        'response_overdue',t.status='PENDING' and t.terms_snapshot @> '{"owner_response_required":true}'
            and t.request_deadline_at<=clock_timestamp(),
        'rental_write_allowed',exists (select 1 from sharebox_chat_private.rental_write_cohort c
            where c.actor_id=caller_id),
        'owner_handover',p.owner_handover_at is not null,
        'requester_handover',p.requester_handover_at is not null,
        'requester_return',p.requester_return_at is not null,
        'owner_return',p.owner_return_at is not null,
        'frozen',t.status in ('HOLD','DISPUTED') or exists (
            select 1 from public.disputes d where d.transaction_id=t.id and d.status in ('OPEN','UNDER_REVIEW')))
    into result
    from public.transactions t
    join public.conversations c on c.id=t.conversation_id and c.transaction_id=t.id
         and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id)
    left join sharebox_chat_private.rental_progress p on p.transaction_id=t.id
    where t.id=p_transaction_id and caller_id in (t.owner_id,t.requester_id)
        and t.terms_snapshot->>'type'='RENT';
    if result is null then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;
    return result;
end;
$body$;

-- The owner decides while pending. Either participant may record automatic lapse
-- on demand, using the same locked state and the server's deadline.
create function sharebox_chat_private.resolve_rental_request(
    p_transaction_id uuid, p_decision text, p_expected_version integer
)
returns jsonb language plpgsql security definer set search_path = ''
as $body$
declare
    actor_id uuid := sharebox_chat_private.require_rental_write_access();
    candidate public.transactions;
    rental public.transactions;
    listing public.products;
    thread public.conversations;
    decision_at timestamptz;
begin
    if p_decision is null or p_decision not in ('APPROVE','DECLINE','EXPIRE')
       or p_expected_version is null or p_expected_version<1 then
        raise sqlstate 'PT400' using message='rental_progress_invalid';
    end if;
    select t.* into candidate from public.transactions t
    where t.id=p_transaction_id and actor_id in (t.owner_id,t.requester_id);
    if not found then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;
    if p_decision<>'EXPIRE' and candidate.owner_id<>actor_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;

    listing:=sharebox_chat_private.lock_rent_product(candidate.conversation_id,actor_id);
    thread:=sharebox_chat_private.lock_thread(candidate.conversation_id,actor_id);
    select t.* into rental from public.transactions t
    where t.id=p_transaction_id and thread.transaction_id=t.id
      and t.conversation_id=thread.id and t.product_id=listing.id
      and (t.product_id,t.owner_id,t.requester_id)=(thread.product_id,thread.owner_id,thread.requester_id)
      and t.terms_snapshot @> '{"type":"RENT","owner_response_required":true}'
    for no key update;
    if not found then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;
    if p_decision<>'EXPIRE' and rental.owner_id<>actor_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    if rental.status='EXPIRED' and p_decision='EXPIRE' then
        return sharebox_chat_private.rental_progress_snapshot(rental.id);
    end if;
    if rental.status<>'PENDING' or rental.version<>p_expected_version then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    decision_at:=clock_timestamp();
    if decision_at>=rental.request_deadline_at then
        -- Return EXPIRED as the authoritative outcome so the expiry write commits.
        -- No reservation exists for a pending request under this contract.
        update public.transactions set status='EXPIRED',version=rental.version+1 where id=rental.id
        returning * into rental;
    elsif p_decision='EXPIRE' then
        raise sqlstate 'PT409' using message='rental_response_not_due';
    elsif exists (select 1 from public.disputes d where d.transaction_id=rental.id
                  and d.status in ('OPEN','UNDER_REVIEW')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    elsif p_decision='DECLINE' then
        update public.transactions set status='REJECTED',rejected_at=decision_at,version=rental.version+1
        where id=rental.id returning * into rental;
    else
        perform sharebox_chat_private.guard_write(thread,actor_id);
        -- Recheck the listing and dates, keeping the amounts fixed at formal submission.
        listing.daily_rate:=rental.daily_rate;
        listing.deposit_amount:=rental.deposit_amount;
        perform sharebox_chat_private.require_rent_available(
            listing,thread,rental.start_date,rental.end_date,rental.id);
        insert into public.rental_reservations(transaction_id,product_id,start_date,end_date,status)
        values(rental.id,listing.id,rental.start_date,rental.end_date,'ACTIVE');
        update public.transactions set status='ACCEPTED',accepted_at=decision_at,version=rental.version+1
        where id=rental.id returning * into rental;
    end if;
    perform sharebox_chat_private.append_rental_notice(thread.id,actor_id,rental.status);
    return sharebox_chat_private.rental_progress_snapshot(rental.id);
exception
    when exclusion_violation or unique_violation then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
end;
$body$;

-- Existing ordinary dispute inserts must share the product lock used below.
-- Recheck after waiting so a concurrent completed return cannot admit a stale dispute.
create function sharebox_chat_private.lock_rental_progress_dispute()
returns trigger language plpgsql security definer set search_path = ''
as $body$
declare
    listing_id uuid;
    phase text;
begin
    select t.product_id into listing_id
    from public.transactions t
    join public.conversations c on c.id=t.conversation_id and c.transaction_id=t.id
         and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id)
    where t.id=new.transaction_id and t.terms_snapshot->>'type'='RENT'
        and new.opened_by in (t.owner_id,t.requester_id)
        and (auth.uid() is null or auth.uid()=new.opened_by);
    if not found then return new; end if;
    if auth.uid() is not null and (new.status is distinct from 'OPEN'
        or new.resolution is not null or new.resolved_by is not null or new.resolved_at is not null) then
        raise sqlstate 'PT409' using message='rental_dispute_must_start_open';
    end if;
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    perform 1 from public.products p where p.id=listing_id for no key update;
    select t.status into phase from public.transactions t
    where t.id=new.transaction_id and new.opened_by in (t.owner_id,t.requester_id)
        and t.product_id=listing_id;
    if phase is null or phase not in ('IN_PROGRESS','OVERDUE','HOLD','DISPUTED') then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    return new;
end;
$body$;

create trigger box_chat_lock_rental_progress_dispute before insert on public.disputes
for each row execute function sharebox_chat_private.lock_rental_progress_dispute();

create function sharebox_chat_private.confirm_rental_progress(
    p_transaction_id uuid, p_phase text, p_expected_version integer
)
returns jsonb language plpgsql security definer set search_path = ''
as $body$
declare
    actor_id uuid := sharebox_chat_private.require_rental_write_access();
    listing_id uuid;
    thread_id uuid;
    thread public.conversations;
    rental public.transactions;
    progress sharebox_chat_private.rental_progress;
    is_owner boolean;
    already_recorded boolean;
    next_status text;
    confirmed_at timestamptz;
begin
    if p_phase is null or p_phase not in ('HANDOVER','RETURN')
       or p_expected_version is null or p_expected_version < 1 then
        raise sqlstate 'PT400' using message='rental_progress_invalid';
    end if;
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    select t.product_id,t.conversation_id into listing_id,thread_id from public.transactions t
    where t.id=p_transaction_id and actor_id in (t.owner_id,t.requester_id);
    if not found then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;

    -- Product, pair and conversation before transaction, progress and reservation.
    -- The lifecycle notice also updates the conversation through its preview trigger.
    perform 1 from public.products p where p.id=listing_id for no key update;
    thread:=sharebox_chat_private.lock_thread(thread_id,actor_id);
    select t.* into rental from public.transactions t
    where t.id=p_transaction_id and thread.transaction_id=t.id and t.conversation_id=thread.id
      and (t.product_id,t.owner_id,t.requester_id)=(thread.product_id,thread.owner_id,thread.requester_id)
      and t.product_id=listing_id
      and actor_id in (t.owner_id,t.requester_id) and t.terms_snapshot->>'type'='RENT'
    for no key update;
    if not found then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;

    select p.* into progress from sharebox_chat_private.rental_progress p
    where p.transaction_id=rental.id for no key update;
    is_owner := rental.owner_id=actor_id;
    already_recorded := case
        when p_phase='HANDOVER' and is_owner then progress.owner_handover_at is not null
        when p_phase='HANDOVER' then progress.requester_handover_at is not null
        when is_owner then progress.owner_return_at is not null
        else progress.requester_return_at is not null end;
    if already_recorded then
        return sharebox_chat_private.rental_progress_snapshot(rental.id);
    end if;
    if rental.status in ('HOLD','DISPUTED') or exists (
        select 1 from public.disputes d where d.transaction_id=rental.id and d.status in ('OPEN','UNDER_REVIEW')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    end if;
    if rental.version<>p_expected_version then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    if (p_phase='HANDOVER' and rental.status<>'ACCEPTED')
       or (p_phase='RETURN' and (rental.status not in ('IN_PROGRESS','OVERDUE')
            or progress.owner_handover_at is null or progress.requester_handover_at is null)) then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    perform 1 from public.rental_reservations r where r.transaction_id=rental.id
        and r.product_id=listing_id and r.status='ACTIVE'
        and (r.start_date,r.end_date)=(rental.start_date,rental.end_date) for no key update;
    if not found then raise sqlstate 'PT409' using message='rental_progress_conflict'; end if;

    confirmed_at := clock_timestamp();
    if p_phase='HANDOVER' then
        insert into sharebox_chat_private.rental_progress as prior
            (transaction_id,owner_handover_at,requester_handover_at)
        values (rental.id,case when is_owner then confirmed_at end,
            case when not is_owner then confirmed_at end)
        on conflict (transaction_id) do update set
            owner_handover_at=coalesce(prior.owner_handover_at,excluded.owner_handover_at),
            requester_handover_at=coalesce(prior.requester_handover_at,excluded.requester_handover_at)
        returning * into progress;
    else
        -- Update the locked row. A proposed INSERT with only return evidence
        -- would fail the handover CHECK before ON CONFLICT reached the old row.
        update sharebox_chat_private.rental_progress p set
            requester_return_at=case when not is_owner then confirmed_at else p.requester_return_at end,
            owner_return_at=case when is_owner then confirmed_at else p.owner_return_at end
        where p.transaction_id=rental.id
        returning * into progress;
        if not found then raise sqlstate 'PT409' using message='rental_progress_conflict'; end if;
    end if;

    next_status := rental.status;
    if p_phase='HANDOVER' and progress.owner_handover_at is not null and progress.requester_handover_at is not null then
        next_status := 'IN_PROGRESS';
    elsif p_phase='RETURN' and progress.requester_return_at is not null and progress.owner_return_at is not null then
        next_status := 'COMPLETED';
        update public.rental_reservations set status='RELEASED',released_at=confirmed_at
        where transaction_id=rental.id and status='ACTIVE';
        if not found then raise sqlstate 'PT409' using message='rental_progress_conflict'; end if;
    end if;
    -- Every new confirmation updates the version, making it a Realtime invalidation.
    update public.transactions set status=next_status,version=rental.version+1 where id=rental.id;
    if next_status<>rental.status then
        perform sharebox_chat_private.append_rental_notice(thread.id,actor_id,next_status);
    end if;
    return sharebox_chat_private.rental_progress_snapshot(rental.id);
end;
$body$;

create function public.box_chat_rental_progress(p_transaction_id uuid)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.rental_progress_snapshot(p_transaction_id); $$;

create function public.confirm_box_chat_rental_progress(p_transaction_id uuid,p_phase text,p_expected_version integer)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.confirm_rental_progress(p_transaction_id,p_phase,p_expected_version); $$;

create function public.resolve_box_chat_rent(p_transaction_id uuid,p_decision text,p_expected_version integer)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.resolve_rental_request(p_transaction_id,p_decision,p_expected_version); $$;

-- An existing permissive ratings policy checks COMPLETED but not how or when it was reached.
-- Narrow only participant INSERTs for linked Box Chat RENT. Keep historical policy for other rentals.
create function sharebox_chat_private.rental_rating_window_allows(p_transaction_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $body$
    select exists (
        select 1 from public.transactions t
        left join public.conversations c on c.id=t.conversation_id and c.transaction_id=t.id
            and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id)
        left join sharebox_chat_private.rental_progress p on p.transaction_id=t.id
        where t.id=p_transaction_id and (select auth.uid()) in (t.owner_id,t.requester_id)
          and (c.id is null or t.terms_snapshot->>'type' is distinct from 'RENT'
               or (p.owner_return_at is not null and p.requester_return_at is not null
                   and statement_timestamp()<greatest(p.owner_return_at,p.requester_return_at)+interval '48 hours'))
    );
$body$;

revoke all on function sharebox_chat_private.lock_rental_progress_dispute(),
    sharebox_chat_private.rental_progress_snapshot(uuid),sharebox_chat_private.confirm_rental_progress(uuid,text,integer),
    sharebox_chat_private.resolve_rental_request(uuid,text,integer),public.resolve_box_chat_rent(uuid,text,integer),
    sharebox_chat_private.rental_rating_window_allows(uuid),
    public.box_chat_rental_progress(uuid),public.confirm_box_chat_rental_progress(uuid,text,integer)
    from public, anon, authenticated, service_role;
grant execute on function sharebox_chat_private.rental_progress_snapshot(uuid),
    sharebox_chat_private.confirm_rental_progress(uuid,text,integer),
    sharebox_chat_private.resolve_rental_request(uuid,text,integer),public.resolve_box_chat_rent(uuid,text,integer),
    sharebox_chat_private.rental_rating_window_allows(uuid),public.box_chat_rental_progress(uuid),
    public.confirm_box_chat_rental_progress(uuid,text,integer) to authenticated;

create policy box_chat_rental_rating_window on public.ratings as restrictive for insert to authenticated
with check (sharebox_chat_private.rental_rating_window_allows(transaction_id));

do $check$
declare
    role_name text;
begin
    foreach role_name in array array['anon','service_role'] loop
        if has_function_privilege(role_name,'public.resolve_box_chat_rent(uuid,text,integer)','EXECUTE')
           or has_function_privilege(role_name,'public.confirm_box_chat_rental_progress(uuid,text,integer)','EXECUTE')
           or has_function_privilege(role_name,'sharebox_chat_private.resolve_rental_request(uuid,text,integer)','EXECUTE')
           or has_function_privilege(role_name,'sharebox_chat_private.confirm_rental_progress(uuid,text,integer)','EXECUTE') then
            raise exception 'Unexpected rental progress execute privilege for %',role_name;
        end if;
    end loop;
    if has_function_privilege('authenticated','sharebox_chat_private.lock_rental_progress_dispute()','EXECUTE') then
        raise exception 'Unexpected direct dispute trigger access';
    end if;
end;
$check$;

do $publication$
begin
    if not exists (select 1 from pg_publication_tables
                   where pubname='supabase_realtime' and schemaname='public' and tablename='transactions') then
        alter publication supabase_realtime add table public.transactions;
    end if;
end;
$publication$;

notify pgrst,'reload schema';
commit;
