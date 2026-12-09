-- Authoritative Box Chat migration. Accepts the clean Production base and the reviewed text-only baseline.
-- Review and deploy only with the matching box-chat-media function and Android contract.
begin;

do $preflight$
declare
    target text;
    signature text;
begin
    if current_user in ('anon','authenticated','authenticator','service_role')
       or current_setting('server_version_num')::integer < 170000 then
        raise exception 'Box Chat requires an approved deployment owner and PostgreSQL 17+';
    end if;
    if not exists (select 1 from pg_roles where rolname='service_role' and rolbypassrls)
       or not has_table_privilege('service_role','storage.objects','SELECT')
       or not has_table_privilege('service_role','storage.objects','INSERT')
       or not has_table_privilege('service_role','storage.objects','DELETE')
       or not has_table_privilege(current_user,'auth.users','SELECT')
       or not has_table_privilege(current_user,'storage.objects','SELECT')
       or not has_table_privilege(current_user,'storage.buckets','INSERT')
       or not has_table_privilege(current_user,'public.products','UPDATE')
       or not has_table_privilege(current_user,'public.user_blocks','SELECT') then
        raise exception 'Box Chat Storage, auth and lock privileges do not match the reviewed baseline';
    end if;
    foreach target in array array['public.conversations','public.messages','public.conversation_reads'] loop
        if not exists (select 1 from pg_class where oid=target::regclass and relrowsecurity)
           or not has_table_privilege(current_user,target,'SELECT')
           or not has_table_privilege(current_user,target,'INSERT')
           or not has_table_privilege(current_user,target,'UPDATE') then
            raise exception 'Box Chat requires RLS and deployment-owner access on %',target;
        end if;
    end loop;
    if not exists (select 1 from pg_class where oid='storage.objects'::regclass and relrowsecurity) then
        raise exception 'Box Chat requires Storage object RLS';
    end if;
    -- Use native table-owner authority or Supabase's configured policy grant
    -- for this exact role and table. Ordinary table grants are insufficient.
    if not exists (
        select 1 from pg_class c
        where c.oid='storage.objects'::regclass and pg_has_role(current_user,c.relowner,'USAGE')
    ) and not coalesce((
        (select setting from pg_settings
         where name='supautils.policy_grants' and context in ('postmaster','sighup'))::jsonb
         -> current_user::text
    ) ? 'storage.objects',false) then
        raise exception 'Box Chat deployment role cannot create the required Storage policy';
    end if;
    foreach target in array array['public.transactions','public.rental_reservations'] loop
        if not exists (select 1 from pg_class where oid=target::regclass and relrowsecurity)
           or not has_table_privilege(current_user,target,'SELECT')
           or not has_table_privilege(current_user,target,'INSERT') then
            raise exception 'Box Chat requires Rental RLS and deployment-owner access on %',target;
        end if;
    end loop;
    if not exists (select 1 from pg_extension where extname='btree_gist')
       or not exists (select 1 from pg_constraint where conrelid='public.rental_reservations'::regclass
           and conname='rental_reservations_no_overlap' and contype='x') then
        raise exception 'Box Chat requires the existing inclusive rental exclusion constraint';
    end if;
    -- These definer routines enforce their own narrower authorization checks.
    -- Abort if the executing owner would silently see only a subset of rows.
    foreach target in array array['auth.users','storage.objects','public.profiles','public.products',
        'public.user_blocks','public.conversations','public.messages','public.conversation_reads',
        'public.transactions','public.rental_reservations'] loop
        if row_security_active(target::regclass) then
            raise exception 'Box Chat deployment owner is constrained by RLS on %',target;
        end if;
    end loop;
    if current_setting('transaction_isolation') <> 'read committed' then
        raise exception 'Box Chat requires Read Committed for its pair-lock rechecks';
    end if;
    if to_regnamespace('sharebox_chat_private') is not null then
        if not exists (select 1 from pg_namespace n where n.oid='sharebox_chat_private'::regnamespace
                       and pg_get_userbyid(n.nspowner)=current_user)
           or exists (select 1 from pg_class c where c.relnamespace='sharebox_chat_private'::regnamespace)
           or (select count(*) from pg_proc p where p.pronamespace='sharebox_chat_private'::regnamespace)<>3 then
            raise exception 'Box Chat found an unreviewed partial or foreign private schema';
        end if;
        foreach signature in array array['public.open_box_chat(uuid)','public.send_box_chat_text(uuid,uuid,text)',
           'public.read_box_chat(uuid,uuid)','sharebox_chat_private.open_box_chat(uuid)',
           'sharebox_chat_private.send_box_chat_text(uuid,uuid,text)','sharebox_chat_private.read_box_chat(uuid,uuid)'] loop
            if not exists (select 1 from pg_proc f where f.oid=to_regprocedure(signature)
                           and pg_get_userbyid(f.proowner)=current_user) then
                raise exception 'Box Chat text-only baseline differs at %',signature;
            end if;
        end loop;
    elsif to_regprocedure('public.open_box_chat(uuid)') is not null
          or to_regprocedure('public.send_box_chat_text(uuid,uuid,text)') is not null
          or to_regprocedure('public.read_box_chat(uuid,uuid)') is not null then
        raise exception 'Box Chat found public functions without the reviewed private baseline';
    end if;
end;
$preflight$;

create schema if not exists sharebox_chat_private;
revoke all on schema sharebox_chat_private from public, anon, authenticated, service_role;
grant usage on schema sharebox_chat_private to authenticated, service_role;

-- Keep the existing TEXT and attachment requirements. Trusted lifecycle
-- notices use content without a Storage object; clients cannot insert messages.
alter table public.messages
    drop constraint messages_type_check,
    drop constraint messages_content_check,
    add constraint messages_type_check
        check (message_type in ('TEXT','IMAGE','QR','RECEIPT','SYSTEM')),
    add constraint messages_content_check check (
        (message_type='TEXT' and content is not null and length(trim(content))>0)
        or (message_type='SYSTEM' and content is not null and length(trim(content))>0
            and attachment_path is null)
        or (message_type in ('IMAGE','QR','RECEIPT') and attachment_path is not null)
    );

revoke insert, update, delete, truncate, references, trigger, maintain
on public.conversations, public.messages, public.conversation_reads from public, anon, authenticated;
revoke update, truncate, references, trigger, maintain
on public.user_blocks from public, anon, authenticated;

create table sharebox_chat_private.upload_limits (
    singleton boolean primary key default true check (singleton),
    -- Owner approval follows verification and remains separate from pilot or general availability.
    media_release_approved boolean not null default false,
    accepting_uploads boolean not null default false,
    pilot_actors uuid[] not null default '{}',
    daily_bytes bigint not null check (daily_bytes >= 31457280),
    pending_images integer not null check (pending_images >= 3),
    daily_attempts integer not null check (daily_attempts >= 3)
);
insert into sharebox_chat_private.upload_limits (daily_bytes,pending_images,daily_attempts)
values (125829120,6,24);

create table sharebox_chat_private.rent_offers (
    conversation_id uuid primary key references public.conversations(id) on delete cascade,
    id uuid not null unique default gen_random_uuid(),
    start_date date not null,
    end_date date not null,
    daily_rate numeric(12,2) not null,
    deposit_amount numeric(12,2) not null,
    expires_at timestamptz not null,
    check (isfinite(start_date) and isfinite(end_date) and end_date-start_date between 1 and 13)
);

-- Only the reviewed database owner may administer this empty rollout cohort.
create table sharebox_chat_private.rental_write_cohort (
    actor_id uuid primary key
);
alter table sharebox_chat_private.rental_write_cohort enable row level security;

