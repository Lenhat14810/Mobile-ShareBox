-- STAGING ONLY: afmsytcsgrqzqtponwxf. Explicit ref check is also required at invocation.
-- Catalog-derived Production schema, with least-privilege Staging access.
-- This baseline preserves existing Box Chat RPC and policy behavior.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';
set local search_path = public, extensions, pg_catalog;

do $target$
begin
    if current_user <> 'postgres'
       or to_regprocedure('public.send_box_chat_text(uuid,uuid,text)') is null then
        raise exception 'Expected ShareBox staging with its Box Chat RPC';
    end if;
end;
$target$;

-- Required for the inclusive active rental exclusion constraint.
create extension if not exists btree_gist with schema public;

create table public.account_deletion_requests (
    "id" uuid default gen_random_uuid() not null,
    "user_id" uuid not null,
    "reason" text,
    "status" text default 'PENDING'::text not null,
    "requested_at" timestamp with time zone default now() not null,
    "processed_at" timestamp with time zone
);

alter table public.account_deletion_requests enable row level security;

revoke all on table public.account_deletion_requests from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.account_deletion_requests to service_role;

create table public.admin_audit (
    "id" uuid default gen_random_uuid() not null,
    "admin_id" uuid not null,
    "action" text not null,
    "target_type" text not null,
    "target_id" uuid,
    "details" jsonb,
    "created_at" timestamp with time zone default now() not null
);

alter table public.admin_audit enable row level security;

revoke all on table public.admin_audit from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.admin_audit to service_role;

create table public.admin_grants (
    "user_id" uuid not null,
    "role" text not null,
    "granted_by" uuid,
    "created_at" timestamp with time zone default now() not null
);

alter table public.admin_grants enable row level security;

revoke all on table public.admin_grants from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.admin_grants to service_role;

create table public.dispute_evidences (
    "id" uuid default gen_random_uuid() not null,
    "dispute_id" uuid not null,
    "submitted_by" uuid not null,
    "storage_path" text not null,
    "description" text,
    "created_at" timestamp with time zone default now() not null
);

alter table public.dispute_evidences enable row level security;

revoke all on table public.dispute_evidences from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.dispute_evidences to service_role;

create table public.disputes (
    "id" uuid default gen_random_uuid() not null,
    "transaction_id" uuid not null,
    "opened_by" uuid not null,
    "reason" text not null,
    "description" text not null,
    "status" text default 'OPEN'::text not null,
    "resolution" text,
    "resolved_by" uuid,
    "resolved_at" timestamp with time zone,
    "created_at" timestamp with time zone default now() not null,
    "updated_at" timestamp with time zone default now() not null
);

alter table public.disputes enable row level security;

revoke all on table public.disputes from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.disputes to service_role;

create table public.payment_confirmations (
    "id" uuid default gen_random_uuid() not null,
    "obligation_id" uuid not null,
    "confirmed_by" uuid not null,
    "confirmed_amount" numeric(12,2) not null,
    "note" text,
    "confirmed_at" timestamp with time zone default now() not null
);

alter table public.payment_confirmations enable row level security;

revoke all on table public.payment_confirmations from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.payment_confirmations to service_role;

create table public.ratings (
    "id" uuid default gen_random_uuid() not null,
    "transaction_id" uuid not null,
    "reviewer_id" uuid not null,
    "reviewee_id" uuid not null,
    "score" integer not null,
    "comment" text,
    "created_at" timestamp with time zone default now() not null
);

alter table public.ratings enable row level security;

revoke all on table public.ratings from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.ratings to service_role;

create table public.rental_reservations (
    "id" uuid default gen_random_uuid() not null,
    "transaction_id" uuid not null,
    "product_id" uuid not null,
    "start_date" date not null,
    "end_date" date not null,
    "status" text default 'ACTIVE'::text not null,
    "created_at" timestamp with time zone default now() not null,
    "released_at" timestamp with time zone
);

alter table public.rental_reservations enable row level security;

revoke all on table public.rental_reservations from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.rental_reservations to service_role;

