package com.example.shareboxapp.data.supabase;

import android.content.Context;
import com.example.shareboxapp.data.supabase.api.StorageApi;

import com.example.shareboxapp.BuildConfig;
import com.example.shareboxapp.data.supabase.api.ApiFailure;
import com.example.shareboxapp.data.supabase.api.AuthApi;
import com.example.shareboxapp.data.supabase.api.AuthApi.EmailRequestUncertain;
import com.example.shareboxapp.data.supabase.api.ProfileApi;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.AEADBadTagException;

import static com.example.shareboxapp.data.Models.Profile;
import static com.example.shareboxapp.data.Models.UserRating;

public final class SupabaseSessionRepository {
    public static final String EMAIL_CONFIRM_CALLBACK = BuildConfig.APPLICATION_ID + "://auth/confirm";
    private static final int EMAIL_RESEND_SECONDS = 60;
    private final android.content.SharedPreferences reminders;
    private final SupabaseSessionStore store;
    private final SupabaseSessionStore pendingConfirmation;
    private JSONObject tokens;
    private String recoveryToken;

    public static final class Account {
        public final String id;
        public final Profile profile;

        private Account(String id, Profile profile) {
            this.id = id;
            this.profile = profile;
        }
    }

    public static final class PendingEmail {
        public final String email;
        public final long resendDelayMillis;

        private PendingEmail(String email, long resendDelayMillis) {
            this.email = email;
            this.resendDelayMillis = resendDelayMillis;
        }
    }

    private final android.content.ContentResolver resolver;
    public SupabaseSessionRepository(Context context) {
        resolver=context.getApplicationContext().getContentResolver();
        reminders = context.getSharedPreferences("signup-reminders", Context.MODE_PRIVATE);
        store = new SupabaseSessionStore(context);
        pendingConfirmation = new SupabaseSessionStore(context, "supabase-email-confirmation-v1");
    }

    public void register(String email, String name, String password) throws Exception {
        String verifier = randomProof();
        String statusProof = randomProof();
        String statusHash = pkceChallenge(statusProof);
        String codeChallenge = pkceChallenge(verifier);
        String previous = readPendingConfirmation();
        JSONObject pending = new JSONObject().put("email", email).put("verifier", verifier)
                .put("proof", statusProof).put("waiting", true);
        saveResendDeadline(pending, EMAIL_RESEND_SECONDS);

        JSONObject response;
        try {
            response = AuthApi.signUp(email, name, password, statusHash, codeChallenge);
        } catch (EmailRequestUncertain error) {
            // Supabase could already have sent the email for this verifier.
            throw error;
        } catch (IOException error) {
            restorePendingConfirmation(previous);
            throw error;
        }
        String token = value(response, "access_token");
        if (!token.isEmpty()) {
            // Confirmation is required for ShareBox. Discard any session returned by a misconfigured project.
            revoke(token);
            restorePendingConfirmation(previous);
            throw new ApiFailure(0, "confirmation_required");
        }
        JSONArray identities = response.optJSONArray("identities");
        if (identities != null && identities.length() == 0) {
            restorePendingConfirmation(previous);
            throw new ApiFailure(0, "signup_not_completed");
        }
        String id = value(response, "id");
        if (!id.isEmpty()) {
            try {
                pending.put("user_id", id);
                reminders.edit().putBoolean(id, true).apply();
                saveResendDeadline(pending, EMAIL_RESEND_SECONDS);
            } catch (Exception error) {
                throw new EmailRequestUncertain(error);
            }
        }
    }

    public boolean needsPhoneReminder(String uid) {
        return reminders.getBoolean(uid, false);
    }

    public void dismissPhoneReminder(String uid) {
        reminders.edit().remove(uid).apply();
    }

    public PendingEmail pendingEmailWaiting() throws Exception {
        JSONObject pending = pendingEmail();
        if (pending == null || !pending.optBoolean("waiting", true)) return null;
        String email = value(pending, "email");
        if (email.isEmpty()) return null;
        long remaining = Math.max(0, pending.optLong("resend_at") - System.currentTimeMillis());
        return new PendingEmail(email, remaining);
    }

    public void dismissEmailWaiting() throws Exception {
        JSONObject pending = pendingEmail();
        if (pending != null) pendingConfirmation.write(pending.put("waiting", false).toString());
    }

    public String checkEmailConfirmation() throws Exception {
        JSONObject pending = pendingEmail();
        if (pending == null) return null;
        String userId = value(pending, "user_id");
        String proof = value(pending, "proof");
        if (userId.isEmpty() || proof.isEmpty()) return null;
        if (!AuthApi.emailConfirmed(userId, proof)) return null;
        String email = pending.getString("email");
        pendingConfirmation.clear();
        return email;
    }

