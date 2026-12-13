-- 1. Lock down SECURITY DEFINER trigger functions from PostgREST RPC exposure
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.rls_auto_enable() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.update_conversation_last_message() FROM PUBLIC, anon, authenticated;

-- 2. Pin search_path on set_updated_at()
ALTER FUNCTION public.set_updated_at() SET search_path = '';

-- 3. Add covering indexes for high-traffic queries and foreign keys
CREATE INDEX IF NOT EXISTS messages_conversation_created_idx
  ON public.messages (conversation_id, created_at);

CREATE INDEX IF NOT EXISTS messages_sender_id_idx
  ON public.messages (sender_id);

CREATE INDEX IF NOT EXISTS conversation_reads_user_id_idx
  ON public.conversation_reads (user_id);

CREATE INDEX IF NOT EXISTS conversations_transaction_id_idx
  ON public.conversations (transaction_id)
  WHERE transaction_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS finance_entries_obligation_id_idx
  ON public.finance_entries (obligation_id);

-- 4. Optimize RLS policies by wrapping auth.uid() / auth.jwt() in (select ...)
-- public.profiles
ALTER POLICY "Users can update their own profile" ON public.profiles
  USING ((select auth.uid()) = id)
  WITH CHECK ((select auth.uid()) = id);

-- public.user_settings
ALTER POLICY "Users can view their own settings" ON public.user_settings
  USING ((select auth.uid()) = user_id);

ALTER POLICY "Users can update their own settings" ON public.user_settings
  USING ((select auth.uid()) = user_id)
  WITH CHECK ((select auth.uid()) = user_id);

-- public.user_blocks
ALTER POLICY "Users can view their own blocks" ON public.user_blocks
  USING ((select auth.uid()) = blocker_id);

ALTER POLICY "Users can block others" ON public.user_blocks
  WITH CHECK ((select auth.uid()) = blocker_id);

ALTER POLICY "Users can unblock others" ON public.user_blocks
  USING ((select auth.uid()) = blocker_id);

-- public.user_devices
ALTER POLICY "Users can view their devices" ON public.user_devices
  USING (user_id = (select auth.uid()));

ALTER POLICY "Users can register their devices" ON public.user_devices
  WITH CHECK (user_id = (select auth.uid()));

ALTER POLICY "Users can update their devices" ON public.user_devices
  USING (user_id = (select auth.uid()))
  WITH CHECK (user_id = (select auth.uid()));

ALTER POLICY "Users can remove their devices" ON public.user_devices
  USING (user_id = (select auth.uid()));

-- public.account_deletion_requests
ALTER POLICY "Users can view their deletion requests" ON public.account_deletion_requests
  USING (user_id = (select auth.uid()));

ALTER POLICY "Users can submit deletion requests" ON public.account_deletion_requests
  WITH CHECK (user_id = (select auth.uid()));

-- public.products
ALTER POLICY "Users can view published products or their own" ON public.products
  USING ((status = 'PUBLISHED'::text) OR (owner_id = (select auth.uid())));

ALTER POLICY "Users can create their own products" ON public.products
  WITH CHECK (owner_id = (select auth.uid()));

ALTER POLICY "Owners can update their own products" ON public.products
  USING (owner_id = (select auth.uid()))
  WITH CHECK (owner_id = (select auth.uid()));

-- public.product_media
ALTER POLICY "Users can view accessible product media" ON public.product_media
  USING (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = product_media.product_id
      AND (p.status = 'PUBLISHED'::text OR p.owner_id = (select auth.uid()))
  ));

ALTER POLICY "Owners can add product media" ON public.product_media
  WITH CHECK (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = product_media.product_id AND p.owner_id = (select auth.uid())
  ));

ALTER POLICY "Owners can update product media" ON public.product_media
  USING (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = product_media.product_id AND p.owner_id = (select auth.uid())
  ))
  WITH CHECK (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = product_media.product_id AND p.owner_id = (select auth.uid())
  ));

ALTER POLICY "Owners can delete product media" ON public.product_media
  USING (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = product_media.product_id AND p.owner_id = (select auth.uid())
  ));

-- public.favorites
ALTER POLICY "Users can view their own favorites" ON public.favorites
  USING ((select auth.uid()) = user_id);

ALTER POLICY "Users can add their own favorites" ON public.favorites
  WITH CHECK (((select auth.uid()) = user_id) AND (EXISTS (
    SELECT 1 FROM public.products p
    WHERE p.id = favorites.product_id AND p.status = 'PUBLISHED'::text
  )));

ALTER POLICY "Users can remove their own favorites" ON public.favorites
  USING ((select auth.uid()) = user_id);

-- public.conversations
ALTER POLICY "Participants can view conversations" ON public.conversations
  USING (((select auth.uid()) = owner_id) OR ((select auth.uid()) = requester_id));

ALTER POLICY "Requesters can create conversations" ON public.conversations
  WITH CHECK (
    (requester_id = (select auth.uid()))
    AND (owner_id <> (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.products p
      WHERE p.id = conversations.product_id
        AND p.owner_id = conversations.owner_id
        AND p.status = 'PUBLISHED'::text
    ))
    AND (NOT (EXISTS (
      SELECT 1 FROM public.user_blocks b
      WHERE ((b.blocker_id = (select auth.uid())) AND (b.blocked_id = conversations.owner_id))
         OR ((b.blocker_id = conversations.owner_id) AND (b.blocked_id = (select auth.uid())))
    )))
  );

-- public.messages
ALTER POLICY "Participants can view messages" ON public.messages
  USING (EXISTS (
    SELECT 1 FROM public.conversations c
    WHERE c.id = messages.conversation_id
      AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
  ));

