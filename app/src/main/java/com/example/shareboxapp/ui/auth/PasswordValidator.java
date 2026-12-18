package com.example.shareboxapp.ui.auth;

import com.example.shareboxapp.R;

import java.util.regex.Pattern;

/** New passwords only. Keep the ASCII character classes in sync with admin-web/app.js. */
public final class PasswordValidator {
    private static final Pattern UPPER = Pattern.compile("[A-Z]");
    private static final Pattern LOWER = Pattern.compile("[a-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern SPECIAL = Pattern.compile("[!-~&&[^A-Za-z0-9]]");

    private PasswordValidator() {}

    public static int error(String value) {
        if (value.codePointCount(0, value.length()) < 8) return R.string.sb_password_short;
        if (!UPPER.matcher(value).find()) return R.string.sb_password_upper;
        if (!LOWER.matcher(value).find()) return R.string.sb_password_lower;
        if (!DIGIT.matcher(value).find()) return R.string.sb_password_digit;
        if (!SPECIAL.matcher(value).find()) return R.string.sb_password_special;
        return 0;
    }
}
