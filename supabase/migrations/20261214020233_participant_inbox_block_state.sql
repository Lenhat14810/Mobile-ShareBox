-- Keep the original inbox signature for installed clients.
create function sharebox_chat_private.box_chat_inbox_v2()
returns table(id uuid, product_id uuid, owner_id uuid, requester_id uuid, transaction_id uuid,
 last_message_at timestamptz, last_message_preview text, last_read_at timestamptz,
 hidden_in_inbox boolean, blocked_by_me boolean, blocked_by_other boolean)
language sql stable security definer set search_path='' as $$
 select i.*, exists(select from public.user_blocks b
   where b.blocked_id=auth.uid() and b.blocker_id=
     case when i.owner_id=auth.uid() then i.requester_id else i.owner_id end)
 from sharebox_chat_private.box_chat_inbox() i
 where auth.uid() in (i.owner_id,i.requester_id)
$$;
create function public.box_chat_inbox_v2()
returns table(id uuid, product_id uuid, owner_id uuid, requester_id uuid, transaction_id uuid,
 last_message_at timestamptz, last_message_preview text, last_read_at timestamptz,
 hidden_in_inbox boolean, blocked_by_me boolean, blocked_by_other boolean)
language sql stable security invoker set search_path='' as $$
 select * from sharebox_chat_private.box_chat_inbox_v2()
$$;
revoke all on function sharebox_chat_private.box_chat_inbox_v2(), public.box_chat_inbox_v2()
 from public,anon,authenticated;
grant execute on function sharebox_chat_private.box_chat_inbox_v2(), public.box_chat_inbox_v2()
 to authenticated;
