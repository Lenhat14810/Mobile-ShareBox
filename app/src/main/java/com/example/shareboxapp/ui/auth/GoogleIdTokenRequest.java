package com.example.shareboxapp.ui.auth;

import android.app.Activity;
import android.content.MutableContextWrapper;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException;
import androidx.credentials.exceptions.GetCredentialUnsupportedException;
import androidx.credentials.exceptions.NoCredentialException;

import com.example.shareboxapp.R;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

final class GoogleIdTokenRequest {
    interface Callback {
        void onReadingCredential();
        void onToken(Result result);
        void onFailure(@StringRes int message, boolean cancelled);
    }

    static final class Result {
        final String idToken;
        final String rawNonce;

        private Result(String idToken, String rawNonce) {
            this.idToken = idToken;
            this.rawNonce = rawNonce;
        }
    }

    private GoogleIdTokenRequest() {}

    static void launch(Activity activity, CancellationSignal cancellation, Callback callback) {
        String clientId = activity.getString(R.string.default_web_client_id).trim();
        if (!clientId.endsWith(".apps.googleusercontent.com")) {
            callback.onFailure(R.string.sb_auth_google_configuration_error, false);
            return;
        }

        String rawNonce = generateNonce();
        try {
            String hashedNonce = sha256Hex(rawNonce);
            GetGoogleIdOption google = new GetGoogleIdOption.Builder()
                    .setServerClientId(clientId)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .setNonce(hashedNonce)
                    .build();
            GetCredentialRequest request = new GetCredentialRequest.Builder()
                    .addCredentialOption(google)
                    .build();
            CredentialManager.create(activity.getApplicationContext()).getCredentialAsync(
                    new MutableContextWrapper(activity), request, cancellation,
                    ContextCompat.getMainExecutor(activity), new CredentialManagerCallback<>() {
                        @Override public void onResult(@NonNull GetCredentialResponse response) {
                            if (cancellation.isCanceled()) return;
                            callback.onReadingCredential();
                            readGoogleToken(response.getCredential(), rawNonce, hashedNonce, callback);
                        }

                        @Override public void onError(@NonNull GetCredentialException error) {
                            if (cancellation.isCanceled()) return;
                            if (error instanceof GetCredentialCancellationException) {
                                callback.onFailure(R.string.sb_auth_google_cancelled, true);
                            } else if (error instanceof NoCredentialException) {
                                callback.onFailure(R.string.sb_auth_google_no_account, false);
                            } else if (error instanceof GetCredentialProviderConfigurationException
                                    || error instanceof GetCredentialUnsupportedException) {
                                callback.onFailure(R.string.sb_auth_google_configuration_error, false);
                            } else {
                                callback.onFailure(R.string.sb_auth_google_unavailable, false);
                            }
                        }
                    });
        } catch (NoSuchAlgorithmException | IllegalArgumentException | IllegalStateException | SecurityException error) {
            callback.onFailure(R.string.sb_auth_google_configuration_error, false);
        }
    }

    private static void readGoogleToken(Credential credential, String rawNonce, String hashedNonce, Callback callback) {
        if (!(credential instanceof CustomCredential)
                || !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            callback.onFailure(R.string.sb_auth_google_invalid_token, false);
            return;
        }

        String idToken;
        boolean nonceMatches;
        try {
            idToken = GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
            nonceMatches = matchesNonce(idToken, hashedNonce);
        } catch (Exception error) {
            // googleid's Kotlin parser can throw a checked exception absent from its Java signature.
            callback.onFailure(R.string.sb_auth_google_invalid_token, false);
            return;
        }
        if (!nonceMatches) {
            callback.onFailure(R.string.sb_auth_google_invalid_token, false);
            return;
        }

        // Supabase validates the token signature during the session exchange.
        callback.onToken(new Result(idToken, rawNonce));
    }

    private static boolean matchesNonce(String idToken, String hashedNonce) throws JSONException {
        if (idToken == null) return false;
        String[] parts = idToken.split("\\.", -1);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) return false;
        byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
        JSONObject claims = new JSONObject(new String(payload, StandardCharsets.UTF_8));
        return hashedNonce.equals(claims.optString("nonce"));
    }

    static String generateNonce() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String nonce) throws NoSuchAlgorithmException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(nonce.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte value : hash) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0x0f, 16));
        }
        return hex.toString();
    }
}
