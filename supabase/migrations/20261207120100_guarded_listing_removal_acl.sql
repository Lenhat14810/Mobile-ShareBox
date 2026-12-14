-- REVIEW ONLY. Separate from the guarded listing removal migration.
-- Based on the captured ACLs for ShareBox Supabase (eonfzgegfdlppsifiqge).
-- Confirm current ACL provenance, role memberships and service dependencies first.
begin
;

set local lock_timeout = '5s'
;

set local statement_timeout = '30s'
;

-- Match the captured grantor and owner before changing any object ACL.
do $acl_owner$
begin
    if current_user <> 'postgres' or exists (
        select 1
        from pg_catalog.pg_class c
        where c.oid in ('public.products'::regclass, 'public.disputes'::regclass,
                        'public.transactions'::regclass, 'public.rental_reservations'::regclass,
                        'public.payment_obligations'::regclass)
          and c.relowner <> 'postgres'::regrole
    ) then
        raise exception 'Expected postgres to run the ACL draft and own all five tables';
    end if;

    -- REVOKE at table level can remove matching column grants. Stop on drift
    -- so the candidate rollback never needs to guess a prior grant chain.
    if exists (
        with targets(table_id, all_api_roles) as (
            values ('public.products'::regclass, true),
                   ('public.disputes'::regclass, true),
                   ('public.transactions'::regclass, false),
                   ('public.rental_reservations'::regclass, false),
                   ('public.payment_obligations'::regclass, false)
        ), api_roles as (
            select oid, rolname from pg_catalog.pg_roles
            where rolname in ('anon', 'authenticated', 'service_role')
        ), rights(privilege_type) as (
            values ('TRUNCATE'), ('REFERENCES'), ('TRIGGER'), ('MAINTAIN')
        ), expected as (
            select t.table_id, r.oid as grantee, p.privilege_type,
                   'postgres'::regrole::oid as grantor, false as is_grantable
            from targets t cross join api_roles r cross join rights p
            where t.all_api_roles or r.rolname = 'service_role'
        ), actual as (
            select t.table_id, x.grantee, x.privilege_type, x.grantor, x.is_grantable
            from targets t
            join pg_catalog.pg_class c on c.oid = t.table_id
            cross join lateral aclexplode(c.relacl) x
            where x.privilege_type in (select privilege_type from rights)
              and (x.grantee = 0::oid or x.grantee in (select oid from api_roles))
        )
        (select * from expected except select * from actual)
        union all
        (select * from actual except select * from expected)
        union all
        select t.table_id, x.grantee, x.privilege_type, x.grantor, x.is_grantable
        from targets t
        join pg_catalog.pg_attribute a on a.attrelid = t.table_id
        cross join lateral aclexplode(a.attacl) x
        where a.attnum > 0 and not a.attisdropped
          and x.privilege_type = 'REFERENCES'
          and (x.grantee = 0::oid or x.grantee in (select oid from api_roles))
    ) then
        raise exception 'Reviewed direct table or column ACLs differ from the captured baseline';
    end if;
end;
$acl_owner$
;

-- Remove the captured direct grants; leave other roles and data access alone.
revoke truncate, references, trigger, maintain
    on table public.products, public.disputes
    from anon, authenticated, service_role restrict
;

revoke truncate, references, trigger, maintain
    on table public.transactions, public.rental_reservations, public.payment_obligations
    from service_role restrict
;

-- Check effective grants, including immediately inherited rights and PUBLIC.
-- Role-switching paths and their dependencies require separate membership review.
do $acl_remaining$
declare
    v_role text;
    v_table text;
begin
    select r.rolname, c.oid::regclass::text into v_role, v_table
    from pg_catalog.pg_class c
    cross join pg_catalog.pg_roles r
    where c.oid in ('public.products'::regclass, 'public.disputes'::regclass,
                    'public.transactions'::regclass, 'public.rental_reservations'::regclass,
                    'public.payment_obligations'::regclass)
      and r.rolname in ('anon', 'authenticated', 'service_role')
      and (has_table_privilege(r.oid, c.oid, 'TRUNCATE, REFERENCES, TRIGGER, MAINTAIN')
           or has_any_column_privilege(r.oid, c.oid, 'REFERENCES'))
    order by r.rolname, c.oid
    limit 1;

    if found then
        raise exception '% retains an effective reviewed privilege on %', v_role, v_table
            using hint = 'Review PUBLIC, role inheritance, grantors and column ACLs before retrying.';
    end if;
end;
$acl_remaining$
;

-- No GRANT is needed. Existing SELECT, listing writes, dispute submission
-- privileges, and postgres ownership are outside these statements.
commit
;

-- Candidate restoration of captured direct grants, if separately approved.
-- Use postgres as grantor only after matching the pre-change catalog capture.
-- This does not restore role membership, PUBLIC grants, or a changed grant chain.
-- begin;
-- grant truncate, references, trigger, maintain
--     on table public.products, public.disputes
--     to anon, authenticated, service_role;
-- grant truncate, references, trigger, maintain
--     on table public.transactions, public.rental_reservations, public.payment_obligations
--     to service_role;
-- commit;
;
