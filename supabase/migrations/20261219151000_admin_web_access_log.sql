-- Apply manually as postgres. Existing admin_audit and active-account checks required.
-- LOGOUT means an explicit dashboard sign-out request, recorded before JWT revocation.
begin;

create unique index if not exists admin_web_access_once_per_session
    on public.admin_audit (admin_id, action, (details->>'session_digest'))
    where target_type='WEB_ADMIN' and action in ('LOGIN','LOGOUT');

create or replace function public.admin_web_record_access(p_action text)
returns boolean language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    sid uuid := (auth.jwt()->>'session_id')::uuid;
begin
    if actor is null or sid is null
       or not exists (select from public.profiles p where p.id=actor and p.is_admin)
       or not exists (select from auth.sessions s where s.id=sid and s.user_id=actor) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(actor);
    if p_action is null or p_action not in ('LOGIN','LOGOUT') then
        raise sqlstate 'PT400' using message='invalid_access_action';
    end if;

    -- No caller-supplied identity, clock, arbitrary details, email copy or raw token.
    insert into public.admin_audit(admin_id, action, target_type, target_id, details)
    values (actor, p_action, 'WEB_ADMIN', actor,
            jsonb_build_object('session_digest',encode(sha256(convert_to(sid::text,'UTF8')),'hex')))
    on conflict (admin_id, action, (details->>'session_digest'))
        where target_type='WEB_ADMIN' and action in ('LOGIN','LOGOUT') do nothing;
    return true;
end;
$$;

revoke all on function public.admin_web_record_access(text) from public, anon;
grant execute on function public.admin_web_record_access(text) to authenticated;

create or replace function public.admin_web_activity_log()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
    if not exists (select from public.profiles where id = auth.uid() and is_admin) then
        raise sqlstate 'PT403' using message = 'admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());

    -- Updates describe the latest snapshot, not a sequence of status transitions.
    -- No updated_by exists. Never infer the editor from the owner or requester.
    return (
        with events(occurred_at, kind, actor, target, product_id, state, context_id) as (
            select created_at, 'ACCOUNT', id, id, null::uuid, null::text, null::uuid
            from public.profiles
            union all
            select created_at, 'LISTING', owner_id, id, id, null, null
            from public.products
            union all
            select updated_at, case when status in ('HIDDEN','DELETED') then 'VISIBILITY' else 'EDIT' end,
                   null, id, id, status, null
            from public.products where updated_at > created_at
            union all
            select m.created_at, 'MESSAGE', m.sender_id, m.id, c.product_id, null, m.conversation_id
            from public.messages m left join public.conversations c on c.id=m.conversation_id
            where m.message_type <> 'SYSTEM'
            union all
            select created_at, 'RENTAL', requester_id, id, product_id, null, null
            from public.transactions
            union all
            select updated_at, 'RENTAL_UPDATE', null, id, product_id, status, null
            from public.transactions where updated_at > created_at
            union all
            select d.created_at, 'DISPUTE', d.opened_by, d.id, t.product_id, null, d.transaction_id
            from public.disputes d left join public.transactions t on t.id=d.transaction_id
            union all
            select e.created_at, 'EVIDENCE', e.submitted_by, e.id, t.product_id, null, e.dispute_id
            from public.dispute_evidences e left join public.disputes d on d.id=e.dispute_id
            left join public.transactions t on t.id=d.transaction_id
            union all
            select created_at, case when target_type='WEB_ADMIN' and action in ('LOGIN','LOGOUT')
                                    then action else 'ADMIN' end, admin_id, id,
                   case when target_type='PRODUCT' then target_id end,
                   case when action in ('ADMIN_WEB_HIDE','ADMIN_WEB_RESTORE','RESOLVED','UNDER_REVIEW','REJECTED')
                        then action end, target_id
            from public.admin_audit
        ), latest as (
            select * from events where occurred_at is not null
            order by occurred_at desc, kind, target limit 100
        )
        -- Only access events expose the admin's current email. No raw audit payloads.
        select coalesce(jsonb_agg(jsonb_build_object(
            'occurred_at',e.occurred_at,'kind',e.kind,
            'actor_name',case when e.actor is not null then
                coalesce(nullif(btrim(a.display_name),''),'Người dùng ShareBox') end,
            'actor_email',case when e.kind in ('LOGIN','LOGOUT') then
                (select u.email from auth.users u where u.id=e.actor and u.deleted_at is null) end,
            'role',case when e.actor is null then null
                        when e.kind in ('ADMIN','LOGIN','LOGOUT') or a.is_admin then 'Admin' else 'User' end,
            'title',p.title,'state',e.state,
            'ref',left(coalesce(e.context_id,e.target)::text,8)
        ) order by e.occurred_at desc,e.kind,e.target),'[]'::jsonb)
        from latest e left join public.profiles a on a.id=e.actor
        left join public.products p on p.id=e.product_id
    );
end;
$$;

revoke all on function public.admin_web_activity_log() from public, anon;
grant execute on function public.admin_web_activity_log() to authenticated;
commit;
