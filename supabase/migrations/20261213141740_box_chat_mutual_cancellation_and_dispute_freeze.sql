-- All rental writes share the existing product -> pair -> thread -> transaction order.
create function sharebox_chat_private.lock_case_rental(p_id uuid)
returns public.transactions language plpgsql security definer set search_path='' as $$
declare
    actor uuid := sharebox_chat_private.require_rental_write_access();
    thread_id uuid;
    listing public.products;
    thread public.conversations;
    rental public.transactions;
begin
    select conversation_id into thread_id from public.transactions
    where id=p_id and actor in (owner_id,requester_id);
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    listing:=sharebox_chat_private.lock_rent_product(thread_id,actor);
    thread:=sharebox_chat_private.lock_thread(thread_id,actor);
    select t.* into rental from public.transactions t
    where t.id=p_id and t.id=thread.transaction_id and t.conversation_id=thread.id
      and (t.product_id,t.owner_id,t.requester_id)=(listing.id,thread.owner_id,thread.requester_id)
    for no key update;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    return rental;
end;
$$;

create function sharebox_chat_private.finish_cancellation(t public.transactions)
returns void language plpgsql security definer set search_path='' as $$
begin
    update public.rental_reservations set status='RELEASED',released_at=clock_timestamp()
    where transaction_id=t.id and status='ACTIVE';
    update public.payment_obligations set status='CANCELLED'
    where transaction_id=t.id and status='PENDING';
    insert into public.payment_obligations(transaction_id,payer_id,payee_id,obligation_type,amount,idempotency_key)
    select t.id,t.owner_id,t.requester_id,
           case when o.obligation_type='RENTAL_FEE' then 'RENTAL_REFUND' else 'DEPOSIT_REFUND' end,
           o.amount,gen_random_uuid()
    from public.payment_obligations o where o.transaction_id=t.id
      and o.status='CONFIRMED' and o.obligation_type in ('RENTAL_FEE','DEPOSIT');
    update public.transactions set status='CANCELLED',version=version+1 where id=t.id;
    insert into public.messages(conversation_id,sender_id,message_type,content)
    values(t.conversation_id,auth.uid(),'SYSTEM','Giao dịch đã hủy. Các khoản đã nhận cần được hoàn lại.');
end;
$$;

create function public.request_box_chat_cancellation(p_transaction_id uuid,p_reason text,p_expected_version integer)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    t public.transactions:=sharebox_chat_private.lock_case_rental(p_transaction_id);
    actor uuid:=auth.uid();
