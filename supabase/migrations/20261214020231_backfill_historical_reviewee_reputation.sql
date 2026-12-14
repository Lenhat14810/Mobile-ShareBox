-- Repair only the specified reviewee. Re-running leaves an accurate profile untouched.
do $$
declare
  target constant uuid := '69884098-8d9e-420b-957f-6dc20139d27b';
  n integer;
  mean numeric;
begin
  perform 1 from public.profiles where id=target for no key update;
  if not found then raise exception 'reviewee_missing'; end if;
  select count(*),round(avg(score),2) into n,mean from public.ratings where reviewee_id=target;
  if n>0 then
    update public.profiles set rating_average=mean,rating_count=n
    where id=target and (rating_average,rating_count) is distinct from (mean,n);
  end if;
end $$;
