package com.example.shareboxapp.ui;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.Profile;
import com.example.shareboxapp.data.supabase.SupabaseSessionRepository;
import com.example.shareboxapp.data.supabase.SupabaseSessionRepository.Account;
import com.example.shareboxapp.data.supabase.api.AuthApi.EmailRequestUncertain;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.ProfileApi;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class SupabaseSessionViewModel extends AndroidViewModel {
    private static final int EMAIL_RETRY_SECONDS = 60;
    public enum Stage { SIGNED_OUT, CHECKING, VERIFY_EMAIL, RECOVERY_CODE, RECOVERY_PASSWORD, SETUP_PASSWORD, RETRY, READY }

    public static final class State {
        public final Stage stage;
        public final boolean busy;
        @StringRes public final int message;
        public final boolean failure;
        public final String email;
        public final Account account;
        public final boolean emailRequestCoolingDown;

        State(Stage stage, boolean busy, int message, boolean failure, String email, Account account,
              boolean emailRequestCoolingDown) {
            this.stage = stage;
            this.busy = busy;
            this.message = message;
            this.failure = failure;
            this.email = email;
            this.account = account;
            this.emailRequestCoolingDown = emailRequestCoolingDown;
        }
    }

    private volatile SupabaseSessionRepository repository;
    private final Application appContext;
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reads = Executors.newFixedThreadPool(3);
    private volatile int readScope;
    private int operation;
    private long emailRetryAt;
    private Uri pendingEmailLink;
    private boolean confirmingEmail;
    private String completedEmailCallback;
    private final Runnable emailCooldownFinished = () -> {
        State session = current();
        publish(session.stage, session.busy, session.message, session.failure, session.email, session.account);
    };

    public SupabaseSessionViewModel(Application application) {
        super(application);
        this.appContext = application;
        publish(Stage.CHECKING, true, 0, false, null, null);
        restore();
    }

    private SupabaseSessionRepository repo() {
        SupabaseSessionRepository instance = repository;
        if (instance == null) {
            instance = new SupabaseSessionRepository(appContext);
            repository = instance;
        }
        return instance;
    }

    public LiveData<State> observe() { return state; }
    public boolean isAdmin() {
        State s = current();
        return s.stage == Stage.READY && s.account != null && s.account.profile.isAdmin;
    }

    public State current() { return state.getValue(); }

    public static int loadError(Exception error) {
        if (error instanceof java.io.InterruptedIOException) return R.string.sb_timeout_retry;
        if (error instanceof ApiFailure) {
            int status = ((ApiFailure) error).status;
            if (status == 429) return R.string.sb_limit_retry;
            if (status == 403) return R.string.sb_access_retry;
            if (status >= 500) return R.string.sb_server_retry;
        }
        return R.string.sb_live_retry;
    }

    // Only idempotent reads use this pool. Token rotation and writes stay serialized.
    public <T> void loadRead(String uid, SupabaseSessionRepository.AuthenticatedWork<T> work, Completion<T> done) {
        State session = current();
        if (session.stage != Stage.READY || session.account == null || !session.account.id.equals(uid)) {
            done.complete(null, new ApiFailure(401, "session_not_found"));
            return;
        }
        int scope = readScope;
        reads.execute(() -> {
            if (scope != readScope) return;
            T value = null;
            Exception failure = null;
            try {
                String token = readToken(scope, null);
                try {
                    value = work.run(token);
                } catch (ApiFailure rejected) {
                    if (rejected.status != 401) throw rejected;
                    value = work.run(readToken(scope, token));
                }
            } catch (Exception e) {
                failure = e;
            }
            T result = value;
            Exception error = failure;
            main.post(() -> {
                if (scope != readScope || current().account == null || !uid.equals(current().account.id)) return;
                if (error instanceof ApiFailure && ((ApiFailure) error).invalidSession()) signOut();
                else done.complete(result, error);
            });
        });
    }

    private String readToken(int scope, String rejected) throws Exception {
        try {
            return worker.submit(() -> {
                if (scope != readScope) throw new ApiFailure(401, "session_not_found");
                return repo().readAuthorization(rejected);
            }).get();
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    public <T> void loadData(String uid, SupabaseSessionRepository.AuthenticatedWork<T> work, Completion<T> done) {
        State current = current();
        if (current.account == null || !current.account.id.equals(uid)) return;
        worker.execute(() -> {
            T value = null;
            Exception failure = null;
            try {
                value = repo().authenticated(work);
            } catch (Exception error) {
                failure = error;
            }
            T result = value;
            Exception error = failure;
            main.post(() -> {
                State latest = current();
                if (latest.account == null || !latest.account.id.equals(uid)) return;
                if (error instanceof ApiFailure && ((ApiFailure) error).invalidSession()) signOut();
                else done.complete(result, error);
            });
        });
    }

    public void authenticate(String email, String name, String password, boolean registration) {
        if (current().busy || current().stage != Stage.SIGNED_OUT) return;
        if (!registration) {
            signIn(email, password);
            return;
        }

        if (emailRequestCoolingDown()) return;
        publish(Stage.SIGNED_OUT, true, 0, false, email, null);
        run(() -> {
            repo().register(email, name, password);
            return null;
        }, (ignored, error) -> {
            if (error != null && !(error instanceof EmailRequestUncertain)) {
                boolean limited = rateLimited(error);
                if (limited) delayNextEmailRequest(error);
                publish(Stage.SIGNED_OUT, false,
                        limited ? R.string.sb_auth_signup_rate_limited : errorMessage(error), true, email, null);
                return;
            }
            delayNextEmailRequest(error);
            int message = error == null ? R.string.sb_auth_verification_sent : R.string.sb_auth_signup_uncertain;
            publish(Stage.VERIFY_EMAIL, false, message, false, email, null);
        });
    }

    public void leaveEmailWaiting() {
        State session = current();
        if (session.stage != Stage.VERIFY_EMAIL || session.busy) return;
        publish(Stage.SIGNED_OUT, true, 0, false, session.email, null);
        run(() -> {
            repo().dismissEmailWaiting();
            return null;
        }, (ignored, error) -> publish(Stage.SIGNED_OUT, false,
                error == null ? 0 : errorMessage(error), error != null, session.email, null));
    }

    public void checkEmailVerification() {
        State session = current();
        if (session.stage != Stage.VERIFY_EMAIL || session.busy) return;
        publish(Stage.VERIFY_EMAIL, true, session.message, session.failure, session.email, null);
        run(() -> repo().checkEmailConfirmation(), (verifiedEmail, error) -> {
            if (verifiedEmail != null) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_email_confirmed, false, verifiedEmail, null);
            } else {
                publish(Stage.VERIFY_EMAIL, false, session.message, session.failure, session.email, null);
            }
        });
    }

    public void resendEmailVerification() {
        State session = current();
        if (session.stage != Stage.VERIFY_EMAIL || session.busy || emailRequestCoolingDown()) return;
        publish(Stage.VERIFY_EMAIL, true, 0, false, session.email, null);
        run(() -> {
            repo().resendEmailConfirmation();
            return null;
        }, (ignored, error) -> {
            delayNextEmailRequest(error);
            int message = error == null ? R.string.sb_auth_verification_resent : errorMessage(error);
            publish(Stage.VERIFY_EMAIL, false, message, error != null, session.email, null);
            if (error == null) checkEmailVerification();
        });
    }

    private void restoreEmailWaiting(String email) {
        run(() -> repo().pendingEmailWaiting(), (pending, error) -> {
            if (pending == null) {
                publish(Stage.SIGNED_OUT, false, 0, false, email, null);
                return;
            }
            scheduleEmailRetry(pending.resendDelayMillis);
            publish(Stage.VERIFY_EMAIL, false, R.string.sb_auth_waiting_for_verification, false, pending.email, null);
            checkEmailVerification();
        });
    }

    public boolean openEmailConfirmation(Uri link) {
        if (link == null || !link.isHierarchical() || !SupabaseSessionRepository.EMAIL_CONFIRM_CALLBACK
                .equals(link.buildUpon().clearQuery().fragment(null).build().toString())) return false;
        String code = link.getQueryParameter("code");
        String ticket = link.getQueryParameter("ticket");
        boolean failed = link.getQueryParameter("error_code") != null;
        boolean resumeLogin = "login".equals(link.getQueryParameter("resume"));
        boolean hasCode = link.getQueryParameters("code").size() == 1 && code != null
                && code.matches("[A-Za-z0-9_-]{1,256}");
        boolean hasTicket = link.getQueryParameters("ticket").size() == 1 && ticket != null
                && ticket.matches("[0-9]{10}\\.[a-f0-9]{32}\\.[a-f0-9]{64}");
        if (hasCode && hasTicket || !failed && !resumeLogin && !hasCode && !hasTicket) return false;

        State session = current();
        String callback = hasTicket ? ticket : code;
        boolean verifiedLogin = session.stage == Stage.SIGNED_OUT && session.message == R.string.sb_auth_email_confirmed;
        if (session.stage == Stage.READY || session.stage == Stage.SETUP_PASSWORD || verifiedLogin || confirmingEmail
                || (callback != null && callback.equals(completedEmailCallback))) {
            return true;
        }
        if (session.busy) {
            pendingEmailLink = link;
            return true;
        }
        boolean waiting = session.stage == Stage.VERIFY_EMAIL;
        if (failed || !hasCode && !hasTicket) {
            if (waiting) {
                if (failed) publish(Stage.VERIFY_EMAIL, false, R.string.sb_auth_confirmation_link_rejected, true, session.email, null);
                checkEmailVerification();
            } else {
                int message = failed ? R.string.sb_auth_confirmation_link_rejected : 0;
                publish(Stage.SIGNED_OUT, false, message, failed, session.email, null);
            }
            return true;
        }

        confirmingEmail = true;
        Stage checking = waiting ? Stage.VERIFY_EMAIL : Stage.CHECKING;
        publish(checking, true, 0, false, session.email, null);
        run(() -> {
            SupabaseSessionRepository r = repo();
            if (hasCode) return r.confirmEmail(code);
            if (waiting) return r.checkEmailConfirmation();
            return r.verifyEmailTicket(ticket) ? "" : null;
        }, (email, error) -> {
            confirmingEmail = false;
            if (error == null && email != null) {
                completedEmailCallback = callback;
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_email_confirmed, false,
                        email.isEmpty() ? session.email : email, null);
            } else {
                publish(waiting ? Stage.VERIFY_EMAIL : Stage.SIGNED_OUT, false,
                        R.string.sb_auth_confirmation_not_checked, true, session.email, null);
                if (waiting && hasCode) checkEmailVerification();
            }
        });
        return true;
    }

    private void signIn(String email, String password) {
        publish(Stage.SIGNED_OUT, true, 0, false, email, null);
        run(() -> {
            repo().signIn(email, password);
            return null;
        }, (ignored, error) -> {
            if (error != null) {
                publish(Stage.SIGNED_OUT, false, errorMessage(error), true, email, null);
            } else {
                publish(Stage.CHECKING, true, 0, false, email, null);
                restore();
            }
        });
    }

    public void signInWithGoogleIdToken(String idToken, String rawNonce) {
        State session = current();
        if (session.busy || session.stage != Stage.SIGNED_OUT) return;

        googleSigningIn = true;
        publish(Stage.SIGNED_OUT, true, 0, false, session.email, null);
        run(() -> {
            repo().signInWithGoogleIdToken(idToken, rawNonce);
            return null;
        }, (ignored, error) -> {
            if (error != null) {
                publish(Stage.SIGNED_OUT, false, googleSignInError(error), true, session.email, null);
            } else {
                publish(Stage.CHECKING, true, 0, false, session.email, null);
                restore();
            }
        });
    }

    @StringRes private static int googleSignInError(Exception error) {
        if (error instanceof ApiFailure) {
            ApiFailure failure = (ApiFailure) error;
            if (failure.rateLimited()) return R.string.sb_auth_rate_limited;
            switch (failure.code) {
                case "provider_disabled": return R.string.sb_auth_google_provider_disabled;
                case "signup_disabled": return R.string.sb_auth_google_signup_disabled;
                case "google_session_missing": return R.string.sb_auth_google_session_missing;
                case "user_banned":
                case "email_not_confirmed":
                case "supabase_not_configured":
                    return errorMessage(error);
                default:
                    if (failure.status == 400 || failure.status == 401 || failure.status == 422) {
                        return R.string.sb_auth_google_token_rejected;
                    }
            }
        }
        return errorMessage(error);
    }

    public void requestPasswordReset(String email) {
        State session = current();
        Stage origin = session.stage;
        if (session.busy || (origin != Stage.SIGNED_OUT && origin != Stage.RECOVERY_CODE)) return;
        String address = origin == Stage.RECOVERY_CODE ? session.email : email;
        publish(origin, true, 0, false, address, null);
        run(() -> {
            repo().requestPasswordReset(address);
            return null;
        }, (ignored, error) -> {
            if (error != null) {
                publish(origin, false, errorMessage(error), true, address, null);
            } else {
                int message = origin == Stage.RECOVERY_CODE ? R.string.sb_auth_recovery_code_resent : 0;
                publish(Stage.RECOVERY_CODE, false, message, false, address, null);
            }
        });
    }

    public void verifyPasswordResetCode(String code) {
        State session = current();
        if (session.busy || session.stage != Stage.RECOVERY_CODE) return;
        publish(Stage.RECOVERY_CODE, true, 0, false, session.email, null);
        run(() -> {
            repo().verifyPasswordResetCode(session.email, code);
            return null;
        }, (ignored, error) -> {
            if (error == null) {
                publish(Stage.RECOVERY_PASSWORD, false, 0, false, session.email, null);
            } else {
                publish(Stage.RECOVERY_CODE, false, errorMessage(error), true, session.email, null);
            }
        });
    }

    public void completePasswordReset(String newPassword) {
        State session = current();
        if (session.busy || session.stage != Stage.RECOVERY_PASSWORD) return;
        publish(Stage.RECOVERY_PASSWORD, true, 0, false, session.email, null);
        run(() -> {
            repo().completePasswordReset(newPassword);
            return null;
        }, (ignored, error) -> {
            if (error == null) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_recovery_complete, false, session.email, null);
            } else if (error instanceof ApiFailure && ((ApiFailure) error).invalidSession()) {
                publish(Stage.RECOVERY_CODE, false, R.string.sb_auth_recovery_expired, true, session.email, null);
            } else {
                publish(Stage.RECOVERY_PASSWORD, false, errorMessage(error), true, session.email, null);
            }
        });
    }

    public void cancelPasswordReset() {
        State session = current();
        if (session.busy || (session.stage != Stage.RECOVERY_CODE && session.stage != Stage.RECOVERY_PASSWORD)) return;
        SupabaseSessionRepository currentRepo = repository;
        if (currentRepo != null) worker.execute(currentRepo::clearPasswordReset);
        publish(Stage.SIGNED_OUT, false, 0, false, session.email, null);
    }

    public void retry() {
        if (current().busy || current().stage != Stage.RETRY) return;
        publish(Stage.RETRY, true, 0, false, current().email, null);
        restore();
    }

    private void restore() {
        String email = current().email;
        run(() -> {
            SupabaseSessionRepository r = repo();
            try {
                return r.restoreForEntry();
            } catch (ApiFailure error) {
                if (error.invalidSession() || "email_not_confirmed".equals(error.code)) r.clearSession();
                throw error;
            }
        }, (entry, error) -> {
            if (error instanceof ApiFailure && ((ApiFailure) error).invalidSession()) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_session_expired, true, email, null);
            } else if (error instanceof ApiFailure && "email_not_confirmed".equals(((ApiFailure) error).code)) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_still_unverified, true, email, null);
            } else if (error != null) {
                publish(Stage.RETRY, false, errorMessage(error), true, email, null);
            } else if (entry == null) {
                restoreEmailWaiting(email);
            } else if (entry.setupRequired) {
                boolean unconfirmed = current().stage == Stage.SETUP_PASSWORD;
                publish(Stage.SETUP_PASSWORD, false, unconfirmed ? R.string.sb_google_setup_error : 0,
                        unconfirmed, entry.account.profile.email, null);
            } else {
                publish(Stage.READY, false, 0, false, entry.account.profile.email, entry.account);
            }
        });
    }

    public void setupGooglePassword(String password, Runnable requestReauth) {
        saveGooglePassword(password, null, null, requestReauth);
    }

    public void retryGooglePassword(String password, String token, String nonce) {
        saveGooglePassword(password, token, nonce, null);
    }

    private void saveGooglePassword(String password, String token, String nonce, Runnable requestReauth) {
        State session = current();
        if (session.stage != Stage.SETUP_PASSWORD || session.busy) return;
        int validation = com.example.shareboxapp.ui.auth.PasswordValidator.error(password);
        if (validation != 0) {
            publish(Stage.SETUP_PASSWORD, false, validation, true, session.email, null);
            return;
        }
        publish(Stage.SETUP_PASSWORD, true, 0, false, session.email, null);
        run(() -> {
            if (token != null) repo().reauthenticateGoogle(token, nonce);
            repo().setupGooglePassword(password);
            return null;
        }, (ignored, error) -> {
            if (error instanceof ApiFailure) {
                ApiFailure failure = (ApiFailure) error;
                boolean reauth = "reauthentication_needed".equals(failure.code);
                if (failure.invalidSession() && token == null) {
                    signOut();
                    return;
                }
                int message = errorMessage(failure);
                if (reauth || "reauthentication_not_valid".equals(failure.code))
                    message = R.string.sb_google_reauth_required;
                else if ("google_account_mismatch".equals(failure.code))
                    message = R.string.sb_google_reauth_mismatch;
                else if ("validation_failed".equals(failure.code) || "current_password_required".equals(failure.code))
                    message = R.string.sb_google_password_rejected;
                else if (failure.status == 403) message = R.string.sb_google_password_denied;
                else if (failure.status == 401) message = R.string.sb_auth_google_token_rejected;
                else if (message == R.string.sb_auth_operation_failed)
                    message = failure.status == 422 ? R.string.sb_google_password_rejected : R.string.sb_google_setup_error;
                publish(Stage.SETUP_PASSWORD, false, message, true, session.email, null);
                if (reauth && requestReauth != null) requestReauth.run();
            } else if (error != null) {
                // A lost PUT response may mean the password was saved. Check again before asking for it.
                publish(Stage.RETRY, false, errorMessage(error), true, session.email, null);
            } else {
                restore();
            }
        });
    }

    public boolean needsPhoneReminder(String uid) {
        return uid != null && current().stage == Stage.READY && current().account.id.equals(uid)
                && repo().needsPhoneReminder(uid);
    }

    public void dismissPhoneReminder(String uid) { repo().dismissPhoneReminder(uid); }

    public void loadPhone(String uid, Completion<String> done) {
        loadData(uid, token -> ProfileApi.phone(token, uid), done);
    }

    public void savePhone(String uid, String number, Completion<String> done) {
        loadData(uid, token -> ProfileApi.savePhone(token, uid, number), done);
    }

    public void saveProfile(String name, String region, String bio, String avatar, Completion<Profile> done) {
        State session = current();
        if (session.stage != Stage.READY || session.busy) {
            done.complete(null, new IOException("Session is busy"));
            return;
        }
        publish(Stage.READY, true, 0, false, session.email, session.account);
        run(() -> repo().updateProfile(session.account, name, region, bio, avatar), (account, error) -> {
            if (error instanceof ApiFailure && ((ApiFailure) error).invalidSession()) {
                done.complete(null, error);
                signOut();
                return;
            }
            Account result = error == null ? account : session.account;
            publish(Stage.READY, false, 0, false, result.profile.email, result);
            done.complete(error == null ? result.profile : null, error);
        });
    }

    public void refreshProfile(Consumer<Boolean> done) {
        State session = current();
        if (session.stage != Stage.READY || session.busy) {
            done.accept(false);
            return;
        }
        loadData(session.account.id, token -> repo().restore(), (account, error) -> {
            State latest = current();
            boolean success = error == null && account != null && session.account.id.equals(account.id);
            if (success && latest.account == session.account && !latest.busy) {
                publish(Stage.READY, false, latest.message, latest.failure, account.profile.email, account);
            }
            done.accept(success);
        });
    }

    public void changePassword(String currentPassword, String newPassword, Completion<Void> done) {
        State session = current();
        if (session.stage != Stage.READY || session.busy) {
            done.complete(null, new IOException("Session is busy"));
            return;
        }
        publish(Stage.READY, true, 0, false, session.email, session.account);
        run(() -> {
            repo().changePassword(session.account.id, session.email, currentPassword, newPassword);
            return null;
        }, (ignored, error) -> {
            publish(Stage.READY, false, 0, false, session.email, session.account);
            done.complete(null, error);
        });
    }

    public void deleteAccount(String expectedUser, java.util.function.Consumer<Integer> showError) {
        State session = current();
        if (session.stage != Stage.READY || session.busy || !session.account.id.equals(expectedUser)) return;
        publish(Stage.READY, true, 0, false, session.email, session.account);
        run(() -> repo().deleteAccount(), (status, error) -> {
            int message;
            switch (status == null ? "" : status) {
                case "DELETED_IMMEDIATELY": message = R.string.sb_account_deleted; break;
                case "SCHEDULED_30_DAYS": message = R.string.sb_account_scheduled; break;
                case "CLEANUP_PENDING": message = R.string.sb_account_cleaning; break;
                default:
                    publish(Stage.READY, false, 0, false, session.email, session.account);
                    showError.accept("BLOCKED_ACTIVE_TRANSACTION".equals(status) ? R.string.sb_account_active
                            : "BLOCKED_PROTECTED_HISTORY".equals(status) ? R.string.sb_account_protected
                            : R.string.sb_account_delete_error);
                    return;
            }
            publish(Stage.SIGNED_OUT, false, message, false, null, null);
        });
    }

    public void signOut() {
        publish(Stage.SIGNED_OUT, true, 0, false, null, null);
        run(() -> {
            repo().signOut();
            return null;
        }, (ignored, error) -> publish(Stage.SIGNED_OUT, false, 0, false, null, null));
    }

    private boolean emailRequestCoolingDown() {
        return SystemClock.uptimeMillis() < emailRetryAt;
    }

    private static boolean rateLimited(Exception error) {
        return error instanceof ApiFailure && ((ApiFailure) error).rateLimited();
    }

    private void delayNextEmailRequest(Exception error) {
        int retryAfter = error instanceof ApiFailure ? ((ApiFailure) error).retryAfterSeconds : 0;
        scheduleEmailRetry(Math.max(retryAfter, EMAIL_RETRY_SECONDS) * 1000L);
    }

    private void scheduleEmailRetry(long millis) {
        emailRetryAt = SystemClock.uptimeMillis() + millis;
        main.removeCallbacks(emailCooldownFinished);
        if (millis > 0) main.postAtTime(emailCooldownFinished, emailRetryAt);
    }

    private boolean googleSigningIn;
    public boolean googleSigningIn() { return googleSigningIn; }

    private void publish(Stage stage, boolean busy, int message, boolean failure, String email, Account account) {
        if (!busy || stage != Stage.SIGNED_OUT) googleSigningIn = false;
        if (stage != Stage.READY) readScope++;
        state.setValue(new State(stage, busy, message, failure, email, account, emailRequestCoolingDown()));
    }

    private <T> void run(Work<T> work, Completion<T> done) {
        int request = ++operation;
        worker.execute(() -> {
            try {
                T value = work.run();
                main.post(() -> finish(request, done, value, null));
            } catch (Exception error) {
                main.post(() -> finish(request, done, null, error));
            }
        });
    }

    private <T> void finish(int request, Completion<T> done, T value, Exception error) {
        if (request != operation) return;
        done.complete(value, error);
        if (pendingEmailLink != null && !current().busy) {
            Uri link = pendingEmailLink;
            pendingEmailLink = null;
            openEmailConfirmation(link);
        }
    }

    private interface Work<T> { T run() throws Exception; }
    public interface Completion<T> { void complete(T value, Exception error); }

    @StringRes public static int errorMessage(Exception error) {
        if (error instanceof java.net.UnknownHostException) return R.string.sb_auth_dns_error;
        if (error instanceof java.net.SocketTimeoutException) return R.string.sb_auth_timeout;
        if (error instanceof ApiFailure) {
            ApiFailure failure = (ApiFailure) error;
            if (failure.rateLimited()) return R.string.sb_auth_rate_limited;
            if (failure.status >= 500) return R.string.sb_auth_unavailable;
            switch (failure.code) {
                case "invalid_image": return R.string.sb_avatar_invalid;
                case "avatar_conflict": return R.string.sb_avatar_conflict;
                case "avatar_cleanup": return R.string.sb_avatar_cleanup;
                case "supabase_not_configured": return R.string.sb_auth_cloud_not_configured;
                case "invalid_credentials": return R.string.sb_auth_invalid_credentials;
                case "user_already_exists":
                case "email_exists": return R.string.sb_auth_email_in_use;
                case "signup_not_completed": return R.string.sb_auth_signup_not_completed;
                case "email_address_invalid":
                case "validation_failed": return R.string.sb_auth_invalid_email;
                case "weak_password": return R.string.sb_auth_weak_password;
                case "otp_expired": return R.string.sb_auth_recovery_code_rejected;
                case "same_password": return R.string.sb_auth_recovery_same_password;
                case "emailloginflow_disabled": return R.string.sb_auth_password_provider_disabled;
                case "email_provider_disabled": return R.string.sb_auth_password_provider_disabled;
                case "email_not_confirmed": return R.string.sb_auth_still_unverified;
                case "user_banned": return R.string.sb_auth_account_disabled;
                case "profile_unavailable": return R.string.sb_auth_profile_unavailable;
                case "confirmation_required": return R.string.sb_auth_confirmation_required;
                default:
                    if ("42501".equals(failure.code) || failure.status == 403) return R.string.sb_auth_profile_denied;
                    return R.string.sb_auth_operation_failed;
            }
        }
        return error instanceof IOException ? R.string.sb_auth_unavailable : R.string.sb_auth_operation_failed;
    }

    @Override protected void onCleared() {
        operation++;
        SupabaseSessionRepository currentRepo = repository;
        if (currentRepo != null) worker.execute(currentRepo::clearPasswordReset);
        readScope++;
        reads.shutdownNow();
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
    }
}
