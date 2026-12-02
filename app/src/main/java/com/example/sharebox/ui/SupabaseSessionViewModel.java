package com.example.sharebox.ui;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.sharebox.R;
import com.example.sharebox.data.Models.Profile;
import com.example.sharebox.data.SupabaseSessionRepository;
import com.example.sharebox.data.SupabaseSessionRepository.Account;
import com.example.sharebox.data.SupabaseSessionRepository.Failure;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SupabaseSessionViewModel extends AndroidViewModel {
    public enum Stage { SIGNED_OUT, CHECKING, VERIFY_EMAIL, RECOVERY_CODE, RECOVERY_PASSWORD, RETRY, READY }

    public static final class State {
        public final Stage stage;
        public final boolean busy;
        @StringRes public final int message;
        public final boolean failure;
        public final String email;
        public final Account account;

        State(Stage stage, boolean busy, int message, boolean failure, String email, Account account) {
            this.stage = stage;
            this.busy = busy;
            this.message = message;
            this.failure = failure;
            this.email = email;
            this.account = account;
        }
    }

    private final SupabaseSessionRepository repository;
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int operation;

    public SupabaseSessionViewModel(Application application) {
        super(application);
        repository = new SupabaseSessionRepository(application);
        publish(Stage.CHECKING, true, R.string.sb_auth_checking, false, null, null);
        restore();
    }

    public LiveData<State> observe() { return state; }
    public State current() { return state.getValue(); }

    public <T> void loadData(String uid, SupabaseSessionRepository.AuthenticatedWork<T> work, Completion<T> done) {
        State current = current();
        if (current.account == null || !current.account.id.equals(uid)) return;
        worker.execute(() -> {
            T value = null;
            Exception failure = null;
            try {
                value = repository.authenticated(work);
            } catch (Exception error) {
                failure = error;
            }
            T result = value;
            Exception error = failure;
            main.post(() -> {
                State latest = current();
                if (latest.account == null || !latest.account.id.equals(uid)) return;
                if (error instanceof Failure && ((Failure) error).invalidSession()) signOut();
                else done.complete(result, error);
            });
        });
    }

    public void authenticate(String email, String name, String password, boolean registration) {
        if (current().busy || current().stage != Stage.SIGNED_OUT) return;
        if (!registration) {
            signIn(email, password, Stage.SIGNED_OUT);
            return;
        }

        publish(Stage.SIGNED_OUT, true, R.string.sb_auth_working, false, email, null);
        run(() -> {
            repository.register(email, name, password);
            return null;
        }, (ignored, error) -> {
            if (error == null) {
                publish(Stage.VERIFY_EMAIL, false, R.string.sb_auth_verification_pending, false, email, null);
            } else {
                publish(Stage.SIGNED_OUT, false, errorMessage(error), true, email, null);
            }
        });
    }

    public void signInAfterVerification(String password) {
        State session = current();
        if (session.stage != Stage.VERIFY_EMAIL || session.busy || session.email == null) return;
        signIn(session.email, password, Stage.VERIFY_EMAIL);
    }

    private void signIn(String email, String password, Stage origin) {
        publish(origin, true, R.string.sb_auth_signing_in, false, email, null);
        run(() -> {
            repository.signIn(email, password);
            return null;
        }, (ignored, error) -> {
            if (error != null) {
                if (error instanceof Failure && "email_not_confirmed".equals(((Failure) error).code)) {
                    publish(Stage.VERIFY_EMAIL, false, R.string.sb_auth_still_unverified, false, email, null);
                } else {
                    publish(origin, false, errorMessage(error), true, email, null);
                }
            } else {
                publish(Stage.CHECKING, true, R.string.sb_auth_checking, false, email, null);
                restore();
            }
        });
    }

    public void resend() {
        State session = current();
        if (session.stage != Stage.VERIFY_EMAIL || session.busy || session.email == null) return;
        publish(Stage.VERIFY_EMAIL, true, R.string.sb_auth_working, false, session.email, null);
        run(() -> {
            repository.resend(session.email);
            return null;
        }, (ignored, error) -> publish(Stage.VERIFY_EMAIL, false,
                error == null ? R.string.sb_auth_verification_sent : errorMessage(error),
                error != null, session.email, null));
    }

    public void requestPasswordReset(String email) {
        State session = current();
        Stage origin = session.stage;
        if (session.busy || (origin != Stage.SIGNED_OUT && origin != Stage.RECOVERY_CODE)) return;
        String address = origin == Stage.RECOVERY_CODE ? session.email : email;
        publish(origin, true, R.string.sb_auth_working, false, address, null);
        run(() -> {
            repository.requestPasswordReset(address);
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
        publish(Stage.RECOVERY_CODE, true, R.string.sb_auth_working, false, session.email, null);
        run(() -> {
            repository.verifyPasswordResetCode(session.email, code);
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
        publish(Stage.RECOVERY_PASSWORD, true, R.string.sb_auth_working, false, session.email, null);
        run(() -> {
            repository.completePasswordReset(newPassword);
            return null;
        }, (ignored, error) -> {
            if (error == null) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_recovery_complete, false, session.email, null);
            } else if (error instanceof Failure && ((Failure) error).invalidSession()) {
                publish(Stage.RECOVERY_CODE, false, R.string.sb_auth_recovery_expired, true, session.email, null);
            } else {
                publish(Stage.RECOVERY_PASSWORD, false, errorMessage(error), true, session.email, null);
            }
        });
    }

    public void cancelPasswordReset() {
        State session = current();
        if (session.busy || (session.stage != Stage.RECOVERY_CODE && session.stage != Stage.RECOVERY_PASSWORD)) return;
        worker.execute(repository::clearPasswordReset);
        publish(Stage.SIGNED_OUT, false, 0, false, session.email, null);
    }

    public void retry() {
        if (current().busy || current().stage != Stage.RETRY) return;
        publish(Stage.RETRY, true, R.string.sb_auth_checking, false, current().email, null);
        restore();
    }

    private void restore() {
        String email = current().email;
        run(() -> {
            try {
                return repository.restore();
            } catch (Failure error) {
                if (error.invalidSession() || "email_not_confirmed".equals(error.code)) repository.clearSession();
                throw error;
            }
        }, (account, error) -> {
            if (error instanceof Failure && ((Failure) error).invalidSession()) {
                publish(Stage.SIGNED_OUT, false, R.string.sb_auth_session_expired, true, email, null);
            } else if (error instanceof Failure && "email_not_confirmed".equals(((Failure) error).code)) {
                publish(email == null ? Stage.SIGNED_OUT : Stage.VERIFY_EMAIL, false,
                        R.string.sb_auth_still_unverified, true, email, null);
            } else if (error != null) {
                publish(Stage.RETRY, false, errorMessage(error), true, email, null);
            } else if (account == null) {
                publish(Stage.SIGNED_OUT, false, 0, false, email, null);
            } else {
                publish(Stage.READY, false, 0, false, account.profile.email, account);
            }
        });
    }

    public void saveProfile(String name, String region, String bio, Completion<Profile> done) {
        State session = current();
        if (session.stage != Stage.READY || session.busy) {
            done.complete(null, new IOException("Session is busy"));
            return;
        }
        publish(Stage.READY, true, 0, false, session.email, session.account);
        run(() -> repository.updateProfile(session.account, name, region, bio), (account, error) -> {
            if (error instanceof Failure && ((Failure) error).invalidSession()) {
                done.complete(null, error);
                signOut();
                return;
            }
            Account result = error == null ? account : session.account;
            publish(Stage.READY, false, 0, false, result.profile.email, result);
            done.complete(error == null ? result.profile : null, error);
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
            repository.changePassword(session.account.id, session.email, currentPassword, newPassword);
            return null;
        }, (ignored, error) -> {
            publish(Stage.READY, false, 0, false, session.email, session.account);
            done.complete(null, error);
        });
    }

    public void signOut() {
        publish(Stage.SIGNED_OUT, true, 0, false, null, null);
        run(() -> {
            repository.signOut();
            return null;
        }, (ignored, error) -> publish(Stage.SIGNED_OUT, false, 0, false, null, null));
    }

    private void publish(Stage stage, boolean busy, int message, boolean failure, String email, Account account) {
        state.setValue(new State(stage, busy, message, failure, email, account));
    }

    private <T> void run(Work<T> work, Completion<T> done) {
        int request = ++operation;
        worker.execute(() -> {
            try {
                T value = work.run();
                main.post(() -> { if (request == operation) done.complete(value, null); });
            } catch (Exception error) {
                main.post(() -> { if (request == operation) done.complete(null, error); });
            }
        });
    }

    private interface Work<T> { T run() throws Exception; }
    public interface Completion<T> { void complete(T value, Exception error); }

    @StringRes public static int errorMessage(Exception error) {
        if (error instanceof Failure) {
            Failure failure = (Failure) error;
            if (failure.status == 429) return R.string.sb_auth_rate_limited;
            if (failure.status >= 500) return R.string.sb_auth_unavailable;
            switch (failure.code) {
                case "supabase_not_configured": return R.string.sb_auth_cloud_not_configured;
                case "invalid_credentials": return R.string.sb_auth_invalid_credentials;
                case "user_already_exists":
                case "email_exists": return R.string.sb_auth_email_in_use;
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
        worker.execute(repository::clearPasswordReset);
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
    }
}
