-- Role provisioning is a separate, privileged action. Never accept user metadata.
alter table public.profiles add column is_admin boolean not null default false;
revoke insert (is_admin), update (is_admin) on public.profiles from public, anon, authenticated;
create function sharebox_chat_private.guard_admin_flag() returns trigger
language plpgsql security invoker set search_path='' as $$
begin
    if (tg_op='INSERT' and new.is_admin) or
       (tg_op='UPDATE' and new.is_admin is distinct from old.is_admin) then
        if current_user not in ('postgres','service_role') or auth.uid() is not null then
            raise sqlstate 'PT403' using message='protected_profile_role';
        end if;
    end if;
    return new;
end;
$$;
revoke execute on function sharebox_chat_private.guard_admin_flag() from public,anon,authenticated;
create trigger protect_profile_admin before insert or update of is_admin on public.profiles
for each row execute function sharebox_chat_private.guard_admin_flag();

-- A private bucket stays private. Only attached, uploader-owned objects are readable.
create function sharebox_chat_private.admin_evidence_path(path text, uploader text)
returns boolean language sql stable security definer set search_path='' as $$
    select exists (
        select from public.profiles a join auth.users u on u.id=a.id
        where a.id=auth.uid() and a.is_admin and u.email_confirmed_at is not null
          and u.deleted_at is null and not coalesce(u.is_anonymous,false)
          and (u.banned_until is null or u.banned_until<=now())
    ) and exists (
        select from public.dispute_evidences e join public.disputes d on d.id=e.dispute_id
        join public.transactions t on t.id=d.transaction_id
        where e.storage_path=path and e.submitted_by::text=uploader
          and e.submitted_by in (t.owner_id,t.requester_id)
          and path ~ ('^'||e.dispute_id::text||'/'||e.submitted_by::text||'/[a-zA-Z0-9_-]{1,100}[.](jpg|jpeg|png|webp)$')
    );
$$;
revoke execute on function sharebox_chat_private.admin_evidence_path(text,text) from public,anon;
grant execute on function sharebox_chat_private.admin_evidence_path(text,text) to authenticated;
create policy arbitration_evidence_read on storage.objects for select to authenticated
using (bucket_id='dispute-evidence' and sharebox_chat_private.admin_evidence_path(name,owner_id));

create function public.admin_list_disputes() returns jsonb
language plpgsql stable security definer set search_path='' as $$
begin
    if not exists (select 1 from public.profiles where id=auth.uid() and is_admin=true) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());
    return coalesce((
        select jsonb_agg(jsonb_build_object(
            'id',d.id,'transaction_id',t.id,'transaction_status',t.status,'product_id',t.product_id,
            'title',coalesce(nullif(t.product_snapshot->>'title',''),p.title),
            'start_date',t.start_date,'end_date',t.end_date,'rental_fee',t.rental_fee,'deposit_amount',t.deposit_amount,
            'owner_id',t.owner_id,'owner_name',o.display_name,'requester_id',t.requester_id,'requester_name',r.display_name,
            'opened_by',d.opened_by,'created_at',d.created_at,'reason',d.reason,'description',d.description,
            'status',d.status,'resolution',d.resolution,'resolved_by',d.resolved_by,'resolved_at',d.resolved_at,
            'refund',coalesce((select sum(amount) from public.payment_obligations where transaction_id=t.id
                and obligation_type='DEPOSIT_REFUND' and status<>'CANCELLED'),0),
            'deduction',coalesce((select sum(amount) from public.payment_obligations where transaction_id=t.id
                and obligation_type='DEPOSIT_DEDUCTION' and status='CONFIRMED'),0),
            'evidence',coalesce((select jsonb_agg(jsonb_build_object(
                'submitted_by',e.submitted_by,'description',e.description,'created_at',e.created_at,
                'storage_path',case when sharebox_chat_private.admin_evidence_path(e.storage_path,e.submitted_by::text)
                    then e.storage_path end) order by e.created_at,e.id)
                from public.dispute_evidences e where e.dispute_id=d.id),'[]'::jsonb)
        ) order by (d.status in ('OPEN','UNDER_REVIEW')) desc,d.created_at desc,d.id)
        from public.disputes d join public.transactions t on t.id=d.transaction_id
        join public.products p on p.id=t.product_id
        left join public.profiles o on o.id=t.owner_id left join public.profiles r on r.id=t.requester_id
    ),'[]'::jsonb);
