alter table public.profiles alter column rating_average type numeric(3,2);
-- Participant-only ratings. Only two recorded returns start the clock.
create function public.box_chat_rating_deadline(p_transaction_id uuid)
returns timestamptz language sql stable security definer set search_path = '' as $$
  select greatest(p.owner_return_at,p.requester_return_at)+interval '48 hours'
  from public.transactions t join sharebox_chat_private.rental_progress p on p.transaction_id=t.id
  where t.id=p_transaction_id and t.status='COMPLETED'
    and auth.uid() in (t.owner_id,t.requester_id)
    and p.owner_return_at is not null and p.requester_return_at is not null
$$;
revoke all on function public.box_chat_rating_deadline(uuid) from public,anon,authenticated;
grant execute on function public.box_chat_rating_deadline(uuid) to authenticated;

alter policy "Users can rate completed transactions" on public.ratings with check (
 reviewer_id=(select auth.uid()) and exists (
 select 1 from public.transactions t where t.id=ratings.transaction_id and t.status='COMPLETED'
 and ((t.owner_id=ratings.reviewee_id and t.requester_id=ratings.reviewer_id)
   or (t.requester_id=ratings.reviewee_id and t.owner_id=ratings.reviewer_id))));
create policy participant_rating_deadline on public.ratings as restrictive for insert to authenticated
with check (statement_timestamp()<public.box_chat_rating_deadline(transaction_id));

create function sharebox_chat_private.recalculate_reviewee() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  -- Serialize concurrent inserts for the same profile before taking the aggregate snapshot.
  perform 1 from public.profiles where id=new.reviewee_id for no key update;
  if not found then raise exception 'missing_reviewee'; end if;
  update public.profiles set (rating_average,rating_count)=
    (select round(avg(score),2),count(*) from public.ratings where reviewee_id=new.reviewee_id)
    where id=new.reviewee_id;
  return new;
end $$;
revoke all on function sharebox_chat_private.recalculate_reviewee() from public,anon,authenticated;
create trigger recalculate_reviewee after insert on public.ratings
for each row execute function sharebox_chat_private.recalculate_reviewee();

-- A public bucket bypasses SELECT policies. Only change an empty bucket.
do $$
begin
 if exists(select from storage.objects where bucket_id='product-media') or exists(select from public.product_media)
 then raise exception 'review_existing_media'; end if;
 update storage.buckets set public=false where id='product-media'
 and file_size_limit=5242880 and allowed_mime_types=array['image/jpeg','image/png','image/webp'];
 if not found then raise exception 'unexpected_bucket'; end if;
end $$;

create function sharebox_chat_private.published_image(path text)
returns boolean language sql stable security definer set search_path='' as $$
 select exists(select from public.product_media m join public.products p on p.id=m.product_id
 where m.storage_path=path and p.status='PUBLISHED')
$$;
revoke all on function sharebox_chat_private.published_image(text) from public;
grant execute on function sharebox_chat_private.published_image(text) to anon,authenticated;
create policy published_product_images on storage.objects for select to anon,authenticated
using (bucket_id='product-media' and sharebox_chat_private.published_image(name));
alter policy product_media_select_owner on storage.objects using (
 bucket_id='product-media' and (storage.foldername(name))[1]=auth.uid()::text);
alter policy product_media_insert_owner on storage.objects with check (
 bucket_id='product-media' and name ~ '^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}[.](jpg|png|webp)$'
 and split_part(name,'/',1)=auth.uid()::text and exists (
 select from public.products p where p.id::text=split_part(name,'/',2)
 and p.owner_id=auth.uid() and p.status<>'DELETED'));
-- Immutable names. Remove references before deleting the binary via Storage API.
drop policy product_media_update_owner on storage.objects;
alter policy product_media_delete_owner on storage.objects using (
 bucket_id='product-media' and (storage.foldername(name))[1]=auth.uid()::text
 and owner_id=auth.uid()::text and not exists(select from public.product_media m where m.storage_path=objects.name));

-- Replace the ordered gallery as one unit. Reject stale edits and foreign paths.
revoke insert,update,delete on public.product_media from public,anon,authenticated;
create function public.sync_product_gallery(p_id uuid,p_previous text[],p_paths text[])
returns void language plpgsql security definer set search_path='' as $$
declare uid uuid:=auth.uid(); path text; old_paths text[];
begin
 perform 1 from public.products where id=p_id and owner_id=uid and status<>'DELETED' for update;
 if not found then raise sqlstate 'PT403' using message='listing_access_denied'; end if;
 select coalesce(array_agg(storage_path order by display_order),'{}') into old_paths
 from public.product_media where product_id=p_id;
 if p_paths is null or cardinality(p_paths)>8 or cardinality(p_paths)<>(select count(distinct x) from unnest(p_paths) x)
 then raise sqlstate 'PT400' using message='invalid_gallery'; end if;
 if old_paths=p_paths then return; end if;
 if old_paths is distinct from p_previous then raise sqlstate 'PT409' using message='stale_gallery'; end if;
 foreach path in array p_paths loop
   perform 1 from storage.objects o where o.bucket_id='product-media' and o.name=path
    and starts_with(path,uid::text||'/'||p_id::text||'/') and o.owner_id=uid::text
    and o.metadata->>'mimetype' in ('image/jpeg','image/png','image/webp')
    and (o.metadata->>'size')::bigint between 1 and 5242880 for share;
   if not found then raise sqlstate 'PT400' using message='invalid_product_image'; end if;
 end loop;
 delete from public.product_media where product_id=p_id and not(storage_path=any(p_paths));
 insert into public.product_media(product_id,storage_path,display_order,is_primary)
 select p_id,x,i-1,i=1 from unnest(p_paths) with ordinality as u(x,i)
 on conflict(storage_path) do update set display_order=excluded.display_order,is_primary=excluded.is_primary;
end $$;
revoke all on function public.sync_product_gallery(uuid,text[],text[]) from public,anon,authenticated;
grant execute on function public.sync_product_gallery(uuid,text[],text[]) to authenticated;
