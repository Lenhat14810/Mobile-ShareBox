package com.example.shareboxapp.data.supabase.api;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static com.example.shareboxapp.data.supabase.api.SupabaseClient.HTTP;
import static com.example.shareboxapp.data.supabase.api.SupabaseClient.URL;

/** Public product-media URLs and downloads scoped to this Supabase project. */
public final class StorageApi {
    private StorageApi() {}

    public static String publicObject(String bucket, String path) {
        if (path.isEmpty()) return null;
        HttpUrl.Builder url = URL.newBuilder().addPathSegments("storage/v1/object/public").addPathSegment(bucket);
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.contains("\\")) return null;
            url.addPathSegment(segment);
        }
        return url.build().toString();
    }

    public static byte[] downloadImage(String source) throws IOException {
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
