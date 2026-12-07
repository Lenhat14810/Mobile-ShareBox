-- STAGING ONLY: afmsytcsgrqzqtponwxf. Create buckets through the Storage API.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '30s';

do $target$
begin
    if current_user <> 'postgres'
       or to_regprocedure('public.send_box_chat_text(uuid,uuid,text)') is null then
        raise exception 'Expected ShareBox staging with its Box Chat RPC';
    end if;
end;
$target$;

-- The Java client uses public URLs. Only published products accept new public images.
-- A public URL remains readable even if product visibility subsequently changes.
create policy staging_product_image_insert on storage.objects
    for insert to authenticated with check (
        bucket_id = 'product-media'
        and array_length(storage.foldername(name), 1) = 1
        and name ~* '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|jpeg|png|webp)$'
        and owner_id = (select auth.uid())::text
        and exists (
            select 1 from public.products p
            where p.id::text = (storage.foldername(name))[1]
              and p.owner_id = (select auth.uid()) and p.status = 'PUBLISHED'
        )
    );

create policy staging_product_image_list on storage.objects
    for select to authenticated using (
        bucket_id = 'product-media'
        and owner_id = (select auth.uid())::text
        and exists (
            select 1 from public.products p where p.id::text = (storage.foldername(name))[1]
              and p.owner_id = (select auth.uid())
        )
    );

-- A user may discard their own unattached object; attached media require a
-- coordinated backend operation to keep metadata and Storage consistent.
create policy staging_product_image_delete_unattached on storage.objects
    for delete to authenticated using (
        bucket_id = 'product-media'
        and owner_id = (select auth.uid())::text
        and exists (
            select 1 from public.products p where p.id::text = (storage.foldername(name))[1]
              and p.owner_id = (select auth.uid()) and p.status <> 'DELETED'
        )
        and not exists (
            select 1 from public.product_media m where m.storage_path = storage.objects.name
        )
    );

-- Avatar reads by URL are public, while object writes stay in the caller's folder.
create policy staging_avatar_insert on storage.objects
    for insert to authenticated with check (
        bucket_id = 'avatar' and (storage.foldername(name))[1] = (select auth.uid())::text
        and owner_id = (select auth.uid())::text
    );

create policy staging_avatar_list on storage.objects
    for select to authenticated using (
        bucket_id = 'avatar' and (storage.foldername(name))[1] = (select auth.uid())::text
        and owner_id = (select auth.uid())::text
    );

create policy staging_avatar_delete on storage.objects
    for delete to authenticated using (
        bucket_id = 'avatar' and (storage.foldername(name))[1] = (select auth.uid())::text
        and owner_id = (select auth.uid())::text
    );

-- Private chat attachments and evidence are reserved. Text Box Chat and current
-- dispute reads do not require ordinary callers to create or delete files here.
commit;
