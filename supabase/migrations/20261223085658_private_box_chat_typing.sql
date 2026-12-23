-- Realtime checks this private topic when each participant joins.
create function sharebox_chat_private.may_join_typing()
returns boolean language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    channel text := realtime.topic();
    thread public.conversations;
begin
    if actor is null or channel is null or channel !~ '^sharebox-typing:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then
        return false;
    end if;
    select c.* into thread from public.conversations c
    where c.id = split_part(channel, ':', 2)::uuid and actor in (c.owner_id,c.requester_id);
    if not found then return false; end if;
    perform sharebox_chat_private.guard_write(thread,actor);
    return true;
exception when sqlstate 'PT403' or sqlstate 'PT401' then
    return false;
end;
$$;
revoke all on function sharebox_chat_private.may_join_typing() from public, anon;
grant execute on function sharebox_chat_private.may_join_typing() to authenticated;

create policy sharebox_typing_receive on realtime.messages for select to authenticated
using (extension = 'broadcast' and (select sharebox_chat_private.may_join_typing()));
create policy sharebox_typing_send on realtime.messages for insert to authenticated
with check (extension = 'broadcast' and (select sharebox_chat_private.may_join_typing()));