ALTER POLICY "Participants can send messages" ON public.messages
  WITH CHECK (
    (sender_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.conversations c
      WHERE c.id = messages.conversation_id
        AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
    ))
  );

-- public.box_chat_images
ALTER POLICY "box_chat_image_manifest_members" ON public.box_chat_images
  USING (
    (COALESCE(((select auth.jwt()) ->> 'is_anonymous'::text), 'false'::text) <> 'true'::text)
    AND (EXISTS (
      SELECT 1
      FROM public.messages m
      JOIN public.conversations c ON c.id = m.conversation_id
      WHERE m.id = box_chat_images.message_id
        AND (((select auth.uid()) = c.owner_id) OR ((select auth.uid()) = c.requester_id))
    ))
  );

-- public.conversation_reads
ALTER POLICY "Users can view their own read status" ON public.conversation_reads
  USING (
    (user_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.conversations c
      WHERE c.id = conversation_reads.conversation_id
        AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
    ))
  );

ALTER POLICY "Users can create their own read status" ON public.conversation_reads
  WITH CHECK (
    (user_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.conversations c
      WHERE c.id = conversation_reads.conversation_id
        AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
    ))
  );

ALTER POLICY "Users can update their own read status" ON public.conversation_reads
  USING (
    (user_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.conversations c
      WHERE c.id = conversation_reads.conversation_id
        AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
    ))
  )
  WITH CHECK (
    (user_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.conversations c
      WHERE c.id = conversation_reads.conversation_id
        AND ((c.owner_id = (select auth.uid())) OR (c.requester_id = (select auth.uid())))
    ))
  );

-- public.transactions
ALTER POLICY "Participants can view their transactions" ON public.transactions
  USING ((owner_id = (select auth.uid())) OR (requester_id = (select auth.uid())));

-- public.rental_reservations
ALTER POLICY "Participants can view reservations" ON public.rental_reservations
  USING (EXISTS (
    SELECT 1 FROM public.transactions t
    WHERE t.id = rental_reservations.transaction_id
      AND ((t.owner_id = (select auth.uid())) OR (t.requester_id = (select auth.uid())))
  ));

-- public.payment_obligations
ALTER POLICY "Participants can view payment obligations" ON public.payment_obligations
  USING ((payer_id = (select auth.uid())) OR (payee_id = (select auth.uid())));

-- public.payment_confirmations
ALTER POLICY "Participants can view payment confirmations" ON public.payment_confirmations
  USING (EXISTS (
    SELECT 1 FROM public.payment_obligations o
    WHERE o.id = payment_confirmations.obligation_id
      AND ((o.payer_id = (select auth.uid())) OR (o.payee_id = (select auth.uid())))
  ));

-- public.finance_entries
ALTER POLICY "Users can view their own finance entries" ON public.finance_entries
  USING (user_id = (select auth.uid()));

-- public.disputes
ALTER POLICY "Transaction participants can view disputes" ON public.disputes
  USING (EXISTS (
    SELECT 1 FROM public.transactions t
    WHERE t.id = disputes.transaction_id
      AND ((t.owner_id = (select auth.uid())) OR (t.requester_id = (select auth.uid())))
  ));

ALTER POLICY "Transaction participants can open disputes" ON public.disputes
  WITH CHECK (
    (opened_by = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.transactions t
      WHERE t.id = disputes.transaction_id
        AND ((t.owner_id = (select auth.uid())) OR (t.requester_id = (select auth.uid())))
        AND (t.status = ANY (ARRAY['IN_PROGRESS'::text, 'OVERDUE'::text, 'HOLD'::text]))
    ))
  );

-- public.dispute_evidences
ALTER POLICY "Participants can view dispute evidences" ON public.dispute_evidences
  USING (EXISTS (
    SELECT 1
    FROM public.disputes d
    JOIN public.transactions t ON t.id = d.transaction_id
    WHERE d.id = dispute_evidences.dispute_id
      AND ((t.owner_id = (select auth.uid())) OR (t.requester_id = (select auth.uid())))
  ));

ALTER POLICY "Participants can submit dispute evidences" ON public.dispute_evidences
  WITH CHECK (
    (submitted_by = (select auth.uid()))
    AND (EXISTS (
      SELECT 1
      FROM public.disputes d
      JOIN public.transactions t ON t.id = d.transaction_id
      WHERE d.id = dispute_evidences.dispute_id
        AND (d.status = ANY (ARRAY['OPEN'::text, 'UNDER_REVIEW'::text]))
        AND ((t.owner_id = (select auth.uid())) OR (t.requester_id = (select auth.uid())))
    ))
  );

-- public.ratings
ALTER POLICY "Transaction participants can view ratings" ON public.ratings
  USING ((reviewer_id = (select auth.uid())) OR (reviewee_id = (select auth.uid())));

ALTER POLICY "Users can rate completed transactions" ON public.ratings
  WITH CHECK (
    (reviewer_id = (select auth.uid()))
    AND (EXISTS (
      SELECT 1 FROM public.transactions t
      WHERE t.id = ratings.transaction_id
        AND (t.status = 'COMPLETED'::text)
        AND (
          ((t.owner_id = (select auth.uid())) AND (t.requester_id = ratings.reviewee_id))
          OR ((t.requester_id = (select auth.uid())) AND (t.owner_id = ratings.reviewee_id))
        )
    ))
  );

-- public.notifications
ALTER POLICY "Users can view their notifications" ON public.notifications
  USING (user_id = (select auth.uid()));

ALTER POLICY "Users can update their notification read status" ON public.notifications
  USING (user_id = (select auth.uid()))
  WITH CHECK (user_id = (select auth.uid()));