-- Review before applying. Run as postgres. Requires the account-deletion worker
-- for Storage cleanup and scheduled purges. No cron credentials in this migration.
begin;

-- Never silently convert pre-existing requests with unknown deadlines.
do $$ begin
    if exists (select from public.account_deletion_requests where status in ('PENDING','PROCESSING')) then
        raise exception 'Review outstanding deletion requests before installing';
    end if;
end $$;

alter table public.account_deletion_requests
    drop constraint account_deletion_status_check,
    add column scheduled_purge_at timestamptz,
    add column cancelled_at timestamptz,
    add column hidden_products uuid[] not null default '{}',
    add constraint account_deletion_status_check check
        (status in ('PENDING','PROCESSING','COMPLETED','REJECTED','CANCELLED')),
    add constraint deletion_deadline_required check (status <> 'PENDING' or scheduled_purge_at is not null);
create unique index one_live_deletion on public.account_deletion_requests(user_id)
    where status in ('PENDING','PROCESSING');
drop policy "Users can submit deletion requests" on public.account_deletion_requests;
revoke all on public.account_deletion_requests from public, anon, authenticated;
grant select on public.account_deletion_requests to authenticated;

-- The existing column-only profile UPDATE grant does not include this flag.
alter table public.profiles add column deletion_pending boolean not null default false;
create schema account_private;
revoke all on schema account_private from public, anon, authenticated;

create function account_private.available(u uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select from auth.users a where a.id=u and a.deleted_at is null)
       and not exists (select from public.account_deletion_requests d
                        where d.user_id=u and d.status in ('PENDING','PROCESSING','COMPLETED'))
$$;

-- A JWT can outlive its session. Do not let a revoked session resume after cancellation.
create function public.account_session_enabled() returns boolean
language sql stable security definer set search_path = '' as $$
    select account_private.available(auth.uid()) and exists (
        select from auth.sessions s where s.user_id=auth.uid()
          and s.id=(auth.jwt()->>'session_id')::uuid)
$$;
revoke all on function public.account_session_enabled() from public,anon;
grant execute on function public.account_session_enabled() to authenticated;

