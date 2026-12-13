-- 1. Harden fn_enqueue_notification so it can only execute inside a database trigger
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
    IF pg_trigger_depth() = 0 THEN
        RAISE EXCEPTION 'fn_enqueue_notification can only be invoked from database triggers'
            USING ERRCODE = '42501';
    END IF;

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

-- 2. Revoke direct execution privileges from PUBLIC, anon, and authenticated roles
REVOKE EXECUTE ON FUNCTION public.fn_enqueue_notification(uuid, text, text, text, uuid)
    FROM PUBLIC, anon, authenticated;