end;
$$;
revoke execute on function public.admin_list_disputes() from public,anon;
grant execute on function public.admin_list_disputes() to authenticated;

-- Avoid the normal completion prompt to rate when the administrator closes a case.
-- Preserve all other event branches, and fail closed if the deployed trigger has drifted.
do $migration$
declare
    original text;
begin
    select pg_get_functiondef(oid) into strict original from pg_proc
    where oid='public.trg_notify_transaction_event()'::regprocedure and md5(prosrc)='5e85cbbdad6a5e139109f4285aa0ab18';
    if position('CASE NEW.status' in original)=0 then raise exception 'notification_trigger_changed'; end if;
    execute replace(original,'CASE NEW.status',$branch$
        if new.status='COMPLETED' and old.status in ('DISPUTED','HOLD','IN_PROGRESS','OVERDUE')
          and exists(select from public.disputes where transaction_id=new.id and status='RESOLVED'
                     and resolved_by=auth.uid()) then
            perform public.fn_enqueue_notification(new.owner_id,'Đã có phán quyết',v_product_title,'DISPUTE',new.id);
            perform public.fn_enqueue_notification(new.requester_id,'Đã có phán quyết',v_product_title,'DISPUTE',new.id);
            return new;
        end if;
        CASE NEW.status$branch$);
end;
$migration$;

create function public.resolve_dispute_by_admin(p_dispute_id uuid,p_refund_amount numeric,
    p_deduction_amount numeric,p_resolution_note text) returns jsonb
language plpgsql security definer set search_path='' as $$
declare
    actor uuid:=auth.uid();
    t public.transactions;
    d public.disputes;
    note text:=nullif(regexp_replace(p_resolution_note,'^[[:space:]]+|[[:space:]]+$','','g'),'');
    offset_id uuid;
    decision_time timestamptz;
