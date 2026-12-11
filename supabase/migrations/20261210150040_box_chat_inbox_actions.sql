begin;

create table sharebox_chat_private.inbox_deletions (
    user_id uuid not null references auth.users(id) on delete cascade,
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    deleted_through timestamptz not null,
    primary key (user_id, conversation_id)
);
create index box_chat_inbox_deletions_conversation_idx
    on sharebox_chat_private.inbox_deletions (conversation_id);
alter table sharebox_chat_private.inbox_deletions enable row level security;
revoke all on sharebox_chat_private.inbox_deletions from public, anon, authenticated, service_role;

create function sharebox_chat_private.box_chat_inbox()
returns table (
    id uuid, product_id uuid, owner_id uuid, requester_id uuid, transaction_id uuid,
    last_message_at timestamptz, last_message_preview text, last_read_at timestamptz,
    hidden_in_inbox boolean, blocked_by_me boolean
)
language plpgsql stable security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
begin
    perform sharebox_chat_private.require_active(actor_id);
    return query
    select c.id, c.product_id, c.owner_id, c.requester_id, c.transaction_id,
           c.last_message_at, c.last_message_preview::text, r.last_read_at,
           d.deleted_through is not null
               and (c.last_message_at is null or c.last_message_at <= d.deleted_through),
           exists (select 1 from public.user_blocks b
                   where b.blocker_id = actor_id and b.blocked_id =
                       case when c.owner_id = actor_id then c.requester_id else c.owner_id end)
    from public.conversations c
    left join public.conversation_reads r on r.conversation_id = c.id and r.user_id = actor_id
    left join sharebox_chat_private.inbox_deletions d on d.conversation_id = c.id and d.user_id = actor_id
    where actor_id in (c.owner_id, c.requester_id);
end;
$$;

create function sharebox_chat_private.update_box_chat_inbox(p_conversation_id uuid, p_action text)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    actor_id uuid := sharebox_chat_private.actor();
    thread public.conversations;
    peer_id uuid;
    latest_message_id uuid;
begin
    perform sharebox_chat_private.require_active(actor_id);
    -- The existing block trigger takes the pair lock after the write. Follow its lock order.
    select c.* into thread from public.conversations c
    where c.id = p_conversation_id and actor_id in (c.owner_id, c.requester_id);
    if not found then raise sqlstate 'PT403' using message = 'chat_not_allowed'; end if;
    peer_id := case when thread.owner_id = actor_id then thread.requester_id else thread.owner_id end;

    case p_action
        when 'READ' then
            select m.id into latest_message_id from public.messages m
            where m.conversation_id = p_conversation_id
            order by m.created_at desc, m.id desc limit 1;
            if latest_message_id is not null then
                perform sharebox_chat_private.read_box_chat(p_conversation_id, latest_message_id);
            end if;
        when 'DELETE' then
            thread := sharebox_chat_private.lock_thread(p_conversation_id, actor_id);
            insert into sharebox_chat_private.inbox_deletions as d (user_id, conversation_id, deleted_through)
            values (actor_id, p_conversation_id, greatest(thread.last_message_at, clock_timestamp()))
            on conflict (user_id, conversation_id) do update
            set deleted_through = greatest(d.deleted_through, excluded.deleted_through);
            insert into public.conversation_reads as r (conversation_id, user_id, last_read_at)
            values (p_conversation_id, actor_id, coalesce(thread.last_message_at, 'epoch'::timestamptz))
            on conflict (conversation_id, user_id) do update
            set last_read_at = excluded.last_read_at where r.last_read_at < excluded.last_read_at;
        when 'BLOCK' then
            insert into public.user_blocks (blocker_id, blocked_id) values (actor_id, peer_id)
            on conflict do nothing;
        when 'UNBLOCK' then
            delete from public.user_blocks b where b.blocker_id = actor_id and b.blocked_id = peer_id;
        else
            raise sqlstate 'PT400' using message = 'chat_invalid_inbox_action';
    end case;
end;
$$;

create function public.box_chat_inbox()
returns table (
    id uuid, product_id uuid, owner_id uuid, requester_id uuid, transaction_id uuid,
    last_message_at timestamptz, last_message_preview text, last_read_at timestamptz,
    hidden_in_inbox boolean, blocked_by_me boolean
)
language sql stable security invoker set search_path = ''
as $$ select * from sharebox_chat_private.box_chat_inbox(); $$;

create function public.update_box_chat_inbox(p_conversation_id uuid, p_action text)
returns void language sql security invoker set search_path = ''
as $$ select sharebox_chat_private.update_box_chat_inbox(p_conversation_id, p_action); $$;

revoke all on function public.box_chat_inbox(), sharebox_chat_private.box_chat_inbox(),
    public.update_box_chat_inbox(uuid, text), sharebox_chat_private.update_box_chat_inbox(uuid, text)
    from public, anon, authenticated, service_role;
grant execute on function public.box_chat_inbox(), sharebox_chat_private.box_chat_inbox(),
    public.update_box_chat_inbox(uuid, text), sharebox_chat_private.update_box_chat_inbox(uuid, text)
    to authenticated;

notify pgrst, 'reload schema';
commit;