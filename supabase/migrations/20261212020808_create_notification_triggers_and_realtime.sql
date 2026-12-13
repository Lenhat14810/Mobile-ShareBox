-- Helper function to safely insert a notification if user has notifications enabled
CREATE OR REPLACE FUNCTION public.fn_enqueue_notification(
    p_user_id uuid,
    p_title text,
    p_body text,
    p_notification_type text,
    p_reference_id uuid DEFAULT NULL
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_enabled boolean := true;
BEGIN
    IF p_user_id IS NULL THEN
        RETURN;
    END IF;

    SELECT COALESCE(us.notifications_enabled, true)
    INTO v_enabled
    FROM public.user_settings us
    WHERE us.user_id = p_user_id;

    IF COALESCE(v_enabled, true) THEN
        INSERT INTO public.notifications (
            user_id,
            title,
            body,
            notification_type,
            reference_id
        )
        VALUES (
            p_user_id,
            p_title,
            p_body,
            p_notification_type,
            p_reference_id
        );
    END IF;
END;
$$;

-- 1. Trigger on new chat messages
CREATE OR REPLACE FUNCTION public.trg_notify_new_message()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_owner_id uuid;
    v_requester_id uuid;
    v_recipient_id uuid;
    v_sender_name text;
    v_preview text;
BEGIN
    IF NEW.message_type = 'SYSTEM' THEN
        RETURN NEW;
    END IF;

    SELECT c.owner_id, c.requester_id
    INTO v_owner_id, v_requester_id
    FROM public.conversations c
    WHERE c.id = NEW.conversation_id;

    IF v_owner_id IS NULL OR v_requester_id IS NULL THEN
        RETURN NEW;
    END IF;

    IF NEW.sender_id = v_owner_id THEN
        v_recipient_id := v_requester_id;
    ELSIF NEW.sender_id = v_requester_id THEN
        v_recipient_id := v_owner_id;
    ELSE
        RETURN NEW;
    END IF;

    SELECT COALESCE(NULLIF(TRIM(p.display_name), ''), 'Người dùng ShareBox')
    INTO v_sender_name
    FROM public.profiles p
    WHERE p.id = NEW.sender_id;

    v_preview := CASE NEW.message_type
        WHEN 'IMAGE' THEN 'Đã gửi một hình ảnh'
        WHEN 'QR' THEN 'Đã gửi mã QR thanh toán'
        WHEN 'RECEIPT' THEN 'Đã gửi biên lai thanh toán'
        ELSE LEFT(COALESCE(NULLIF(TRIM(NEW.content), ''), 'Đã gửi một tin nhắn mới'), 120)
    END;

    PERFORM public.fn_enqueue_notification(
        v_recipient_id,
        'Tin nhắn mới từ ' || v_sender_name,
        v_preview,
        'CHAT_MESSAGE',
        NEW.conversation_id
    );

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_messages_notify ON public.messages;
CREATE TRIGGER trg_messages_notify
AFTER INSERT ON public.messages
FOR EACH ROW
EXECUTE FUNCTION public.trg_notify_new_message();

-- 2. Trigger on new rental request or transaction status changes
CREATE OR REPLACE FUNCTION public.trg_notify_transaction_event()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_product_title text;
    v_requester_name text;
    v_owner_name text;
BEGIN
    v_product_title := COALESCE(
        NULLIF(TRIM(NEW.product_snapshot->>'title'), ''),
        (SELECT title FROM public.products WHERE id = NEW.product_id),
        'sản phẩm'
    );

    SELECT COALESCE(NULLIF(TRIM(display_name), ''), 'Người thuê')
    INTO v_requester_name
    FROM public.profiles
    WHERE id = NEW.requester_id;

    SELECT COALESCE(NULLIF(TRIM(display_name), ''), 'Chủ đồ')
    INTO v_owner_name
    FROM public.profiles
    WHERE id = NEW.owner_id;

    IF TG_OP = 'INSERT' THEN
        PERFORM public.fn_enqueue_notification(
            NEW.owner_id,
            'Yêu cầu thuê mới',
            v_requester_name || ' muốn thuê "' || v_product_title || '" (' || NEW.start_date || ' → ' || NEW.end_date || ').',
            'RENTAL_REQUEST',
            NEW.id
        );
        RETURN NEW;
    END IF;

    IF TG_OP = 'UPDATE' AND NEW.status IS DISTINCT FROM OLD.status THEN
        CASE NEW.status
            WHEN 'ACCEPTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê được chấp nhận',
                    v_owner_name || ' đã đồng ý cho bạn thuê "' || v_product_title || '".',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'REJECTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê bị từ chối',
                    v_owner_name || ' đã từ chối yêu cầu thuê "' || v_product_title || '".',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'EXPIRED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Yêu cầu thuê đã hết hạn',
                    'Yêu cầu thuê "' || v_product_title || '" đã quá thời hạn phản hồi.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'IN_PROGRESS' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Đã bàn giao sản phẩm',
                    'Giao dịch thuê "' || v_product_title || '" đã bắt đầu. Chúc bạn trải nghiệm tốt!',
                    'HANDOVER',
                    NEW.id
                );
            WHEN 'OVERDUE' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch quá hạn trả đồ',
                    'Sản phẩm "' || v_product_title || '" đã quá hạn trả. Vui lòng liên hệ chủ đồ sớm.',
                    'RETURN',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Sản phẩm quá hạn trả',
                    v_requester_name || ' chưa hoàn trả "' || v_product_title || '" đúng hạn.',
                    'RETURN',
                    NEW.id
                );
            WHEN 'COMPLETED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Hoàn tất giao dịch thuê',
                    'Giao dịch "' || v_product_title || '" đã hoàn tất. Hãy để lại đánh giá nhé!',
                    'RETURN',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Hoàn tất giao dịch cho thuê',
                    'Giao dịch "' || v_product_title || '" với ' || v_requester_name || ' đã hoàn tất.',
                    'RETURN',
                    NEW.id
                );
            WHEN 'CANCEL_PENDING' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Yêu cầu hủy giao dịch',
                    v_requester_name || ' đã gửi yêu cầu hủy giao dịch "' || v_product_title || '".',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'CANCELLED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch đã bị hủy',
                    'Giao dịch thuê "' || v_product_title || '" đã được hủy.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Giao dịch đã bị hủy',
                    'Giao dịch cho thuê "' || v_product_title || '" đã được hủy.',
                    'TRANSACTION_UPDATE',
                    NEW.id
                );
            WHEN 'DISPUTED' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id,
                    'Giao dịch đang tranh chấp',
                    'Giao dịch "' || v_product_title || '" đã chuyển sang trạng thái tranh chấp.',
                    'DISPUTE',
                    NEW.id
                );
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id,
                    'Giao dịch đang tranh chấp',
                    'Giao dịch "' || v_product_title || '" đã chuyển sang trạng thái tranh chấp.',
                    'DISPUTE',
                    NEW.id
                );
            ELSE
                NULL;
        END CASE;
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_transactions_notify ON public.transactions;
CREATE TRIGGER trg_transactions_notify
AFTER INSERT OR UPDATE OF status ON public.transactions
FOR EACH ROW
EXECUTE FUNCTION public.trg_notify_transaction_event();

