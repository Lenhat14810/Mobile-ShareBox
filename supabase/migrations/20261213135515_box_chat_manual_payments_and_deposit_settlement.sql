-- External payments only. No backfill of historical transactions.
alter table public.payment_confirmations add column payment_method text
    check (payment_method in ('CASH','BANK_TRANSFER','DEPOSIT_OFFSET'));

create unique index box_chat_payment_kind on public.payment_obligations(transaction_id, obligation_type)
where obligation_type in ('RENTAL_FEE','DEPOSIT','DEPOSIT_REFUND','DEPOSIT_DEDUCTION');

-- Called only from definer RPCs or the acceptance trigger. Recheck after locking.
create function sharebox_chat_private.lock_payment_rental(p_id uuid)
returns public.transactions language plpgsql security definer set search_path = '' as $$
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
    where t.id=p_id and t.id=thread.transaction_id and t.conversation_id=thread.id
      and (t.product_id,t.owner_id,t.requester_id)=(listing.id,thread.owner_id,thread.requester_id)
    for no key update;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    if rental.status not in ('ACCEPTED','IN_PROGRESS','OVERDUE','COMPLETED')
       or exists(select from public.disputes where transaction_id=p_id and status in ('OPEN','UNDER_REVIEW'))
       or exists(select from public.payment_obligations where transaction_id=p_id and status in ('DISPUTED','HOLD')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    end if;
    return rental;
end;
$$;

create function sharebox_chat_private.create_initial_payments()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    -- resolve_rental_request already holds the product, pair, thread and transaction locks.
    perform sharebox_chat_private.lock_payment_rental(new.id);
    if auth.uid() is distinct from new.owner_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,status,idempotency_key)
    select new.id,new.requester_id,new.owner_id,v.kind,v.amount,'PENDING',gen_random_uuid()
    from (values ('RENTAL_FEE',new.rental_fee),('DEPOSIT',new.deposit_amount)) v(kind,amount)
    where v.amount>0
    on conflict (transaction_id,obligation_type)
        where obligation_type in ('RENTAL_FEE','DEPOSIT','DEPOSIT_REFUND','DEPOSIT_DEDUCTION') do nothing;
    return new;
end;
$$;
create trigger box_chat_initial_payments after update of status on public.transactions
for each row when (new.status='ACCEPTED' and old.status is distinct from new.status)
execute function sharebox_chat_private.create_initial_payments();

create function public.box_chat_payment_obligations(p_transaction_id uuid)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := sharebox_chat_private.require_rental_write_access();
    result jsonb;
begin
    if not exists(select from public.transactions where id=p_transaction_id and actor in (owner_id,requester_id)) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    select jsonb_build_object('transaction_id',p_transaction_id,'obligations',
        coalesce(jsonb_agg(jsonb_build_object(
            'id',o.id,'payer_id',o.payer_id,'payee_id',o.payee_id,'obligation_type',o.obligation_type,
            'status',o.status,'amount',o.amount,'description',o.description,
            'confirmed_by',c.confirmed_by,'confirmed_at',c.confirmed_at,'confirmed_amount',c.confirmed_amount,
            'payment_method',c.payment_method,'note',c.note
        ) order by o.created_at,o.obligation_type),'[]'::jsonb))
    into result from public.payment_obligations o
    left join public.payment_confirmations c on c.obligation_id=o.id
    where o.transaction_id=p_transaction_id and actor in (o.payer_id,o.payee_id);
    return result;
end;
$$;

-- Unique confirmation and ledger constraints fail closed on inconsistent preexisting rows.
create function sharebox_chat_private.record_receipt(p_id uuid,p_method text,p_note text)
returns void language plpgsql security definer set search_path = '' as $$
declare
    ob public.payment_obligations;
    incoming text;
    outgoing text;
begin
    update public.payment_obligations set status='CONFIRMED',confirmed_at=clock_timestamp()
    where id=p_id and status='PENDING' and payee_id=auth.uid() returning * into strict ob;
    case ob.obligation_type
        when 'RENTAL_FEE' then incoming:='RENTAL_INCOME'; outgoing:='RENTAL_EXPENSE';
        when 'DEPOSIT' then incoming:='DEPOSIT_HELD'; outgoing:='DEPOSIT_PAID';
        when 'DEPOSIT_REFUND' then incoming:='DEPOSIT_REFUND_RECEIVED'; outgoing:='DEPOSIT_REFUND_PAID';
        when 'DEPOSIT_DEDUCTION' then incoming:='DEPOSIT_DEDUCTION_RECEIVED'; outgoing:='DEPOSIT_DEDUCTION_PAID';
        else raise sqlstate 'PT400' using message='payment_invalid';
    end case;
    insert into public.payment_confirmations(obligation_id,confirmed_by,confirmed_amount,payment_method,note,confirmed_at)
    values(ob.id,ob.payee_id,ob.amount,p_method,p_note,ob.confirmed_at);
    insert into public.finance_entries(user_id,transaction_id,obligation_id,entry_type,direction,amount)
    values(ob.payee_id,ob.transaction_id,ob.id,incoming,'IN',ob.amount),
          (ob.payer_id,ob.transaction_id,ob.id,outgoing,'OUT',ob.amount);
end;
$$;