create table public.user_devices (
    "id" uuid default gen_random_uuid() not null,
    "user_id" uuid not null,
    "fcm_token" text not null,
    "platform" text default 'ANDROID'::text not null,
    "device_name" text,
    "last_seen_at" timestamp with time zone default now() not null,
    "created_at" timestamp with time zone default now() not null
);

alter table public.user_devices enable row level security;

revoke all on table public.user_devices from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.user_devices to service_role;

create table public.user_settings (
    "user_id" uuid not null,
    "notifications_enabled" boolean default true not null,
    "created_at" timestamp with time zone default now() not null,
    "updated_at" timestamp with time zone default now() not null
);

alter table public.user_settings enable row level security;

revoke all on table public.user_settings from PUBLIC, anon, authenticated;

grant select, insert, update, delete on table public.user_settings to service_role;

-- Match Production numeric precision only for exactly representable existing values.
do $precision$
begin
    if exists (select from public.products where daily_rate <> round(daily_rate,2) or daily_rate >= 10000000000
        or deposit_amount <> round(deposit_amount,2) or deposit_amount >= 10000000000)
       or exists (select from public.profiles where rating_average <> round(rating_average,1))
       or exists (select from public.transactions where greatest(abs(daily_rate),abs(rental_fee),abs(deposit_amount)) >= 10000000000
           or daily_rate <> round(daily_rate,2) or rental_fee <> round(rental_fee,2) or deposit_amount <> round(deposit_amount,2))
       or exists (select from public.finance_entries where abs(amount) >= 10000000000 or amount <> round(amount,2))
       or exists (select from public.payment_obligations where abs(amount) >= 10000000000 or amount <> round(amount,2)) then
        raise exception 'Existing staging numeric values require review before applying precision';
    end if;
end;
$precision$;
alter table public.profiles alter column rating_average type numeric(2,1);
alter table public.products
    alter column daily_rate type numeric(12,2),
    alter column deposit_amount type numeric(12,2);
alter table public.transactions
    alter column daily_rate type numeric(12,2),
    alter column rental_fee type numeric(12,2),
    alter column deposit_amount type numeric(12,2);
alter table public.finance_entries alter column amount type numeric(12,2);
alter table public.payment_obligations alter column amount type numeric(12,2);

alter table public.account_deletion_requests add constraint "account_deletion_requests_pkey" PRIMARY KEY (id);

alter table public.account_deletion_requests add constraint "account_deletion_status_check" CHECK ((status = ANY (ARRAY['PENDING'::text, 'PROCESSING'::text, 'COMPLETED'::text, 'REJECTED'::text])));

alter table public.admin_audit add constraint "admin_audit_pkey" PRIMARY KEY (id);

alter table public.admin_grants add constraint "admin_grants_pkey" PRIMARY KEY (user_id);

alter table public.admin_grants add constraint "admin_grants_role_check" CHECK ((role = ANY (ARRAY['ADMIN'::text, 'MODERATOR'::text])));

alter table public.dispute_evidences add constraint "dispute_evidence_path_unique" UNIQUE (storage_path);

alter table public.dispute_evidences add constraint "dispute_evidences_pkey" PRIMARY KEY (id);

alter table public.disputes add constraint "disputes_pkey" PRIMARY KEY (id);

alter table public.disputes add constraint "disputes_status_check" CHECK ((status = ANY (ARRAY['OPEN'::text, 'UNDER_REVIEW'::text, 'RESOLVED'::text, 'REJECTED'::text])));

alter table public.disputes add constraint "disputes_transaction_id_key" UNIQUE (transaction_id);

alter table public.favorites add constraint "favorites_pkey" PRIMARY KEY (user_id, product_id);

alter table public.finance_entries add constraint "finance_entries_direction_check" CHECK ((direction = ANY (ARRAY['IN'::text, 'OUT'::text])));

alter table public.finance_entries add constraint "finance_entries_pkey" PRIMARY KEY (id);

alter table public.finance_entries add constraint "finance_entries_positive_amount" CHECK ((amount > (0)::numeric));

