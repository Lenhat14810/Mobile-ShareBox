package com.example.shareboxapp.data.supabase.api;

import java.io.IOException;

/** Structured failure returned by Supabase or recognized by ShareBox. */
public final class ApiFailure extends IOException {
    public final int status;
    public final String code;
    public final int retryAfterSeconds;

    public ApiFailure(int status, String code) {
        this(status, code, 0);
    }

    ApiFailure(int status, String code, int retryAfterSeconds) {
        super(code);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public boolean rateLimited() {
        return status == 429 || "over_email_send_rate_limit".equals(code)
                || "over_request_rate_limit".equals(code);
    }

    public boolean invalidSession() {
        return status == 401 || "refresh_token_not_found".equals(code)
                || "refresh_token_already_used".equals(code) || "session_not_found".equals(code)
                || "bad_jwt".equals(code) || "user_not_found".equals(code) || "user_banned".equals(code);
    }
}
