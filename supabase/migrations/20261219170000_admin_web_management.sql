-- Manual migration. Requires admin_setup.sql, admin_users_products.sql,
-- account_deletion and admin_web_access_log. No destructive data migration.
begin;
do $$
begin
    if current_user <> 'postgres' or to_regprocedure('public.admin_web_record_access(text)') is null
       or to_regprocedure('public.admin_web_dispute_action(uuid,text,text,timestamptz,integer,integer,numeric,numeric)') is null
       or to_regprocedure('sharebox_listing_private.has_removal_blockers(uuid)') is null
       or to_regprocedure('public.account_session_enabled()') is null
       or not exists (select from pg_trigger where tgrelid='public.profiles'::regclass
                       and tgname='protect_profile_admin' and tgenabled in ('O','A')) then
        raise exception 'Check ShareBox admin dependencies and run as postgres';
    end if;
end;
$$;
create schema admin_web_private;
revoke all on schema admin_web_private from public,anon,authenticated;

create table public.admin_activity_log (
    id uuid primary key,
    admin_id uuid not null,
    admin_email text not null,
    action text not null,
    target_type text not null,
    target_id uuid not null,
    details jsonb not null,
    created_at timestamptz not null
);
alter table public.admin_activity_log enable row level security;
revoke all on public.admin_activity_log from public,anon,authenticated;
revoke insert,update,delete,truncate on public.admin_audit from public,anon,authenticated;
create index admin_activity_recent on public.admin_activity_log(created_at desc,id);
create index admin_activity_target on public.admin_activity_log(target_type,target_id,created_at desc);

-- Keep lock state out of editable profiles. Reuse the existing account gate
-- for authenticated RLS, Storage, session checks and chat/administration RPCs.
create table admin_web_private.locks (
    user_id uuid primary key references auth.users(id) on delete cascade,
    locked_at timestamptz not null default now()
);
create table admin_web_private.hidden (
    product_id uuid primary key references public.products(id) on delete cascade
);
revoke all on admin_web_private.locks,admin_web_private.hidden from public,anon,authenticated;

create or replace function account_private.available(u uuid) returns boolean
language sql stable security definer set search_path='' as $$
    select exists (select from auth.users a where a.id=u and a.deleted_at is null)
       and not exists (select from public.account_deletion_requests d
                        where d.user_id=u and d.status in ('PENDING','PROCESSING','COMPLETED'))
       and not exists (select from admin_web_private.locks where user_id=u)
$$;

create function admin_web_private.actor() returns uuid
language plpgsql security definer set search_path='' as $$
declare a uuid:=auth.uid();
begin
    perform 1 from public.profiles where id=a and is_admin for share;
    if not found then raise sqlstate 'PT403' using message='admin_required'; end if;
    perform sharebox_chat_private.require_active(a);
    return a;
end;
$$;

-- Fail closed. The source audit insert and the business operation roll back
-- together if validation or the snapshot insert fails. Never copy session digests.
create function admin_web_private.capture() returns trigger
language plpgsql security definer set search_path='' as $$
declare
    a uuid:=admin_web_private.actor();
    event text:=case new.action
        when 'ADMIN_WEB_HIDE' then 'PRODUCT_HIDE' when 'ADMIN_WEB_RESTORE' then 'PRODUCT_RESTORE'
        when 'UNDER_REVIEW' then 'DISPUTE_UPDATE' when 'REJECTED' then 'DISPUTE_REJECT'
        when 'RESOLVED' then 'DISPUTE_RESOLVE' else new.action end;
begin
    if a is distinct from new.admin_id then raise sqlstate 'PT403' using message='invalid_actor'; end if;
    insert into public.admin_activity_log(id,admin_id,admin_email,action,target_type,target_id,details,created_at)
    values(new.id,a,(select email from auth.users where id=a),event,new.target_type,new.target_id,
           coalesce(new.details,'{}'::jsonb)-'session_digest',new.created_at);
    return new;
end;
$$;
create trigger capture_web_admin_event after insert on public.admin_audit
    for each row execute function admin_web_private.capture();

-- A one-use capability is consumed only by the guarded role change below.
create table admin_web_private.role_changes(
    target uuid primary key, actor uuid not null, promote boolean not null
);
revoke all on admin_web_private.role_changes from public,anon,authenticated;
create or replace function sharebox_chat_private.guard_admin_flag() returns trigger
language plpgsql security invoker set search_path='' as $$
begin
    if (tg_op='INSERT' and new.is_admin) or
       (tg_op='UPDATE' and new.is_admin is distinct from old.is_admin) then
        if current_user in ('postgres','service_role') and auth.uid() is null then return new; end if;
        if tg_op='UPDATE' and current_user='postgres' and auth.uid()<>new.id then
            delete from admin_web_private.role_changes
                where target=new.id and actor=auth.uid() and promote=new.is_admin;
            if found then return new; end if;
        end if;
        raise sqlstate 'PT403' using message='protected_profile_role';
    end if;
    return new;
