package com.example.shareboxapp.ui.auth;

import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.widget.TextView;
import com.example.shareboxapp.R;

final class ResendCooldown {
    private CountDownTimer timer;
    private boolean busy;

    void bind(TextView button, Bundle memory, int label, String email, Runnable send) {
        String key = "resendUntil" + label;
        if (!email.equals(memory.getString("resendEmail"))) {
            memory.putString("resendEmail", email);
            memory.remove(key);
        }
        long now = SystemClock.elapsedRealtime();
        long until = memory.getLong(key, now + 60000L);
        memory.putLong(key, until);
        start(button, label, Math.min(60000L, until - now));
        button.setOnClickListener(v -> {
            if (busy || timer != null) return;
            memory.putLong(key, SystemClock.elapsedRealtime() + 60000L);
            start(button, label, 60000L);
            send.run();
        });
    }

    private void start(TextView button, int label, long remaining) {
        cancel();
        button.setText(label);
        if (remaining <= 0) {
            update(button, busy);
            return;
        }
        timer = new CountDownTimer(remaining, 1000L) {
            @Override public void onTick(long millis) {
                button.setText(button.getResources().getString(R.string.sb_auth_verify_resend_wait,
                        button.getResources().getString(label), (millis + 999) / 1000));
            }
            @Override public void onFinish() {
                timer = null;
                button.setText(label);
                update(button, busy);
            }
        };
        update(button, busy);
        timer.start();
    }

    void update(TextView button, boolean blocked) {
        busy = blocked;
        button.setEnabled(!busy && timer == null);
        button.setAlpha(button.isEnabled() ? 1f : 0.55f);
    }

    void cancel() {
        if (timer != null) timer.cancel();
        timer = null;
    }
}
