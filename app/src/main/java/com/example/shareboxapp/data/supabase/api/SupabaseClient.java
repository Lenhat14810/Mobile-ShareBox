package com.example.shareboxapp.data.supabase.api;

import com.example.shareboxapp.BuildConfig;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import retrofit2.Retrofit;

final class SupabaseClient {
    static final HttpUrl URL = HttpUrl.get(BuildConfig.SUPABASE_URL);
    static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .callTimeout(35, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .addInterceptor(chain -> {
                Request request = chain.request();
                // Retry only safe reads, within the original call deadline. Never replay token rotation or writes.
                String path = request.url().encodedPath();
                boolean safe = ("GET".equals(request.method()) && (path.startsWith("/rest/v1/")
                        || path.equals("/auth/v1/user"))) || path.equals("/rest/v1/rpc/google_password_setup_required");
                try {
                    return chain.proceed(request);
                } catch (java.net.SocketTimeoutException
                        | java.io.EOFException | java.net.SocketException failure) {
                    if (!safe || chain.call().isCanceled()) throw failure;
                    return chain.proceed(request);
                }
            })
            .addInterceptor(chain -> {
                Request request = chain.request();
                if (request.url().encodedPath().startsWith("/storage/v1/object/public/")) {
                    return chain.proceed(request);
                }
                if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isEmpty()) {
                    throw new ApiFailure(0, "supabase_not_configured");
                }
                return chain.proceed(request.newBuilder().header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY).build());
            }).build();
    static final Retrofit REST = new Retrofit.Builder().baseUrl(URL).client(HTTP).build();

    private SupabaseClient() {}
}