end;
$$;

create function public.admin_web_manage_user(p_id uuid,p_version timestamptz,p_action text,
    p_reason text,p_name text default null,p_request uuid default null)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    a uuid:=admin_web_private.actor();
    u public.profiles;
    d public.account_deletion_requests;
    locked boolean;
    summary jsonb;
    reason text:=nullif(btrim(p_reason),'');
begin
    if p_id is null or reason is null or reason !~ '[^[:space:]]' or char_length(reason)>500 then
        raise sqlstate 'PT400' using message='reason_required'; end if;
    if p_id=a and p_action is distinct from 'USER_UPDATE' then
        raise sqlstate 'PT403' using message='self_action'; end if;
    if not pg_try_advisory_xact_lock(hashtextextended(p_id::text,1801)) then
        raise sqlstate 'PT409' using message='busy_account'; end if;
    select * into u from public.profiles where id=p_id for update;
    if not found or u.updated_at is distinct from p_version or not exists (
        select from auth.users where id=p_id and deleted_at is null and not coalesce(is_anonymous,false)
        and (banned_until is null or banned_until<=clock_timestamp())) then
        raise sqlstate 'PT409' using message='stale_user'; end if;
    select exists(select from admin_web_private.locks where user_id=p_id) into locked;
    if p_action='USER_RESTORE' then
        select * into d from public.account_deletion_requests where id=p_request and user_id=p_id for update;
        if not found or locked or not u.deletion_pending or d.status<>'PENDING'
           or d.scheduled_purge_at is null or d.scheduled_purge_at<=clock_timestamp() then
            raise sqlstate 'PT409' using message='expired_request'; end if;
        update public.account_deletion_requests set status='CANCELLED',cancelled_at=clock_timestamp(),
            hidden_products='{}',reason=null where id=d.id;
        update public.profiles set deletion_pending=false where id=p_id;
        update public.products set status='PUBLISHED' where owner_id=p_id and status='HIDDEN'
            and id=any(d.hidden_products) and not exists (
                select from admin_web_private.hidden h where h.product_id=products.id);
        summary:=jsonb_build_object('request_id',d.id,'from','PENDING','to','CANCELLED');
    elsif u.deletion_pending or exists (select from public.account_deletion_requests
        where user_id=p_id and status in ('PENDING','PROCESSING','COMPLETED')) then
        raise sqlstate 'PT409' using message='pending_deletion';
    elsif p_action='USER_UPDATE' then
        if p_name is null or p_name !~ '[^[:space:]]' or char_length(btrim(p_name))>80 or btrim(p_name)=u.display_name then
            raise sqlstate 'PT400' using message='invalid_name'; end if;
        update public.profiles set display_name=btrim(p_name) where id=p_id;
        summary:=jsonb_build_object('field','display_name','from',u.display_name,'to',btrim(p_name));
    elsif p_action in ('USER_LOCK','USER_UNLOCK') then
        if u.is_admin or locked=(p_action='USER_LOCK') then
            raise sqlstate 'PT409' using message='invalid_lock'; end if;
        if locked then delete from admin_web_private.locks where user_id=p_id;
        else insert into admin_web_private.locks(user_id) values(p_id); end if;
        delete from auth.sessions where user_id=p_id;
        update public.profiles set updated_at=now() where id=p_id;
        summary:=jsonb_build_object('locked',not locked);
    elsif p_action='USER_ROLE_UPDATE' then
        if locked then raise sqlstate 'PT409' using message='invalid_lock'; end if;
        perform sharebox_chat_private.require_active(p_id);
        insert into admin_web_private.role_changes values(p_id,a,not u.is_admin);
        update public.profiles set is_admin=not u.is_admin where id=p_id;
        if exists(select from admin_web_private.role_changes where target=p_id) then
            raise exception 'missing_profile_guard'; end if;
        delete from auth.sessions where user_id=p_id;
        summary:=jsonb_build_object('from',case when u.is_admin then 'Admin' else 'User' end,
            'to',case when u.is_admin then 'User' else 'Admin' end);
    else raise sqlstate 'PT400' using message='invalid_action';
    end if;
    insert into public.admin_audit(admin_id,action,target_type,target_id,details)
        values(a,p_action,'USER',p_id,summary||jsonb_build_object('reason',reason));
    return jsonb_build_object('id',p_id);
