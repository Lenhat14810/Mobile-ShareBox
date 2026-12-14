-- Availability mirrors require_rent_available, including its inclusive soft holds.
create function public.get_product_booked_ranges(p_product_id uuid)
returns table(start_date date, end_date date, status text)
language plpgsql stable security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    today date := (statement_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;
begin
    if actor is null or not exists (
        select 1 from public.products p where p.id = p_product_id
          and (p.status = 'PUBLISHED' or (p.owner_id = actor and p.status = 'HIDDEN'))
    ) then
        raise sqlstate 'PT403' using message = 'listing_unavailable';
    end if;
    return query
    with busy as (
        select r.start_date, r.end_date, true as reserved
        from public.rental_reservations r
        where r.product_id = p_product_id and r.status = 'ACTIVE' and r.end_date >= today
        union all
        -- Only effective date holds. Never expose transaction state or party identifiers.
        select t.start_date, t.end_date, false
        from public.transactions t
        where t.product_id = p_product_id and t.end_date >= today
          and t.status not in ('REJECTED','EXPIRED','CANCELLED')
          and not (t.status = 'PENDING' and t.terms_snapshot @> '{"owner_response_required":true}'
                   and t.request_deadline_at <= statement_timestamp())
    )
    select b.start_date, b.end_date, case when bool_or(b.reserved) then 'ACTIVE' else 'HELD' end
    from busy b group by b.start_date, b.end_date order by b.start_date, b.end_date;
end;
$$;
revoke all on function public.get_product_booked_ranges(uuid) from public, anon;
grant execute on function public.get_product_booked_ranges(uuid) to authenticated;

create function public.get_my_finance_summary()
returns jsonb language plpgsql stable security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null then
        raise sqlstate 'PT403' using message = 'authentication_required';
    end if;
    return (
        with ledger as (
            select id, transaction_id, entry_type, direction, amount, created_at
            from public.finance_entries where user_id = actor
        ), held as (
            -- A pending refund is still held. Only posted offsets reduce the balance.
            select transaction_id, greatest(0, sum(case
                when entry_type = 'DEPOSIT_HELD' and direction = 'IN' then amount
                when entry_type = 'DEPOSIT_REFUND_PAID' and direction = 'OUT' then -amount
                when entry_type = 'DEPOSIT_DEDUCTION_RECEIVED' and direction = 'IN' then -amount
                else 0 end)) as balance
            from ledger group by transaction_id
        ), pending as (
            select obligation_type, amount, payee_id, payer_id
            from public.payment_obligations
            where status = 'PENDING' and (payee_id = actor or payer_id = actor)
        ), recent as (
            select id, entry_type, direction, amount, created_at
            from ledger order by created_at desc, id limit 20
        )
        select jsonb_build_object(
            'net_revenue', coalesce((select sum(case
                when entry_type = 'RENTAL_INCOME' and direction = 'IN' then amount
                when entry_type = 'RENTAL_REFUND_PAID' and direction = 'OUT' then -amount
                else 0 end) from ledger),0),
            'held_deposits', coalesce((select sum(balance) from held),0),
            'receivables', coalesce((select sum(amount) from pending
                where payee_id = actor and obligation_type in ('RENTAL_FEE','DEPOSIT','RENTAL_REFUND')),0),
            'pending_refunds', coalesce((select sum(amount) from pending
                where payer_id = actor and obligation_type = 'DEPOSIT_REFUND'),0),
            'entries', coalesce((select jsonb_agg(to_jsonb(r) order by r.created_at desc, r.id) from recent r),'[]'::jsonb)
        )
    );
end;
$$;
revoke all on function public.get_my_finance_summary() from public, anon;
grant execute on function public.get_my_finance_summary() to authenticated;
