CREATE OR REPLACE FUNCTION public.trg_notify_transaction_event()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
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
        IF OLD.status='CANCEL_PENDING' AND NEW.status='ACCEPTED' THEN
            PERFORM public.fn_enqueue_notification((OLD.terms_snapshot->>'cancel_requested_by')::uuid,
                'Đề nghị hủy bị từ chối', v_product_title, 'TRANSACTION_UPDATE', NEW.id);
            RETURN NEW;
        END IF;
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
                    CASE WHEN NEW.terms_snapshot->>'cancel_requested_by'=NEW.owner_id::text
                         THEN NEW.requester_id ELSE NEW.owner_id END,
                    'Yêu cầu hủy giao dịch', v_product_title, 'TRANSACTION_UPDATE', NEW.id);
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
            WHEN 'HOLD' THEN
                PERFORM public.fn_enqueue_notification(
                    NEW.requester_id, 'Giao dịch tạm giữ',
                    'Tạm dừng tất toán giao dịch "' || v_product_title || '".',
                    'TRANSACTION_UPDATE', NEW.id);
                PERFORM public.fn_enqueue_notification(
                    NEW.owner_id, 'Giao dịch tạm giữ',
                    'Tạm dừng tất toán giao dịch "' || v_product_title || '".',
                    'TRANSACTION_UPDATE', NEW.id);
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
$function$;
revoke execute on function public.trg_notify_transaction_event() from public,anon,authenticated;