end;
$$;

-- A client cannot undo moderation by changing the status through PostgREST.
create function admin_web_private.guard_listing() returns trigger
language plpgsql security definer set search_path='' as $$
begin
    if new.status='PUBLISHED' and exists(select from admin_web_private.hidden where product_id=new.id) then
        raise sqlstate 'PT409' using message='moderated_listing'; end if;
    return new;
end;
$$;
create trigger protect_moderated_listing before update of status on public.products
    for each row execute function admin_web_private.guard_listing();

create function admin_web_private.can_restore(p public.products) returns boolean
language sql stable set search_path='' as $$
    select p.status='HIDDEN' and (exists(select from admin_web_private.hidden h where h.product_id=p.id)
        or exists(select from public.admin_audit a where a.target_type='PRODUCT' and a.target_id=p.id
            and a.action='ADMIN_WEB_HIDE' and a.details->>'version'=extract(epoch from p.updated_at)::text
            and a.details->>'owner'=p.owner_id::text))
$$;

create function public.admin_web_manage_product(p_id uuid,p_version timestamptz,p_action text,
    p_reason text,p_title text default null,p_description text default null,p_price numeric default null,
    p_deposit numeric default null,p_category uuid default null)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    a uuid:=admin_web_private.actor();
    p public.products;
    result public.products;
    reason text:=nullif(btrim(p_reason),'');
    new_status text;
begin
    if reason is null or reason !~ '[^[:space:]]' or length(reason)>500 then raise sqlstate 'PT400' using message='reason_required'; end if;
    select * into p from public.products where id=p_id for update;
    if not found or p.updated_at is distinct from p_version or p.status='DELETED' then
        raise sqlstate 'PT409' using message='product_changed'; end if;
    new_status:=p.status;
    if p_action='PRODUCT_DELETE' then
        if sharebox_listing_private.has_removal_blockers(p.id) then
            raise sqlstate 'PT409' using message='listing_in_use'; end if;
        new_status:='DELETED';
        delete from admin_web_private.hidden where product_id=p.id;
    elsif p_action='PRODUCT_HIDE' and p.status='PUBLISHED' then
        insert into admin_web_private.hidden values(p.id);
        new_status:='HIDDEN';
    elsif p_action='PRODUCT_RESTORE' and admin_web_private.can_restore(p) then
        perform sharebox_chat_private.require_active(p.owner_id);
        delete from admin_web_private.hidden where product_id=p.id;
        new_status:='PUBLISHED';
    elsif p_action='PRODUCT_APPROVE' and p.status='PUBLISHED' then
        -- Approve this revision only. Never publish an owner's private draft.
        perform sharebox_chat_private.require_active(p.owner_id);
    elsif p_action='PRODUCT_UPDATE' and p.status in ('PUBLISHED','HIDDEN') then
        if p_title is null or p_title !~ '[^[:space:]]' or length(p_title)>150 or p_description is null or p_description !~ '[^[:space:]]'
           or length(p_description)>4000 or p_price is null or p_deposit is null
           or p_price not between 1 and 9999999999 or p_deposit not between 0 and 9999999999
           or trunc(p_price)<>p_price or trunc(p_deposit)<>p_deposit then
            raise sqlstate 'PT400' using message='invalid_product'; end if;
        perform 1 from public.categories where id=p_category and is_active for share;
        if not found then raise sqlstate 'PT409' using message='inactive_category'; end if;
        if (p_price,p_deposit) is distinct from (p.daily_rate,p.deposit_amount)
            and sharebox_listing_private.has_removal_blockers(p.id) then
            raise sqlstate 'PT409' using message='listing_in_use'; end if;
    else raise sqlstate 'PT409' using message='product_changed'; end if;

    if p_action='PRODUCT_UPDATE' then
        update public.products set title=btrim(p_title),description=btrim(p_description),
            daily_rate=p_price,deposit_amount=p_deposit,category_id=p_category
            where id=p_id returning * into strict result;
    else
        update public.products set status=new_status where id=p_id returning * into strict result;
    end if;
    insert into public.admin_audit(admin_id,action,target_type,target_id,details)
        values(a,p_action,'PRODUCT',p.id,jsonb_build_object('reason',reason,'from',p.status,'to',result.status,
            'version',result.updated_at,'fields',(
                select jsonb_object_agg(k,jsonb_build_array(to_jsonb(p)->k,to_jsonb(result)->k))
                from unnest(array['title','daily_rate','deposit_amount','category_id']) k
                where to_jsonb(p)->k is distinct from to_jsonb(result)->k),
            'description_changed',p.description is distinct from result.description));
    return jsonb_build_object('id',p_id,'status',result.status);