create function public.confirm_box_chat_payment(p_obligation_id uuid,p_method text,p_note text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    tx uuid;
    ob public.payment_obligations;
    rental public.transactions;
begin
    select transaction_id into tx from public.payment_obligations
    where id=p_obligation_id and payee_id=auth.uid();
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    rental:=sharebox_chat_private.lock_payment_rental(tx);
    select * into ob from public.payment_obligations
    where id=p_obligation_id and transaction_id=tx and payee_id=auth.uid() for update;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    if p_method is null or p_method not in ('CASH','BANK_TRANSFER') or length(p_note)>500
       or ob.obligation_type not in ('RENTAL_FEE','DEPOSIT','DEPOSIT_REFUND')
       or (ob.obligation_type='DEPOSIT_REFUND' and rental.status<>'COMPLETED') then
        raise sqlstate 'PT400' using message='payment_invalid';
    end if;
    if ob.status='PENDING' then
        perform sharebox_chat_private.record_receipt(ob.id,p_method,nullif(btrim(p_note),''));
    elsif ob.status<>'CONFIRMED' or not exists (
        select from public.payment_confirmations c where c.obligation_id=ob.id
        and c.confirmed_by=ob.payee_id and c.payment_method=p_method
        and c.note is not distinct from nullif(btrim(p_note),'')
    ) then raise sqlstate 'PT409' using message='payment_conflict';
    end if;
    return public.box_chat_payment_obligations(tx);
end;
$$;

create function public.settle_box_chat_deposit(p_transaction_id uuid,p_refund_amount numeric,
    p_deduction_amount numeric,p_note text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    rental public.transactions := sharebox_chat_private.lock_payment_rental(p_transaction_id);
    deduction_id uuid;
    reason text := nullif(btrim(p_note),'');
begin
    if auth.uid() is distinct from rental.owner_id then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    if rental.status<>'COMPLETED' or not exists (
        select from sharebox_chat_private.rental_progress where transaction_id=rental.id
        and owner_return_at is not null and requester_return_at is not null
    ) then raise sqlstate 'PT409' using message='payment_conflict'; end if;
    if p_refund_amount is null or p_deduction_amount is null or length(p_note)>500
       or p_refund_amount<0 or p_deduction_amount<0
       or round(p_refund_amount,2)<>p_refund_amount or round(p_deduction_amount,2)<>p_deduction_amount
       or p_refund_amount+p_deduction_amount<>rental.deposit_amount then
        raise sqlstate 'PT400' using message='payment_invalid';
    end if;
    if rental.deposit_amount=0 then return public.box_chat_payment_obligations(rental.id); end if;
    if not exists (select from public.payment_obligations o where o.transaction_id=rental.id
        and o.obligation_type='DEPOSIT' and o.status='CONFIRMED' and o.amount=rental.deposit_amount
        and o.payer_id=rental.requester_id and o.payee_id=rental.owner_id) then
        raise sqlstate 'PT409' using message='payment_conflict';
    end if;
    -- A repeat must reproduce the complete original split, even after refund confirmation.
    if exists(select from public.payment_obligations where transaction_id=rental.id
              and obligation_type in ('DEPOSIT_REFUND','DEPOSIT_DEDUCTION')) then
        if exists(select from public.payment_obligations where transaction_id=rental.id
            and obligation_type in ('DEPOSIT_REFUND','DEPOSIT_DEDUCTION')
            and (description is distinct from reason or status not in ('PENDING','CONFIRMED')))
           or (select coalesce(sum(amount),0) from public.payment_obligations where transaction_id=rental.id
               and obligation_type='DEPOSIT_REFUND')<>p_refund_amount
           or (select coalesce(sum(amount),0) from public.payment_obligations where transaction_id=rental.id
               and obligation_type='DEPOSIT_DEDUCTION')<>p_deduction_amount then
            raise sqlstate 'PT409' using message='payment_conflict';
        end if;
        return public.box_chat_payment_obligations(rental.id);
    end if;
    if p_refund_amount>0 then
        insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,description,idempotency_key)
        values(rental.id,rental.owner_id,rental.requester_id,'DEPOSIT_REFUND',p_refund_amount,reason,gen_random_uuid());
    end if;
    if p_deduction_amount>0 then
        insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,description,idempotency_key)
        values(rental.id,rental.requester_id,rental.owner_id,'DEPOSIT_DEDUCTION',p_deduction_amount,reason,gen_random_uuid())
        returning id into deduction_id;
        perform sharebox_chat_private.record_receipt(deduction_id,'DEPOSIT_OFFSET',reason);
    end if;
    return public.box_chat_payment_obligations(rental.id);
end;
$$;

revoke all on function sharebox_chat_private.lock_payment_rental(uuid),
    sharebox_chat_private.create_initial_payments(),sharebox_chat_private.record_receipt(uuid,text,text),
    public.box_chat_payment_obligations(uuid),public.confirm_box_chat_payment(uuid,text,text),
    public.settle_box_chat_deposit(uuid,numeric,numeric,text) from public,anon,authenticated,service_role;
grant execute on function public.box_chat_payment_obligations(uuid),
    public.confirm_box_chat_payment(uuid,text,text),
    public.settle_box_chat_deposit(uuid,numeric,numeric,text) to authenticated;

do $publication$
begin
    if not exists(select from pg_publication_tables where pubname='supabase_realtime'
                  and schemaname='public' and tablename='payment_obligations') then
        alter publication supabase_realtime add table public.payment_obligations;
    end if;
end;
$publication$;
notify pgrst, 'reload schema';
