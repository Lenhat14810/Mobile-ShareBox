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

    private static final int LIMIT = 5 * 1024 * 1024;
    private static HttpUrl media(String suffix) {
        return URL.newBuilder().addPathSegments("storage/v1/object/"+suffix).build();
    }

    public static String uploadProduct(String auth,String folder,android.content.ContentResolver resolver,
                                       String source) throws IOException {
        return uploadImage(auth,"product-media",folder,resolver,source,LIMIT);
    }

    public static String uploadAvatar(String auth,String uid,android.content.ContentResolver resolver,String source) throws IOException {
        String path=uploadImage(auth,"avatar",uid+"/",resolver,source,2*1024*1024);
        return publicObject("avatar",path);
    }

    private static String uploadImage(String auth,String bucket,String folder,android.content.ContentResolver resolver,
                                      String source,int limit) throws IOException {
        android.net.Uri uri=android.net.Uri.parse(source);
        if(!"content".equals(uri.getScheme())) throw new ApiFailure(400,"invalid_image");
        byte[] bytes;
        try(java.io.InputStream stream=resolver.openInputStream(uri);
            java.io.ByteArrayOutputStream buf=new java.io.ByteArrayOutputStream()){
            if(stream==null) throw new ApiFailure(400,"invalid_image");
            byte[] block=new byte[16384];
            for(int n;(n=stream.read(block))!=-1;){
                if(buf.size()+n>limit) throw new ApiFailure(400,"invalid_image");
                buf.write(block,0,n);
            }
            bytes=buf.toByteArray();
        }
        android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        String mime=opts.outMimeType;
        String ext="image/jpeg".equals(mime)?"jpg":"image/png".equals(mime)?"png":"image/webp".equals(mime)?"webp":null;
        if(ext==null || ("avatar".equals(bucket) && "webp".equals(ext)) || opts.outWidth<=0 || opts.outHeight<=0) throw new ApiFailure(400,"invalid_image");
        String path=folder+java.util.UUID.randomUUID()+"."+ext;
        Request request=new Request.Builder().url(media(bucket+"/"+path)).header("Authorization",auth)
                .post(RequestBody.create(MediaType.get(mime),bytes)).build();
        try(Response response=HTTP.newCall(request).execute()){
            if(!response.isSuccessful())throw new ApiFailure(response.code(),storageError(response));
        }
        return path;
    }

    public static void deleteProductImage(String auth,String path) throws IOException {
        deleteImage(auth,"product-media",path);
    }

    public static void deleteAvatar(String auth,String uid,String url) throws IOException {
        if(url==null)return;
        String prefix=publicObject("avatar",uid)+"/";
        if(!url.startsWith(prefix))return;
        String file=url.substring(prefix.length());
        if(!file.matches("[a-f0-9-]{36}[.](jpg|png)"))return;
        deleteImage(auth,"avatar",uid+"/"+file);
    }

    private static void deleteImage(String auth,String bucket,String path) throws IOException {
        Request request=new Request.Builder().url(media(bucket+"/"+path)).header("Authorization",auth).delete().build();
        try(Response response=HTTP.newCall(request).execute()){
            if(!response.isSuccessful() && response.code()!=404)throw new ApiFailure(response.code(),storageError(response));
        }
    }

    private static final int SIGN_SECONDS = 3600;
    private static final android.util.LruCache<String, SignedPhoto> GALLERY = new android.util.LruCache<>(256);

    private static final class SignedPhoto {
        final String url;
        final okio.ByteString session;
        final long expires;

        SignedPhoto(String url, okio.ByteString session, long expires) {
            this.url = url;
            this.session = session;
            this.expires = expires;
        }

        boolean valid() {
            return android.os.SystemClock.elapsedRealtime() < expires;
        }
    }

    // Only cache decoded photos for a current, locally issued gallery URL.
    public static String cachedGalleryPath(String source) {
        String prefix = "/storage/v1/object/sign/product-media/";
        String full = android.net.Uri.parse(source).getEncodedPath();
        if (full == null || !full.startsWith(prefix)) return null;
        String path = full.substring(prefix.length());
        SignedPhoto photo = GALLERY.get(path);
        return photo != null && photo.valid() && photo.url.equals(source) ? path : null;
    }

    public static java.util.List<String> signedGallery(String auth, java.util.List<String> paths) throws IOException, JSONException {
        return signedGallery(auth, paths, false);
    }

    public static java.util.List<String> signedGallery(String auth, java.util.List<String> paths, boolean partial)
            throws IOException, JSONException {
        java.util.List<String> urls = new java.util.ArrayList<>();
        if (paths.isEmpty()) return urls;
        okio.ByteString session = okio.ByteString.encodeUtf8(auth).sha256();
        java.util.Map<String, String> tokens = new java.util.HashMap<>();
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String path : paths) {
            SignedPhoto photo = GALLERY.get(path);
            if (photo != null && photo.valid() && photo.session.equals(session)) tokens.put(path, photo.url);
            else missing.add(path);
        }
        if (!missing.isEmpty()) {
            long expires = android.os.SystemClock.elapsedRealtime() + (SIGN_SECONDS - 60L) * 1000;
            java.util.Map<String, String> fresh = signPhotos(auth, missing);
            for (String path : missing) {
                String url = fresh.get(path);
                if (url == null && partial) continue;
                if (url == null) throw new ApiFailure(400, "image_sign");
                GALLERY.put(path, new SignedPhoto(url, session, expires));
                tokens.put(path, url);
            }
        }
        for (String path : paths) urls.add(tokens.get(path));
        return urls;
    }

    private static java.util.Map<String, String> signPhotos(String auth, java.util.List<String> paths)
            throws IOException, JSONException {
        Request request=new Request.Builder().url(media("sign/product-media")).header("Authorization",auth)
                .post(ApiResponse.body("paths",new org.json.JSONArray(paths),"expiresIn",SIGN_SECONDS)).build();
        try(Response response=HTTP.newCall(request).execute()){
            if(!response.isSuccessful() || response.body()==null)throw new ApiFailure(response.code(),"image_sign");
            org.json.JSONArray rows=new org.json.JSONArray(response.body().string());
            java.util.Map<String,String> tokens=new java.util.HashMap<>();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                String path=row.optString("path"), signed=row.optString("signedURL");
                if(signed.startsWith("/object/sign/product-media/"+path+"?token="))
                    tokens.put(path,URL.newBuilder().encodedPath("/storage/v1"+signed.substring(0,signed.indexOf('?')))
                            .encodedQuery(signed.substring(signed.indexOf('?')+1)).build().toString());
            }
            return tokens;
        }
    }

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
                || url.port() != URL.port() || (!url.encodedPath().startsWith("/storage/v1/object/public/")
                && !url.encodedPath().startsWith("/storage/v1/object/sign/product-media/"))) return null;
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