alter table public.finance_entries add constraint "finance_entries_type_check" CHECK ((entry_type = ANY (ARRAY['RENTAL_INCOME'::text, 'RENTAL_EXPENSE'::text, 'DEPOSIT_PAID'::text, 'DEPOSIT_HELD'::text, 'RENTAL_REFUND_RECEIVED'::text, 'RENTAL_REFUND_PAID'::text, 'DEPOSIT_REFUND_RECEIVED'::text, 'DEPOSIT_REFUND_PAID'::text, 'DEPOSIT_DEDUCTION_RECEIVED'::text, 'DEPOSIT_DEDUCTION_PAID'::text, 'ADJUSTMENT'::text])));

alter table public.finance_entries add constraint "finance_entries_unique_user_obligation" UNIQUE (user_id, obligation_id);

alter table public.notifications add constraint "notifications_pkey" PRIMARY KEY (id);

alter table public.notifications add constraint "notifications_type_check" CHECK ((notification_type = ANY (ARRAY['CHAT_MESSAGE'::text, 'RENTAL_REQUEST'::text, 'TRANSACTION_UPDATE'::text, 'PAYMENT_UPDATE'::text, 'HANDOVER'::text, 'RETURN'::text, 'DISPUTE'::text, 'RATING'::text, 'SYSTEM'::text])));

alter table public.payment_confirmations add constraint "confirmations_positive_amount" CHECK ((confirmed_amount > (0)::numeric));

alter table public.payment_confirmations add constraint "payment_confirmations_obligation_id_key" UNIQUE (obligation_id);

alter table public.payment_confirmations add constraint "payment_confirmations_pkey" PRIMARY KEY (id);

alter table public.payment_obligations add constraint "obligations_different_parties" CHECK ((payer_id <> payee_id));

alter table public.payment_obligations add constraint "obligations_idempotency_unique" UNIQUE (transaction_id, idempotency_key);

alter table public.payment_obligations add constraint "obligations_positive_amount" CHECK ((amount > (0)::numeric));

alter table public.payment_obligations add constraint "obligations_status_check" CHECK ((status = ANY (ARRAY['PENDING'::text, 'CONFIRMED'::text, 'HOLD'::text, 'DISPUTED'::text, 'CANCELLED'::text])));

alter table public.payment_obligations add constraint "obligations_type_check" CHECK ((obligation_type = ANY (ARRAY['RENTAL_FEE'::text, 'DEPOSIT'::text, 'RENTAL_REFUND'::text, 'DEPOSIT_REFUND'::text, 'DEPOSIT_DEDUCTION'::text])));

alter table public.payment_obligations add constraint "payment_obligations_pkey" PRIMARY KEY (id);

alter table public.product_media add constraint "product_media_order_check" CHECK ((display_order >= 0));

alter table public.product_media add constraint "product_media_pkey" PRIMARY KEY (id);

alter table public.product_media add constraint "product_media_storage_path_unique" UNIQUE (storage_path);

alter table public.ratings add constraint "ratings_no_self" CHECK ((reviewer_id <> reviewee_id));

alter table public.ratings add constraint "ratings_one_per_reviewer" UNIQUE (transaction_id, reviewer_id);

alter table public.ratings add constraint "ratings_pkey" PRIMARY KEY (id);

alter table public.ratings add constraint "ratings_score_check" CHECK (((score >= 1) AND (score <= 5)));

alter table public.rental_reservations add constraint "rental_reservations_no_overlap" EXCLUDE USING gist (product_id WITH =, daterange(start_date, end_date, '[]'::text) WITH &&) WHERE ((status = 'ACTIVE'::text));

alter table public.rental_reservations add constraint "rental_reservations_pkey" PRIMARY KEY (id);

alter table public.rental_reservations add constraint "rental_reservations_transaction_id_key" UNIQUE (transaction_id);

alter table public.rental_reservations add constraint "reservations_status_check" CHECK ((status = ANY (ARRAY['ACTIVE'::text, 'RELEASED'::text])));