create table sharebox_chat_private.image_batches (
    message_id uuid primary key,
    conversation_id uuid not null references public.conversations(id),
    actor_id uuid not null,
    kind text not null check (kind in ('IMAGE','QR','RECEIPT')),
    caption text,
    sizes integer[] not null check (cardinality(sizes) between 1 and 3),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    state text not null default 'PENDING' check (state in ('PENDING','PUBLISHED','EXPIRED'))
);
create index box_chat_batches_actor_idx on sharebox_chat_private.image_batches (actor_id,created_at desc);
create index box_chat_batches_expiry_idx on sharebox_chat_private.image_batches (expires_at) where state='PENDING';

create table sharebox_chat_private.image_attempts (
    id uuid primary key default gen_random_uuid(),
    message_id uuid not null references sharebox_chat_private.image_batches(message_id),
    actor_id uuid not null,
    position integer not null check (position between 0 and 2),
    charged_bytes integer not null check (charged_bytes between 10485761 and 20971520),
    created_at timestamptz not null,
    lease_until timestamptz not null,
    state text not null default 'WRITING' check (state in ('WRITING','READY','PUBLISHED','DISCARDED')),
    object_key text unique,
    object_id uuid,
    object_version text,
    mime_type text,
    byte_count integer,
    sha256 text,
    raw_cleaned boolean not null default false,
    final_cleaned boolean not null default false,
    cleanup_token uuid,
    cleanup_until timestamptz,
    cleanup_failures integer not null default 0,
    cleanup_retry_at timestamptz,
    check (state not in ('READY','PUBLISHED') or
        (object_id is not null and object_key is not null and
         mime_type is not null and mime_type in ('image/jpeg','image/png','image/webp') and
         byte_count is not null and byte_count between 1 and 10485760 and
         sha256 is not null and sha256 ~ '^[0-9a-f]{64}$'))
);
create unique index box_chat_slot_active_idx on sharebox_chat_private.image_attempts(message_id,position)
where state in ('WRITING','READY','PUBLISHED');
create index box_chat_attempts_actor_idx on sharebox_chat_private.image_attempts(actor_id,created_at desc);
create index box_chat_attempts_cleanup_idx on sharebox_chat_private.image_attempts(cleanup_retry_at,created_at)
where not raw_cleaned or (state='DISCARDED' and not final_cleaned);

create table public.box_chat_images (
    message_id uuid not null references public.messages(id) on delete restrict,
    position integer not null check (position between 0 and 2),
    mime_type text not null check (mime_type in ('image/jpeg','image/png','image/webp')),
    byte_count integer not null check (byte_count between 1 and 10485760),
    attempt_id uuid not null unique references sharebox_chat_private.image_attempts(id),
    primary key (message_id,position)
);
alter table public.box_chat_images enable row level security;
revoke all on public.box_chat_images from public, anon, authenticated, service_role;
grant select (message_id,position,mime_type,byte_count) on public.box_chat_images to authenticated;
create policy box_chat_image_manifest_members on public.box_chat_images for select to authenticated
using (coalesce(auth.jwt()->>'is_anonymous','false') <> 'true'
       and exists (select 1 from public.messages m
                   join public.conversations c on c.id=m.conversation_id
                   where m.id=box_chat_images.message_id and (select auth.uid()) in (c.owner_id,c.requester_id)));

-- New and historical chat files are served only by the participant-checked media function.
insert into storage.buckets (id,name,public,file_size_limit,allowed_mime_types)
values ('box-chat-images-v2','box-chat-images-v2',false,10485760,array['image/jpeg','image/png','image/webp']);
create policy box_chat_v2_server_only on storage.objects as restrictive for all to authenticated, anon
using (bucket_id is distinct from 'box-chat-images-v2' and bucket_id is distinct from 'chat-attachments')
with check (bucket_id is distinct from 'box-chat-images-v2' and bucket_id is distinct from 'chat-attachments');

create function sharebox_chat_private.pair_key(first_user uuid,second_user uuid)
returns bigint language sql immutable set search_path = ''
as $$ select hashtextextended('sharebox-box-chat:' || least(first_user,second_user)::text
                             || ':' || greatest(first_user,second_user)::text,0); $$;

create function sharebox_chat_private.lock_pair(first_user uuid, second_user uuid)
returns void language plpgsql volatile set search_path = ''
as $$
begin
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='chat_isolation_unsupported';
    end if;
    perform pg_catalog.pg_advisory_xact_lock(sharebox_chat_private.pair_key(first_user,second_user));
end;
$$;

create function sharebox_chat_private.lock_block()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
    keys bigint[];
    lock_key bigint;
begin
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='chat_isolation_unsupported';
    end if;
    if tg_op='INSERT' then
        select array_agg(distinct sharebox_chat_private.pair_key(b.blocker_id,b.blocked_id))
          into keys from block_new b;
    elsif tg_op='DELETE' then
        select array_agg(distinct sharebox_chat_private.pair_key(b.blocker_id,b.blocked_id))
          into keys from block_old b;
    else
        select array_agg(k) into keys from (
            select sharebox_chat_private.pair_key(b.blocker_id,b.blocked_id) k from block_old b
            union select sharebox_chat_private.pair_key(b.blocker_id,b.blocked_id) from block_new b
        ) changed_pairs;
    end if;
    for lock_key in select k from unnest(keys) as changed(k) order by k loop
        perform pg_catalog.pg_advisory_xact_lock(lock_key);
    end loop;
    return null;
end;
$$;
create trigger box_chat_lock_block_insert after insert on public.user_blocks
referencing new table as block_new for each statement execute function sharebox_chat_private.lock_block();
create trigger box_chat_lock_block_update after update on public.user_blocks
referencing old table as block_old new table as block_new
for each statement execute function sharebox_chat_private.lock_block();
create trigger box_chat_lock_block_delete after delete on public.user_blocks
referencing old table as block_old for each statement execute function sharebox_chat_private.lock_block();

create function sharebox_chat_private.keep_conversation_identity()
returns trigger language plpgsql set search_path = ''
as $$
begin
    if (new.id,new.product_id,new.owner_id,new.requester_id) is distinct from
       (old.id,old.product_id,old.owner_id,old.requester_id) then
        raise sqlstate 'PT409' using message='chat_identity_immutable';
    end if;
    return new;
end;
$$;
create trigger box_chat_keep_conversation_identity before update on public.conversations
for each row execute function sharebox_chat_private.keep_conversation_identity();

create function sharebox_chat_private.actor()
returns uuid language plpgsql stable set search_path = ''
as $$
declare actor_id uuid := auth.uid();
begin
    if actor_id is null or coalesce(auth.jwt()->>'is_anonymous','false')='true' then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    return actor_id;
end;
$$;

create function sharebox_chat_private.require_active(actor_id uuid)
returns void language plpgsql stable set search_path = ''
as $$
begin
    if not exists (select 1 from auth.users u where u.id=actor_id
                   and not coalesce(u.is_anonymous,false) and u.deleted_at is null
                   and u.email_confirmed_at is not null
                   and (u.banned_until is null or u.banned_until<=clock_timestamp())) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
end;
$$;

create function sharebox_chat_private.require_rental_write_access()
returns uuid language plpgsql set search_path = ''
as $$
declare
    caller_id uuid := sharebox_chat_private.actor();
begin
    perform sharebox_chat_private.require_active(caller_id);
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message='chat_isolation_unsupported';
    end if;
    -- Revocation waits for an in-flight protected write. Later writes recheck the row.
    perform 1 from sharebox_chat_private.rental_write_cohort c
    where c.actor_id=caller_id for share;
    if not found then raise sqlstate 'PT403' using message='rental_write_not_enabled'; end if;
    return caller_id;