    public boolean verifyEmailTicket(String ticket) throws Exception {
        return AuthApi.verifyEmailTicket(ticket);
    }

    public void resendEmailConfirmation() throws Exception {
        JSONObject pending = pendingEmail();
        if (pending == null) throw new ApiFailure(0, "confirmation_not_pending");
        String email = pending.getString("email");
        String codeChallenge = pkceChallenge(pending.getString("verifier"));
        saveResendDeadline(pending, EMAIL_RESEND_SECONDS);
        try {
            AuthApi.resendConfirmation(email, codeChallenge);
        } catch (ApiFailure failure) {
            if (failure.retryAfterSeconds > EMAIL_RESEND_SECONDS) {
                saveResendDeadline(pending, failure.retryAfterSeconds);
            }
            throw failure;
        }
    }

    private JSONObject pendingEmail() throws Exception {
        String saved = readPendingConfirmation();
        return saved == null ? null : new JSONObject(saved);
    }

    private void saveResendDeadline(JSONObject pending, int seconds) throws Exception {
        pendingConfirmation.write(pending.put("resend_at", System.currentTimeMillis() + seconds * 1000L).toString());
    }

    private static String randomProof() {
        byte[] entropy = new byte[32];
        new SecureRandom().nextBytes(entropy);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
    }

    public String confirmEmail(String code) throws Exception {
        String saved = readPendingConfirmation();
        if (saved == null) throw new ApiFailure(0, "confirmation_not_pending");
        JSONObject pending = new JSONObject(saved);
        JSONObject response = AuthApi.exchangeConfirmationCode(code, pending.getString("verifier"));
        try {
            JSONObject user = response.getJSONObject("user");
            verifyUser(user);
            String email = value(user, "email");
            if (email.isEmpty() || !pending.getString("email").equalsIgnoreCase(email)) {
                throw new ApiFailure(403, "confirmation_email_mismatch");
            }
            pendingConfirmation.clear();
            return email;
        } finally {
            // The exchange only proves confirmation. Login remains a separate password grant.
            revoke(value(response, "access_token"));
        }
    }

    private String readPendingConfirmation() throws Exception {
        try {
            return pendingConfirmation.read();
        } catch (AEADBadTagException corrupted) {
            pendingConfirmation.clear();
            return null;
        }
    }

    private void restorePendingConfirmation(String previous) throws Exception {
        if (previous == null) pendingConfirmation.clear();
        else pendingConfirmation.write(previous);
    }

    static String pkceChallenge(String verifier) throws NoSuchAlgorithmException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    public void signIn(String email, String password) throws Exception {
        JSONObject response = passwordGrant(email, password);
        try {
            verifyUser(response.getJSONObject("user"));
            AuthApi.reactivate(response.getString("access_token"));
        } catch (Exception e) {
            revoke(response.optString("access_token"));
            throw e;
        }
        saveTokens(response);
    }

    public void signInWithGoogleIdToken(String idToken, String rawNonce) throws Exception {
        exchangeGoogleToken(idToken, rawNonce, null);
    }

    public void reauthenticateGoogle(String idToken, String rawNonce) throws Exception {
        String uid = authenticated(AuthApi::user).getString("id");
        exchangeGoogleToken(idToken, rawNonce, uid);
    }

    private void exchangeGoogleToken(String idToken, String rawNonce, String expectedUid) throws Exception {
        if (idToken == null || idToken.isEmpty() || rawNonce == null || rawNonce.isEmpty()) {
            throw new ApiFailure(400, "google_token_missing");
        }
        JSONObject response = AuthApi.signInWithGoogle(idToken, rawNonce);
        String accessToken = value(response, "access_token");
        try {
            if (accessToken.isEmpty() || value(response, "refresh_token").isEmpty()) {
                throw new ApiFailure(0, "google_session_missing");
            }
            JSONObject user = response.getJSONObject("user");
            verifyUser(user);
            if (expectedUid != null && !expectedUid.equals(user.getString("id"))) {
                throw new ApiFailure(403, "google_account_mismatch");
            }
            if (expectedUid == null) AuthApi.reactivate(accessToken);
            saveTokens(response);
        } catch (Exception error) {
            revoke(accessToken);
            throw error;
        }
    }

    public void requestPasswordReset(String email) throws Exception {
        AuthApi.recover(email);
    }