alter table public.rental_reservations add constraint "reservations_valid_dates" CHECK ((end_date > start_date));

alter table public.transactions add constraint "transactions_daily_rate_check" CHECK ((daily_rate > (0)::numeric));

alter table public.transactions add constraint "transactions_deposit_check" CHECK ((deposit_amount >= (0)::numeric));

alter table public.transactions add constraint "transactions_idempotency_unique" UNIQUE (requester_id, idempotency_key);

alter table public.transactions add constraint "transactions_no_self_rental" CHECK ((owner_id <> requester_id));

alter table public.transactions add constraint "transactions_rental_fee_check" CHECK ((rental_fee > (0)::numeric));

alter table public.transactions add constraint "transactions_status_check" CHECK ((status = ANY (ARRAY['PENDING'::text, 'ACCEPTED'::text, 'REJECTED'::text, 'EXPIRED'::text, 'CANCEL_PENDING'::text, 'HOLD'::text, 'DISPUTED'::text, 'IN_PROGRESS'::text, 'OVERDUE'::text, 'COMPLETED'::text, 'CANCELLED'::text])));

alter table public.transactions add constraint "transactions_valid_dates" CHECK ((end_date > start_date));

alter table public.transactions add constraint "transactions_version_check" CHECK ((version > 0));

alter table public.user_devices add constraint "user_devices_fcm_token_key" UNIQUE (fcm_token);

alter table public.user_devices add constraint "user_devices_pkey" PRIMARY KEY (id);

alter table public.user_devices add constraint "user_devices_platform_check" CHECK ((platform = ANY (ARRAY['ANDROID'::text, 'IOS'::text, 'WEB'::text])));

alter table public.user_settings add constraint "user_settings_pkey" PRIMARY KEY (user_id);

alter table public.account_deletion_requests add constraint "account_deletion_requests_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

alter table public.admin_audit add constraint "admin_audit_admin_id_fkey" FOREIGN KEY (admin_id) REFERENCES auth.users(id);

alter table public.admin_grants add constraint "admin_grants_granted_by_fkey" FOREIGN KEY (granted_by) REFERENCES auth.users(id);

alter table public.admin_grants add constraint "admin_grants_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

alter table public.dispute_evidences add constraint "dispute_evidences_dispute_id_fkey" FOREIGN KEY (dispute_id) REFERENCES disputes(id) ON DELETE RESTRICT;

alter table public.dispute_evidences add constraint "dispute_evidences_submitted_by_fkey" FOREIGN KEY (submitted_by) REFERENCES auth.users(id);

alter table public.disputes add constraint "disputes_opened_by_fkey" FOREIGN KEY (opened_by) REFERENCES auth.users(id);

alter table public.disputes add constraint "disputes_resolved_by_fkey" FOREIGN KEY (resolved_by) REFERENCES auth.users(id);

alter table public.disputes add constraint "disputes_transaction_id_fkey" FOREIGN KEY (transaction_id) REFERENCES transactions(id);

alter table public.favorites add constraint "favorites_product_id_fkey" FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE;

alter table public.favorites add constraint "favorites_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

alter table public.finance_entries add constraint "finance_entries_obligation_id_fkey" FOREIGN KEY (obligation_id) REFERENCES payment_obligations(id);

alter table public.finance_entries add constraint "finance_entries_transaction_id_fkey" FOREIGN KEY (transaction_id) REFERENCES transactions(id);

alter table public.finance_entries add constraint "finance_entries_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id);

alter table public.notifications add constraint "notifications_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

alter table public.payment_confirmations add constraint "payment_confirmations_confirmed_by_fkey" FOREIGN KEY (confirmed_by) REFERENCES auth.users(id);

alter table public.payment_confirmations add constraint "payment_confirmations_obligation_id_fkey" FOREIGN KEY (obligation_id) REFERENCES payment_obligations(id);

alter table public.payment_obligations add constraint "payment_obligations_payee_id_fkey" FOREIGN KEY (payee_id) REFERENCES auth.users(id);