end;
$$;

-- Chat writers acquire the pair guard before row and quota locks. Trusted writers
-- must preserve the conversation participant columns for the life of the thread.
create function sharebox_chat_private.lock_thread(p_conversation_id uuid, actor_id uuid)
returns public.conversations language plpgsql set search_path = ''
as $$
declare
    initial_thread public.conversations;
    locked_thread public.conversations;
begin
    select c.* into initial_thread from public.conversations c
    where c.id=p_conversation_id and actor_id in (c.owner_id,c.requester_id);
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    perform sharebox_chat_private.lock_pair(initial_thread.owner_id,initial_thread.requester_id);
    select c.* into locked_thread from public.conversations c
    where c.id=p_conversation_id and c.owner_id=initial_thread.owner_id and c.requester_id=initial_thread.requester_id
    for no key update;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    return locked_thread;
end;
$$;

create function sharebox_chat_private.guard_write(thread public.conversations, actor_id uuid)
returns void language plpgsql set search_path = ''
as $$
begin
    perform sharebox_chat_private.require_active(actor_id);
    perform sharebox_chat_private.require_active(case when thread.owner_id=actor_id
                                                       then thread.requester_id else thread.owner_id end);
    if exists (select 1 from public.user_blocks b where
        (b.blocker_id,b.blocked_id) in ((thread.owner_id,thread.requester_id),(thread.requester_id,thread.owner_id))) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
end;
$$;

-- All RENT writes lock product, then pair, then conversation. The existing
-- ACTIVE exclusion constraint also protects against other reservation writers.
create function sharebox_chat_private.lock_rent_product(p_thread uuid,p_actor uuid)
returns public.products language plpgsql set search_path = ''
as $$
declare
    listing public.products;
begin
    select p.* into listing from public.products p join public.conversations c on c.product_id=p.id
    where c.id=p_thread and p_actor in (c.owner_id,c.requester_id) for no key update of p;
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    return listing;
end;
$$;

