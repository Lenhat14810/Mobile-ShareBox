begin;

create schema sharebox_chat_private;
revoke all on schema sharebox_chat_private from public, anon;
grant usage on schema sharebox_chat_private to authenticated;

-- The Data API writes through the RPCs. Existing SELECT RLS still protects history and
-- the Realtime publication. The service role retains its table privileges.
revoke insert, truncate on public.conversations, public.messages from public, anon, authenticated;
revoke insert, update, truncate on public.conversation_reads from public, anon, authenticated;

create function sharebox_chat_private.open_box_chat(p_product_id uuid)
returns public.conversations
language plpgsql
security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    listing_owner uuid;
    thread public.conversations;
begin
    if actor is null or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    select p.owner_id into listing_owner
    from public.products p
    where p.id = p_product_id and p.status = 'PUBLISHED'
    for share;

    if listing_owner is null or listing_owner = actor or exists (
        select 1 from public.user_blocks b
        where (b.blocker_id = actor and b.blocked_id = listing_owner)
           or (b.blocker_id = listing_owner and b.blocked_id = actor)
    ) then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    insert into public.conversations (product_id, owner_id, requester_id)
    values (p_product_id, listing_owner, actor)
    on conflict (product_id, requester_id) do nothing
    returning * into thread;

    if not found then
        select c.* into thread
        from public.conversations c
        where c.product_id = p_product_id
          and c.requester_id = actor
          and c.owner_id = listing_owner;
        if not found then
            raise sqlstate 'PT403' using message = 'chat_not_allowed';
        end if;
    end if;
    return thread;
end;
$$;

create function sharebox_chat_private.send_box_chat_text(p_conversation_id uuid, p_message_id uuid, p_content text)
returns public.messages
language plpgsql
security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    content_text text := btrim(p_content, E' \t\r\n');
    peer uuid;
    sent public.messages;
begin
    if actor is null or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;
    if p_message_id is null or content_text is null or char_length(content_text) not between 1 and 2000 then
        raise sqlstate 'PT400' using message = 'chat_invalid_text';
    end if;

    -- Serialize sends to this thread before taking a server timestamp. The existing
    -- AFTER INSERT trigger then updates the conversation preview in the same transaction.
    select case when c.owner_id = actor then c.requester_id else c.owner_id end
    into peer
    from public.conversations c
    where c.id = p_conversation_id and actor in (c.owner_id, c.requester_id)
    for no key update;

    if not found then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    select m.* into sent from public.messages m
    where m.id = p_message_id and m.conversation_id = p_conversation_id and m.sender_id = actor;
    if found then
        if sent.message_type <> 'TEXT' or sent.content is distinct from content_text then
            raise sqlstate 'PT409' using message = 'chat_message_conflict';
        end if;
        return sent;
    end if;

    if exists (
        select 1 from public.user_blocks b
        where (b.blocker_id = actor and b.blocked_id = peer)
           or (b.blocker_id = peer and b.blocked_id = actor)
    ) then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    insert into public.messages (id, conversation_id, sender_id, message_type, content, created_at)
    values (p_message_id, p_conversation_id, actor, 'TEXT', content_text, clock_timestamp())
    on conflict (id) do nothing
    returning * into sent;

    if not found then
        raise sqlstate 'PT409' using message = 'chat_message_conflict';
    end if;
    return sent;
end;
$$;

create function sharebox_chat_private.read_box_chat(p_conversation_id uuid, p_message_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    seen_at timestamptz;
begin
    if actor is null or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    select m.created_at into seen_at
    from public.messages m
    join public.conversations c on c.id = m.conversation_id
    where m.id = p_message_id and c.id = p_conversation_id and actor in (c.owner_id, c.requester_id);

    if not found then
        raise sqlstate 'PT403' using message = 'chat_not_allowed';
    end if;

    insert into public.conversation_reads as reads (conversation_id, user_id, last_read_at)
    values (p_conversation_id, actor, seen_at)
    on conflict (conversation_id, user_id) do update
        set last_read_at = excluded.last_read_at
        where reads.last_read_at < excluded.last_read_at;
end;
$$;

-- Keep privileged implementations outside the exposed schema. The public entrypoints
-- run as the caller, while each private implementation verifies the caller independently.
create function public.open_box_chat(p_product_id uuid)
returns public.conversations
language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.open_box_chat(p_product_id); $$;

create function public.send_box_chat_text(p_conversation_id uuid, p_message_id uuid, p_content text)
returns public.messages
language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.send_box_chat_text(p_conversation_id, p_message_id, p_content); $$;

create function public.read_box_chat(p_conversation_id uuid, p_message_id uuid)
returns void
language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.read_box_chat(p_conversation_id, p_message_id); $$;

revoke all on function
    public.open_box_chat(uuid), public.send_box_chat_text(uuid, uuid, text), public.read_box_chat(uuid, uuid),
    sharebox_chat_private.open_box_chat(uuid), sharebox_chat_private.send_box_chat_text(uuid, uuid, text),
    sharebox_chat_private.read_box_chat(uuid, uuid)
from public, anon, authenticated, service_role;
grant execute on function
    public.open_box_chat(uuid), public.send_box_chat_text(uuid, uuid, text), public.read_box_chat(uuid, uuid),
    sharebox_chat_private.open_box_chat(uuid), sharebox_chat_private.send_box_chat_text(uuid, uuid, text),
    sharebox_chat_private.read_box_chat(uuid, uuid)
to authenticated;

commit;