-- 3. Trigger on payment confirmations
CREATE OR REPLACE FUNCTION public.trg_notify_payment_confirmed()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_tx_id uuid;
    v_payer_id uuid;
    v_payee_id uuid;
    v_recipient_id uuid;
    v_obligation_type text;
    v_amount numeric;
    v_label text;
BEGIN
    SELECT po.transaction_id, po.payer_id, po.payee_id, po.obligation_type, po.amount
    INTO v_tx_id, v_payer_id, v_payee_id, v_obligation_type, v_amount
    FROM public.payment_obligations po
    WHERE po.id = NEW.obligation_id;

    IF v_tx_id IS NULL THEN
        RETURN NEW;
    END IF;

    IF NEW.confirmed_by = v_payer_id THEN
        v_recipient_id := v_payee_id;
    ELSE
        v_recipient_id := v_payer_id;
    END IF;

    v_label := CASE v_obligation_type
        WHEN 'RENTAL_FEE' THEN 'phí thuê'
        WHEN 'DEPOSIT' THEN 'tiền cọc'
        WHEN 'RENTAL_REFUND' THEN 'hoàn phí thuê'
        WHEN 'DEPOSIT_REFUND' THEN 'hoàn tiền cọc'
        WHEN 'DEPOSIT_DEDUCTION' THEN 'khấu trừ tiền cọc'
        ELSE 'thanh toán'
    END;

    PERFORM public.fn_enqueue_notification(
        v_recipient_id,
        'Cập nhật thanh toán',
        'Khoản ' || v_label || ' (' || TRIM(TO_CHAR(COALESCE(NEW.confirmed_amount, v_amount), '999,999,999')) || 'đ) đã được xác nhận.',
        'PAYMENT_UPDATE',
        v_tx_id
    );

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_payment_confirmations_notify ON public.payment_confirmations;
CREATE TRIGGER trg_payment_confirmations_notify
AFTER INSERT ON public.payment_confirmations
FOR EACH ROW
EXECUTE FUNCTION public.trg_notify_payment_confirmed();

-- 4. Trigger on new ratings
CREATE OR REPLACE FUNCTION public.trg_notify_new_rating()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_reviewer_name text;
BEGIN
    SELECT COALESCE(NULLIF(TRIM(display_name), ''), 'Người dùng')
    INTO v_reviewer_name
    FROM public.profiles
    WHERE id = NEW.reviewer_id;

    PERFORM public.fn_enqueue_notification(
        NEW.reviewee_id,
        'Bạn nhận được đánh giá ' || NEW.score || '★',
        v_reviewer_name || COALESCE(': "' || LEFT(NULLIF(TRIM(NEW.comment), ''), 90) || '"', ' đã đánh giá giao dịch của bạn.'),
        'RATING',
        NEW.transaction_id
    );

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_ratings_notify ON public.ratings;
CREATE TRIGGER trg_ratings_notify
AFTER INSERT ON public.ratings
FOR EACH ROW
EXECUTE FUNCTION public.trg_notify_new_rating();

-- 5. Enable Realtime for notifications table
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
          AND schemaname = 'public'
          AND tablename = 'notifications'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.notifications;
    END IF;
END
$$;