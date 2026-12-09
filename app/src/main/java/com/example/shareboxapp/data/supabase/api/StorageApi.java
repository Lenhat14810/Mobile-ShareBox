package com.example.shareboxapp.data.supabase.api;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONException;
import org.json.JSONObject;

import static com.example.shareboxapp.data.supabase.api.SupabaseClient.HTTP;
import static com.example.shareboxapp.data.supabase.api.SupabaseClient.URL;

/** Public product-media URLs and downloads scoped to this Supabase project. */
public final class StorageApi {
    public static final int CHAT_IMAGE_LIMIT = 10 * 1024 * 1024;
    private static final OkHttpClient CHAT_MEDIA = HTTP.newBuilder()
            .readTimeout(70, TimeUnit.SECONDS)
            .writeTimeout(35, TimeUnit.SECONDS)
            .callTimeout(80, TimeUnit.SECONDS)
            .build();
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

    public static void uploadChatImage(String auth, String thread, String message, int position,
                                       String mimeType, String extension, byte[] image) throws IOException {
        HttpUrl url = chatMedia("upload", message, position).addQueryParameter("conversation", thread)
                .addQueryParameter("extension", extension).build();
        Request request = new Request.Builder().url(url).header("Authorization", auth)
                .post(RequestBody.create(MediaType.get(mimeType), image)).build();
        try (Response response = CHAT_MEDIA.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new ApiFailure(response.code(), storageError(response));
        }
    }

    public static byte[] downloadChatImage(String auth, String message, int position) throws IOException {
        return imageBytes(auth, chatMedia("read", message, position).build(), CHAT_MEDIA);
    }

    public static byte[] downloadLegacyChatImage(String auth, String message) throws IOException {
        return imageBytes(auth, chatMedia("legacy_read", message, 0).build(), CHAT_MEDIA);
    }

    private static byte[] imageBytes(String auth, HttpUrl url, OkHttpClient client) throws IOException {
        Request request = new Request.Builder().url(url).header("Authorization", auth).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new ApiFailure(response.code(), storageError(response));
            ResponseBody body = response.body();
            MediaType media = body == null ? null : body.contentType();
            if (media == null || !"image".equals(media.type()) || body.contentLength() > CHAT_IMAGE_LIMIT) {
                throw new IOException("Invalid chat image");
            }
            if (body.source().request(CHAT_IMAGE_LIMIT + 1L)) throw new IOException("Chat image exceeds limit");
            return body.bytes();
        }
    }

    private static HttpUrl.Builder chatMedia(String action, String message, int position) {
        return URL.newBuilder().addPathSegments("functions/v1/box-chat-media")
                .addQueryParameter("action", action)
                .addQueryParameter("message", message)
                .addQueryParameter("position", Integer.toString(position));
    }

    private static String storageError(Response response) throws IOException {
        try {
            JSONObject body = new JSONObject(response.peekBody(4096).string());
            return body.optString("code", body.optString("error", "storage_request_failed"));
        } catch (JSONException invalidBody) {
            return "storage_request_failed";
        }
    }
}