create function sharebox_chat_private.require_rent_available(
    listing public.products,thread public.conversations,p_start date,p_end date,
    p_exclude_transaction uuid default null
)
returns void language plpgsql set search_path = ''
as $$
begin
    if p_start is null or p_end is null or not isfinite(p_start) or not isfinite(p_end)
       or p_start<(clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date
       or p_end-p_start not between 1 and 13 then
        raise sqlstate 'PT400' using message='chat_rent_dates';
    end if;
    if listing.id<>thread.product_id or listing.owner_id<>thread.owner_id or listing.status<>'PUBLISHED'
       or listing.daily_rate not between 0.01 and 9999999999.99
       or listing.deposit_amount not between 0 and 9999999999.99
       or listing.daily_rate*(p_end-p_start+1)>9999999999.99 then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
    end if;
    if exists (select 1 from public.rental_reservations r where r.product_id=listing.id and r.status='ACTIVE'
               and daterange(r.start_date,r.end_date,'[]') && daterange(p_start,p_end,'[]'))
       or exists (select 1 from public.transactions t where t.product_id=listing.id
                and t.id is distinct from p_exclude_transaction
               -- A completed rental still occupies its agreed inclusive dates.
               and t.status not in ('REJECTED','EXPIRED','CANCELLED')
                -- Pending requests have a soft overlap hold, never an ACTIVE reservation.
                and not (t.status='PENDING' and t.terms_snapshot @> '{"owner_response_required":true}'
                         and t.request_deadline_at<=clock_timestamp())
               and daterange(t.start_date,t.end_date,'[]') && daterange(p_start,p_end,'[]')) then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
    end if;
end;
$$;

create function sharebox_chat_private.box_chat_rent_offer(p_thread uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
    offer sharebox_chat_private.rent_offers;
begin
    perform sharebox_chat_private.require_active(actor_id);
    if not exists (select 1 from public.conversations c where c.id=p_thread
                   and actor_id in (c.owner_id,c.requester_id)) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    select o.* into offer from sharebox_chat_private.rent_offers o
    join public.conversations c on c.id=o.conversation_id
    where c.id=p_thread and c.transaction_id is null and o.expires_at>clock_timestamp();
    if not found then return '{}'::jsonb; end if;
    return to_jsonb(offer) || jsonb_build_object(
        'rental_fee',offer.daily_rate*(offer.end_date-offer.start_date+1));
end;
$$;

create function sharebox_chat_private.offer_box_chat_rent(p_thread uuid,p_start date,p_end date)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.require_rental_write_access();
    listing public.products := sharebox_chat_private.lock_rent_product(p_thread,actor_id);
    thread public.conversations := sharebox_chat_private.lock_thread(p_thread,actor_id);
begin
    perform sharebox_chat_private.guard_write(thread,actor_id);
    if actor_id<>thread.owner_id then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    if thread.transaction_id is not null or exists (
        select 1 from public.transactions t where t.conversation_id=thread.id) then
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.require_rent_available(listing,thread,p_start,p_end);
    insert into sharebox_chat_private.rent_offers as offers
        (conversation_id,start_date,end_date,daily_rate,deposit_amount,expires_at)
    values (thread.id,p_start,p_end,listing.daily_rate,listing.deposit_amount,clock_timestamp()+interval '24 hours')
    on conflict (conversation_id) do update set
        id=excluded.id,start_date=excluded.start_date,end_date=excluded.end_date,
        daily_rate=excluded.daily_rate,deposit_amount=excluded.deposit_amount,expires_at=excluded.expires_at
    where offers.expires_at<=clock_timestamp() or
          (offers.start_date,offers.end_date,offers.daily_rate,offers.deposit_amount)
          is distinct from (excluded.start_date,excluded.end_date,excluded.daily_rate,excluded.deposit_amount);
    return sharebox_chat_private.box_chat_rent_offer(thread.id);
end;
$$;

-- Called only by the trusted rental writers after a durable state change.
-- The same database transaction commits or rolls back both the state and notice.
create function sharebox_chat_private.append_rental_notice(p_thread uuid,p_actor uuid,p_status text)
returns void language plpgsql set search_path = ''
as $$
declare
    notice text := case p_status
        when 'PENDING' then 'Đã gửi yêu cầu thuê. Chủ đồ có 48 giờ để phản hồi.'
        when 'ACCEPTED' then 'Chủ đồ đã chấp nhận yêu cầu thuê.'
        when 'REJECTED' then 'Chủ đồ đã từ chối yêu cầu thuê.'
        when 'EXPIRED' then 'Yêu cầu thuê đã hết hạn phản hồi.'
        when 'IN_PROGRESS' then 'Hai bên đã xác nhận bàn giao.'
        when 'COMPLETED' then 'Hai bên đã xác nhận trả đồ.'
    end;
begin
    if notice is null then raise exception 'Unsupported rental notice status'; end if;
    insert into public.messages(conversation_id,sender_id,message_type,content,created_at)
    values(p_thread,p_actor,'SYSTEM',notice,clock_timestamp());
end;
$$;
revoke all on function sharebox_chat_private.append_rental_notice(uuid,uuid,text)
    from public, anon, authenticated, service_role;

create function sharebox_chat_private.create_box_chat_rent(p_thread uuid,p_offer uuid)
returns public.transactions language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.require_rental_write_access();
    listing public.products := sharebox_chat_private.lock_rent_product(p_thread,actor_id);
    thread public.conversations := sharebox_chat_private.lock_thread(p_thread,actor_id);
    offer sharebox_chat_private.rent_offers;
    rental public.transactions;
    submitted_at timestamptz;
begin
    perform sharebox_chat_private.require_active(actor_id);
    if actor_id<>thread.requester_id then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    if thread.transaction_id is not null then
        select t.* into rental from public.transactions t where t.id=thread.transaction_id
          and t.conversation_id=thread.id and t.idempotency_key=p_offer
          and t.product_id=thread.product_id and t.requester_id=actor_id and t.owner_id=thread.owner_id;
        if found then return rental; end if;
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.guard_write(thread,actor_id);
    select o.* into offer from sharebox_chat_private.rent_offers o
    where o.conversation_id=p_thread and o.id=p_offer and o.expires_at>clock_timestamp();
    if not found or (offer.daily_rate,offer.deposit_amount) is distinct from (listing.daily_rate,listing.deposit_amount) then
        raise sqlstate 'PT409' using message='chat_rent_offer_expired';
    end if;
    if exists (select 1 from public.transactions t where t.conversation_id=thread.id) then
        raise sqlstate 'PT409' using message='chat_rent_link_conflict';
    end if;
    perform sharebox_chat_private.require_rent_available(listing,thread,offer.start_date,offer.end_date);
    submitted_at := clock_timestamp();
    if offer.expires_at<=submitted_at then
        raise sqlstate 'PT409' using message='chat_rent_offer_expired';
    end if;
    insert into public.transactions
        (conversation_id,product_id,owner_id,requester_id,start_date,end_date,daily_rate,rental_fee,
         deposit_amount,product_snapshot,terms_snapshot,status,created_at,request_deadline_at,idempotency_key)
    values(thread.id,listing.id,thread.owner_id,actor_id,offer.start_date,offer.end_date,offer.daily_rate,
        offer.daily_rate*(offer.end_date-offer.start_date+1),offer.deposit_amount,
        jsonb_build_object('id',listing.id,'title',listing.title),
        jsonb_build_object('type','RENT','days',offer.end_date-offer.start_date+1,'dates_inclusive',true,
                           'owner_response_required',true),
        'PENDING',submitted_at,submitted_at+interval '48 hours',offer.id)
    returning * into rental;
    update public.conversations set transaction_id=rental.id where id=thread.id;
    perform sharebox_chat_private.append_rental_notice(thread.id,actor_id,rental.status);
    return rental;
exception
    when exclusion_violation then
        raise sqlstate 'PT409' using message='chat_rent_unavailable';
end;
$$;

create function sharebox_chat_private.require_uploads_enabled(p_actor uuid)
returns void language plpgsql set search_path = ''
as $$
begin
    -- A switch-off waits for in-flight database changes and blocks later ones.
    perform 1 from sharebox_chat_private.upload_limits
    where singleton and media_release_approved and (accepting_uploads or p_actor=any(pilot_actors)) for share;
    if not found then raise sqlstate 'PT503' using message='chat_media_unavailable'; end if;
end;
$$;

create or replace function sharebox_chat_private.open_box_chat(p_product_id uuid)
returns public.conversations language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
    listing_owner uuid;
    thread public.conversations;
begin
    perform sharebox_chat_private.require_active(actor_id);
    select p.owner_id into listing_owner from public.products p
    where p.id=p_product_id and p.status='PUBLISHED' for share;
    if listing_owner is null then raise sqlstate 'PT404' using message='chat_listing_unavailable'; end if;
    if listing_owner=actor_id then raise sqlstate 'PT403' using message='chat_self_not_allowed'; end if;
    perform sharebox_chat_private.lock_pair(listing_owner,actor_id);
    if not exists (select 1 from auth.users u join public.profiles p on p.id=u.id
         where u.id=listing_owner and u.deleted_at is null and u.email_confirmed_at is not null
         and not coalesce(u.is_anonymous,false) and (u.banned_until is null or u.banned_until<=clock_timestamp())) then
        raise sqlstate 'PT403' using message='chat_owner_unavailable';
    end if;
    if exists (select 1 from public.user_blocks b where
       (b.blocker_id,b.blocked_id) in ((listing_owner,actor_id),(actor_id,listing_owner))) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    insert into public.conversations(product_id,owner_id,requester_id)
    values (p_product_id,listing_owner,actor_id)
    on conflict (product_id,requester_id) do nothing returning * into thread;
    if not found then
        select c.* into thread from public.conversations c
        where c.product_id=p_product_id and c.requester_id=actor_id and c.owner_id=listing_owner;
        if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    end if;
    return thread;
end;
$$;

create or replace function sharebox_chat_private.send_box_chat_text(p_conversation_id uuid,p_message_id uuid,p_content text)
returns public.messages language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
    thread public.conversations;
    sent public.messages;
    content_text text := btrim(p_content,E' \t\r\n');
begin
    if p_message_id is null or content_text is null or char_length(content_text) not between 1 and 2000 then
        raise sqlstate 'PT400' using message='chat_invalid_text';
    end if;
    thread:=sharebox_chat_private.lock_thread(p_conversation_id,actor_id);
    perform sharebox_chat_private.require_active(actor_id);
    select m.* into sent from public.messages m
    where m.id=p_message_id and m.conversation_id=p_conversation_id and m.sender_id=actor_id;
    if found then
        if sent.message_type<>'TEXT' or sent.content is distinct from content_text then
            raise sqlstate 'PT409' using message='chat_message_conflict';
        end if;
        return sent;
    end if;
    perform sharebox_chat_private.guard_write(thread,actor_id);
    if exists (select 1 from sharebox_chat_private.image_batches b where b.message_id=p_message_id) then
        raise sqlstate 'PT409' using message='chat_message_conflict';
    end if;
    insert into public.messages(id,conversation_id,sender_id,message_type,content,created_at)
    values (p_message_id,p_conversation_id,actor_id,'TEXT',content_text,clock_timestamp())
    on conflict (id) do nothing returning * into sent;
    if not found then raise sqlstate 'PT409' using message='chat_message_conflict'; end if;
    return sent;
end;
$$;

create or replace function sharebox_chat_private.read_box_chat(p_conversation_id uuid,p_message_id uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
    seen_at timestamptz;
begin
    perform sharebox_chat_private.require_active(actor_id);
    select m.created_at into seen_at from public.messages m join public.conversations c on c.id=m.conversation_id
    where m.id=p_message_id and c.id=p_conversation_id and actor_id in (c.owner_id,c.requester_id);
    if not found then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    insert into public.conversation_reads as reads(conversation_id,user_id,last_read_at)
    values(p_conversation_id,actor_id,seen_at)
    on conflict (conversation_id,user_id) do update set last_read_at=excluded.last_read_at
    where reads.last_read_at<excluded.last_read_at;
end;
$$;

-- Callers hold the batch row lock. Only an unpublished slot can be reclaimed.
create function sharebox_chat_private.discard_stale_ready(p_message_id uuid)
returns void language sql set search_path = ''
as $$
    update sharebox_chat_private.image_attempts a set state='DISCARDED'
    where a.message_id=p_message_id and a.state='READY'
      and not exists (select 1 from storage.objects o
          where o.bucket_id='box-chat-images-v2' and o.id=a.object_id and o.name=a.object_key
            and o.version is not distinct from a.object_version
            and o.archived_at is null and not o.is_delete_marker
            and o.metadata->>'mimetype'=a.mime_type and o.metadata->>'size'=a.byte_count::text);
$$;

create function sharebox_chat_private.box_chat_image_status(p_conversation_id uuid,p_message_id uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    v_actor uuid := sharebox_chat_private.actor();
    batch sharebox_chat_private.image_batches;
    accepting boolean;
begin
    perform sharebox_chat_private.require_active(v_actor);
    if not exists (select 1 from public.conversations c where c.id=p_conversation_id
                   and v_actor in (c.owner_id,c.requester_id)) then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    select b.* into batch from sharebox_chat_private.image_batches b where b.message_id=p_message_id
        and b.actor_id=v_actor and b.conversation_id=p_conversation_id;
    if not found then
        select u.media_release_approved and (u.accepting_uploads or v_actor=any(u.pilot_actors)) into accepting
        from sharebox_chat_private.upload_limits u where u.singleton;
        return jsonb_build_object('accepting',coalesce(accepting,false));
    end if;
    if batch.state='PUBLISHED' then return jsonb_build_object('published',true); end if;
    if batch.state<>'PENDING' or batch.expires_at<=clock_timestamp() then
        raise sqlstate 'PT410' using message='chat_reservation_expired';
    end if;
    return jsonb_build_object('published',false,'sizes',batch.sizes);
end;
$$;

create function sharebox_chat_private.reserve_box_chat_images(
    p_conversation_id uuid,p_message_id uuid,p_kind text,p_caption text,p_sizes integer[]
)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    v_actor uuid := sharebox_chat_private.actor();
    thread public.conversations;
    batch sharebox_chat_private.image_batches;
    limits sharebox_chat_private.upload_limits;
    caption_text text := nullif(btrim(p_caption,E' \t\r\n'),'');
    pending bigint;
    at_time timestamptz;
begin
    if p_message_id is null or p_kind is null or p_kind not in ('IMAGE','QR','RECEIPT')
       or p_sizes is null or array_ndims(p_sizes) is distinct from 1
       or array_lower(p_sizes,1) is distinct from 1 or cardinality(p_sizes) not between 1 and 3
       or coalesce(char_length(caption_text),0)>2000
       or exists (select 1 from unnest(p_sizes) as size(value) where value is null or value not between 1 and 10485760) then
        raise sqlstate 'PT400' using message='chat_invalid_image';
    end if;
    thread:=sharebox_chat_private.lock_thread(p_conversation_id,v_actor);
    perform sharebox_chat_private.require_active(v_actor);
    if p_kind='QR' and thread.owner_id<>v_actor then raise sqlstate 'PT403' using message='chat_not_allowed'; end if;
    select b.* into batch from sharebox_chat_private.image_batches b where b.message_id=p_message_id for update;
    if found then
        if batch.actor_id<>v_actor or batch.conversation_id<>p_conversation_id or batch.kind<>p_kind
           or batch.caption is distinct from caption_text or batch.sizes is distinct from p_sizes then
            raise sqlstate 'PT409' using message='chat_message_conflict';
        end if;
        if batch.state='PUBLISHED' then return jsonb_build_object('published',true,'ready','[]'::jsonb); end if;
        perform sharebox_chat_private.guard_write(thread,v_actor);
        perform sharebox_chat_private.require_uploads_enabled(v_actor);
        if batch.state<>'PENDING' or batch.expires_at<=clock_timestamp() then
            raise sqlstate 'PT410' using message='chat_reservation_expired';
        end if;
    else
        perform sharebox_chat_private.guard_write(thread,v_actor);
        perform sharebox_chat_private.require_uploads_enabled(v_actor);
        perform pg_advisory_xact_lock(hashtextextended('sharebox-box-quota:'||v_actor::text,0));
        at_time:=clock_timestamp();
        select * into strict limits from sharebox_chat_private.upload_limits where singleton;
        select coalesce(sum(cardinality(b.sizes)),0) into pending from sharebox_chat_private.image_batches b
        where b.actor_id=v_actor and b.state='PENDING' and b.expires_at>at_time;
        if pending+cardinality(p_sizes)>limits.pending_images then
            raise sqlstate 'PT429' using message='chat_upload_quota';
        end if;
        if exists (select 1 from public.messages m where m.id=p_message_id) then
            raise sqlstate 'PT409' using message='chat_message_conflict';
        end if;
        insert into sharebox_chat_private.image_batches
          (message_id,conversation_id,actor_id,kind,caption,sizes,created_at,expires_at)
        values(p_message_id,p_conversation_id,v_actor,p_kind,caption_text,p_sizes,at_time,at_time+interval '30 minutes')
        on conflict (message_id) do nothing returning * into batch;
        if not found then raise sqlstate 'PT409' using message='chat_message_conflict'; end if;
    end if;
    perform sharebox_chat_private.discard_stale_ready(p_message_id);
    return jsonb_build_object('published',false,'ready',coalesce((
        select jsonb_agg(a.position order by a.position) from sharebox_chat_private.image_attempts a
        where a.message_id=batch.message_id and a.state='READY'),'[]'::jsonb));
end;
$$;

create function sharebox_chat_private.claim_box_chat_upload(
    p_actor uuid,p_conversation_id uuid,p_message_id uuid,p_position integer
)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    thread public.conversations;
    batch sharebox_chat_private.image_batches;
    previous sharebox_chat_private.image_attempts;
    attempt_id uuid;
    at_time timestamptz;
    limits sharebox_chat_private.upload_limits;
    attempts bigint;
    charged bigint;
    cost integer;
begin
    thread:=sharebox_chat_private.lock_thread(p_conversation_id,p_actor);
    select b.* into batch from sharebox_chat_private.image_batches b
    where b.message_id=p_message_id and b.actor_id=p_actor and b.conversation_id=p_conversation_id
    for update;
    if not found or p_position is null or p_position<0 or p_position>=cardinality(batch.sizes) then
        raise sqlstate 'PT404' using message='chat_reservation_not_found';
    end if;
    perform sharebox_chat_private.require_active(p_actor);
    if batch.state='PUBLISHED' then return jsonb_build_object('ready',true); end if;
    perform sharebox_chat_private.guard_write(thread,p_actor);
    perform sharebox_chat_private.require_uploads_enabled(p_actor);
    at_time:=clock_timestamp();
    if batch.state<>'PENDING' or batch.expires_at<=at_time then
        raise sqlstate 'PT410' using message='chat_reservation_expired';
    end if;
    perform sharebox_chat_private.discard_stale_ready(p_message_id);
    select a.* into previous from sharebox_chat_private.image_attempts a
    where a.message_id=p_message_id and a.position=p_position and a.state in ('WRITING','READY')
    for update;
    if found then
        if previous.state='READY' then return jsonb_build_object('ready',true); end if;
        if previous.lease_until>at_time then raise sqlstate 'PT409' using message='chat_upload_busy'; end if;
        update sharebox_chat_private.image_attempts set state='DISCARDED' where id=previous.id;
    end if;

    perform pg_advisory_xact_lock(hashtextextended('sharebox-box-quota:'||p_actor::text,0));
    at_time:=clock_timestamp();
    if batch.expires_at<=at_time then raise sqlstate 'PT410' using message='chat_reservation_expired'; end if;
    select * into strict limits from sharebox_chat_private.upload_limits where singleton;
    cost:=batch.sizes[p_position+1]+10485760;
    select count(*),coalesce(sum(a.charged_bytes),0) into attempts,charged
    from sharebox_chat_private.image_attempts a where a.actor_id=p_actor and a.created_at>at_time-interval '24 hours';
    if attempts>=limits.daily_attempts or charged+cost>limits.daily_bytes then
        raise sqlstate 'PT429' using message='chat_upload_quota';
    end if;
    insert into sharebox_chat_private.image_attempts(message_id,actor_id,position,charged_bytes,created_at,lease_until)
    values(p_message_id,p_actor,p_position,cost,at_time,at_time+interval '2 minutes') returning id into attempt_id;
    return jsonb_build_object('id',attempt_id,'size',batch.sizes[p_position+1],'ready',false);
end;
$$;

create function sharebox_chat_private.finish_box_chat_upload(
    p_actor uuid,p_conversation_id uuid,p_message_id uuid,p_attempt uuid,p_mime text,p_bytes integer,p_sha256 text
)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    thread public.conversations;
    batch sharebox_chat_private.image_batches;
    attempt sharebox_chat_private.image_attempts;
    key text := 'normalized/'||p_attempt::text;
    stored storage.objects;
begin
    thread:=sharebox_chat_private.lock_thread(p_conversation_id,p_actor);
    perform sharebox_chat_private.guard_write(thread,p_actor);
    perform sharebox_chat_private.require_uploads_enabled(p_actor);
    select b.* into batch from sharebox_chat_private.image_batches b
    where b.message_id=p_message_id and b.actor_id=p_actor and b.conversation_id=p_conversation_id
    for update;
    if not found or batch.state<>'PENDING' or batch.expires_at<=clock_timestamp() then
        raise sqlstate 'PT410' using message='chat_reservation_expired';
    end if;
    select a.* into attempt from sharebox_chat_private.image_attempts a
    where a.id=p_attempt and a.message_id=p_message_id and a.actor_id=p_actor for update;
    if not found or attempt.state<>'WRITING' or attempt.lease_until<=clock_timestamp() then
        raise sqlstate 'PT409' using message='chat_upload_busy';
    end if;
    if p_bytes is null or p_bytes not between 1 and 10485760 or p_bytes<>batch.sizes[attempt.position+1]
       or p_mime is null or p_mime not in ('image/jpeg','image/png','image/webp')
       or p_sha256 is null or p_sha256 !~ '^[0-9a-f]{64}$' then
        raise sqlstate 'PT400' using message='chat_invalid_image';
    end if;
    select o.* into stored from storage.objects o
    where o.bucket_id='box-chat-images-v2' and o.name=key
      and o.archived_at is null and not o.is_delete_marker
      and o.metadata->>'mimetype'=p_mime
      and o.metadata->>'size'=p_bytes::text;
    if not found then raise sqlstate 'PT400' using message='chat_invalid_image'; end if;
    update sharebox_chat_private.image_attempts
    set state='READY',object_key=key,object_id=stored.id,object_version=stored.version,
        mime_type=p_mime,byte_count=p_bytes,sha256=p_sha256
    where id=p_attempt;
end;
$$;

create function sharebox_chat_private.fail_box_chat_upload(p_actor uuid,p_attempt uuid)
returns void language sql security definer set search_path = ''
as $$
    update sharebox_chat_private.image_attempts set state='DISCARDED'
    where id=p_attempt and actor_id=p_actor and state='WRITING';
$$;

create function sharebox_chat_private.publish_box_chat_images(p_conversation_id uuid,p_message_id uuid)
returns public.messages language plpgsql security definer set search_path = ''
as $$
declare
    v_actor uuid := sharebox_chat_private.actor();
    thread public.conversations;
    batch sharebox_chat_private.image_batches;
    sent public.messages;
    first_key text;
    verified integer;
begin
    thread:=sharebox_chat_private.lock_thread(p_conversation_id,v_actor);
    perform sharebox_chat_private.require_active(v_actor);
    select b.* into batch from sharebox_chat_private.image_batches b
    where b.message_id=p_message_id and b.actor_id=v_actor and b.conversation_id=p_conversation_id for update;
    if not found then raise sqlstate 'PT404' using message='chat_reservation_not_found'; end if;
    if batch.state='PUBLISHED' then
        select m.* into strict sent from public.messages m
        where m.id=p_message_id and m.sender_id=v_actor and m.conversation_id=p_conversation_id;
        return sent;
    end if;
    perform sharebox_chat_private.guard_write(thread,v_actor);
    perform sharebox_chat_private.require_uploads_enabled(v_actor);
    if batch.state<>'PENDING' or batch.expires_at<=clock_timestamp() then
        raise sqlstate 'PT410' using message='chat_reservation_expired';
    end if;
    if batch.kind='QR' and thread.owner_id<>v_actor then
        raise sqlstate 'PT403' using message='chat_not_allowed';
    end if;
    select count(*),min(a.object_key) filter (where a.position=0) into verified,first_key
    from sharebox_chat_private.image_attempts a
    join storage.objects o on o.id=a.object_id and o.version is not distinct from a.object_version
       and o.name=a.object_key and o.bucket_id='box-chat-images-v2'
       and o.archived_at is null and not o.is_delete_marker
       and o.metadata->>'mimetype'=a.mime_type and o.metadata->>'size'=a.byte_count::text
    where a.message_id=p_message_id and a.actor_id=v_actor and a.state='READY'
          and a.position<cardinality(batch.sizes);
    if verified<>cardinality(batch.sizes) or first_key is null then
        raise sqlstate 'PT409' using message='chat_upload_incomplete';
    end if;

    -- attachment_path satisfies the existing non-text check. Its prefix
    -- distinguishes managed objects from legacy chat-attachments keys.
    insert into public.messages(id,conversation_id,sender_id,message_type,content,attachment_path,created_at)
    values(p_message_id,p_conversation_id,v_actor,batch.kind,batch.caption,'box-chat-images-v2/'||first_key,clock_timestamp())
    on conflict (id) do nothing returning * into sent;
    if not found then raise sqlstate 'PT409' using message='chat_message_conflict'; end if;
    insert into public.box_chat_images(message_id,position,mime_type,byte_count,attempt_id)
    select p_message_id,a.position,a.mime_type,a.byte_count,a.id
    from sharebox_chat_private.image_attempts a where a.message_id=p_message_id and a.state='READY';
    update sharebox_chat_private.image_attempts set state='PUBLISHED' where message_id=p_message_id and state='READY';
    update sharebox_chat_private.image_batches set state='PUBLISHED' where message_id=p_message_id;
    return sent;
end;
$$;

create function sharebox_chat_private.box_chat_image_for_read(p_message_id uuid,p_position integer)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    v_actor uuid := sharebox_chat_private.actor();
    image jsonb;
begin
    perform sharebox_chat_private.require_active(v_actor);
    select jsonb_build_object('path',a.object_key,'mime',a.mime_type,'size',a.byte_count,'sha256',a.sha256)
    into image
    from public.box_chat_images i
    join public.messages m on m.id=i.message_id
    join public.conversations c on c.id=m.conversation_id
    join sharebox_chat_private.image_attempts a on a.id=i.attempt_id and a.state='PUBLISHED'
    join storage.objects o on o.id=a.object_id and o.version is not distinct from a.object_version
       and o.name=a.object_key and o.bucket_id='box-chat-images-v2'
       and o.archived_at is null and not o.is_delete_marker
    where i.message_id=p_message_id and i.position=p_position and v_actor in (c.owner_id,c.requester_id);
    if image is null then raise sqlstate 'PT404' using message='chat_image_unavailable'; end if;
    return image;
end;
$$;

create function sharebox_chat_private.box_chat_legacy_for_read(p_message_id uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    v_actor uuid := sharebox_chat_private.actor();
    attachment jsonb;
begin
    perform sharebox_chat_private.require_active(v_actor);
    select jsonb_build_object('path',o.name,'mime',o.metadata->>'mimetype','size',(o.metadata->>'size')::integer)
    into attachment
    from public.messages m
    join public.conversations c on c.id=m.conversation_id
    join storage.objects o on o.bucket_id='chat-attachments' and o.name=m.attachment_path
        and o.archived_at is null and not o.is_delete_marker
    where m.id=p_message_id and v_actor in (c.owner_id,c.requester_id)
      and m.sender_id in (c.owner_id,c.requester_id)
      and split_part(o.name,'/',1)=c.id::text and split_part(o.name,'/',2)=m.sender_id::text
      and case when o.metadata->>'size' ~ '^[0-9]{1,8}$'
               then (o.metadata->>'size')::integer between 1 and 10485760 else false end
      and ((m.message_type in ('IMAGE','QR') and o.metadata->>'mimetype' in
               ('image/jpeg','image/jpg','image/png','image/webp'))
           or (m.message_type='RECEIPT' and o.metadata->>'mimetype'='application/pdf'));
    if attachment is null then raise sqlstate 'PT404' using message='chat_image_unavailable'; end if;
    return attachment;
end;
$$;

-- A finished lease never becomes writable again. Wait an hour after its deadline
-- before collecting objects so timed-out Edge work cannot race a Storage delete.
create function sharebox_chat_private.claim_box_chat_cleanup()
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    at_time timestamptz := clock_timestamp();
    result jsonb;
begin
    with expired as (
        select b.message_id from sharebox_chat_private.image_batches b
        where b.state='PENDING' and b.expires_at<=at_time
        order by b.expires_at limit 100 for update skip locked
    )
    update sharebox_chat_private.image_batches b set state='EXPIRED'
    from expired where b.message_id=expired.message_id;
    with expired as (
        select a.id from sharebox_chat_private.image_attempts a
        join sharebox_chat_private.image_batches b on b.message_id=a.message_id
        where (a.state='WRITING' and a.lease_until<=at_time) or (a.state='READY' and b.state='EXPIRED')
        order by a.lease_until limit 100 for update of a skip locked
    )
    update sharebox_chat_private.image_attempts a set state='DISCARDED'
    from expired where a.id=expired.id;
    with candidates as (
            select a.id from sharebox_chat_private.image_attempts a
            where (a.cleanup_until is null or a.cleanup_until<=at_time)
              and (a.cleanup_retry_at is null or a.cleanup_retry_at<=at_time)
              and a.lease_until<=at_time-interval '1 hour'
              and ((a.state in ('READY','PUBLISHED','DISCARDED') and not a.raw_cleaned)
                   or (a.state='DISCARDED' and not a.final_cleaned and not exists (
                       select 1 from public.box_chat_images i where i.attempt_id=a.id)))
            order by coalesce(a.cleanup_retry_at,a.created_at),a.id limit 20 for update skip locked
        ), claimed as (
            update sharebox_chat_private.image_attempts a
            set cleanup_token=gen_random_uuid(),cleanup_until=at_time+interval '5 minutes',
                cleanup_retry_at=at_time+interval '20 minutes'
            from candidates where a.id=candidates.id
            returning a.id,a.cleanup_token,not a.raw_cleaned as clean_raw,
                a.state='DISCARDED' and not a.final_cleaned and not exists (
                    select 1 from public.box_chat_images i where i.attempt_id=a.id) as clean_final
        )
    select jsonb_agg(to_jsonb(claimed)) into result from claimed;
    return coalesce(result,'[]'::jsonb);
end;
$$;

create function sharebox_chat_private.finish_box_chat_cleanup(
    p_attempt uuid,p_token uuid,p_raw boolean,p_final boolean,p_failed boolean
)
returns boolean language sql security definer set search_path = ''
as $$
    with recorded as (
        update sharebox_chat_private.image_attempts a set
            raw_cleaned=a.raw_cleaned or coalesce(p_raw,false),
            final_cleaned=a.final_cleaned or (coalesce(p_final,false) and a.state='DISCARDED' and
                not exists (select 1 from public.box_chat_images i where i.attempt_id=a.id)),
            cleanup_failures=case when p_failed then least(32,a.cleanup_failures+1) else 0 end,
            cleanup_retry_at=case when p_failed then clock_timestamp()+least(
                interval '6 hours',interval '15 minutes'*power(2::double precision,least(a.cleanup_failures,5))) end,
            cleanup_token=null,cleanup_until=null
        where a.id=p_attempt and a.cleanup_token=p_token and a.cleanup_until>clock_timestamp()
        returning a.id
    )
    select exists (select 1 from recorded);
$$;

create index messages_conversation_created_id_idx on public.messages(conversation_id,created_at desc,id desc);

create or replace function public.open_box_chat(p_product_id uuid)
returns public.conversations language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.open_box_chat(p_product_id); $$;
revoke all on function public.open_box_chat(uuid) from public, anon, authenticated, service_role;

create or replace function public.send_box_chat_text(p_conversation_id uuid,p_message_id uuid,p_content text)
returns public.messages language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.send_box_chat_text(p_conversation_id,p_message_id,p_content); $$;
revoke all on function public.send_box_chat_text(uuid,uuid,text) from public, anon, authenticated, service_role;

create or replace function public.read_box_chat(p_conversation_id uuid,p_message_id uuid)
returns void language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.read_box_chat(p_conversation_id,p_message_id); $$;
revoke all on function public.read_box_chat(uuid,uuid) from public, anon, authenticated, service_role;

create function public.box_chat_rent_offer(p_thread uuid)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.box_chat_rent_offer(p_thread); $$;
revoke all on function public.box_chat_rent_offer(uuid) from public, anon, authenticated, service_role;

create function public.offer_box_chat_rent(p_thread uuid,p_start date,p_end date)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.offer_box_chat_rent(p_thread,p_start,p_end); $$;
revoke all on function public.offer_box_chat_rent(uuid,date,date) from public, anon, authenticated, service_role;

create function public.create_box_chat_rent(p_thread uuid,p_offer uuid)
returns public.transactions language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.create_box_chat_rent(p_thread,p_offer); $$;
revoke all on function public.create_box_chat_rent(uuid,uuid) from public, anon, authenticated, service_role;

create function public.reserve_box_chat_images(p_conversation_id uuid,p_message_id uuid,p_kind text,p_caption text,p_sizes integer[])
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.reserve_box_chat_images(p_conversation_id,p_message_id,p_kind,p_caption,p_sizes); $$;
revoke all on function public.reserve_box_chat_images(uuid,uuid,text,text,integer[]) from public, anon, authenticated, service_role;

create function public.box_chat_image_status(p_conversation_id uuid,p_message_id uuid)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.box_chat_image_status(p_conversation_id,p_message_id); $$;
revoke all on function public.box_chat_image_status(uuid,uuid) from public, anon, authenticated, service_role;

create function public.publish_box_chat_images(p_conversation_id uuid,p_message_id uuid)
returns public.messages language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.publish_box_chat_images(p_conversation_id,p_message_id); $$;
revoke all on function public.publish_box_chat_images(uuid,uuid) from public, anon, authenticated, service_role;

create function public.box_chat_image_for_read(p_message_id uuid,p_position integer)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.box_chat_image_for_read(p_message_id,p_position); $$;
revoke all on function public.box_chat_image_for_read(uuid,integer) from public, anon, authenticated, service_role;

create function public.box_chat_legacy_for_read(p_message_id uuid)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.box_chat_legacy_for_read(p_message_id); $$;
revoke all on function public.box_chat_legacy_for_read(uuid) from public, anon, authenticated, service_role;

create function public.claim_box_chat_upload(p_actor uuid,p_conversation_id uuid,p_message_id uuid,p_position integer)
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.claim_box_chat_upload(p_actor,p_conversation_id,p_message_id,p_position); $$;
revoke all on function public.claim_box_chat_upload(uuid,uuid,uuid,integer) from public, anon, authenticated, service_role;

create function public.finish_box_chat_upload(p_actor uuid,p_conversation_id uuid,p_message_id uuid,p_attempt uuid,p_mime text,p_bytes integer,p_sha256 text)
returns void language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.finish_box_chat_upload(p_actor,p_conversation_id,p_message_id,p_attempt,p_mime,p_bytes,p_sha256); $$;
revoke all on function public.finish_box_chat_upload(uuid,uuid,uuid,uuid,text,integer,text) from public, anon, authenticated, service_role;

create function public.fail_box_chat_upload(p_actor uuid,p_attempt uuid)
returns void language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.fail_box_chat_upload(p_actor,p_attempt); $$;
revoke all on function public.fail_box_chat_upload(uuid,uuid) from public, anon, authenticated, service_role;

create function public.claim_box_chat_cleanup()
returns jsonb language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.claim_box_chat_cleanup(); $$;
revoke all on function public.claim_box_chat_cleanup() from public, anon, authenticated, service_role;

create function public.finish_box_chat_cleanup(
    p_attempt uuid,p_token uuid,p_raw boolean,p_final boolean,p_failed boolean
)
returns boolean language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.finish_box_chat_cleanup(p_attempt,p_token,p_raw,p_final,p_failed); $$;
revoke all on function public.finish_box_chat_cleanup(uuid,uuid,boolean,boolean,boolean) from public, anon, authenticated, service_role;

revoke all on all tables in schema sharebox_chat_private from public, anon, authenticated, service_role;
revoke all on all functions in schema sharebox_chat_private from public, anon, authenticated, service_role;

grant execute on function public.open_box_chat(uuid),sharebox_chat_private.open_box_chat(uuid) to authenticated;
grant execute on function public.send_box_chat_text(uuid,uuid,text),sharebox_chat_private.send_box_chat_text(uuid,uuid,text) to authenticated;
grant execute on function public.read_box_chat(uuid,uuid),sharebox_chat_private.read_box_chat(uuid,uuid) to authenticated;
grant execute on function public.box_chat_rent_offer(uuid),sharebox_chat_private.box_chat_rent_offer(uuid) to authenticated;
grant execute on function public.offer_box_chat_rent(uuid,date,date),sharebox_chat_private.offer_box_chat_rent(uuid,date,date) to authenticated;
grant execute on function public.create_box_chat_rent(uuid,uuid),sharebox_chat_private.create_box_chat_rent(uuid,uuid) to authenticated;
grant execute on function public.reserve_box_chat_images(uuid,uuid,text,text,integer[]),sharebox_chat_private.reserve_box_chat_images(uuid,uuid,text,text,integer[]) to authenticated;
grant execute on function public.box_chat_image_status(uuid,uuid),sharebox_chat_private.box_chat_image_status(uuid,uuid) to authenticated;
grant execute on function public.publish_box_chat_images(uuid,uuid),sharebox_chat_private.publish_box_chat_images(uuid,uuid) to authenticated;
grant execute on function public.box_chat_image_for_read(uuid,integer),sharebox_chat_private.box_chat_image_for_read(uuid,integer) to authenticated;
grant execute on function public.box_chat_legacy_for_read(uuid),sharebox_chat_private.box_chat_legacy_for_read(uuid) to authenticated;
grant execute on function public.claim_box_chat_upload(uuid,uuid,uuid,integer),sharebox_chat_private.claim_box_chat_upload(uuid,uuid,uuid,integer) to service_role;
grant execute on function public.finish_box_chat_upload(uuid,uuid,uuid,uuid,text,integer,text),sharebox_chat_private.finish_box_chat_upload(uuid,uuid,uuid,uuid,text,integer,text) to service_role;
grant execute on function public.fail_box_chat_upload(uuid,uuid),sharebox_chat_private.fail_box_chat_upload(uuid,uuid) to service_role;
grant execute on function public.claim_box_chat_cleanup(),sharebox_chat_private.claim_box_chat_cleanup() to service_role;
grant execute on function public.finish_box_chat_cleanup(uuid,uuid,boolean,boolean,boolean),sharebox_chat_private.finish_box_chat_cleanup(uuid,uuid,boolean,boolean,boolean) to service_role;

do $check$
declare
    role_name text;
    target text;
    proc record;
begin
    foreach role_name in array array['anon','authenticated'] loop
        if has_schema_privilege(role_name,'sharebox_chat_private','CREATE') then
            raise exception 'Unexpected private schema CREATE privilege for %',role_name;
        end if;
        foreach target in array array['sharebox_chat_private.upload_limits',
                                     'sharebox_chat_private.image_batches','sharebox_chat_private.image_attempts',
                                     'sharebox_chat_private.rent_offers','sharebox_chat_private.rental_write_cohort'] loop
            if has_any_column_privilege(role_name,target,'SELECT,INSERT,UPDATE,REFERENCES') or
               has_table_privilege(role_name,target,'DELETE,TRUNCATE,TRIGGER,MAINTAIN') then
                raise exception 'Unexpected private chat table privilege for % on %',role_name,target;
            end if;
        end loop;
        foreach target in array array['public.conversations','public.messages','public.conversation_reads','public.box_chat_images'] loop
            if has_any_column_privilege(role_name,target,'INSERT,UPDATE,REFERENCES') or
               has_table_privilege(role_name,target,'DELETE,TRUNCATE,TRIGGER,MAINTAIN') then
                raise exception 'Unexpected direct chat privilege for % on %',role_name,target;
            end if;
        end loop;
        if has_any_column_privilege(role_name,'public.user_blocks','UPDATE,REFERENCES') or
           has_table_privilege(role_name,'public.user_blocks','TRUNCATE,TRIGGER,MAINTAIN') then
            raise exception 'Unexpected block reassignment or maintenance privilege for %',role_name;
        end if;
        foreach target in array array['public.transactions','public.rental_reservations'] loop
            if has_any_column_privilege(role_name,target,'INSERT,UPDATE') or
                has_table_privilege(role_name,target,'DELETE,TRUNCATE,TRIGGER') then
                raise exception 'Unexpected direct rental writer % on %',role_name,target;
            end if;
        end loop;
    end loop;
    if has_any_column_privilege('service_role','sharebox_chat_private.rental_write_cohort','SELECT,INSERT,UPDATE,REFERENCES')
       or has_table_privilege('service_role','sharebox_chat_private.rental_write_cohort','DELETE,TRUNCATE,TRIGGER,MAINTAIN')
       or has_function_privilege('service_role','sharebox_chat_private.require_rental_write_access()','EXECUTE') then
        raise exception 'Unexpected service-role access to rental write cohort';
    end if;
    for proc in select p.oid,p.proname from pg_proc p
      where p.pronamespace='sharebox_chat_private'::regnamespace or
      (p.pronamespace='public'::regnamespace and p.proname in (
           'open_box_chat','send_box_chat_text','read_box_chat','reserve_box_chat_images',
           'box_chat_rent_offer','offer_box_chat_rent','create_box_chat_rent',
           'publish_box_chat_images','box_chat_image_status','box_chat_image_for_read','box_chat_legacy_for_read','claim_box_chat_upload',
           'finish_box_chat_upload','fail_box_chat_upload','claim_box_chat_cleanup','finish_box_chat_cleanup'))
    loop
      if has_function_privilege('anon',proc.oid,'EXECUTE') then
        raise exception 'Unexpected anonymous execute on %',proc.proname;
      end if;
      if proc.proname not in ('open_box_chat','send_box_chat_text','read_box_chat','reserve_box_chat_images',
                              'box_chat_rent_offer','offer_box_chat_rent','create_box_chat_rent',
                              'publish_box_chat_images','box_chat_image_status','box_chat_image_for_read','box_chat_legacy_for_read')
          and has_function_privilege('authenticated',proc.oid,'EXECUTE') then
        raise exception 'Unexpected client execute on %',proc.proname;
      end if;
    end loop;
end;
$check$;

notify pgrst,'reload schema';
commit;