alter table public.payment_obligations add constraint "payment_obligations_payer_id_fkey" FOREIGN KEY (payer_id) REFERENCES auth.users(id);

alter table public.payment_obligations add constraint "payment_obligations_transaction_id_fkey" FOREIGN KEY (transaction_id) REFERENCES transactions(id);

alter table public.product_media add constraint "product_media_product_id_fkey" FOREIGN KEY (product_id) REFERENCES products(id);

alter table public.ratings add constraint "ratings_reviewee_id_fkey" FOREIGN KEY (reviewee_id) REFERENCES auth.users(id);

alter table public.ratings add constraint "ratings_reviewer_id_fkey" FOREIGN KEY (reviewer_id) REFERENCES auth.users(id);

alter table public.ratings add constraint "ratings_transaction_id_fkey" FOREIGN KEY (transaction_id) REFERENCES transactions(id);

alter table public.rental_reservations add constraint "rental_reservations_product_id_fkey" FOREIGN KEY (product_id) REFERENCES products(id);

alter table public.rental_reservations add constraint "rental_reservations_transaction_id_fkey" FOREIGN KEY (transaction_id) REFERENCES transactions(id);

alter table public.transactions add constraint "transactions_conversation_id_fkey" FOREIGN KEY (conversation_id) REFERENCES conversations(id);

alter table public.transactions add constraint "transactions_owner_id_fkey" FOREIGN KEY (owner_id) REFERENCES auth.users(id);

alter table public.transactions add constraint "transactions_product_id_fkey" FOREIGN KEY (product_id) REFERENCES products(id);

alter table public.transactions add constraint "transactions_requester_id_fkey" FOREIGN KEY (requester_id) REFERENCES auth.users(id);

alter table public.user_devices add constraint "user_devices_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

alter table public.user_settings add constraint "user_settings_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

CREATE INDEX account_deletion_user_idx ON public.account_deletion_requests USING btree (user_id);

CREATE INDEX admin_audit_admin_created_idx ON public.admin_audit USING btree (admin_id, created_at DESC);

CREATE INDEX conversations_owner_idx ON public.conversations USING btree (owner_id, last_message_at DESC);

CREATE INDEX conversations_requester_idx ON public.conversations USING btree (requester_id, last_message_at DESC);

CREATE INDEX dispute_evidences_dispute_idx ON public.dispute_evidences USING btree (dispute_id);

CREATE INDEX disputes_status_created_idx ON public.disputes USING btree (status, created_at DESC);

CREATE INDEX favorites_product_id_idx ON public.favorites USING btree (product_id);

CREATE INDEX finance_entries_transaction_idx ON public.finance_entries USING btree (transaction_id);

CREATE INDEX finance_entries_user_created_idx ON public.finance_entries USING btree (user_id, created_at DESC);

CREATE INDEX messages_conversation_created_idx ON public.messages USING btree (conversation_id, created_at DESC);

CREATE INDEX notifications_user_created_idx ON public.notifications USING btree (user_id, created_at DESC);

CREATE INDEX payment_obligations_payee_idx ON public.payment_obligations USING btree (payee_id, status);

CREATE INDEX payment_obligations_payer_idx ON public.payment_obligations USING btree (payer_id, status);

CREATE INDEX payment_obligations_transaction_idx ON public.payment_obligations USING btree (transaction_id);

CREATE UNIQUE INDEX product_media_one_primary_per_product ON public.product_media USING btree (product_id) WHERE (is_primary = true);

CREATE INDEX product_media_product_id_idx ON public.product_media USING btree (product_id);

CREATE INDEX products_category_id_idx ON public.products USING btree (category_id);

CREATE INDEX products_owner_id_idx ON public.products USING btree (owner_id);

CREATE INDEX products_region_idx ON public.products USING btree (region);

CREATE INDEX products_status_created_idx ON public.products USING btree (status, created_at DESC);

CREATE INDEX ratings_reviewee_created_idx ON public.ratings USING btree (reviewee_id, created_at DESC);

CREATE INDEX reservations_product_dates_idx ON public.rental_reservations USING btree (product_id, start_date, end_date);

