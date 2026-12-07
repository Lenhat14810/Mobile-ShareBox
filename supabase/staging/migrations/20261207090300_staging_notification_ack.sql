-- STAGING ONLY: afmsytcsgrqzqtponwxf.
-- The Android acknowledgement PATCH writes is_read and read_at together.
begin;
do $target$
begin
    if current_user <> 'postgres'
       or to_regprocedure('public.send_box_chat_text(uuid,uuid,text)') is null then
        raise exception 'Expected ShareBox staging with its Box Chat RPC';
    end if;
end;
$target$;

grant update (read_at) on public.notifications to authenticated;
alter policy "Users can update their notification read status" on public.notifications
    with check (user_id = (select auth.uid()) and is_read and read_at is not null);

notify pgrst, 'reload schema';
commit;
