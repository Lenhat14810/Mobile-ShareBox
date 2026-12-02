package com.example.sharebox.data;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import javax.crypto.AEADBadTagException;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import retrofit2.Call;
import retrofit2.Response;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.Headers;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Query;

import static com.example.sharebox.data.Models.Profile;
import static com.example.sharebox.data.Models.UserRating;

public final class SupabaseSessionRepository {
    private static final String PROFILE_COLUMNS = "id,display_name,region,bio,rating_average,rating_count";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private final Api api;
    private final Api signupApi;
    private final SupabaseSessionStore store;
    private JSONObject tokens;
    private String recoveryToken;

    public static final class Failure extends IOException {
        public final int status;
        public final String code;

        Failure(int status, String code) {
            super(code);
            this.status = status;
            this.code = code;
        }

        public boolean invalidSession() {
            return status == 401 || "refresh_token_not_found".equals(code)
                    || "refresh_token_already_used".equals(code) || "session_not_found".equals(code)
                    || "bad_jwt".equals(code) || "user_not_found".equals(code) || "user_banned".equals(code);
        }
    }

    public static final class Account {
        public final String id;
        public final Profile profile;

        private Account(String id, Profile profile) {
            this.id = id;
            this.profile = profile;
        }
    }

    public interface Api {
        @POST("auth/v1/signup") Call<ResponseBody> signUp(@Body RequestBody body);
        @POST("auth/v1/token") Call<ResponseBody> token(@Query("grant_type") String grant, @Body RequestBody body);
        @POST("auth/v1/resend") Call<ResponseBody> resend(@Body RequestBody body);
        @POST("auth/v1/recover") Call<ResponseBody> recover(@Body RequestBody body);
        @POST("auth/v1/verify") Call<ResponseBody> verify(@Body RequestBody body);
        @POST("auth/v1/logout") Call<ResponseBody> signOut(@Header("Authorization") String authorization,
                @Query("scope") String scope);
        @GET("auth/v1/user") Call<ResponseBody> user(@Header("Authorization") String authorization);
        @PUT("auth/v1/user") Call<ResponseBody> updateUser(@Header("Authorization") String authorization,
                @Body RequestBody body);
        @GET("rest/v1/profiles") Call<ResponseBody> profile(@Header("Authorization") String authorization,
                @Query("id") String id, @Query("select") String select);
        @Headers("Prefer: return=representation")
        @PATCH("rest/v1/profiles") Call<ResponseBody> updateProfile(@Header("Authorization") String authorization,
                @Query("id") String id, @Query("select") String select, @Body RequestBody body);
    }

    public SupabaseSessionRepository(Context context) {
        store = new SupabaseSessionStore(context);
        api = SupabaseClient.REST.create(Api.class);
        signupApi = SupabaseClient.REST.newBuilder().client(signupClient(SupabaseClient.HTTP)).build().create(Api.class);
    }

    public void register(String email, String name, String password) throws Exception {
        RequestBody request = body("email", email, "password", password,
                "data", new JSONObject().put("display_name", name));
        JSONObject response = object(signupApi.signUp(oneShotSignup(request)));
        if (!response.optString("access_token").isEmpty()) {
            // Confirmation is required for ShareBox. Discard any session returned by a misconfigured project.
            revoke(response.getString("access_token"));
            throw new Failure(0, "confirmation_required");
        }
    }