begin
    if not exists (select 1 from public.profiles where id=auth.uid() and is_admin=true) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());
    if note is null or length(note)>2000 or p_refund_amount is null or p_deduction_amount is null
        or p_refund_amount<0 or p_deduction_amount<0 or p_refund_amount>9999999999.99
        or p_deduction_amount>9999999999.99 or trunc(p_refund_amount)<>p_refund_amount
        or trunc(p_deduction_amount)<>p_deduction_amount then
        raise sqlstate 'PT400' using message='invalid_ruling';
    end if;
    select x.* into t from public.transactions x join public.disputes s on s.transaction_id=x.id
    where s.id=p_dispute_id;
    if not found then raise sqlstate 'PT404' using message='dispute_not_found'; end if;
    if actor in (t.owner_id,t.requester_id) then raise sqlstate 'PT403' using message='conflict_of_interest'; end if;

    -- Same order as rental/payment writers. Recheck immutable links after locks.
    perform 1 from public.products where id=t.product_id and owner_id=t.owner_id for no key update;
    if not found then raise sqlstate 'PT409' using message='invalid_listing'; end if;
    perform sharebox_chat_private.lock_pair(t.owner_id,t.requester_id);
    perform 1 from public.conversations c where c.id=t.conversation_id and c.transaction_id=t.id
        and (c.product_id,c.owner_id,c.requester_id)=(t.product_id,t.owner_id,t.requester_id) for update;
    if not found then raise sqlstate 'PT409' using message='invalid_thread'; end if;
    select x.* into strict t from public.transactions x where x.id=t.id
        and (x.conversation_id,x.product_id,x.owner_id,x.requester_id)=(t.conversation_id,t.product_id,t.owner_id,t.requester_id)
        for no key update;
    select * into strict d from public.disputes where id=p_dispute_id and transaction_id=t.id for update;
    perform 1 from public.profiles where id=actor and is_admin for share;
    if not found then raise sqlstate 'PT403' using message='admin_required'; end if;
    if d.status not in ('OPEN','UNDER_REVIEW') or t.status not in ('HOLD','DISPUTED','IN_PROGRESS','OVERDUE')
       or d.opened_by not in (t.owner_id,t.requester_id) then
        raise sqlstate 'PT409' using message='dispute_closed';
    end if;
    if p_refund_amount+p_deduction_amount<>t.deposit_amount then
        raise sqlstate 'PT400' using message='invalid_split';
    end if;
    perform 1 from public.payment_obligations where transaction_id=t.id order by id for update;
    if exists(select from public.payment_obligations where transaction_id=t.id and
       obligation_type in ('DEPOSIT_REFUND','DEPOSIT_DEDUCTION','RENTAL_REFUND')) then
        raise sqlstate 'PT409' using message='settlement_exists';
    end if;
    -- Never allocate an unconfirmed transfer. Require the original paired receipt.
    if t.deposit_amount>0 and not exists (
        select from public.payment_obligations o join public.payment_confirmations c on c.obligation_id=o.id
        join public.finance_entries h on h.obligation_id=o.id and h.transaction_id=t.id and h.user_id=t.owner_id
            and h.entry_type='DEPOSIT_HELD' and h.direction='IN' and h.amount=o.amount
        join public.finance_entries paid on paid.obligation_id=o.id and paid.transaction_id=t.id and paid.user_id=t.requester_id
            and paid.entry_type='DEPOSIT_PAID' and paid.direction='OUT' and paid.amount=o.amount
        where o.transaction_id=t.id and o.obligation_type='DEPOSIT' and o.status='CONFIRMED'
          and o.amount=t.deposit_amount and o.payer_id=t.requester_id and o.payee_id=t.owner_id
          and c.confirmed_by=t.owner_id and c.confirmed_amount=o.amount
    ) then raise sqlstate 'PT409' using message='deposit_not_received'; end if;
    if exists (select from public.payment_obligations where transaction_id=t.id and obligation_type='DEPOSIT'
          and (status<>'CONFIRMED' or amount<>t.deposit_amount)) then
        raise sqlstate 'PT409' using message='inconsistent_deposit';
    end if;
    decision_time:=now();
    update public.payment_obligations set status='PENDING' where transaction_id=t.id and status in ('HOLD','DISPUTED')
        and obligation_type='RENTAL_FEE';
    -- A ruling orders a refund. Only the requester can confirm actual external receipt.
    if p_refund_amount>0 then
        insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,status,idempotency_key,description)
        values(t.id,t.owner_id,t.requester_id,'DEPOSIT_REFUND',p_refund_amount,'PENDING',gen_random_uuid(),note);
    end if;
    if p_deduction_amount>0 then
        insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,status,idempotency_key,confirmed_at,description)
        values(t.id,t.requester_id,t.owner_id,'DEPOSIT_DEDUCTION',p_deduction_amount,'CONFIRMED',gen_random_uuid(),decision_time,note)
        returning id into offset_id;
        -- A deposit offset is not a new cash transfer. Record the actual adjudicator.
        insert into public.payment_confirmations(obligation_id,confirmed_by,confirmed_amount,payment_method,note,confirmed_at)
        values(offset_id,actor,p_deduction_amount,'DEPOSIT_OFFSET',left(note,500),decision_time);
        insert into public.finance_entries(user_id,transaction_id,obligation_id,entry_type,direction,amount)
        values(t.owner_id,t.id,offset_id,'DEPOSIT_DEDUCTION_RECEIVED','IN',p_deduction_amount),
              (t.requester_id,t.id,offset_id,'DEPOSIT_DEDUCTION_PAID','OUT',p_deduction_amount);
    end if;
    update public.disputes set status='RESOLVED',resolution=note,resolved_by=actor,resolved_at=decision_time where id=d.id;
    update public.rental_reservations set status='RELEASED',released_at=decision_time
      where transaction_id=t.id and status='ACTIVE';
    -- This fires both dispute notifications. Never synthesize either party's return timestamp.
    update public.transactions set status='COMPLETED',version=version+1 where id=t.id;
    return jsonb_build_object('id',d.id,'status','RESOLVED','refund',p_refund_amount,'deduction',p_deduction_amount);
end;
$$;
revoke execute on function public.resolve_dispute_by_admin(uuid,numeric,numeric,text) from public,anon;
grant execute on function public.resolve_dispute_by_admin(uuid,numeric,numeric,text) to authenticated;
