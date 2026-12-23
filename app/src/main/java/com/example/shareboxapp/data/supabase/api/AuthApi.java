package com.example.shareboxapp.data.supabase.api;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Query;

import static com.example.shareboxapp.data.supabase.api.ApiResponse.body;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.execute;
import static com.example.shareboxapp.data.supabase.api.ApiResponse.object;

public final class AuthApi {
    private static final String EMAIL_CONFIRM_REDIRECT = "https://lenhat14810.github.io/sharebox-confirm/";
    private static final Routes ROUTES = SupabaseClient.REST.create(Routes.class);
    private static final Routes EMAIL_ROUTES = SupabaseClient.REST.newBuilder()
            .client(SupabaseClient.HTTP.newBuilder()
                    .retryOnConnectionFailure(true)
                    .connectTimeout(5, TimeUnit.SECONDS)
                    .callTimeout(30, TimeUnit.SECONDS)
                    .build())
            .build().create(Routes.class);

    interface Routes {
        @POST("functions/v1/account-deletion") Call<ResponseBody> deleteAccount(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/google_password_setup_required") Call<ResponseBody> passwordSetupRequired(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("rest/v1/rpc/cancel_account_deletion") Call<ResponseBody> reactivate(
                @Header("Authorization") String authorization, @Body RequestBody body);
        @POST("auth/v1/signup") Call<ResponseBody> signUp(@Query("redirect_to") String redirect,
                @Body RequestBody body);
        @POST("auth/v1/token") Call<ResponseBody> token(@Query("grant_type") String grant, @Body RequestBody body);
        @POST("auth/v1/resend") Call<ResponseBody> resendConfirmation(@Query("redirect_to") String redirect,
                @Body RequestBody body);
        @POST("functions/v1/sharebox-email-verification") Call<ResponseBody> emailVerification(@Body RequestBody body);
        @POST("auth/v1/recover") Call<ResponseBody> recover(@Body RequestBody body);
        @POST("auth/v1/verify") Call<ResponseBody> verify(@Body RequestBody body);
        @POST("auth/v1/logout") Call<ResponseBody> signOut(@Header("Authorization") String authorization,
                @Query("scope") String scope);
        @GET("auth/v1/user") Call<ResponseBody> user(@Header("Authorization") String authorization);
        @PUT("auth/v1/user") Call<ResponseBody> updateUser(@Header("Authorization") String authorization,
                @Body RequestBody body);
    }

    public static final class EmailRequestUncertain extends IOException {
        public EmailRequestUncertain(Exception cause) {
            super(cause);
        }
    }

    private AuthApi() {}

    public static String deleteAccount(String authorization) throws IOException, JSONException {
        return object(ROUTES.deleteAccount(authorization, body())).getString("status");
    }

    // Explicit password/Google login only. Never restore a pending account on token refresh.
    public static void reactivate(String accessToken) throws IOException, JSONException {
        try {
            String status = object(ROUTES.reactivate(bearer(accessToken), body())).getString("status");
            if (!"NOT_PENDING".equals(status) && !"CANCELLED".equals(status)) {
                throw new ApiFailure(403, "user_banned");
            }
        } catch (ApiFailure failure) {
            // Keep existing installations usable before the migration is published.
            if (failure.status != 404 || !"PGRST202".equals(failure.code)) throw failure;
        }
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    public static JSONObject signUp(String email, String name, String password, String verificationHash,
                                    String codeChallenge) throws IOException, JSONException {
        EmailRequestBody request = new EmailRequestBody(body("email", email, "password", password,
                "data", new JSONObject().put("display_name", name).put("sharebox_verification_hash", verificationHash),
                "code_challenge", codeChallenge, "code_challenge_method", "s256"));
        try {
            return new JSONObject(executeEmail(EMAIL_ROUTES.signUp(EMAIL_CONFIRM_REDIRECT, request), request));
        } catch (JSONException error) {
            throw new EmailRequestUncertain(error);
        }
    }

    public static void resendConfirmation(String email, String codeChallenge) throws IOException, JSONException {
        EmailRequestBody request = new EmailRequestBody(body("type", "signup", "email", email,
                "code_challenge", codeChallenge, "code_challenge_method", "s256"));
        executeEmail(EMAIL_ROUTES.resendConfirmation(EMAIL_CONFIRM_REDIRECT, request), request);
    }

    public static boolean emailConfirmed(String userId, String proof) throws IOException, JSONException {
        return object(ROUTES.emailVerification(body("action", "status", "user_id", userId, "proof", proof)))
                .optBoolean("verified");
    }

    public static boolean verifyEmailTicket(String ticket) throws IOException, JSONException {
        return object(ROUTES.emailVerification(body("action", "result", "ticket", ticket))).optBoolean("verified");
    }

    public static JSONObject exchangeConfirmationCode(String code, String verifier) throws IOException, JSONException {
        return object(ROUTES.token("pkce", body("auth_code", code, "code_verifier", verifier)));
    }

    public static JSONObject signInWithPassword(String email, String password) throws IOException, JSONException {
        return object(ROUTES.token("password", body("email", email, "password", password)));
    }

    public static JSONObject signInWithGoogle(String idToken, String nonce) throws IOException, JSONException {
        return object(ROUTES.token("id_token", body("provider", "google", "id_token", idToken, "nonce", nonce)));
    }

    public static JSONObject refresh(String token) throws IOException, JSONException {
        return object(ROUTES.token("refresh_token", body("refresh_token", token)));
    }

    public static void recover(String email) throws IOException, JSONException {
        execute(ROUTES.recover(body("email", email)));
    }

    public static JSONObject verifyRecoveryCode(String email, String code) throws IOException, JSONException {
        return object(ROUTES.verify(body("type", "recovery", "email", email, "token", code)));
    }

    public static void updatePassword(String token, String newPassword) throws IOException, JSONException {
        updateSessionPassword(bearer(token), newPassword);
    }

    public static void updateSessionPassword(String authorization, String newPassword) throws IOException, JSONException {
        object(ROUTES.updateUser(authorization, body("password", newPassword)));
    }

    public static boolean passwordSetupRequired(String authorization) throws IOException, JSONException {
        String value = execute(ROUTES.passwordSetupRequired(authorization, body()),
                java.util.Collections.singletonList("session_not_found")).trim();
        if ("true".equals(value)) return true;
        if ("false".equals(value)) return false;
        throw new IOException("Invalid setup response");
    }

    public static JSONObject user(String auth) throws IOException, JSONException {
        return object(ROUTES.user(auth));
    }

    public static void signOut(String token) throws IOException {
        execute(ROUTES.signOut(bearer(token), "local"));
    }

    private static String executeEmail(Call<ResponseBody> call, EmailRequestBody request) throws IOException {
        try {
            return execute(call);
        } catch (ApiFailure error) {
            if (error.status < 500) throw error;
            throw new EmailRequestUncertain(error);
        } catch (IOException error) {
            if (!request.started) throw error;
            throw new EmailRequestUncertain(error);
        }
    }

    private static final class EmailRequestBody extends RequestBody {
        private final RequestBody request;
        private boolean started;

        EmailRequestBody(RequestBody request) {
            this.request = request;
        }

        @Override public MediaType contentType() {
            return request.contentType();
        }

        @Override public long contentLength() throws IOException {
            return request.contentLength();
        }

        @Override public boolean isOneShot() {
            // OkHttp may try another address before transmission.
            return true;
        }

        @Override public void writeTo(BufferedSink sink) throws IOException {
            started = true;
            request.writeTo(sink);
        }
    }
}