    public void verifyPasswordResetCode(String email, String code) throws Exception {
        JSONObject session = AuthApi.verifyRecoveryCode(email, code);
        recoveryToken = session.getString("access_token");
    }

    public void completePasswordReset(String newPassword) throws Exception {
        if (recoveryToken == null) throw new ApiFailure(401, "session_not_found");
        try {
            AuthApi.updatePassword(recoveryToken, newPassword);
        } catch (ApiFailure error) {
            if (error.invalidSession()) clearPasswordReset();
            throw error;
        }
        clearPasswordReset();
    }

    public void clearPasswordReset() {
        if (recoveryToken == null) return;
        String token = recoveryToken;
        recoveryToken = null;
        revoke(token);
    }

    public Account restore() throws Exception {
        if (tokens == null) {
            try {
                String saved = store.read();
                if (saved == null) return null;
                tokens = new JSONObject(saved);
            } catch (AEADBadTagException | JSONException e) {
                clearSession();
                throw new ApiFailure(401, "session_not_found");
            }
        }
        return verifiedAccount(null);
    }

    public static final class Entry {
        public final Account account;
        public final boolean setupRequired;

        private Entry(Account account, boolean setupRequired) {
            this.account = account;
            this.setupRequired = setupRequired;
        }
    }

    public Entry restoreForEntry() throws Exception {
        Account account = restore();
        if (account == null) return null;
        boolean required = authenticated(AuthApi::passwordSetupRequired);
        String pending = "google-phone:" + account.id;
        if (required) {
            // This preference only schedules a phone check. Auth decides whether a password exists.
            reminders.edit().putBoolean(pending, true).apply();
        } else if (reminders.getBoolean(pending, false)) {
            String phone = authenticated(auth -> ProfileApi.phone(auth, account.id));
            reminders.edit().remove(pending).putBoolean(account.id, phone.trim().isEmpty()).apply();
        }
        return new Entry(account, required);
    }

    public void setupGooglePassword(String password) throws Exception {
        authenticated(auth -> {
            // Avoid overwriting a password already saved on another device or after a lost response.
            if (AuthApi.passwordSetupRequired(auth)) AuthApi.updateSessionPassword(auth, password);
            return null;
        });
    }

    public interface AuthenticatedWork<T> {
        T run(String authorization) throws Exception;
    }

    public <T> T authenticated(AuthenticatedWork<T> work) throws Exception {
        String auth = authorization();
        try {
            return work.run(auth);
        } catch (ApiFailure error) {
            if (error.status != 401) throw error;
            refreshTokens();
            return work.run(authorization());
        }
    }

    public Account updateProfile(Account expected, String name, String region, String bio, String avatar) throws Exception {
        if (name.trim().isEmpty() || bio.length() > 150) {
            throw new IllegalArgumentException("Invalid profile fields");
        }
        Profile profile = expected.profile;
        JSONObject changes = new JSONObject();
        if (!profile.name.equals(name)) changes.put("display_name", name);
        if (!profile.area.equals(region)) changes.put("region", region.isEmpty() ? JSONObject.NULL : region);
        if (!profile.bio.equals(bio)) changes.put("bio", bio.isEmpty() ? JSONObject.NULL : bio);
        // null leaves the existing image alone, an empty selection explicitly clears it.
        if(avatar!=null){
            Account before=verifiedAccount(null);
            if(!expected.id.equals(before.id) || !java.util.Objects.equals(profile.photo,before.profile.photo))
                throw new ApiFailure(409,"avatar_conflict");
            String auth=authorization();
            String next=avatar.isEmpty()?null:StorageApi.uploadAvatar(auth,expected.id,resolver,avatar);
            changes.put("avatar_url",next==null?JSONObject.NULL:next);
            Account saved;
            try {
                saved=verifiedAccount(new ProfileWrite(expected.id,changes));
            } catch(Exception failure){
                // A lost PATCH response may still have committed. Never delete an in-use image.
                try {
                    Account latest=verifiedAccount(null);
                    if(expected.id.equals(latest.id) && !java.util.Objects.equals(next,latest.profile.photo))
                        StorageApi.deleteAvatar(auth,expected.id,next);
                } catch(Exception check){failure.addSuppressed(check);}
                throw failure;
            }
            if(!java.util.Objects.equals(saved.profile.photo,next))throw new ApiFailure(409,"avatar_conflict");
            try {StorageApi.deleteAvatar(auth,expected.id,profile.photo);}
            catch(IOException e){throw new ApiFailure(409,"avatar_cleanup");}
            return saved;
        }
        if (changes.length() == 0) return verifiedAccount(null);
        return verifiedAccount(new ProfileWrite(expected.id, changes));
    }

