-- Keep the original signatures, ownership, EXECUTE grants and participant checks.
CREATE OR REPLACE FUNCTION sharebox_chat_private.request_box_chat_rent(p_thread uuid, p_start date, p_end date)
 RETURNS public.transactions
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
    actor_id uuid := sharebox_chat_private.actor();
    listing public.products;
    thread public.conversations;
    submitted_at timestamptz;
    rental public.transactions;
begin
    perform sharebox_chat_private.require_active(actor_id);
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='chat_isolation_unsupported';
    end if;
    listing := sharebox_chat_private.lock_rent_product(p_thread, actor_id);
    thread := sharebox_chat_private.lock_thread(p_thread, actor_id);
    if actor_id is distinct from thread.requester_id or actor_id = thread.owner_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    perform sharebox_chat_private.guard_write(thread, actor_id);
    -- The conversation points to the latest rental. Older rentals retain conversation_id.
    -- Product, pair and thread are already locked in the normal order.
    if thread.transaction_id is not null then
        select t.* into rental from public.transactions t
        where t.id = thread.transaction_id and t.conversation_id = thread.id
          and (t.product_id,t.owner_id,t.requester_id) = (listing.id,thread.owner_id,actor_id)
        for no key update;
        if not found then
            raise sqlstate 'PT409' using message='chat_rent_link_conflict';
        end if;
        -- A pending request has no reservation. Retire it before moving the pointer.
        if rental.status='PENDING' and rental.terms_snapshot @> '{"type":"RENT","owner_response_required":true}'
           and rental.request_deadline_at <= clock_timestamp() then
            update public.transactions set status='EXPIRED', version=version+1 where id=rental.id;
            perform sharebox_chat_private.append_rental_notice(thread.id, actor_id, 'EXPIRED');
        end if;
    end if;
    if exists (
        select 1 from public.transactions t where t.conversation_id = thread.id
          and (t.status not in ('CANCELLED','REJECTED','EXPIRED','COMPLETED')
               or exists (select 1 from public.disputes d where d.transaction_id=t.id
                          and d.status in ('OPEN','UNDER_REVIEW')))
    ) then
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.require_rent_available(listing, thread, p_start, p_end);
    submitted_at := clock_timestamp();
    insert into public.transactions (
        conversation_id, product_id, owner_id, requester_id, start_date, end_date,
        daily_rate, rental_fee, deposit_amount, product_snapshot, terms_snapshot,
        status, created_at, request_deadline_at, idempotency_key
    ) values (
        thread.id, listing.id, thread.owner_id, actor_id, p_start, p_end,
        listing.daily_rate, listing.daily_rate * (p_end - p_start + 1), listing.deposit_amount,
        jsonb_build_object('id', listing.id, 'title', listing.title),
        jsonb_build_object('type', 'RENT', 'days', p_end - p_start + 1,
                           'dates_inclusive', true, 'owner_response_required', true),
        'PENDING', submitted_at, submitted_at + interval '48 hours', gen_random_uuid()
    ) returning * into rental;
    update public.conversations set transaction_id = rental.id
    where id = thread.id and transaction_id is not distinct from thread.transaction_id;
    if not found then
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.append_rental_notice(thread.id, actor_id, rental.status);
    return rental;
exception
    when exclusion_violation then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
end;
$function$
;

-- History uses the immutable transaction -> thread association and matching parties.
-- Retain progress reads, rating deadline, dispute validation and historical refunds.
CREATE OR REPLACE FUNCTION sharebox_chat_private.rental_progress_snapshot(p_transaction_id uuid)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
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
    join public.conversations c on c.id=t.conversation_id and (c.transaction_id=t.id or t.status in ('CANCELLED','REJECTED','EXPIRED','COMPLETED'))
         and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id)
    left join sharebox_chat_private.rental_progress p on p.transaction_id=t.id
    where t.id=p_transaction_id and caller_id in (t.owner_id,t.requester_id)
        and t.terms_snapshot->>'type'='RENT';
    if result is null then raise sqlstate 'PT404' using message='rental_progress_unavailable'; end if;
    return result;
end;
$function$
;

CREATE OR REPLACE FUNCTION sharebox_chat_private.rental_rating_window_allows(p_transaction_id uuid)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
    select exists (
        select 1 from public.transactions t
        left join public.conversations c on c.id=t.conversation_id and (c.transaction_id=t.id or t.status in ('CANCELLED','REJECTED','EXPIRED','COMPLETED'))
            and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id)
        left join sharebox_chat_private.rental_progress p on p.transaction_id=t.id
        where t.id=p_transaction_id and (select auth.uid()) in (t.owner_id,t.requester_id)
          and (c.id is null or t.terms_snapshot->>'type' is distinct from 'RENT'
               or (p.owner_return_at is not null and p.requester_return_at is not null
                   and statement_timestamp()<greatest(p.owner_return_at,p.requester_return_at)+interval '48 hours'))
    );
$function$
;

CREATE OR REPLACE FUNCTION sharebox_chat_private.lock_rental_progress_dispute()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
    listing_id uuid;
    phase text;
begin
    select t.product_id into listing_id
    from public.transactions t
    join public.conversations c on c.id=t.conversation_id and (c.transaction_id=t.id or t.status in ('CANCELLED','REJECTED','EXPIRED','COMPLETED'))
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
$function$
;

CREATE OR REPLACE FUNCTION sharebox_chat_private.lock_payment_rental(p_id uuid)
 RETURNS public.transactions
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
    actor uuid := sharebox_chat_private.require_rental_write_access();
    thread_id uuid;
    listing public.products;
    thread public.conversations;
    rental public.transactions;
begin
    select conversation_id into thread_id from public.transactions
    where id=p_id and actor in (owner_id, requester_id);
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    listing := sharebox_chat_private.lock_rent_product(thread_id,actor);
    thread := sharebox_chat_private.lock_thread(thread_id,actor);
    select * into rental from public.transactions t
    where t.id=p_id and (t.id=thread.transaction_id or t.status in ('CANCELLED','COMPLETED')) and t.conversation_id=thread.id
      and (t.product_id,t.owner_id,t.requester_id)=(listing.id,thread.owner_id,thread.requester_id)
    for no key update;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    if rental.status not in ('ACCEPTED','IN_PROGRESS','OVERDUE','COMPLETED','CANCELLED')
       or exists(select from public.disputes where transaction_id=p_id and status in ('OPEN','UNDER_REVIEW'))
       or exists(select from public.payment_obligations where transaction_id=p_id and status in ('DISPUTED','HOLD')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    end if;
    return rental;
end;
$function$
;
