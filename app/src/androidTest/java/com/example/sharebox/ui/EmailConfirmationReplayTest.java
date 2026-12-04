package com.example.shareboxapp.ui;

import android.net.Uri;

import androidx.lifecycle.MutableLiveData;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.shareboxapp.MainActivity;
import com.example.shareboxapp.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class EmailConfirmationReplayTest {
    @Rule public final ActivityScenarioRule<MainActivity> activity = new ActivityScenarioRule<>(MainActivity.class);

    @Test public void expiredCallbackDoesNotReplaceConfirmedLogin() throws InterruptedException {
        CountDownLatch restored = new CountDownLatch(1);
        activity.getScenario().onActivity(a -> a.authSession().observe().observe(a, session -> {
            if (!session.busy) restored.countDown();
        }));
        assertTrue("Auth startup did not finish", restored.await(20, TimeUnit.SECONDS));

        activity.getScenario().onActivity(a -> {
            SupabaseSessionViewModel auth = a.authSession();
            MutableLiveData<SupabaseSessionViewModel.State> state =
                    (MutableLiveData<SupabaseSessionViewModel.State>) auth.observe();
            state.setValue(new SupabaseSessionViewModel.State(
                    SupabaseSessionViewModel.Stage.SIGNED_OUT, false, R.string.sb_auth_email_confirmed,
                    false, "verified@example.invalid", null, false));

            Uri staleLink = Uri.parse("com.example.shareboxapp://auth/confirm?error_code=otp_expired");
            assertTrue(auth.openEmailConfirmation(staleLink));
            assertEquals(SupabaseSessionViewModel.Stage.SIGNED_OUT, auth.current().stage);
            assertEquals(R.string.sb_auth_email_confirmed, auth.current().message);
            assertFalse(auth.current().failure);
            assertNull(auth.current().account);
        });
    }
}