end;
$$;
-- Retire the reasonless dashboard endpoint. Older deployments must update the UI.
revoke execute on function public.admin_web_toggle_product_status(uuid,text,timestamptz) from public,anon,authenticated;

create function public.admin_web_categories() returns jsonb
language plpgsql security definer set search_path='' as $$
begin
    perform admin_web_private.actor();
    return (select coalesce(jsonb_agg(jsonb_build_object('id',c.id,'name',c.name,'description',c.description,
        'is_active',c.is_active,'version',c.xmin::text,'uses',(select count(*) from public.products where category_id=c.id))
        order by c.name,c.id),'[]'::jsonb) from public.categories c);
end;
$$;

create function public.admin_web_manage_category(p_action text,p_reason text,p_id uuid default null,
    p_version text default null,p_name text default null,p_description text default null,p_active boolean default null)
returns jsonb language plpgsql security definer set search_path='' as $$
declare
    a uuid:=admin_web_private.actor();
    c public.categories;
    target uuid:=p_id;
    reason text:=nullif(btrim(p_reason),'');
begin
    if reason is null or reason !~ '[^[:space:]]' or length(reason)>500 then raise sqlstate 'PT400' using message='reason_required'; end if;
    if p_action in ('CATEGORY_UPDATE','CATEGORY_DELETE') then
        select * into c from public.categories where id=p_id and xmin::text=p_version for update;
        if not found then raise sqlstate 'PT409' using message='category_changed'; end if;
    elsif p_action is distinct from 'CATEGORY_CREATE' or p_id is not null then
        raise sqlstate 'PT400' using message='invalid_action'; end if;
    if p_action='CATEGORY_DELETE' then
        if exists(select from public.products where category_id=p_id) then
            raise sqlstate 'PT409' using message='category_in_use'; end if;
        delete from public.categories where id=p_id;
    else
        if p_name is null or p_name !~ '[^[:space:]]' or length(p_name)>80 or length(p_description)>500 or p_active is null then
            raise sqlstate 'PT400' using message='invalid_category'; end if;
        if p_action='CATEGORY_CREATE' then
            insert into public.categories(name,description,is_active)
                values(btrim(p_name),nullif(btrim(p_description),''),p_active) returning id into target;
        else
            update public.categories set name=btrim(p_name),description=nullif(btrim(p_description),''),is_active=p_active where id=p_id;
        end if;
    end if;
    insert into public.admin_audit(admin_id,action,target_type,target_id,details)
        values(a,p_action,'CATEGORY',target,jsonb_build_object('reason',reason,'from',c.name,
            'to',case when p_action<>'CATEGORY_DELETE' then btrim(p_name) end,'active',p_active));
    return jsonb_build_object('id',target);
end;
$$;


create or replace function public.admin_web_list_users()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
    if not exists (select from public.profiles where id=auth.uid() and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());
    return (select coalesce(jsonb_agg(jsonb_build_object(
        'id',p.id,'display_name',p.display_name,'email',u.email,'phone',s.phone,
        'updated_at',p.updated_at,'locked',l.user_id is not null,
        'deletion_pending',p.deletion_pending,'request_id',d.id,'scheduled_purge_at',d.scheduled_purge_at,
        'disabled',u.id is null or (u.banned_until is not null and u.banned_until>now()),
        'avatar_url',p.avatar_url,'is_admin',p.is_admin,'created_at',p.created_at
    ) order by p.created_at desc,p.id),'[]'::jsonb)
    from public.profiles p
    left join auth.users u on u.id=p.id and u.deleted_at is null
    left join admin_web_private.locks l on l.user_id=p.id
    left join public.account_deletion_requests d on d.user_id=p.id and d.status='PENDING'
    left join public.user_settings s on s.user_id=p.id);
end;
$$;

