-- Business rule 6.1. Lock product, participant pair, then the existing conversation.
create function sharebox_chat_private.request_box_chat_rent(p_thread uuid, p_start date, p_end date)
returns public.transactions language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.require_rental_write_access();
    listing public.products := sharebox_chat_private.lock_rent_product(p_thread, actor_id);
    thread public.conversations := sharebox_chat_private.lock_thread(p_thread, actor_id);
    submitted_at timestamptz;
    rental public.transactions;
begin
    if actor_id is distinct from thread.requester_id or actor_id = thread.owner_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    perform sharebox_chat_private.guard_write(thread, actor_id);
    if thread.transaction_id is not null or exists (
        select 1 from public.transactions t where t.conversation_id = thread.id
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
    where id = thread.id and transaction_id is null;
    if not found then
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.append_rental_notice(thread.id, actor_id, rental.status);
    return rental;
exception
    when exclusion_violation then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
end;
$$;

create function public.request_box_chat_rent(p_thread uuid, p_start date, p_end date)
returns public.transactions language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.request_box_chat_rent(p_thread, p_start, p_end); $$;

-- Preserve historical offers and retire both entry points at both privilege boundaries.
revoke execute on function
    public.offer_box_chat_rent(uuid,date,date), sharebox_chat_private.offer_box_chat_rent(uuid,date,date),
    public.create_box_chat_rent(uuid,uuid), sharebox_chat_private.create_box_chat_rent(uuid,uuid),
    public.request_box_chat_rent(uuid,date,date), sharebox_chat_private.request_box_chat_rent(uuid,date,date)
from public, anon, authenticated, service_role;
grant execute on function public.request_box_chat_rent(uuid,date,date),
    sharebox_chat_private.request_box_chat_rent(uuid,date,date) to authenticated;
notify pgrst, 'reload schema';
