begin;

-- Retain only the identifiers needed for safe retries. Message content is deleted.
create table sharebox_chat_private.deleted_messages (
    message_id uuid primary key,
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    sender_id uuid not null
);
create index box_chat_deleted_messages_conversation_idx
    on sharebox_chat_private.deleted_messages(conversation_id);
alter table sharebox_chat_private.deleted_messages enable row level security;
revoke all on sharebox_chat_private.deleted_messages from public, anon, authenticated, service_role;

create function sharebox_chat_private.prevent_deleted_message_replay()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    -- Serialize with deletion even if a client reuses the UUID in another thread.
    perform pg_advisory_xact_lock(hashtextextended(new.id::text, 76133828));
    if exists (select 1 from sharebox_chat_private.deleted_messages d where d.message_id = new.id) then
        raise sqlstate 'PT409' using message = 'chat_message_conflict';
    end if;
    return new;
end;
$$;
revoke all on function sharebox_chat_private.prevent_deleted_message_replay()
    from public, anon, authenticated, service_role;
create trigger box_chat_prevent_deleted_message_replay
before insert on public.messages for each row
execute function sharebox_chat_private.prevent_deleted_message_replay();

create function sharebox_chat_private.delete_own_box_chat_message(p_conversation_id uuid, p_message_id uuid)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    caller_id uuid := sharebox_chat_private.actor();
    listing_id uuid;
    thread public.conversations;
    target public.messages;
    manifest_count integer;
    removed_images integer;
    latest_at timestamptz;
    latest_preview text;
begin
    perform sharebox_chat_private.require_active(caller_id);
    if current_setting('transaction_isolation') <> 'read committed' then
        raise sqlstate 'PT409' using message = 'chat_isolation_unsupported';
    end if;

    select c.product_id into listing_id from public.conversations c
    where c.id = p_conversation_id and caller_id in (c.owner_id, c.requester_id);
    if not found then raise sqlstate 'PT403' using message = 'chat_not_allowed'; end if;

    -- Use the product-first order shared with rental and dispute writers.
    perform 1 from public.products p where p.id = listing_id for no key update;
    if not found then raise sqlstate 'PT403' using message = 'chat_not_allowed'; end if;
    thread := sharebox_chat_private.lock_thread(p_conversation_id, caller_id);
    perform pg_advisory_xact_lock(hashtextextended(p_message_id::text, 76133828));

    select m.* into target from public.messages m
    where m.id = p_message_id and m.conversation_id = thread.id and m.sender_id = caller_id;
    if not found then
        if exists (select 1 from sharebox_chat_private.deleted_messages d
                   where d.message_id = p_message_id and d.conversation_id = thread.id
                     and d.sender_id = caller_id) then
            return;
        end if;
        raise sqlstate 'PT404' using message = 'chat_message_not_found';
    end if;

    if target.message_type not in ('TEXT', 'IMAGE')
       or (target.message_type = 'TEXT' and target.attachment_path is not null)
       -- Both link directions are checked. Disputes reference a transaction, so
       -- denying every linked transaction also preserves any dispute evidence.
       or thread.transaction_id is not null
       or exists (select 1 from public.transactions t where t.conversation_id = thread.id) then
        raise sqlstate 'PT409' using message = 'chat_delete_protected';
    end if;

    if target.message_type = 'IMAGE' then
        -- Managed images become eligible for the existing Storage cleanup worker.
        -- Legacy files have no managed attempt and cannot use this cleanup path.
        update sharebox_chat_private.image_batches b set state = 'EXPIRED', caption = null
        where b.message_id = target.id and b.actor_id = caller_id and b.conversation_id = thread.id
          and b.state = 'PUBLISHED' and b.kind = 'IMAGE'
          and target.attachment_path like 'box-chat-images-v2/%'
        returning cardinality(b.sizes) into manifest_count;
        if not found then raise sqlstate 'PT409' using message = 'chat_delete_protected'; end if;

        update sharebox_chat_private.image_attempts a set state = 'DISCARDED'
        where a.message_id = target.id and a.actor_id = caller_id and a.state = 'PUBLISHED'
          and exists (select 1 from public.box_chat_images i
                      where i.attempt_id = a.id and i.message_id = target.id);
        if (select count(*) from public.box_chat_images i
            join sharebox_chat_private.image_attempts a on a.id = i.attempt_id
            where i.message_id = target.id and a.message_id = target.id
              and a.actor_id = caller_id and a.state = 'DISCARDED') <> manifest_count then
            raise sqlstate 'PT409' using message = 'chat_delete_protected';
        end if;
        delete from public.box_chat_images i where i.message_id = target.id;
        get diagnostics removed_images = row_count;
        if removed_images <> manifest_count then
            raise sqlstate 'PT409' using message = 'chat_delete_protected';
        end if;
    end if;

    insert into sharebox_chat_private.deleted_messages(message_id, conversation_id, sender_id)
    values (target.id, thread.id, caller_id);
    delete from public.messages m
    where m.id = target.id and m.conversation_id = thread.id and m.sender_id = caller_id;
    if not found then raise sqlstate 'PT404' using message = 'chat_message_not_found'; end if;

    select m.created_at, case m.message_type
        when 'TEXT' then left(m.content, 100)
        when 'IMAGE' then '[Hình ảnh]'
        when 'QR' then '[Mã QR]'
        when 'RECEIPT' then '[Biên nhận]'
        else '[Tin nhắn]'
    end into latest_at, latest_preview
    from public.messages m where m.conversation_id = thread.id
    order by m.created_at desc, m.id desc limit 1;

    update public.conversations c
    set last_message_at = latest_at, last_message_preview = latest_preview
    where c.id = thread.id
      and (c.last_message_at, c.last_message_preview) is distinct from (latest_at, latest_preview);
end;
$$;

create function public.delete_own_box_chat_message(p_conversation_id uuid, p_message_id uuid)
returns void language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.delete_own_box_chat_message(p_conversation_id, p_message_id); $$;

revoke all on function public.delete_own_box_chat_message(uuid, uuid),
    sharebox_chat_private.delete_own_box_chat_message(uuid, uuid)
    from public, anon, authenticated, service_role;
grant execute on function public.delete_own_box_chat_message(uuid, uuid),
    sharebox_chat_private.delete_own_box_chat_message(uuid, uuid) to authenticated;

commit;
