-- Manual review only. Requires the existing ShareBox verified-account helper.
begin;

create or replace function public.admin_web_list_users()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
    if not exists (select from public.profiles where id=auth.uid() and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(auth.uid());
    return (select coalesce(jsonb_agg(jsonb_build_object(
        'id',p.id,'display_name',p.display_name,'email',u.email,'phone',s.phone,
        'avatar_url',p.avatar_url,'is_admin',p.is_admin,'created_at',p.created_at
    ) order by p.created_at desc,p.id),'[]'::jsonb)
    from public.profiles p
    left join auth.users u on u.id=p.id and u.deleted_at is null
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
        'can_restore',p.status='HIDDEN' and exists (
            select from public.admin_audit a where a.target_type='PRODUCT' and a.target_id=p.id
            and a.action='ADMIN_WEB_HIDE' and a.details->>'version'=extract(epoch from p.updated_at)::text
            and a.details->>'owner'=p.owner_id::text)
    ) order by p.created_at desc,p.id),'[]'::jsonb)
    from public.products p left join public.profiles o on o.id=p.owner_id
    left join lateral (
        select storage_path from public.product_media where product_id=p.id
        order by is_primary desc nulls last, display_order,id limit 1
    ) m on true);
end;
$$;

-- Require the version seen in the confirmation dialog. Never publish a draft,
-- reverse a soft deletion or restore an owner-hidden or subsequently edited listing.
create or replace function public.admin_web_toggle_product_status(
    p_product_id uuid, p_status text, p_updated_at timestamptz
) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid:=auth.uid();
    listing public.products;
    changed timestamptz;
begin
    if not exists (select from public.profiles where id=actor and is_admin) then
        raise sqlstate 'PT403' using message='admin_required';
    end if;
    perform sharebox_chat_private.require_active(actor);
    if p_status is null or p_status not in ('PUBLISHED','HIDDEN') or p_updated_at is null then
        raise sqlstate 'PT400' using message='invalid_product_action';
    end if;
    select * into listing from public.products where id=p_product_id for no key update;
    if not found then raise sqlstate 'PT404' using message='product_not_found'; end if;
    perform 1 from public.profiles where id=actor and is_admin for share;
    if not found then raise sqlstate 'PT403' using message='admin_required'; end if;
    if listing.updated_at is distinct from p_updated_at
       or (p_status='HIDDEN' and listing.status<>'PUBLISHED')
       or (p_status='PUBLISHED' and (listing.status<>'HIDDEN' or not exists (
          select from public.admin_audit a where a.target_type='PRODUCT' and a.target_id=listing.id
          and a.action='ADMIN_WEB_HIDE' and a.details->>'version'=extract(epoch from listing.updated_at)::text
          and a.details->>'owner'=listing.owner_id::text))) then
        raise sqlstate 'PT409' using message='product_changed';
    end if;
    update public.products set status=p_status, updated_at=clock_timestamp()
        where id=listing.id returning updated_at into strict changed;
    insert into public.admin_audit(admin_id,action,target_type,target_id,details)
        values(actor,case when p_status='HIDDEN' then 'ADMIN_WEB_HIDE' else 'ADMIN_WEB_RESTORE' end,
        'PRODUCT',listing.id,jsonb_build_object('from',listing.status,'to',p_status,
        'owner',listing.owner_id,'version',extract(epoch from changed)::text));
    return jsonb_build_object('id',listing.id,'status',p_status);
end;
$$;

revoke all on function public.admin_web_list_users(), public.admin_web_list_products(),
    public.admin_web_toggle_product_status(uuid,text,timestamptz) from public,anon;
grant execute on function public.admin_web_list_users(), public.admin_web_list_products(),
    public.admin_web_toggle_product_status(uuid,text,timestamptz) to authenticated;
commit;