CREATE INDEX transactions_conversation_idx ON public.transactions USING btree (conversation_id);

CREATE INDEX transactions_owner_status_idx ON public.transactions USING btree (owner_id, status, created_at DESC);

CREATE INDEX transactions_product_dates_idx ON public.transactions USING btree (product_id, start_date, end_date);

CREATE INDEX transactions_requester_status_idx ON public.transactions USING btree (requester_id, status, created_at DESC);

CREATE INDEX user_blocks_blocked_id_idx ON public.user_blocks USING btree (blocked_id);

CREATE INDEX user_devices_user_idx ON public.user_devices USING btree (user_id);

-- Preserve the current RPC-only write path for chat and financial data.
-- RLS limits user-facing reads to the parties already identified by Production policy.
-- Admin tables have RLS and no ordinary role grants.
drop policy stage_read on public.categories;
drop policy stage_read on public.finance_entries;
drop policy stage_read on public.product_media;
drop policy stage_read on public.payment_obligations;
drop policy stage_read on public.transactions;
drop policy stage_read on public.favorites;
revoke truncate, references, trigger on public.conversation_reads, public.conversations, public.messages, public.user_blocks from PUBLIC, anon, authenticated;

create policy "Users can view their deletion requests" on public.account_deletion_requests
    as PERMISSIVE for SELECT to authenticated
    using ((user_id = auth.uid()));

create policy "Authenticated users can view active categories" on public.categories
    as PERMISSIVE for SELECT to authenticated
    using ((is_active = true));

create policy "Participants can view dispute evidences" on public.dispute_evidences
    as PERMISSIVE for SELECT to authenticated
    using ((EXISTS ( SELECT 1
   FROM (disputes d
     JOIN transactions t ON ((t.id = d.transaction_id)))
  WHERE ((d.id = dispute_evidences.dispute_id) AND ((t.owner_id = auth.uid()) OR (t.requester_id = auth.uid()))))));

create policy "Transaction participants can view disputes" on public.disputes
    as PERMISSIVE for SELECT to authenticated
    using ((EXISTS ( SELECT 1
   FROM transactions t
  WHERE ((t.id = disputes.transaction_id) AND ((t.owner_id = auth.uid()) OR (t.requester_id = auth.uid()))))));

create policy "Users can add their own favorites" on public.favorites
    as PERMISSIVE for INSERT to authenticated
    with check (((auth.uid() = user_id) AND (EXISTS ( SELECT 1
   FROM products p
  WHERE ((p.id = favorites.product_id) AND (p.status = 'PUBLISHED'::text))))));

create policy "Users can remove their own favorites" on public.favorites
    as PERMISSIVE for DELETE to authenticated
    using ((auth.uid() = user_id));

create policy "Users can view their own favorites" on public.favorites
    as PERMISSIVE for SELECT to authenticated
    using ((auth.uid() = user_id));

create policy "Users can view their own finance entries" on public.finance_entries
    as PERMISSIVE for SELECT to authenticated
    using ((user_id = auth.uid()));

create policy "Users can update their notification read status" on public.notifications
    as PERMISSIVE for UPDATE to authenticated
    using ((user_id = auth.uid()))
    with check ((user_id = auth.uid()));

create policy "Participants can view payment confirmations" on public.payment_confirmations
    as PERMISSIVE for SELECT to authenticated
    using ((EXISTS ( SELECT 1
   FROM payment_obligations o
  WHERE ((o.id = payment_confirmations.obligation_id) AND ((o.payer_id = auth.uid()) OR (o.payee_id = auth.uid()))))));

create policy "Participants can view payment obligations" on public.payment_obligations
    as PERMISSIVE for SELECT to authenticated
    using (((payer_id = auth.uid()) OR (payee_id = auth.uid())));

create policy "Users can view accessible product media" on public.product_media
    as PERMISSIVE for SELECT to authenticated
    using ((EXISTS ( SELECT 1
   FROM products p
  WHERE ((p.id = product_media.product_id) AND ((p.status = 'PUBLISHED'::text) OR (p.owner_id = auth.uid()))))));

