-- Only the signed-in account can check its own Google password setup requirement.
create function public.google_password_setup_required()
returns boolean
language plpgsql stable security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    needs_setup boolean;
begin
    if actor is null or public.account_session_enabled() is not true then
        raise sqlstate 'PT403' using message = 'session_not_found';
    end if;

    select coalesce(u.encrypted_password, '') = ''
           and exists (select 1 from auth.identities i
                       where i.user_id = u.id and i.provider = 'google')
    into needs_setup
    from auth.users u
    where u.id = actor and u.deleted_at is null
      and (u.banned_until is null or u.banned_until <= statement_timestamp());
    if not found then
        raise sqlstate 'PT403' using message = 'session_not_found';
    end if;
    return needs_setup;
end;
$$;

revoke all on function public.google_password_setup_required() from public, anon, service_role;
grant execute on function public.google_password_setup_required() to authenticated;