begin
    if t.version is distinct from p_expected_version or t.status not in ('PENDING','ACCEPTED')
       or exists(select from sharebox_chat_private.rental_progress where transaction_id=t.id
            and (owner_handover_at is not null or requester_handover_at is not null)) then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    if nullif(btrim(p_reason),'') is null or length(p_reason)>500 then
        raise sqlstate 'PT400' using message='case_invalid';
    end if;
    if exists(select from public.disputes where transaction_id=t.id and status in ('OPEN','UNDER_REVIEW'))
       or exists(select from public.payment_obligations where transaction_id=t.id and status in ('HOLD','DISPUTED')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    end if;
    if t.status='PENDING' then
        if actor<>t.requester_id then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
        perform sharebox_chat_private.finish_cancellation(t);
    else
        update public.transactions set status='CANCEL_PENDING',version=version+1,
            terms_snapshot=terms_snapshot || jsonb_build_object('cancel_requested_by',actor,
                'cancel_reason',btrim(p_reason),'cancel_deadline_at',clock_timestamp()+interval '72 hours')
        where id=t.id;
        insert into public.messages(conversation_id,sender_id,message_type,content)
        values(t.conversation_id,actor,'SYSTEM','Đã đề nghị hủy giao dịch. Thời hạn phản hồi là 72 giờ.');
    end if;
    return sharebox_chat_private.rental_progress_snapshot(t.id);
end;
$$;

create function public.respond_box_chat_cancellation(p_transaction_id uuid,p_decision text,p_expected_version integer)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    t public.transactions:=sharebox_chat_private.lock_case_rental(p_transaction_id);
    initiator uuid:=(t.terms_snapshot->>'cancel_requested_by')::uuid;
    deadline timestamptz:=(t.terms_snapshot->>'cancel_deadline_at')::timestamptz;
begin
    if t.version is distinct from p_expected_version or t.status<>'CANCEL_PENDING'
       or initiator is null or initiator not in (t.owner_id,t.requester_id) or deadline is null
       or exists(select from sharebox_chat_private.rental_progress where transaction_id=t.id
                 and (owner_handover_at is not null or requester_handover_at is not null)) then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    if auth.uid()=initiator and clock_timestamp()<deadline then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    if exists(select from public.disputes where transaction_id=t.id and status in ('OPEN','UNDER_REVIEW'))
       or exists(select from public.payment_obligations where transaction_id=t.id and status in ('HOLD','DISPUTED')) then
        raise sqlstate 'PT409' using message='rental_progress_frozen';
    end if;
    if p_decision='APPROVE' then
        perform sharebox_chat_private.finish_cancellation(t);
    elsif p_decision='DECLINE' then
        update public.transactions set status='ACCEPTED',version=version+1,
            terms_snapshot=terms_snapshot-'cancel_requested_by'-'cancel_reason'-'cancel_deadline_at'
        where id=t.id;
        insert into public.messages(conversation_id,sender_id,message_type,content)
        values(t.conversation_id,auth.uid(),'SYSTEM','Đề nghị hủy bị từ chối. Giao dịch tiếp tục.');
    else raise sqlstate 'PT400' using message='case_invalid';
    end if;
    return sharebox_chat_private.rental_progress_snapshot(t.id);
end;
$$;

-- A declined cancellation resumes the existing obligations, regardless of who responds.
create or replace trigger box_chat_initial_payments after update of status on public.transactions
for each row when (new.status='ACCEPTED' and old.status not in ('ACCEPTED','CANCEL_PENDING'))
execute function sharebox_chat_private.create_initial_payments();

-- Only the RPCs may initiate a freeze or register an evidence object.
revoke insert (transaction_id,description,id,opened_by,reason) on public.disputes from authenticated;
revoke insert on public.dispute_evidences from authenticated;
revoke insert (dispute_id,created_at,description,id,storage_path,submitted_by) on public.dispute_evidences from authenticated;
alter table public.dispute_evidences alter column storage_path drop not null;
alter table public.dispute_evidences add constraint case_evidence_nonempty
    check (storage_path is not null or nullif(btrim(description),'') is not null);

create function public.open_box_chat_dispute(p_transaction_id uuid,p_reason text,p_description text,p_expected_version integer)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    t public.transactions:=sharebox_chat_private.lock_case_rental(p_transaction_id);
begin
    if t.version is distinct from p_expected_version or t.status not in ('IN_PROGRESS','OVERDUE','HOLD')
       or exists(select from public.disputes where transaction_id=t.id) then
        raise sqlstate 'PT409' using message='rental_progress_conflict';
    end if;
    if nullif(btrim(p_reason),'') is null or length(p_reason)>500
       or nullif(btrim(p_description),'') is null or length(p_description)>2000 then
        raise sqlstate 'PT400' using message='case_invalid';
    end if;
    -- The existing dispute guard checks the pre-transition state.
    insert into public.disputes(transaction_id,opened_by,reason,description,status)
    values(t.id,auth.uid(),btrim(p_reason),btrim(p_description),'OPEN');
    update public.transactions set status='DISPUTED',version=version+1 where id=t.id;
    update public.payment_obligations set status='DISPUTED'
    where transaction_id=t.id and status in ('PENDING','HOLD');
    insert into public.messages(conversation_id,sender_id,message_type,content)
    values(t.conversation_id,auth.uid(),'SYSTEM','Đã mở tranh chấp. Tạm dừng thanh toán và tất toán tiền cọc.');
    return sharebox_chat_private.rental_progress_snapshot(t.id);
end;
$$;

create function public.box_chat_dispute_detail(p_transaction_id uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    actor uuid:=sharebox_chat_private.require_rental_write_access();
    t public.transactions;
    result jsonb;
begin
    select * into t from public.transactions where id=p_transaction_id and actor in (owner_id,requester_id);
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    select jsonb_build_object('transaction_id',t.id,'version',t.version,
        'cancel_requested_by',t.terms_snapshot->>'cancel_requested_by',
        'cancel_reason',t.terms_snapshot->>'cancel_reason',
        'cancel_deadline_at',t.terms_snapshot->>'cancel_deadline_at',
        'can_respond',t.status='CANCEL_PENDING' and
            (actor::text<>t.terms_snapshot->>'cancel_requested_by'
             or clock_timestamp()>=(t.terms_snapshot->>'cancel_deadline_at')::timestamptz),
        'dispute',to_jsonb(d),'evidence',coalesce((select jsonb_agg(to_jsonb(e) order by e.created_at,e.id)
             from public.dispute_evidences e where e.dispute_id=d.id),'[]'::jsonb))
    into result from (select 1) seed left join public.disputes d on d.transaction_id=t.id;
    return result;
end;
$$;

-- The private bucket already restricts reads to participants. Forbid replacement and deletion
-- of submitted evidence while retaining the ability to discard unsubmitted uploads.
create policy case_evidence_immutable_update on storage.objects as restrictive for update to authenticated
using (bucket_id<>'dispute-evidence' or not exists (
    select from public.dispute_evidences e where e.storage_path=objects.name));
create policy case_evidence_immutable_delete on storage.objects as restrictive for delete to authenticated
using (bucket_id<>'dispute-evidence' or not exists (
    select from public.dispute_evidences e where e.storage_path=objects.name));

create function public.submit_box_chat_dispute_evidence(p_dispute_id uuid,p_storage_path text,p_description text)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    tx uuid;
    t public.transactions;
    path text:=nullif(btrim(p_storage_path),'');
    note text:=nullif(btrim(p_description),'');
begin
    select transaction_id into tx from public.disputes where id=p_dispute_id;
    t:=sharebox_chat_private.lock_case_rental(tx);
    perform 1 from public.disputes where id=p_dispute_id and transaction_id=t.id
        and status in ('OPEN','UNDER_REVIEW') for update;
    if not found or t.status<>'DISPUTED' then raise sqlstate 'PT409' using message='rental_progress_conflict'; end if;
    if (note is null and path is null) or length(note)>2000 then
        raise sqlstate 'PT400' using message='case_invalid';
    end if;
    if path is not null then
        if path !~ ('^'||p_dispute_id::text||'/'||auth.uid()::text||'/[a-zA-Z0-9_-]{1,100}[.](jpg|jpeg|png|webp|pdf)$') then
            raise sqlstate 'PT403' using message='chat_not_allowed';
        end if;
        perform 1 from storage.objects o where o.bucket_id='dispute-evidence' and o.name=path
            and o.owner_id=auth.uid()::text for share;
        if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    end if;
    insert into public.dispute_evidences(dispute_id,submitted_by,storage_path,description)
    values(p_dispute_id,auth.uid(),path,note);
    return public.box_chat_dispute_detail(t.id);
end;
$$;

revoke all on function sharebox_chat_private.lock_case_rental(uuid),
    sharebox_chat_private.finish_cancellation(public.transactions),
    public.request_box_chat_cancellation(uuid,text,integer),
    public.respond_box_chat_cancellation(uuid,text,integer),
    public.open_box_chat_dispute(uuid,text,text,integer),
    public.submit_box_chat_dispute_evidence(uuid,text,text),
    public.box_chat_dispute_detail(uuid) from public,anon,authenticated,service_role;
grant execute on function public.request_box_chat_cancellation(uuid,text,integer),
    public.respond_box_chat_cancellation(uuid,text,integer),
    public.open_box_chat_dispute(uuid,text,text,integer),
    public.submit_box_chat_dispute_evidence(uuid,text,text),
    public.box_chat_dispute_detail(uuid) to authenticated;

do $publication$
declare relation text;
begin
    foreach relation in array array['disputes','dispute_evidences'] loop
        if not exists(select from pg_publication_tables where pubname='supabase_realtime'
                      and schemaname='public' and tablename=relation) then
            execute format('alter publication supabase_realtime add table public.%I',relation);
        end if;
    end loop;
end;
$publication$;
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
    where t.id=p_id and t.id=thread.transaction_id and t.conversation_id=thread.id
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
$function$;
CREATE OR REPLACE FUNCTION public.confirm_box_chat_payment(p_obligation_id uuid, p_method text, p_note text DEFAULT NULL::text)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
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
       or ob.obligation_type not in ('RENTAL_FEE','DEPOSIT','DEPOSIT_REFUND','RENTAL_REFUND')
       or (rental.status='CANCELLED' and (ob.obligation_type not in ('RENTAL_REFUND','DEPOSIT_REFUND')
            or ob.payee_id<>rental.requester_id or ob.payer_id<>rental.owner_id))
       or (ob.obligation_type='RENTAL_REFUND' and rental.status<>'CANCELLED')
       or (ob.obligation_type='DEPOSIT_REFUND' and rental.status not in ('COMPLETED','CANCELLED')) then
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
$function$;
CREATE OR REPLACE FUNCTION sharebox_chat_private.record_receipt(p_id uuid, p_method text, p_note text)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare
    ob public.payment_obligations;
    incoming text;
    outgoing text;
begin
    update public.payment_obligations set status='CONFIRMED',confirmed_at=clock_timestamp()
    where id=p_id and status='PENDING' and payee_id=auth.uid() returning * into strict ob;
    case ob.obligation_type
        when 'RENTAL_REFUND' then incoming:='RENTAL_REFUND_RECEIVED'; outgoing:='RENTAL_REFUND_PAID';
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
$function$;
CREATE OR REPLACE FUNCTION public.trg_notify_transaction_event()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
DECLARE
    v_product_title text;
    v_requester_name text;
    v_owner_name text;
BEGIN
    v_product_title := COALESCE(
        NULLIF(TRIM(NEW.product_snapshot->>'title'), ''),
        (SELECT title FROM public.products WHERE id = NEW.product_id),
        'sản phẩm'
    );

    SELECT COALESCE(NULLIF(TRIM(display_name), ''), 'Người thuê')
    INTO v_requester_name
    FROM public.profiles
    WHERE id = NEW.requester_id;

    SELECT COALESCE(NULLIF(TRIM(display_name), ''), 'Chủ đồ')
    INTO v_owner_name
    FROM public.profiles
    WHERE id = NEW.owner_id;

    IF TG_OP = 'INSERT' THEN
        PERFORM public.fn_enqueue_notification(
            NEW.owner_id,
            'Yêu cầu thuê mới',
            v_requester_name || ' muốn thuê "' || v_product_title || '" (' || NEW.start_date || ' → ' || NEW.end_date || ').',
            'RENTAL_REQUEST',
            NEW.id
        );
        RETURN NEW;
    END IF;

    IF TG_OP = 'UPDATE' AND NEW.status IS DISTINCT FROM OLD.status THEN
        IF OLD.status='CANCEL_PENDING' AND NEW.status='ACCEPTED' THEN
            PERFORM public.fn_enqueue_notification((OLD.terms_snapshot->>'cancel_requested_by')::uuid,
                'Đề nghị hủy bị từ chối', v_product_title, 'TRANSACTION_UPDATE', NEW.id);
            RETURN NEW;
        END IF;
        CASE NEW.status
            WHEN 'ACCEPTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê được chấp nhận',
                    v_owner_name || ' đã đồng ý cho bạn thuê "' || v_product_title || '".',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'REJECTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê bị từ chối',
                    v_owner_name || ' đã từ chối yêu cầu thuê "' || v_product_title || '".',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'EXPIRED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê đã hết hạn',
                    'Yêu cầu thuê "' || v_product_title || '" đã quá thời hạn phản hồi.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'IN_PROGRESS' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Đã bàn giao sản phẩm',
                    'Giao dịch thuê "' || v_product_title || '" đã bắt đầu. Chúc bạn trải nghiệm tốt!',
                    'HANDOVER',
                    NEW.id
                );
            WHEN 'OVERDUE' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch quá hạn trả đồ',
                    'Sản phẩm "' || v_product_title || '" đã quá hạn trả. Vui lòng liên hệ chủ đồ sớm.',
                    'RETURN',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Sản phẩm quá hạn trả',
                    v_requester_name || ' chưa hoàn trả "' || v_product_title || '" đúng hạn.',
                    'RETURN',
                    NEW.id
                );
            WHEN 'COMPLETED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Hoàn tất giao dịch thuê',
                    'Giao dịch "' || v_product_title || '" đã hoàn tất. Hãy để lại đánh giá nhé!',
                    'RETURN',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Hoàn tất giao dịch cho thuê',
                    'Giao dịch "' || v_product_title || '" với ' || v_requester_name || ' đã hoàn tất.',
                    'RETURN',
                    NEW.id
                );
            WHEN 'CANCEL_PENDING' THEN
                PERFORM public.fn_enqueue_notification(
                    CASE WHEN NEW.terms_snapshot->>'cancel_requested_by'=NEW.owner_id::text
                         THEN NEW.requester_id ELSE NEW.owner_id END,
                    'Yêu cầu hủy giao dịch', v_product_title, 'TRANSACTION_UPDATE', NEW.id);
            WHEN 'CANCELLED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch đã bị hủy',
                    'Giao dịch thuê "' || v_product_title || '" đã được hủy.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Giao dịch đã bị hủy',
                    'Giao dịch cho thuê "' || v_product_title || '" đã được hủy.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'DISPUTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch đang tranh chấp',
                    'Giao dịch "' || v_product_title || '" đã chuyển sang trạng thái tranh chấp.',
                    'DISPUTE',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Giao dịch đang tranh chấp',
                    'Giao dịch "' || v_product_title || '" đã chuyển sang trạng thái tranh chấp.',
                    'DISPUTE',
                    NEW.id
                );
            ELSE
                NULL;
        END CASE;
    END IF;

    RETURN NEW;
END;
$function$;
notify pgrst, 'reload schema';