    public void changePassword(String uid, String email, String currentPassword, String newPassword) throws Exception {
        JSONObject response = passwordGrant(email, currentPassword);
        String token = response.getString("access_token");
        try {
            JSONObject user = response.getJSONObject("user");
            verifyUser(user);
            if (!uid.equals(user.getString("id"))) throw new ApiFailure(403, "profile_mismatch");
            AuthApi.updatePassword(token, newPassword);
            saveTokens(response);
        } catch (Exception e) {
            revoke(token);
            throw e;
        }
    }

    public String deleteAccount() throws Exception {
        String result = authenticated(AuthApi::deleteAccount);
        if ("DELETED_IMMEDIATELY".equals(result) || "SCHEDULED_30_DAYS".equals(result)
                || "CLEANUP_PENDING".equals(result)) {
            // The server already revoked all sessions, including this device.
            clearSession();
        }
        return result;
    }

    public void signOut() {
        String token = tokens == null ? "" : tokens.optString("access_token");
        clearSession();
        revoke(token);
    }

    public void clearSession() {
        tokens = null;
        store.clear();
    }

    private JSONObject passwordGrant(String email, String password) throws Exception {
        return AuthApi.signInWithPassword(email, password);
    }

    private Account verifiedAccount(ProfileWrite update) throws Exception {
        JSONObject authUser;
        String auth = authorization();
        try {
            authUser = AuthApi.user(auth);
        } catch (ApiFailure e) {
            if (e.status != 401) throw e;
            refreshTokens();
            auth = authorization();
            authUser = AuthApi.user(auth);
        }
        verifyUser(authUser);
        String uid = authUser.getString("id");
        JSONArray data;
        if (update == null) {
            data = ProfileApi.profile(auth, uid);
        } else {
            if (!uid.equals(update.uid)) throw new ApiFailure(403, "profile_mismatch");
            data = ProfileApi.update(auth, uid, update.changes);
        }
        if (data.length() != 1) throw new ApiFailure(403, "profile_unavailable");
        JSONObject result = data.getJSONObject(0);
        if (!uid.equals(result.getString("id"))) throw new ApiFailure(403, "profile_mismatch");
        String email = authUser.getString("email");
        String name = value(result, "display_name");
        int count = result.optInt("rating_count");
        double average = result.optDouble("rating_average");
        UserRating rating = count > 0 && average >= 1 && average <= 5 ? new UserRating(average, count) : null;
        return new Account(uid, new Profile(name.isEmpty() ? email : name, email, "",
                value(result, "region"), value(result, "bio"), result.isNull("avatar_url")?null:result.getString("avatar_url"), rating, result.optBoolean("is_admin",false)));
    }

    // Called only on the serialized session worker. Concurrent 401s share one rotation.
    public String readAuthorization(String rejected) throws Exception {
        String current = authorization();
        if (!current.equals(rejected)) return current;
        refreshTokens();
        return authorization();
    }

    private String authorization() throws Exception {
        if (tokens == null) throw new ApiFailure(401, "session_not_found");
        if (tokens.optLong("expires_at") <= System.currentTimeMillis() / 1000 + 60) refreshTokens();
        return AuthApi.bearer(tokens.getString("access_token"));
    }

    private void refreshTokens() throws Exception {
        saveTokens(AuthApi.refresh(tokens.getString("refresh_token")));
    }

    private void saveTokens(JSONObject response) throws Exception {
        long expiry = response.optLong("expires_at");
        if (expiry <= 0) expiry = System.currentTimeMillis() / 1000 + response.getLong("expires_in");
        JSONObject snapshot = new JSONObject()
                .put("access_token", response.getString("access_token"))
                .put("refresh_token", response.getString("refresh_token"))
                .put("expires_at", expiry);
        store.write(snapshot.toString());
        tokens = snapshot;
    }

    private void revoke(String token) {
        if (token.isEmpty()) return;
        try {
            AuthApi.signOut(token);
        } catch (IOException ignored) {
            // Local credentials have already been removed when signing out.
        }
    }

    private static void verifyUser(JSONObject user) throws ApiFailure {
        if (value(user, "email_confirmed_at").isEmpty()) throw new ApiFailure(403, "email_not_confirmed");
    }

    private static String value(JSONObject data, String key) {
        return data.isNull(key) ? "" : data.optString(key);
    }

    private static final class ProfileWrite {
        final String uid;
        final JSONObject changes;

        ProfileWrite(String uid, JSONObject changes) {
            this.uid = uid;
            this.changes = changes;
        }
    }
}
