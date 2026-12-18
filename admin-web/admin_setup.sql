-- Review and install manually. Requires the existing ShareBox arbitration migration.
-- No changes to Android RPCs, business tables, profile roles or phone visibility.
begin;

-- Android accepts PDF submissions, but its admin Storage helper only admits images.
create or replace function sharebox_chat_private.web_case_pdf(p_path text, p_owner text)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.profiles a join auth.users u on u.id=a.id
        join public.dispute_evidences e on e.storage_path=p_path
        join public.disputes d on d.id=e.dispute_id
        join public.transactions t on t.id=d.transaction_id
        where a.id=auth.uid() and a.is_admin and u.email_confirmed_at is not null
          and u.deleted_at is null and not coalesce(u.is_anonymous,false)
          and (u.banned_until is null or u.banned_until<=now())
          and e.submitted_by in (t.owner_id,t.requester_id)
          and e.submitted_by::text=p_owner
          and p_path ~ ('^'||d.id::text||'/'||p_owner||'/[a-zA-Z0-9_-]{1,100}[.]pdf$')
    );
$$;
revoke all on function sharebox_chat_private.web_case_pdf(text,text) from public,anon;
grant execute on function sharebox_chat_private.web_case_pdf(text,text) to authenticated;
drop policy if exists sharebox_admin_web_case_pdf on storage.objects;
create policy sharebox_admin_web_case_pdf on storage.objects for select to authenticated
using (bucket_id='dispute-evidence' and sharebox_chat_private.web_case_pdf(name,owner_id));

-- Use the Android list for the business fields and its verified-admin gate.
-- Do not use definer privileges to fetch private phone numbers.
create or replace function public.admin_web_disputes()
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare
    cases jsonb;
begin
    if not exists(select 1 from public.profiles where id=auth.uid() and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    cases := public.admin_list_disputes();
    return coalesce((
        select jsonb_agg(item || jsonb_build_object(
            'updated_at',d.updated_at,
            'version',t.version,
            'thumbnail',(select m.storage_path from public.product_media m where m.product_id=t.product_id
                order by m.is_primary desc,m.display_order,m.id limit 1),
            'evidence',coalesce((select jsonb_agg(jsonb_build_object(
                'submitted_by',e.submitted_by,'description',e.description,'created_at',e.created_at,
                'storage_path',case when sharebox_chat_private.admin_evidence_path(e.storage_path,e.submitted_by::text)
                    or sharebox_chat_private.web_case_pdf(e.storage_path,e.submitted_by::text)
                    then e.storage_path end) order by e.created_at,e.id)
                from public.dispute_evidences e where e.dispute_id=d.id),'[]'::jsonb),
            'history',coalesce((select jsonb_agg(jsonb_build_object(
                'action',a.action,'at',a.created_at,'note',a.details->>'note','admin',p.display_name)
                order by a.created_at,a.id)
                from public.admin_audit a left join public.profiles p on p.id=a.admin_id
                where a.target_type='DISPUTE' and a.target_id=d.id
                  and a.action in ('UNDER_REVIEW','RESOLVED','REJECTED')),'[]'::jsonb)
        ) order by ord)
        from jsonb_array_elements(cases) with ordinality as entries(item,ord)
        join public.disputes d on d.id=(item->>'id')::uuid
        join public.transactions t on t.id=d.transaction_id
    ),'[]'::jsonb);
end;
$$;

create or replace function public.admin_web_dispute_action(
    p_dispute_id uuid, p_action text, p_note text, p_updated_at timestamptz,
    p_version integer, p_evidence_count integer, p_refund numeric, p_deduction numeric
) returns jsonb language plpgsql security definer set search_path='' as $$
declare
    actor uuid:=auth.uid();
    t public.transactions;
    d public.disputes;
    note text:=nullif(regexp_replace(p_note,'^[[:space:]]+|[[:space:]]+$','','g'),'');
    outcome jsonb;
begin
    if not exists(select 1 from public.profiles where id=actor and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(actor);
    if p_action is null or p_action not in ('UNDER_REVIEW','RESOLVED','REJECTED')
       or note is null or length(note)>2000 or
       (p_action<>'RESOLVED' and (p_refund is not null or p_deduction is not null)) then
        raise sqlstate 'PT400' using message='invalid_ruling';
    end if;
    select x.* into t from public.transactions x join public.disputes s on s.transaction_id=x.id
        where s.id=p_dispute_id;
    if not found then raise sqlstate 'PT404' using message='dispute_not_found'; end if;
    if actor in (t.owner_id,t.requester_id) then
        raise sqlstate 'PT403' using message='conflict_of_interest';
    end if;

    -- Same order as open_box_chat_dispute, evidence submission and Android rulings.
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
    if d.status not in ('OPEN','UNDER_REVIEW') or d.opened_by not in (t.owner_id,t.requester_id)
       or d.updated_at is distinct from p_updated_at or t.version is distinct from p_version
       or (select count(*) from public.dispute_evidences where dispute_id=d.id) is distinct from p_evidence_count
       or exists(select from public.disputes where transaction_id=t.id and id<>d.id and status in ('OPEN','UNDER_REVIEW')) then
        raise sqlstate 'PT409' using message='stale_case';
    end if;

    if p_action='RESOLVED' then
        -- The existing RPC alone performs financial validation, notifications and settlement.
        outcome:=public.resolve_dispute_by_admin(d.id,p_refund,p_deduction,note);
    elsif p_action='UNDER_REVIEW' then
        if d.status<>'OPEN' then raise sqlstate 'PT409' using message='stale_case'; end if;
        update public.disputes set status='UNDER_REVIEW',updated_at=clock_timestamp() where id=d.id;
    else
        -- Rejection is not a deposit ruling. Never infer whether a frozen payment was paid,
        -- cancel a reservation, or close a rental. Require a demonstrably active handover.
        perform 1 from public.payment_obligations where transaction_id=t.id order by id for update;
        if t.status not in ('IN_PROGRESS','OVERDUE','DISPUTED')
           or not exists(select from sharebox_chat_private.rental_progress where transaction_id=t.id
              and owner_handover_at is not null and requester_handover_at is not null
              and (owner_return_at is null or requester_return_at is null))
           or not exists(select from public.rental_reservations where transaction_id=t.id and status='ACTIVE')
           or exists(select from public.payment_obligations where transaction_id=t.id and status in ('HOLD','DISPUTED'))
        then raise sqlstate 'PT409' using message='unsafe_rejection'; end if;
        update public.disputes set status='REJECTED',resolution=note,resolved_by=actor,
            resolved_at=now(),updated_at=clock_timestamp() where id=d.id;
        update public.transactions set status=case
            when status<>'DISPUTED' then status
            when end_date<(now() at time zone 'Asia/Ho_Chi_Minh')::date then 'OVERDUE'
            else 'IN_PROGRESS' end,version=version+1 where id=t.id;
    end if;
    insert into public.admin_audit(admin_id,action,target_type,target_id,details)
        values(actor,p_action,'DISPUTE',d.id,jsonb_build_object('from',d.status,'note',note,
            'refund',p_refund,'deduction',p_deduction));
    return coalesce(outcome,jsonb_build_object('id',d.id,'status',p_action));
end;
$$;
revoke all on function public.admin_web_disputes() from public,anon;
revoke all on function public.admin_web_dispute_action(uuid,text,text,timestamptz,integer,integer,numeric,numeric)
    from public,anon;
grant execute on function public.admin_web_disputes() to authenticated;
grant execute on function public.admin_web_dispute_action(uuid,text,text,timestamptz,integer,integer,numeric,numeric)
    to authenticated;
commit;
