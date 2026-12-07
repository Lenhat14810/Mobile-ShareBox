package com.example.shareboxapp.data.supabase;

import com.example.shareboxapp.BuildConfig;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import retrofit2.Retrofit;

public final class SupabaseClient {
    static final HttpUrl URL = HttpUrl.get(BuildConfig.SUPABASE_URL);
    static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .addInterceptor(chain -> {
                Request request = chain.request();
                if (request.url().encodedPath().startsWith("/storage/v1/object/public/")) {
                    return chain.proceed(request);
                }
                if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isEmpty()) {
                    throw new SupabaseSessionRepository.Failure(0, "supabase_not_configured");
                }
                return chain.proceed(request.newBuilder().header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY).build());
            }).build();
    static final Retrofit REST = new Retrofit.Builder().baseUrl(URL).client(HTTP).build();

    private SupabaseClient() {}

    static String publicObject(String bucket, String path) {
        if (path.isEmpty()) return null;
        HttpUrl.Builder url = URL.newBuilder().addPathSegments("storage/v1/object/public").addPathSegment(bucket);
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.contains("\\")) return null;
            url.addPathSegment(segment);
        }
        return url.build().toString();
    }

    public static byte[] image(String source) throws IOException {
        HttpUrl url = HttpUrl.parse(source);
        if (url == null || !url.scheme().equals(URL.scheme()) || !url.host().equals(URL.host())
                || url.port() != URL.port() || !url.encodedPath().startsWith("/storage/v1/object/public/")) return null;
        try (Response response = HTTP.newCall(new Request.Builder().url(url).build()).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null || body.contentLength() > 8_000_000) return null;
            body.source().request(8_000_001);
            if (body.source().getBuffer().size() > 8_000_000) return null;
            return body.bytes();
        }
    }
}