    static OkHttpClient signupClient(OkHttpClient base) {
        return base.newBuilder()
                .retryOnConnectionFailure(true)
                .connectTimeout(5, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    static RequestBody oneShotSignup(RequestBody request) {
        // An alternate route can be tried before transmission. Never replay a signup body.
        return new RequestBody() {
            @Override public MediaType contentType() {
                return request.contentType();
            }

            @Override public long contentLength() throws IOException {
                return request.contentLength();
            }

            @Override public boolean isOneShot() {
                return true;
            }

            @Override public void writeTo(BufferedSink sink) throws IOException {
                request.writeTo(sink);
            }
        };
    }

    public void signIn(String email, String password) throws Exception {
        JSONObject response = passwordGrant(email, password);
        try {
            verifyUser(response.getJSONObject("user"));
        } catch (Failure e) {
            revoke(response.optString("access_token"));
            throw e;
        }
        saveTokens(response);
    }

    public void resend(String email) throws Exception {
        execute(api.resend(body("type", "signup", "email", email)));
    }

    public void requestPasswordReset(String email) throws Exception {
        execute(api.recover(body("email", email)));
    }

    public void verifyPasswordResetCode(String email, String code) throws Exception {
        JSONObject session = object(api.verify(body("type", "recovery", "email", email, "token", code)));
        recoveryToken = session.getString("access_token");
    }

    public void completePasswordReset(String newPassword) throws Exception {
        if (recoveryToken == null) throw new Failure(401, "session_not_found");
        try {
            object(api.updateUser(bearer(recoveryToken), body("password", newPassword)));
        } catch (Failure error) {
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
                throw new Failure(401, "session_not_found");
            }
        }
        return verifiedAccount(null);
    }

    public interface AuthenticatedWork<T> {
        T run(String authorization) throws Exception;
    }

    public <T> T authenticated(AuthenticatedWork<T> work) throws Exception {
        String auth = authorization();
        try {
            return work.run(auth);
        } catch (Failure error) {
            if (error.status != 401) throw error;
            refreshTokens();
            return work.run(authorization());
        }
    }

    public Account updateProfile(Account expected, String name, String region, String bio) throws Exception {
        Profile profile = expected.profile;
        JSONObject changes = new JSONObject();
        if (!profile.name.equals(name)) changes.put("display_name", name);
        if (!profile.area.equals(region)) changes.put("region", region.isEmpty() ? JSONObject.NULL : region);
        if (!profile.bio.equals(bio)) changes.put("bio", bio.isEmpty() ? JSONObject.NULL : bio);
        if (changes.length() == 0) return verifiedAccount(null);
        return verifiedAccount(new ProfileWrite(expected.id, RequestBody.create(JSON, changes.toString())));
    }

    public void changePassword(String uid, String email, String currentPassword, String newPassword) throws Exception {
        JSONObject response = passwordGrant(email, currentPassword);
        String token = response.getString("access_token");
        try {
            JSONObject user = response.getJSONObject("user");
            verifyUser(user);
            if (!uid.equals(user.getString("id"))) throw new Failure(403, "profile_mismatch");
            object(api.updateUser(bearer(token), body("password", newPassword)));
            saveTokens(response);
        } catch (Exception e) {
            revoke(token);
            throw e;
        }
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
        return object(api.token("password", body("email", email, "password", password)));
    }

    private Account verifiedAccount(ProfileWrite update) throws Exception {
        JSONObject authUser;
        String auth = authorization();
        try {
            authUser = object(api.user(auth));
        } catch (Failure e) {
            if (e.status != 401) throw e;
            refreshTokens();
            auth = authorization();
            authUser = object(api.user(auth));
        }
        verifyUser(authUser);
        String uid = authUser.getString("id");
        String filter = "eq." + uid;
        String rows;
        if (update == null) {
            rows = execute(api.profile(auth, filter, PROFILE_COLUMNS));
        } else {
            if (!uid.equals(update.uid)) throw new Failure(403, "profile_mismatch");
            rows = execute(api.updateProfile(auth, filter, PROFILE_COLUMNS, update.payload));
        }
        JSONArray data = new JSONArray(rows);
        if (data.length() != 1) throw new Failure(403, "profile_unavailable");
        JSONObject result = data.getJSONObject(0);
        if (!uid.equals(result.getString("id"))) throw new Failure(403, "profile_mismatch");
        String email = authUser.getString("email");
        String name = value(result, "display_name");
        int count = result.optInt("rating_count");
        double average = result.optDouble("rating_average");
        UserRating rating = count > 0 && average >= 1 && average <= 5 ? new UserRating(average, count) : null;
        return new Account(uid, new Profile(name.isEmpty() ? email : name, email, "",
                value(result, "region"), value(result, "bio"), null, rating));
    }

    private String authorization() throws Exception {
        if (tokens == null) throw new Failure(401, "session_not_found");
        if (tokens.optLong("expires_at") <= System.currentTimeMillis() / 1000 + 60) refreshTokens();
        return bearer(tokens.getString("access_token"));
    }

    private void refreshTokens() throws Exception {
        saveTokens(object(api.token("refresh_token", body("refresh_token", tokens.getString("refresh_token")))));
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
            execute(api.signOut(bearer(token), "local"));
        } catch (IOException ignored) {
            // Local credentials have already been removed when signing out.
        }
    }

    private static void verifyUser(JSONObject user) throws Failure {
        if (value(user, "email_confirmed_at").isEmpty()) throw new Failure(403, "email_not_confirmed");
    }

    private static String value(JSONObject data, String key) {
        return data.isNull(key) ? "" : data.optString(key);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    static RequestBody body(Object... elements) throws JSONException {
        JSONObject json = new JSONObject();
        for (int index = 0; index < elements.length; index += 2) {
            json.put((String) elements[index], elements[index + 1]);
        }
        return RequestBody.create(JSON, json.toString());
    }

    private static JSONObject object(Call<ResponseBody> call) throws IOException, JSONException {
        return new JSONObject(execute(call));
    }

    static String execute(Call<ResponseBody> call) throws IOException {
        Response<ResponseBody> result = call.execute();
        if (result.isSuccessful()) {
            try (ResponseBody data = result.body()) {
                return data == null ? "" : data.string();
            }
        }
        String code = "request_failed";
        try (ResponseBody data = result.errorBody()) {
            if (data != null) {
                JSONObject error = new JSONObject(data.string());
                code = error.optString("error_code", error.optString("code", code));
            }
        } catch (JSONException ignored) {
            // Non-JSON errors are mapped using the HTTP status.
        }
        throw new Failure(result.code(), code);
    }

    private static final class ProfileWrite {
        final String uid;
        final RequestBody payload;

        ProfileWrite(String uid, RequestBody payload) {
            this.uid = uid;
            this.payload = payload;
        }
    }
}