create policy "Users can update their own profile" on public.profiles
    as PERMISSIVE for UPDATE to authenticated
    using ((auth.uid() = id))
    with check ((auth.uid() = id));

create policy "Transaction participants can view ratings" on public.ratings
    as PERMISSIVE for SELECT to authenticated
    using (((reviewer_id = auth.uid()) OR (reviewee_id = auth.uid())));

create policy "Participants can view reservations" on public.rental_reservations
    as PERMISSIVE for SELECT to authenticated
    using ((EXISTS ( SELECT 1
   FROM transactions t
  WHERE ((t.id = rental_reservations.transaction_id) AND ((t.owner_id = auth.uid()) OR (t.requester_id = auth.uid()))))));

create policy "Participants can view their transactions" on public.transactions
    as PERMISSIVE for SELECT to authenticated
    using (((owner_id = auth.uid()) OR (requester_id = auth.uid())));

create policy "Users can view their devices" on public.user_devices
    as PERMISSIVE for SELECT to authenticated
    using ((user_id = auth.uid()));

create policy "Users can view their own settings" on public.user_settings
    as PERMISSIVE for SELECT to authenticated
    using ((auth.uid() = user_id));

grant select on public.account_deletion_requests to authenticated;

grant select on public.dispute_evidences to authenticated;

grant select on public.disputes to authenticated;

grant select on public.payment_confirmations to authenticated;

grant select on public.ratings to authenticated;

grant select on public.rental_reservations to authenticated;

grant select on public.user_devices to authenticated;

grant select on public.user_settings to authenticated;

grant insert, delete on public.favorites to authenticated;
grant insert, delete on public.user_blocks to authenticated;
grant update (display_name, avatar_url, bio, region) on public.profiles to authenticated;
-- The client may acknowledge its own notification. It cannot edit its contents.
grant update (is_read) on public.notifications to authenticated;

CREATE OR REPLACE FUNCTION public.handle_new_user()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
BEGIN
    INSERT INTO public.profiles (id, display_name)
    VALUES (
        NEW.id,
        COALESCE(NEW.raw_user_meta_data ->> 'display_name', '')
    );

    INSERT INTO public.user_settings (user_id)
    VALUES (NEW.id);

    RETURN NEW;
END;
$function$;

revoke all on function public.handle_new_user() from public, anon, authenticated, service_role;

CREATE OR REPLACE FUNCTION public.set_updated_at()
 RETURNS trigger
 LANGUAGE plpgsql
AS $function$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$function$;

revoke all on function public.set_updated_at() from public, anon, authenticated, service_role;

CREATE TRIGGER on_auth_user_created AFTER INSERT ON auth.users FOR EACH ROW EXECUTE FUNCTION public.handle_new_user();

CREATE TRIGGER disputes_updated_at BEFORE UPDATE ON public.disputes FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER payment_obligations_updated_at BEFORE UPDATE ON public.payment_obligations FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER products_updated_at BEFORE UPDATE ON public.products FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER profiles_updated_at BEFORE UPDATE ON public.profiles FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER transactions_updated_at BEFORE UPDATE ON public.transactions FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER user_settings_updated_at BEFORE UPDATE ON public.user_settings FOR EACH ROW EXECUTE FUNCTION public.set_updated_at();

-- Fill only missing user-settings rows for existing Staging profiles.
insert into public.user_settings (user_id)
select id from public.profiles
on conflict (user_id) do nothing;

-- Add deterministic Staging reference categories without replacing existing rows.
insert into public.categories (id, name, is_active) values
    ('af000001-135c-4d07-b913-000000000001', 'Máy ảnh', true),
    ('af000001-135c-4d07-b913-000000000002', 'Đồ gia dụng', true),
    ('af000001-135c-4d07-b913-000000000003', 'Thể thao', true),
    ('af000001-135c-4d07-b913-000000000004', 'Dụng cụ', true)
on conflict (name) do nothing;

notify pgrst, 'reload schema';
commit;