-- Restrictive policies only narrow existing access, including the profile reload
-- during silent session restoration. No grants to view another user's data.
do $$
declare relation regclass;
begin
    foreach relation in array array[
        'public.profiles'::regclass,'public.user_settings','public.user_devices','public.user_blocks',
        'public.products','public.product_media','public.favorites','public.conversations',
        'public.conversation_reads','public.messages','public.box_chat_images','public.transactions',
        'public.rental_reservations','public.payment_obligations','public.payment_confirmations',
        'public.finance_entries','public.disputes','public.dispute_evidences','public.ratings',
        'public.notifications','public.admin_grants','public.admin_audit','storage.objects'
    ] loop
        execute format('create policy require_active_account on %s as restrictive for all to authenticated
            using ((select public.account_session_enabled())) with check ((select public.account_session_enabled()))',relation);
    end loop;
end $$;

-- Preserve the existing confirmed/active checks used by chat and admin RPCs.
create or replace function sharebox_chat_private.require_active(actor_id uuid)
returns void language plpgsql stable set search_path = '' as $$
begin
    if not exists (select from auth.users u where u.id=actor_id
        and not coalesce(u.is_anonymous,false) and u.deleted_at is null
        and u.email_confirmed_at is not null
        and (u.banned_until is null or u.banned_until<=clock_timestamp()))
       or not account_private.available(actor_id)
       or (actor_id=auth.uid() and not public.account_session_enabled()) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
end $$;

-- Fail fast instead of waiting for a product lock while another writer
-- holding that lock waits for deletion. Shared locks last until commit.
create function account_private.check_writer(u uuid) returns void
language plpgsql set search_path = '' as $$
begin
    if u is null then return; end if;
    if not pg_try_advisory_xact_lock_shared(hashtextextended(u::text, 1801))
       or not account_private.available(u) then
        raise sqlstate 'PT403' using message='account_unavailable';
    end if;
end $$;

create function account_private.guard_write() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if auth.uid() is not null and not (tg_op='DELETE' and pg_trigger_depth()>1
       and not exists (select from auth.users where id=auth.uid())) then
        perform account_private.check_writer(auth.uid());
        if not public.account_session_enabled() then
            raise sqlstate 'PT403' using message='session_inactive';
        end if;
    end if;
    if tg_level='STATEMENT' then return null; end if;
    if tg_table_name in ('transactions','conversations') then
        perform account_private.check_writer(new.owner_id);
        perform account_private.check_writer(new.requester_id);
    elsif tg_table_name='products' then
        if new.status='PUBLISHED' then perform account_private.check_writer(new.owner_id); end if;
    elsif tg_table_name='payment_obligations' then
        perform account_private.check_writer(new.payer_id);
        perform account_private.check_writer(new.payee_id);
    elsif tg_table_name='messages' then
        perform account_private.check_writer(c.owner_id),account_private.check_writer(c.requester_id)
            from public.conversations c where c.id=new.conversation_id;
    elsif tg_table_name='disputes' then
        perform account_private.check_writer(t.owner_id),account_private.check_writer(t.requester_id)
            from public.transactions t where t.id=new.transaction_id;
    end if;
    return new;
end $$;
create trigger deletion_transaction before insert or update of owner_id,requester_id,status on public.transactions
    for each row execute function account_private.guard_write();
create trigger deletion_thread before insert on public.conversations
    for each row execute function account_private.guard_write();
create trigger deletion_message before insert on public.messages
    for each row execute function account_private.guard_write();
create trigger deletion_product before insert or update of status,owner_id on public.products
    for each row execute function account_private.guard_write();
create trigger deletion_payment before insert or update on public.payment_obligations
    for each row execute function account_private.guard_write();
create trigger deletion_dispute before insert or update of status on public.disputes
    for each row execute function account_private.guard_write();

-- Cover writes from definer RPCs that bypass RLS. Internal deletion writes
-- run before the request is recorded, or via the service worker without a user JWT.
do $$
declare relation regclass;
begin
    foreach relation in array array[
        'public.profiles'::regclass,'public.products','public.product_media','public.favorites',
        'public.conversation_reads','public.user_blocks','public.user_settings','public.user_devices',
        'public.notifications','public.ratings','public.messages','public.conversations',
        'public.dispute_evidences','public.disputes','public.transactions','public.payment_confirmations'
    ] loop
        execute format('create trigger deletion_actor before insert or update or delete on %s
            for each statement execute function account_private.guard_write()',relation);
    end loop;
end $$;

create function account_private.blocked(u uuid) returns boolean
language sql set search_path = '' as $$
    select exists (
        select from public.transactions t where u in (t.owner_id,t.requester_id) and (
            t.status not in ('COMPLETED','CANCELLED','REJECTED','EXPIRED')
            or exists (select from public.disputes d where d.transaction_id=t.id and d.status in ('OPEN','UNDER_REVIEW'))
            or exists (select from public.rental_reservations r where r.transaction_id=t.id and r.status='ACTIVE')
        )
    ) or exists (
        select from public.payment_obligations o where u in (o.payer_id,o.payee_id)
        group by o.transaction_id
        having bool_or(o.status not in ('CONFIRMED','CANCELLED'))
            or sum(case when o.status<>'CONFIRMED' then 0
                        when o.obligation_type='DEPOSIT' then o.amount
                        when o.obligation_type in ('DEPOSIT_REFUND','DEPOSIT_DEDUCTION') then -o.amount
                        else 0 end) <> 0
    ) or exists (select from public.disputes where opened_by=u and status in ('OPEN','UNDER_REVIEW'))
$$;

-- A shared incoming message cannot be erased as if it belonged to the caller.
-- Check all independent NO ACTION references before touching files.
create function account_private.protected_history(u uuid) returns boolean
language sql set search_path = '' as $$
    select exists (select from public.admin_audit where admin_id=u)
        or exists (select from public.admin_grants where granted_by=u)
        or exists (select from public.disputes where u in (opened_by,resolved_by))
        or exists (select from public.dispute_evidences where submitted_by=u)
        or exists (select from public.finance_entries where user_id=u)
        or exists (select from public.payment_confirmations where confirmed_by=u)
        or exists (select from public.payment_obligations where u in (payer_id,payee_id))
        or exists (select from public.ratings where u in (reviewer_id,reviewee_id))
        or exists (select from public.transactions where u in (owner_id,requester_id))
        or exists (select from public.messages m join public.conversations c on c.id=m.conversation_id
            where m.sender_id=u and (u not in (c.owner_id,c.requester_id) or c.transaction_id is not null
                or exists (select from public.transactions t where t.conversation_id=c.id)))
        or exists (select from public.conversations c where u in (c.owner_id,c.requester_id)
            and (c.transaction_id is not null
                or exists (select from public.transactions where conversation_id=c.id)
                or exists (select from public.messages where conversation_id=c.id and sender_id is distinct from u)
                or exists (select from sharebox_chat_private.image_batches where conversation_id=c.id and actor_id<>u)))
$$;

create function account_private.remove_now(u uuid) returns void
language plpgsql set search_path = '' as $$
begin
    if account_private.protected_history(u) then
        raise sqlstate 'PT409' using message='protected_history';
    end if;
    delete from public.box_chat_images i using public.messages m
        where i.message_id=m.id and m.sender_id=u;
    delete from sharebox_chat_private.image_attempts where actor_id=u;
    delete from sharebox_chat_private.image_batches where actor_id=u;
    delete from public.messages m using public.conversations c where m.sender_id=u
        and m.conversation_id=c.id and c.transaction_id is null and u in (c.owner_id,c.requester_id)
        and not exists (select from public.transactions t where t.conversation_id=c.id);
    delete from public.conversations where u in (owner_id,requester_id) and transaction_id is null;
    delete from public.product_media m using public.products p where m.product_id=p.id and p.owner_id=u;
    delete from public.products where owner_id=u;
    delete from sharebox_chat_private.rental_write_cohort where actor_id=u;
    delete from auth.flow_state where user_id=u;
    delete from auth.users where id=u;
    if not found then raise exception 'account_missing'; end if;
end $$;

-- Storage metadata is read only. The worker uses the Storage API. Do not
-- accept a client-provided URL, bucket, path or target user. Preserve evidence.
create function account_private.files(u uuid, immediate_mode boolean)
returns table(bucket text,path text) language sql set search_path = '' as $$
    select o.bucket_id,o.name from storage.objects o
    where (o.owner_id=u::text and (
        (o.bucket_id in ('avatar','product-media') and split_part(o.name,'/',1)=u::text)
        or (immediate_mode and o.bucket_id='chat-attachments' and split_part(o.name,'/',2)=u::text)))
      or (immediate_mode and o.bucket_id='box-chat-images-v2' and exists (
          select from sharebox_chat_private.image_attempts a
          where a.actor_id=u and a.object_id=o.id and a.object_key=o.name))
    order by o.id limit 100
$$;

create function public.request_account_deletion(p_reason text default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    u uuid := auth.uid();
    history boolean;
    deadline timestamptz;
    hidden uuid[];
    job uuid;
begin
    if u is null then raise sqlstate 'PT403' using message='authentication_required'; end if;
    perform pg_advisory_xact_lock(hashtextextended(u::text,1801));
    perform sharebox_chat_private.require_active(u);
    if account_private.blocked(u) then
        return jsonb_build_object('status','BLOCKED_ACTIVE_TRANSACTION');
    end if;
    select exists (select from public.transactions where u in (owner_id,requester_id)) into history;
    if not history then
        if account_private.protected_history(u) or exists (
            select from storage.objects o where o.owner_id=u::text and not (
                (o.bucket_id='chat-attachments' and split_part(o.name,'/',2)=u::text) or
                (o.bucket_id in ('avatar','product-media') and split_part(o.name,'/',1)=u::text))
        ) then return jsonb_build_object('status','BLOCKED_PROTECTED_HISTORY'); end if;
        if not exists (select from account_private.files(u,true)) then
            perform account_private.remove_now(u);
            return jsonb_build_object('status','DELETED_IMMEDIATELY');
        end if;
    else
        deadline := clock_timestamp()+interval '30 days';
    end if;

    with changed as (
        update public.products set status='HIDDEN' where owner_id=u and status='PUBLISHED' returning id
    ) select coalesce(array_agg(id),'{}') into hidden from changed;
    update public.profiles set deletion_pending=true where id=u;
    insert into public.account_deletion_requests(user_id,reason,status,scheduled_purge_at,hidden_products)
        values (u,nullif(left(btrim(p_reason),500),''),case when history then 'PENDING' else 'PROCESSING' end,
                deadline,hidden) returning id into job;
    delete from auth.sessions where user_id=u;
    if history then
        return jsonb_build_object('status','SCHEDULED_30_DAYS','scheduled_purge_at',deadline);
    end if;
    -- Internal handoff only. Edge finishes this job before acknowledging deletion.
    return jsonb_build_object('status','CLEANUP_REQUIRED','request_id',job);
end $$;

create function public.cancel_account_deletion() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    u uuid := auth.uid();
    d public.account_deletion_requests%rowtype;
begin
    if u is null then raise sqlstate 'PT403' using message='authentication_required'; end if;
    perform pg_advisory_xact_lock(hashtextextended(u::text,1801));
    select * into d from public.account_deletion_requests where user_id=u
        and status in ('PENDING','PROCESSING','COMPLETED') for update;
    if not found then return jsonb_build_object('status','NOT_PENDING'); end if;
    if d.status<>'PENDING' or d.scheduled_purge_at<=clock_timestamp()
        or not exists (select from auth.sessions s join auth.users a on a.id=s.user_id
            where a.id=u and s.id=(auth.jwt()->>'session_id')::uuid and s.created_at>d.requested_at
            and a.deleted_at is null and a.email_confirmed_at is not null
            and (a.banned_until is null or a.banned_until<=clock_timestamp())) then
        raise sqlstate 'PT403' using message='reactivation_not_allowed';
    end if;
    update public.account_deletion_requests set status='CANCELLED',cancelled_at=clock_timestamp(),
        reason=null,hidden_products='{}' where id=d.id;
    update public.profiles set deletion_pending=false where id=u;
    update public.products set status='PUBLISHED' where owner_id=u and id=any(d.hidden_products) and status='HIDDEN';
    return jsonb_build_object('status','CANCELLED');
end $$;

create function account_private.anonymize(u uuid) returns void language plpgsql set search_path = '' as $$
begin
    delete from auth.sessions where user_id=u;
    delete from auth.refresh_tokens where user_id=u::text;
    delete from auth.identities where user_id=u;
    delete from auth.one_time_tokens where user_id=u;
    delete from auth.flow_state where user_id=u;
    delete from auth.mfa_factors where user_id=u;
    delete from auth.mfa_recovery_code_sets where user_id=u;
    delete from auth.webauthn_credentials where user_id=u;
    delete from auth.webauthn_challenges where user_id=u;
    delete from auth.oauth_authorizations where user_id=u;
    delete from auth.oauth_consents where user_id=u;
    update auth.users set email='deleted_'||u::text||'@deleted.local',encrypted_password=null,
        phone=null,phone_confirmed_at=null,email_confirmed_at=null,
        raw_user_meta_data='{}',raw_app_meta_data='{}',email_change='',email_change_token_new='',
        email_change_token_current='',email_change_confirm_status=0,phone_change='',phone_change_token='',
        confirmation_token='',recovery_token='',reauthentication_token='',banned_until='9999-12-31 00:00:00+00',
        deleted_at=clock_timestamp(),updated_at=clock_timestamp() where id=u;
    update public.profiles set display_name='Người dùng đã xóa',avatar_url=null,bio=null,region=null,
        is_admin=false,deletion_pending=false where id=u;
    update public.user_settings set phone=null,notifications_enabled=false where user_id=u;
    delete from public.user_devices where user_id=u;
    delete from public.admin_grants where user_id=u;
    delete from sharebox_chat_private.rental_write_cohort where actor_id=u;
    delete from public.product_media m using public.products p where m.product_id=p.id and p.owner_id=u;
    update public.products set address=null,region=null,description='',title='Tin đã gỡ',status='DELETED'
        where owner_id=u;
    update public.account_deletion_requests set reason=null,hidden_products='{}' where user_id=u;
end $$;

-- One bounded batch. The worker repeats with the same id after Storage confirms
-- deletion. Recheck eligibility on every invocation and never extend grace.
create function public.purge_expired_account_deletions(p_request_id uuid default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    d public.account_deletion_requests%rowtype;
    u uuid;
    immediate_mode boolean;
    objects jsonb;
begin
    if auth.uid() is not null then raise sqlstate 'PT403' using message='worker_only'; end if;
    select * into d from public.account_deletion_requests
        where (p_request_id is null or id=p_request_id)
        and (status='PROCESSING' or (status='PENDING' and scheduled_purge_at<=clock_timestamp()))
        order by processed_at nulls first,requested_at limit 1 for update skip locked;
    if not found then return jsonb_build_object('status','IDLE'); end if;
    u:=d.user_id;
    if not pg_try_advisory_xact_lock(hashtextextended(u::text,1801)) then
        return jsonb_build_object('status','BUSY');
    end if;
    immediate_mode:=d.scheduled_purge_at is null;
    update public.account_deletion_requests set processed_at=clock_timestamp() where id=d.id;
    if account_private.blocked(u) or (immediate_mode and account_private.protected_history(u)) then
        return jsonb_build_object('status','BLOCKED_ACTIVE_TRANSACTION');
    end if;
    update public.account_deletion_requests set status='PROCESSING' where id=d.id;
    select jsonb_agg(to_jsonb(f)) into objects from account_private.files(u,immediate_mode) f;
    if objects is not null then
        return jsonb_build_object('status','CLEANUP_REQUIRED','request_id',d.id,'objects',objects);
    end if;
    if immediate_mode then
        if exists (select from storage.objects where owner_id=u::text) then
            raise exception 'unrecognized_storage_owner';
        end if;
        perform account_private.remove_now(u);
        return jsonb_build_object('status','DELETED_IMMEDIATELY');
    end if;
    perform account_private.anonymize(u);
    update public.account_deletion_requests set status='COMPLETED',processed_at=clock_timestamp() where id=d.id;
    return jsonb_build_object('status','ANONYMIZED');
end $$;

revoke all on all functions in schema account_private from public,anon,authenticated,service_role;
revoke all on function public.request_account_deletion(text),public.cancel_account_deletion()
    from public,anon,service_role;
grant execute on function public.request_account_deletion(text),public.cancel_account_deletion() to authenticated;
revoke all on function public.purge_expired_account_deletions(uuid) from public,anon,authenticated;
grant execute on function public.purge_expired_account_deletions(uuid) to service_role;
commit;