create or replace function public.admin_web_list_products()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
    if not exists (select from public.profiles where id=auth.uid() and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());
    return (select coalesce(jsonb_agg(jsonb_build_object(
        'id',p.id,'title',p.title,'price',p.daily_rate,'status',p.status,
        'owner_name',o.display_name,'thumbnail',m.storage_path,
        'created_at',p.created_at,'updated_at',p.updated_at,
        'description',p.description,'deposit',p.deposit_amount,'category_id',p.category_id,
        'approved',exists (select from public.admin_activity_log h where h.target_id=p.id
            and h.action='PRODUCT_APPROVE' and (h.details->>'version')::timestamptz=p.updated_at),
        'can_restore',admin_web_private.can_restore(p)
    ) order by p.created_at desc,p.id),'[]'::jsonb)
    from public.products p left join public.profiles o on o.id=p.owner_id
    left join lateral (
        select storage_path from public.product_media where product_id=p.id
        order by is_primary desc nulls last, display_order,id limit 1
    ) m on true);
end;
$$;


revoke all on all functions in schema admin_web_private from public,anon,authenticated;
revoke all on function public.admin_web_manage_user(uuid,timestamptz,text,text,text,uuid),
    public.admin_web_manage_product(uuid,timestamptz,text,text,text,text,numeric,numeric,uuid),
    public.admin_web_categories(),
    public.admin_web_manage_category(text,text,uuid,text,text,text,boolean),
    public.admin_web_list_users(), public.admin_web_list_products() from public,anon;
grant execute on function public.admin_web_manage_user(uuid,timestamptz,text,text,text,uuid),
    public.admin_web_manage_product(uuid,timestamptz,text,text,text,text,numeric,numeric,uuid),
    public.admin_web_categories(),
    public.admin_web_manage_category(text,text,uuid,text,text,text,boolean),
    public.admin_web_list_users(), public.admin_web_list_products() to authenticated;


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
            select x.created_at,coalesce(h.action,case
                   when x.target_type='WEB_ADMIN' and x.action in ('LOGIN','LOGOUT') then x.action
                   when x.action='ADMIN_WEB_HIDE' then 'PRODUCT_HIDE'
                   when x.action='ADMIN_WEB_RESTORE' then 'PRODUCT_RESTORE'
                   when x.action='UNDER_REVIEW' then 'DISPUTE_UPDATE'
                   when x.action='RESOLVED' then 'DISPUTE_RESOLVE'
                   when x.action='REJECTED' then 'DISPUTE_REJECT'
                   else 'ADMIN' end),x.admin_id,x.id,
                   case when x.target_type='PRODUCT' then x.target_id end,
                   case when x.action in ('ADMIN_WEB_HIDE','ADMIN_WEB_RESTORE','RESOLVED','UNDER_REVIEW','REJECTED')
                        then x.action end,x.target_id
            from public.admin_audit x left join public.admin_activity_log h on h.id=x.id
        ), latest as (
            select * from events where occurred_at is not null
            order by occurred_at desc, kind, target limit 500
        )

        select coalesce(jsonb_agg(jsonb_build_object(
            'occurred_at',e.occurred_at,'kind',e.kind,
            'actor_name',case when e.actor is not null then
                coalesce(nullif(btrim(a.display_name),''),'Người dùng ShareBox') end,
            'target_type',coalesce(h.target_type,x.target_type,case
                when e.kind='ACCOUNT' then 'USER' when e.kind in ('LISTING','EDIT','VISIBILITY') then 'PRODUCT'
                when e.kind='MESSAGE' then 'MESSAGE' when e.kind in ('RENTAL','RENTAL_UPDATE') then 'TRANSACTION'
                else 'DISPUTE' end),
            'target_id',coalesce(h.target_id,x.target_id,e.target),
            'admin_id',x.admin_id,'details',coalesce(h.details,case when x.id is not null then
                jsonb_strip_nulls(jsonb_build_object('from',x.details->'from','to',x.details->'to','note',x.details->'note')) end),
            'actor_email',coalesce(h.admin_email,case when e.kind in ('LOGIN','LOGOUT') then
                (select u.email from auth.users u where u.id=e.actor and u.deleted_at is null) end),
            'role',case when e.actor is null then null
                        when x.id is not null or a.is_admin then 'Admin' else 'User' end,
            'title',p.title,'state',e.state,
            'ref',left(coalesce(e.context_id,e.target)::text,8)
        ) order by e.occurred_at desc,e.kind,e.target),'[]'::jsonb)
        from latest e left join public.profiles a on a.id=e.actor
        left join public.products p on p.id=e.product_id
        left join public.admin_audit x on x.id=e.target and e.actor=x.admin_id and e.occurred_at=x.created_at
        left join public.admin_activity_log h on h.id=x.id
    );
end;
$$;

revoke all on function public.admin_web_activity_log() from public, anon;
grant execute on function public.admin_web_activity_log() to authenticated;
commit;
